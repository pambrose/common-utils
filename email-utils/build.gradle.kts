plugins {
    alias(libs.plugins.kotlin.serialization)
}

description = "Email sending utilities with template support"

dependencies {
    api(project(":core-utils"))

    api(libs.resend)
    // ResendService turns off the redirects that Resend's own client follows. Resend declares it at runtime only.
    implementation(libs.okhttp)
    // Raise the Jackson that Resend brings (2.21.6, with jackson-core and jackson-databind advisories). Declared
    // directly rather than as a BOM platform: a POM's imported BOM does not reach a Maven 3 consumer's transitive
    // dependencies, while a direct dependency wins there as the nearer one. A Gradle consumer takes the higher version
    // and Jackson's module metadata aligns its other modules to it; Maven has no such alignment, so all four Jackson
    // modules Resend uses are listed, keeping a Maven consumer's annotations and jsr310 at databind's minor. Runtime
    // only, as Resend declares them: no public Resend type uses a Jackson one.
    runtimeOnly(libs.jackson.core)
    runtimeOnly(libs.jackson.databind)
    runtimeOnly(libs.jackson.annotations)
    runtimeOnly(libs.jackson.datatype.jsr310)
    // Raise the JSON-java that Resend also brings (20250517, GHSA-ghc9-756g-vrcv) the same way, for the same reason.
    runtimeOnly(libs.org.json)
    api(libs.kotlinx.html)
    api(libs.ktor.http)
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.mockk)
    testImplementation(libs.logback.classic)
}
