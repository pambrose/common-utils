description = "Redis client extension utilities"

dependencies {
    api(libs.redis)

    implementation(libs.kotlin.logging)
    implementation(libs.kotlinx.coroutines)
    // kotlin-logging needs SLF4J 2.x. Jedis brings 1.7, which finds no 2.x provider, such as a current Logback, and so
    // logs nothing.
    runtimeOnly(libs.slf4j.api)

    testImplementation(libs.logback.classic)
    testImplementation(libs.mockk)
}
