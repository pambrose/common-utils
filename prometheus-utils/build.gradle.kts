description = "Prometheus metrics and monitoring utilities"

dependencies {
    implementation(libs.kotlin.logging)
    // kotlin-logging fails without SLF4J, which it leaves to its users. An app adds a provider to see the logs.
    runtimeOnly(libs.slf4j.api)

    api(libs.prometheus.metrics.core)
    // SystemMetrics registers its JVM and process collectors internally; none of its types is in the public API.
    implementation(libs.prometheus.metrics.instrumentation.jvm)

    testImplementation(libs.mockk)
    // ListAppender, to assert how often SamplerGaugeCollector logs a failing sampler.
    testImplementation(libs.logback.classic)
    testImplementation(libs.prometheus.metrics.exposition.textformats)
}
