object AppConfiguration {
    const val appId = "dev.aaa1115910.bv"
    const val applicationId = "dev.aaa1115910.bv2"
    const val compileSdk = 37
    const val minSdk = 23
    const val targetSdk = 36
    const val jdk = 21
    private const val major = 0
    private const val minor = 3
    private const val patch = 0
    private const val hotFix = 0

    /**
     * 规范四：「上游版本-merge.编译次数」，如 0.3.0-merge.15。
     * 编译次数取 git 提交数（每次编译对应一次提交，与 APK 文件名里的 versionCode 一致），
     * App 内比较版本时连 -merge. 后面的数字一起比（见 GithubApi 的 revision 判定）。
     */
    @Suppress("KotlinConstantConditions")
    val versionName: String by lazy {
        "$major.$minor.$patch${".$hotFix".takeIf { hotFix != 0 } ?: ""}" +
                "-merge.$versionCode"
    }
    val versionCode: Int by lazy { "git rev-list --count HEAD".exec().toInt() }
    const val libVLCVersion = "3.0.18"
    const val blacklistUrl =
        "https://raw.githubusercontent.com/aaa1115910/bv-blacklist/main/blacklist.bin"
}

fun String.exec() = String(Runtime.getRuntime().exec(this).inputStream.readBytes()).trim()
