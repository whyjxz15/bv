package dev.aaa1115910.bv.network

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * 更新包下载（移植自 blbl `core/update/ApkUpdater.kt`，下载部分源自 bswy311 提交 7490189）：
 * GitHub 地址展开成「镜像前缀 + 原地址」候选池，先并发测速挑最快的源，
 * 再开 [DOWNLOAD_SEGMENTS] 个连接分段并发下载。
 *
 * 单个镜像常有每连接限速（实测 4 连接合计 ≈ 单连接 3~5 倍），分段还能在某个源中途抽风时
 * 自动换下一个源重下该段，不必整包重来。任一源不支持 Range 时退回单连接下载。
 */
object UpdateDownloader {
    private const val GITHUB_BASE = "https://github.com"

    /**
     * 国内镜像：前缀形式，直接拼在完整 github.com 地址前面；空串＝直连 GitHub。
     * 这里的顺序只是兜底优先级，下载前会并发测速，按实测速度排序。
     */
    private val GITHUB_MIRROR_PREFIXES =
        listOf("https://gh-proxy.com/", "https://hk.gh-proxy.com/", "https://ghfast.top/", "")

    /** 测速时每个源最多读这么多字节（越小越快挑完，越大越准）。 */
    private const val PROBE_BYTES = 160 * 1024

    private const val PROBE_TIME_BUDGET_MS = 3_000L

    /** 分段并发下载的段数：实测同一镜像 4 连接合计约为单连接的 3~5 倍。 */
    const val DOWNLOAD_SEGMENTS = 4

    private val logger = KotlinLogging.logger("UpdateDownloader")

    // 下载用短一点的超时：镜像卡住时要尽快换源，而不是等满 30 秒。
    private val downloadClient by lazy {
        AppHttpClient.okHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    // 测速要快：连不上、不吐数据的镜像尽快判死，别拖着整个下载。
    private val probeClient by lazy {
        downloadClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /** GitHub 地址展开成「镜像前缀 + 原地址」，直连排最后；非 GitHub 地址原样返回。 */
    internal fun mirrorCandidates(url: String): List<String> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (!trimmed.startsWith("$GITHUB_BASE/")) return listOf(trimmed)
        return GITHUB_MIRROR_PREFIXES.map { prefix -> prefix + trimmed }.distinct()
    }

    internal data class Segment(
        val index: Int,
        val start: Long,
        val end: Long
    ) {
        val length: Long
            get() = end - start + 1
    }

    /** 均分成 [count] 段；最后一段吃掉除不尽的零头。 */
    internal fun planSegments(totalBytes: Long, count: Int): List<Segment> {
        if (totalBytes <= 0L) return emptyList()
        val safeCount = count.coerceAtLeast(1)
        val per = (totalBytes + safeCount - 1) / safeCount
        val out = ArrayList<Segment>(safeCount)
        var start = 0L
        var index = 0
        while (start < totalBytes) {
            val end = (start + per - 1).coerceAtMost(totalBytes - 1)
            out += Segment(index = index, start = start, end = end)
            start = end + 1
            index++
        }
        return out
    }

    /**
     * 下载更新包到 [target]。
     *
     * @param onProgress 周期回调（约 200ms）：已下载字节、总字节（拿不到时为 null）。
     */
    suspend fun download(
        url: String,
        target: File,
        onProgress: suspend (downloaded: Long, total: Long?) -> Unit
    ) {
        val candidates = mirrorCandidates(url)
        check(candidates.isNotEmpty()) { "empty download url" }

        val targetDir = target.parentFile ?: error("target file has no parent directory")
        val partsDir = File(targetDir, "update_parts").apply { mkdirs() }
        partsDir.listFiles()?.forEach { runCatching { it.delete() } }
        runCatching { target.delete() }

        val ranked = rankMirrors(candidates)
        val ranged = ranked.filter { it.supportsRange && (it.totalBytes ?: 0L) > 0L }
        if (ranged.isEmpty()) {
            val fallback = ranked.firstOrNull { (it.totalBytes ?: 0L) > 0L } ?: ranked.first()
            logger.info { "download single-stream from ${fallback.url}" }
            downloadSingleStream(url = fallback.url, target = target, onProgress = onProgress)
            return
        }

        val total = ranged.first().totalBytes!!
        val segments = planSegments(totalBytes = total, count = DOWNLOAD_SEGMENTS)
        val partFiles = segments.map { File(partsDir, "seg_${it.index}.part") }
        val downloaded = AtomicLong(0L)
        logger.info {
            "download segments=${segments.size} total=$total sources=${ranged.map { it.url }}"
        }

        coroutineScope {
            val ticker = launch {
                while (isActive) {
                    delay(200L)
                    onProgress(downloaded.get(), total)
                }
            }
            try {
                segments
                    .mapIndexed { index, segment ->
                        async(Dispatchers.IO) {
                            downloadSegment(
                                segment = segment,
                                outputFile = partFiles[index],
                                mirrors = ranged,
                                mirrorStart = index % ranged.size,
                                progress = downloaded
                            )
                        }
                    }.awaitAll()
            } finally {
                ticker.cancel()
            }
        }

        withContext(Dispatchers.IO) {
            mergeSegments(partFiles = partFiles, target = target)
            partFiles.forEach { runCatching { it.delete() } }
            runCatching { partsDir.delete() }
            check(target.length() == total) { "下载的文件不完整（${target.length()}/$total）" }
            verifyApk(target)
        }
        onProgress(total, total)
    }

    private suspend fun downloadSingleStream(
        url: String,
        target: File,
        onProgress: suspend (downloaded: Long, total: Long?) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val part = File(target.parentFile, "update.apk.part")
        runCatching { part.delete() }

        val req = Request.Builder().url(url).get().build()
        downloadClient.newCall(req).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code} ${r.message}" }
            val body = r.body ?: error("empty body")
            val total = body.contentLength().takeIf { it > 0 }
            body.byteStream().use { input ->
                FileOutputStream(part).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var lastEmitAtMs = 0L

                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastEmitAtMs >= 200) {
                            lastEmitAtMs = nowMs
                            onProgress(downloaded, total)
                        }
                    }
                    output.fd.sync()
                }
            }
        }

        check(part.exists() && part.length() > 0) { "downloaded file is empty" }
        check(part.renameTo(target)) { "rename failed" }
        verifyApk(target)
        target
    }

    private data class Probe(
        val url: String,
        val bytesPerSecond: Double,
        val totalBytes: Long?,
        val supportsRange: Boolean
    )

    private suspend fun rankMirrors(candidates: List<String>): List<Probe> = coroutineScope {
        val probes =
            candidates
                .map { url -> async(Dispatchers.IO) { probeMirror(url) } }
                .mapNotNull { it.await() }
        check(probes.isNotEmpty()) { "所有下载源都不可用" }
        probes.sortedByDescending { it.bytesPerSecond }
    }

    /** 读一小段测速（也用来拿文件总大小、判断源是否支持 Range）。 */
    private fun probeMirror(url: String): Probe? {
        return try {
            val req =
                Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-${PROBE_BYTES - 1}")
                    .get()
                    .build()
            probeClient.newCall(req).execute().use { r ->
                if (!r.isSuccessful) {
                    logger.warn { "probe HTTP ${r.code} $url" }
                    return null
                }
                val body = r.body ?: return null
                val total = parseTotalBytes(r)
                val startedAt = System.nanoTime()
                val budgetNanos = PROBE_TIME_BUDGET_MS * 1_000_000L
                var read = 0L
                val buf = ByteArray(32 * 1024)
                body.byteStream().use { input ->
                    while (read < PROBE_BYTES) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        read += n
                        if (System.nanoTime() - startedAt >= budgetNanos) break
                    }
                }
                if (read <= 0L) return null
                val elapsedSec = ((System.nanoTime() - startedAt) / 1_000_000_000.0).coerceAtLeast(0.001)
                Probe(
                    url = url,
                    bytesPerSecond = read / elapsedSec,
                    totalBytes = total,
                    supportsRange = r.code == 206
                )
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            logger.warn(t) { "probe failed $url" }
            null
        }
    }

    private fun parseTotalBytes(response: okhttp3.Response): Long? {
        response.header("Content-Range")
            ?.substringAfterLast('/', "")
            ?.trim()
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?.let { return it }
        return response.body?.contentLength()?.takeIf { it > 0L }
    }

    private suspend fun downloadSegment(
        segment: Segment,
        outputFile: File,
        mirrors: List<Probe>,
        mirrorStart: Int,
        progress: AtomicLong
    ) {
        var lastError: Throwable? = null
        for (attempt in mirrors.indices) {
            val mirror = mirrors[(mirrorStart + attempt) % mirrors.size]
            var written = 0L
            try {
                val req =
                    Request.Builder()
                        .url(mirror.url)
                        .header("Range", "bytes=${segment.start}-${segment.end}")
                        .get()
                        .build()
                val res = downloadClient.newCall(req).await()
                res.use { r ->
                    if (r.code != 206) throw IOException("HTTP ${r.code}")
                    val body = r.body ?: throw IOException("empty body")
                    FileOutputStream(outputFile, false).use { output ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                written += n
                                progress.addAndGet(n.toLong())
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (written != segment.length) {
                    throw IOException("分段不完整（$written/${segment.length}）")
                }
                return
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                progress.addAndGet(-written)
                lastError = t
                logger.warn(t) { "segment ${segment.index} via ${mirror.url} failed" }
            }
        }
        throw IOException("下载失败：${lastError?.message ?: "未知错误"}", lastError)
    }

    private fun mergeSegments(
        partFiles: List<File>,
        target: File
    ) {
        target.outputStream().use { out ->
            for (part in partFiles) {
                part.inputStream().use { it.copyTo(out) }
            }
        }
    }

    /** 分段来自不同镜像，拼完确认是完整 APK 再交给安装器。 */
    private fun verifyApk(file: File) {
        try {
            java.util.zip.ZipFile(file).use { zip ->
                check(zip.getEntry("AndroidManifest.xml") != null) { "下载的文件不是有效的 APK" }
            }
        } catch (e: java.util.zip.ZipException) {
            throw IOException("下载的文件不是有效的 APK", e)
        }
    }

    /** blbl 的 `await()` 扩展等价物：阻塞执行 okhttp 调用，挂起语义交给调度器。 */
    private suspend fun okhttp3.Call.await(): okhttp3.Response = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                cont.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                cont.resumeWith(Result.success(response))
            }
        })
        cont.invokeOnCancellation { cancel() }
    }
}
