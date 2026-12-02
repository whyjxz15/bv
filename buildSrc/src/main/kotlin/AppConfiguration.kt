object AppConfiguration {
    const val appId = "dev.aaa1115910.bv"
    const val applicationId = "dev.aaa1115910.bv2"
    const val compileSdk = 37
    const val minSdk = 23
    const val targetSdk = 36
    const val jdk = 21
    private const val major = 0
    private const val minor = 3
<<<<<<< HEAD
    private const val patch = 0
=======
    private const val patch = 14
>>>>>>> 5a252710 (统一视频列表连播并隔离剧集播放上下文)
    private const val hotFix = 0

    @Suppress("KotlinConstantConditions")
    val versionName: String by lazy {
        "$major.$minor.$patch${".$hotFix".takeIf { hotFix != 0 } ?: ""}" +
                ".r${versionCode}.${"git rev-list HEAD --abbrev-commit --max-count=1".exec()}"
    }
    val versionCode: Int by lazy { "git rev-list --count HEAD".exec().toInt() }
    const val libVLCVersion = "3.0.18"
    const val blacklistUrl =
        "https://raw.githubusercontent.com/aaa1115910/bv-blacklist/main/blacklist.bin"
}

fun String.exec() = String(Runtime.getRuntime().exec(this).inputStream.readBytes()).trim()
