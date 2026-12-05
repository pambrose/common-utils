description = "Redis client extension utilities"

dependencies {
    api(libs.redis)

    implementation(libs.kotlin.logging)
    implementation(libs.kotlinx.coroutines)

    testImplementation(libs.logback.classic)
    testImplementation(libs.mockk)
}
