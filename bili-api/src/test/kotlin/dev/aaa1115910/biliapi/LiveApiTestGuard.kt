package dev.aaa1115910.biliapi

import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlin.test.assumeTrue

/**
 * 打真实网络的用例共用的保护：网络不通、超时、接口限流时跳过（不算失败），
 * 其余异常照常抛出；网络正常时用例照跑。
 */
fun skipUnlessLiveApiUsable(error: Throwable?) {
    if (error == null) return
    val networkIssue = generateSequence(error) { it.cause }.any { e ->
        e is IOException ||
            e is TimeoutException ||
            (e is IllegalStateException && e.message?.contains("rate limit", ignoreCase = true) == true)
    }
    assumeTrue(!networkIssue, "live api 不可用，跳过：${error.message}")
}
