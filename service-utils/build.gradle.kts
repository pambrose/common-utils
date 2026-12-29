description = "Service lifecycle and management utilities"

dependencies {
    api(project(":core-utils"))
    // Types from these appear in the public API (supertypes, public properties, and constructor and
    // function parameters), so consumers need them on their compile classpath.
    api(project(":ktor-server-utils"))
    api(project(":guava-utils"))
    api(project(":jetty-utils"))
    api(project(":dropwizard-utils"))
    api(project(":zipkin-utils"))
    api(libs.dropwizard.jmx)
    // PrometheusRegistry, declared in prometheus-metrics-model, is a public parameter of MetricsService, so consumers
    // need it on their compile classpath too.
    api(libs.prometheus.metrics.model)

    implementation(project(":prometheus-utils"))

    implementation(libs.dropwizard.servlets)
    // Raise the Jackson that Dropwizard Metrics' metrics-json brings (2.12.7, with jackson-core and jackson-databind
    // advisories), the way email-utils raises Resend's: declared directly, so the version wins for Maven consumers too.
    // `implementation` (published with runtime scope) rather than runtimeOnly, since metrics-jakarta-servlets also
    // puts Jackson on this module's compile classpath.
    implementation(libs.jackson.core)
    implementation(libs.jackson.databind)
    // Lets /healthcheck write the Optional values in a check's details, which Jackson 2.16 and later refuse to write
    // without it (see HealthCheckMapper.kt).
    implementation(libs.jackson.datatype.jdk8)
    implementation(libs.bundles.ktor.server.service)
    implementation(libs.bundles.prometheus.service)
    implementation(libs.zipkin.sender.okhttp)

    testImplementation(libs.mockk)
    // ListAppender, to assert the level service failures are logged at.
    testImplementation(libs.logback.classic)
    // OpenMetricsTextFormatWriter.CONTENT_TYPE, the Accept header of an OpenMetrics scrape.
    testImplementation(libs.prometheus.metrics.exposition.textformats)
}
