plugins {
    alias(gradleLibs.plugins.google.ksp)
    alias(gradleLibs.plugins.koin.compiler)
    alias(gradleLibs.plugins.kotlin.jvm)
    alias(gradleLibs.plugins.kotlin.serialization)
}

group = "dev.aaa1115910"

dependencies {
    implementation(project(":bili-api:grpc"))
    implementation(libs.koin.core)
    implementation(libs.koin.annotations)
    implementation(libs.jsoup)
    implementation(libs.brotli)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.kotlinx.serialization)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.encoding)
    //implementation(libs.ktor.jsoup)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.serialization.kotlinx)
    implementation(libs.logging)
    implementation(libs.slf4j.simple)
    testImplementation(libs.kotlin.test)
}

tasks.test {
    useJUnitPlatform()
    // 下面 11 个测试类在 companion 里加载仓库根 local.properties 的真实账号凭证
    // （test.sessdata 等）并打真实网络请求；CI 上没有这个文件，整类初始化就会抛异常、
    // 成片失败（上游从未在 CI 跑过测试）。本机有凭证时照常全部执行。
    if (!rootProject.file("local.properties").exists()) {
        listOf(
            "BiliHttpApiTest",
            "CommentRepositoryTest",
            "FavoriteRepositoryTest",
            "HistoryRepositoryTest",
            "RecommendVideoRepositoryTest",
            "SearchRepositoryTest",
            "SeasonRepositoryTest",
            "UgcRepositoryTest",
            "UserRepositoryTest",
            "VideoDetailRepositoryTest",
            "VideoPlayRepositoryTest"
        ).forEach { exclude("**/$it.class") }
    }
    // BiliPlus 打的是第三方镜像站的实时接口，环境一变就时好时坏，CI 上跳过
    if (System.getenv("CI") != null) {
        exclude("**/BiliPlusHttpApiTest.class")
    }
}