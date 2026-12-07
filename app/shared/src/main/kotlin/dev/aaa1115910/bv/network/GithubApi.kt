package dev.aaa1115910.bv.network

import dev.aaa1115910.biliapi.BiliApiConstants
import dev.aaa1115910.biliapi.http.BiliHttpClient
import dev.aaa1115910.bv.BuildConfig
import dev.aaa1115910.bv.network.entity.Release
import dev.aaa1115910.bv.util.Prefs
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.content.ProgressListener
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

object GithubApi {
    private const val OWNER = "whyjxz15"
    private const val REPO = "bv"
    private const val PROXY_URL = "https://ghfast.top/"
    private const val API_URL = "https://api.github.com"
    private const val GITHUB_BASE = "https://github.com"

    /**
     * 发正式版时 CI 附带的版本清单（和 GitHub 接口返回的格式相同，只留用得到的字段）。
     * 国内镜像只转发 github.com 上的文件、不转发 api.github.com，所以接口连不上时靠它经镜像检查更新。
     */
    private const val RELEASES_JSON_URL =
        "$GITHUB_BASE/$OWNER/$REPO/releases/latest/download/releases.json"

    /** 分页拉取 release 的最大页数，避免服务端/代理异常时无限发包 */
    private const val MAX_RELEASE_PAGES = 3
    private val client = AppHttpClient.client
    private val json = BiliHttpClient.json
    private val isDebug get() = BuildConfig.DEBUG
    private val isAlpha get() = Prefs.updateAlpha
    private val logger = KotlinLogging.logger("GithubApi")

    /**
     * 检查更新的并发源：GitHub 接口 + 各国内镜像上的版本清单，**谁先成功用谁**
     * （blbl `ApkUpdater.fetchLatestUpdate` 形态，待定 19③）。
     * 镜像清单是全量快照，接口源只取第一页、后续页仍走 [getReleases] 分页。
     */
    internal fun checkUpdateSources(): List<String> =
        listOf("$API_URL/repos/$OWNER/$REPO/releases?per_page=30&page=1") +
            UpdateDownloader.mirrorCandidates(RELEASES_JSON_URL)

    private class FetchedReleases(
        val sourceUrl: String,
        val releases: List<Release>
    ) {
        /** 接口源只有第一页；镜像上的版本清单是全量快照，不用再翻页。 */
        val complete: Boolean get() = !sourceUrl.startsWith(API_URL)
    }

    private suspend fun fetchReleasesFirstSuccessful(): FetchedReleases = coroutineScope {
        val urls = checkUpdateSources()
        val results = Channel<Pair<String, Result<List<Release>>>>(urls.size)
        val jobs = urls.map { url ->
            launch { results.send(url to runCatching { fetchReleasesOnce(url) }) }
        }
        try {
            var firstError: Throwable? = null
            repeat(urls.size) {
                val (url, result) = results.receive()
                result.getOrNull()?.let { releases ->
                    logger.info { "Update check via $url" }
                    return@coroutineScope FetchedReleases(url, releases)
                }
                val error = result.exceptionOrNull()
                logger.warn(error) { "Update source failed: $url" }
                if (firstError == null) firstError = error
            }
            throw firstError ?: IllegalStateException("no update source available")
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun fetchReleasesOnce(url: String): List<Release> {
        val response = client.get(url) {
            header("Accept", "application/vnd.github+json")
            header("Cache-Control", "no-cache")
        }.bodyAsText()
        checkErrorMessage(response)
        val releases = json.decodeFromString<List<Release>>(response)
        check(releases.isNotEmpty()) { "暂无可用版本" }
        return releases
    }

    private suspend fun getReleases(
        owner: String = OWNER,
        repo: String = REPO,
        pageSize: Int = 30,
        page: Int = 1
    ): List<Release> {
        val response = client.get("$API_URL/repos/$owner/$repo/releases") {
            parameter("per_page", pageSize)
            parameter("page", page)
        }.bodyAsText()
        checkErrorMessage(response)
        return json.decodeFromString<List<Release>>(response)
    }

    suspend fun getLatestPreReleaseBuild(): Release {
        var release: Release? = null
        var page = 1
        while (release == null && page <= MAX_RELEASE_PAGES) {
            val releases = getReleases(page = page)
            if (releases.isEmpty()) break
            release = releases.firstOrNull { it.isPreRelease }
            page++
        }
        return release ?: throw IllegalStateException("No pre-release found in $MAX_RELEASE_PAGES pages")
    }

    suspend fun getLatestReleaseBuild(): Release =
        fetchReleasesFirstSuccessful().releases.firstOrNull { !it.isPreRelease && !it.draft }
            ?: throw IllegalStateException("暂无可用版本")

    suspend fun getLatestBuild(): Release {
        val fetched = fetchReleasesFirstSuccessful()
        if (isAlpha) {
            fetched.releases.firstOrNull { it.isPreRelease }?.let { return it }
            // alpha 通道暂时没有 pre-release 时回退到正式 release，否则启动检查会一直失败
            logger.warn { "No pre-release build available, fallback to latest release" }
        }
        return fetched.releases.firstOrNull { !it.isPreRelease && !it.draft }
            ?: throw IllegalStateException("暂无可用版本")
    }

    /**
     * 获取比当前版本新的所有 Release 列表（按发布时间降序）
     * - 如果当前版本在发布历史中，返回当前版本之后的所有更新
     * - 如果当前版本不在发布历史中，只返回最新的一个版本
     * - 如果没有更新，返回空列表
     */
    suspend fun getUpdateReleases(
        currentVersionCode: Int,
        currentVersionName: String
    ): List<Release> {
        val newerReleases = mutableListOf<Release>()
        var currentVersionInHistory = false

        /** 逐条套用「找当前版本」规则；碰到当前或更旧的版本就停。返回是否已碰到。 */
        fun consume(releases: List<Release>): Boolean {
            for (release in releases) {
                if (isAlpha != release.isPreRelease) continue

                val asset = release.assets.firstOrNull { it.name.startsWith("BV") } ?: continue
                val assetName = asset.name
                // 文件名里的 revision = versionCode = 「-merge.」后面的编译次数（规范四），
                // 比 revision 就等于连 merge 号一起比了
                val revision =
                    runCatching { assetName.split("_")[1].toInt() }.getOrNull() ?: continue

                if (revision < currentVersionCode || assetName.contains(currentVersionName)) {
                    currentVersionInHistory =
                        revision == currentVersionCode && assetName.contains(currentVersionName)
                    return true
                }
                newerReleases.add(release)
            }
            return false
        }

        // 第一页走「接口 + 镜像版本清单同时查」竞速；镜像清单是全量快照就不再翻页
        val firstPage = fetchReleasesFirstSuccessful()
        if (!consume(firstPage.releases) && !firstPage.complete) {
            var page = 2
            while (page <= MAX_RELEASE_PAGES) {
                val releases = getReleases(page = page)
                if (releases.isEmpty()) break
                if (consume(releases)) break
                page++
            }
        }

        // 当前版本不在发布历史中，只返回最新的一个版本
        if (!currentVersionInHistory && newerReleases.size > 1) {
            return listOf(newerReleases.first())
        }

        return newerReleases
    }

    private fun checkErrorMessage(data: String) {
        val responseElement = json.parseToJsonElement(data)
        if (responseElement !is JsonObject) return
        val responseObject = responseElement.jsonObject
        check(responseObject.size != 2 && responseObject["message"] == null) { responseObject["message"]!!.jsonPrimitive.content }
    }

    /**
     * 下载更新文件（待定 19④，blbl 形态）：
     * GitHub 地址展开成镜像池 → 并发测速挑最快的源 → 4 段并发 Range 下载（不支持 Range 退回单连接）。
     */
    suspend fun downloadUpdate(
        release: Release,
        file: File,
        downloadListener: ProgressListener
    ) {
        // 规范六：clone 版只下带 -clone- 的包、调试包只下调试包，不能下错
        val isCloneApp = BuildConfig.APPLICATION_ID.contains(".clone")
        val downloadUrl = release.assets.firstOrNull {
            val assetName = it.name
            assetName.startsWith("BV") &&
                assetName.contains("-clone-") == isCloneApp &&
                (if (isDebug) assetName.contains("debug")
                else assetName.contains("alpha") || assetName.contains("release"))
        }?.browserDownloadUrl
        downloadUrl ?: throw IllegalStateException("Didn't find download url")
        UpdateDownloader.download(url = downloadUrl, target = file) { downloaded, total ->
            downloadListener.onProgress(downloaded, total)
        }
    }

    /**
     * 测试代理连接
     * @return 测试结果信息
     */
    suspend fun testProxyConnection(): String {
        val results = StringBuilder()
        results.appendLine("=== 代理连接测试 ===")

        // 1. 测试直连 GitHub API
        results.appendLine("\n1. 测试直连 GitHub API:")
        var release: Release? = null
        try {
            release = getLatestBuild()
            results.appendLine("   成功! 最新版本: ${release.name}")
        } catch (e: Exception) {
            results.appendLine("   失败: ${e.message}")
        }

        // 2. 测试代理下载（使用实际的 APK 下载链接）
        results.appendLine("\n2. 测试代理下载 (ghfast.top):")
        try {
            // 获取实际的 APK 下载链接
            val downloadUrl = release?.assets
                ?.firstOrNull { it.name.endsWith(".apk") }
                ?.browserDownloadUrl
            
            if (downloadUrl == null) {
                results.appendLine("   未找到 APK 下载链接")
            } else {
                val proxyUrl = PROXY_URL + downloadUrl
                results.appendLine("   代理链接: $proxyUrl")
                
                // HEAD 请求探测代理可用性，不下载整个文件；newBuilder 复用共享连接池
                val probeClient = AppHttpClient.okHttpClient.newBuilder()
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val response = probeClient.newCall(
                    Request.Builder()
                        .url(proxyUrl)
                        .head()
                        .header("User-Agent", BiliApiConstants.USER_AGENT_WEB)
                        .build()
                ).execute()

                response.use {
                    if (it.code in 200..399) {
                        results.appendLine("   代理可用 ✓ (状态码: ${it.code})")
                    } else {
                        results.appendLine("   代理响应异常 ✗ (状态码: ${it.code})")
                    }
                }
            }
        } catch (e: Exception) {
            results.appendLine("   代理失败: ${e.message}")
        }

        return results.toString()
    }

    /**
     * 判断指定 Release 是否比当前版本新
     */
    fun isNewerRelease(release: Release): Boolean {
        val assetName = release.assets.firstOrNull { it.name.startsWith("BV") }?.name
            ?: return false
        val revision = assetName.split("_").getOrNull(1)?.toIntOrNull()
            ?: return false
        return revision >= BuildConfig.VERSION_CODE && !assetName.contains(BuildConfig.VERSION_NAME)
    }

    /**
     * 检查更新，并把"检查失败"和"已是最新"区分开——排查启动提示不出现时需要知道是哪一种。
     */
    suspend fun checkUpdate(): UpdateCheckResult = try {
        if (isNewerRelease(getLatestBuild())) UpdateCheckResult.UpdateAvailable
        else UpdateCheckResult.UpToDate
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.error(e) { "Failed to check update availability" }
        UpdateCheckResult.Failed
    }
}

/**
 * [GithubApi.checkUpdate] 的结果
 */
sealed interface UpdateCheckResult {
    /** 发现新版本 */
    object UpdateAvailable : UpdateCheckResult

    /** 已是最新版本 */
    object UpToDate : UpdateCheckResult

    /** 检查失败：网络异常、接口限流、响应格式异常等 */
    object Failed : UpdateCheckResult
}
