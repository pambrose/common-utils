description = "Google Guava extension utilities"

dependencies {
    api(libs.guava)
    // KLogger is a parameter of the public Service.genericServiceListener.
    api(libs.kotlin.logging)
    // kotlin-logging fails without SLF4J, which it leaves to its users. An app adds a provider to see the logs.
    runtimeOnly(libs.slf4j.api)

    implementation(libs.kotlinx.coroutines)

    testImplementation(libs.mockk)
    // ListAppender, to assert the level BooleanMonitor's log actions use.
    testImplementation(libs.logback.classic)
}
