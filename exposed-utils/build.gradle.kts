description = "Jetbrains Exposed ORM extension utilities"

dependencies {
    // KotlinSqlLogger takes a KLogger.
    api(libs.kotlin.logging)
    // kotlin-logging needs SLF4J 2.x but leaves it to its users. Exposed brings one too, at whatever version it uses.
    runtimeOnly(libs.slf4j.api)

    api(libs.exposed.core)
    api(libs.exposed.jdbc)
    api(libs.exposed.jodatime)

    testImplementation(libs.h2)
    testImplementation(libs.mockk)
}
