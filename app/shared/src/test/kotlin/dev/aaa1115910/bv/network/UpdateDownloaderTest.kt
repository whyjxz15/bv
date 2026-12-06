package dev.aaa1115910.bv.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 分段计划 / 镜像展开 / 检查更新并发源——纯函数测试，
 * 随 blbl `ApkUpdaterDownloadPlanTest` 移植（待定 19③④）。
 */
class UpdateDownloaderTest {
    @Test
    fun `plan segments covers whole file without gaps or overlap`() {
        val total = 5_267_453L

        val segments = UpdateDownloader.planSegments(totalBytes = total, count = 4)

        assertEquals(4, segments.size)
        assertEquals(0L, segments.first().start)
        assertEquals(total - 1, segments.last().end)
        assertEquals(total, segments.sumOf { it.length })
        segments.zipWithNext { a, b -> assertEquals(a.end + 1, b.start) }
    }

    @Test
    fun `plan segments small file yields fewer segments than requested`() {
        val segments = UpdateDownloader.planSegments(totalBytes = 3L, count = 4)

        assertEquals(listOf(0L, 1L, 2L), segments.map { it.start })
        assertEquals(3L, segments.sumOf { it.length })
    }

    @Test
    fun `plan segments non positive size yields nothing`() {
        assertTrue(UpdateDownloader.planSegments(totalBytes = 0L, count = 4).isEmpty())
        assertTrue(UpdateDownloader.planSegments(totalBytes = -1L, count = 4).isEmpty())
    }

    @Test
    fun `mirror candidates expands github url to every mirror`() {
        val url =
            "https://github.com/whyjxz15/bv/releases/download/v0.3.0-merge.1/BV_650_0.3.0-merge.1_release.apk"

        val candidates = UpdateDownloader.mirrorCandidates(url)

        assertEquals(candidates.size, candidates.distinct().size)
        assertTrue(candidates.contains("https://gh-proxy.com/$url"))
        assertTrue(candidates.contains("https://ghfast.top/$url"))
        assertTrue(candidates.contains(url))
        // 直连 GitHub 排在最后，其余都是「镜像前缀 + 原地址」。
        assertEquals(url, candidates.last())
    }

    @Test
    fun `mirror candidates keeps non github url as is`() {
        val url = "https://example.com/update.apk"

        assertEquals(listOf(url), UpdateDownloader.mirrorCandidates(url))
    }

    @Test
    fun `mirror candidates blank url yields nothing`() {
        assertTrue(UpdateDownloader.mirrorCandidates("   ").isEmpty())
    }

    @Test
    fun `check update sources tries api and releases json through every mirror`() {
        val sources = GithubApi.checkUpdateSources()
        val json = "https://github.com/whyjxz15/bv/releases/latest/download/releases.json"

        assertEquals(
            "https://api.github.com/repos/whyjxz15/bv/releases?per_page=30&page=1",
            sources.first()
        )
        assertTrue(sources.contains("https://gh-proxy.com/$json"))
        assertEquals(json, sources.last())
        assertEquals(sources.size, sources.distinct().size)
    }
}
