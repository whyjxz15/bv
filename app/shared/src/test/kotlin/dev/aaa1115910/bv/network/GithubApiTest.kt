package dev.aaa1115910.bv.network

import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assumeTrue

class GithubApiTest {
    @Test
    fun `get latest release build`() = runBlocking {
        val result = runCatching { GithubApi.getLatestReleaseBuild() }
        skipUnlessLiveApiUsable(result.exceptionOrNull())
        println(result.getOrNull())
    }

    @Test
    fun `get latest pre-release build`() = runBlocking {
        val result = runCatching { GithubApi.getLatestPreReleaseBuild() }
        skipUnlessLiveApiUsable(result.exceptionOrNull())
        println(result.getOrNull())
    }

    /**
     * 这两个用例打真实 GitHub API。网络不通、超时、API 限流（rate limit）时跳过、不算失败；
     * 其余异常照常抛出。网络正常时用例照跑，不影响验证作用。
     */
    private fun skipUnlessLiveApiUsable(error: Throwable?) {
        if (error == null) return
        val networkIssue = generateSequence(error) { it.cause }.any { e ->
            e is IOException ||
                e is TimeoutException ||
                (e is IllegalStateException && e.message?.contains("rate limit", ignoreCase = true) == true)
        }
        assumeTrue(!networkIssue, "live api 不可用，跳过：${error.message}")
    }
}
