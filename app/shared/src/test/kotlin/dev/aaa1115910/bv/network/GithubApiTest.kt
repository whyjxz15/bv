package dev.aaa1115910.bv.network

import kotlinx.coroutines.runBlocking
import org.junit.Ignore
import kotlin.test.Test

class GithubApiTest {
    // 打真实 GitHub API：CI 出口 IP 常被限流（rate limit），会把 CI 误打红。
    // 需要联网验证时去掉 @Ignore 手跑。
    @Ignore("打真实 GitHub API，限流/断网会误报失败；联网手跑去掉此注解")
    @Test
    fun `get latest release build`() = runBlocking {
        println(GithubApi.getLatestReleaseBuild())
    }

    @Ignore("打真实 GitHub API，限流/断网会误报失败；联网手跑去掉此注解")
    @Test
    fun `get latest pre-release build`() = runBlocking {
        println(GithubApi.getLatestPreReleaseBuild())
    }
}