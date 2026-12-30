plugins {
    alias(libs.plugins.kotlin.serialization)
}

description = "Google reCAPTCHA verification utilities"

dependencies {
    api(project(":core-utils"))

    implementation(libs.bundles.ktor.client.json)
    implementation(libs.kotlinx.serialization.json)
    // Ktor's JSON converter brings an older one, which Maven keeps beside the kotlinx-serialization-json above. That
    // one lacks a class it needs, so Ktor's jsonIo() would fail in an application that uses it.
    runtimeOnly(libs.kotlinx.serialization.json.io)
    api(libs.ktor.server.core)
    api(libs.kotlinx.html)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.logback.classic)
    testImplementation(libs.mockk)
}
