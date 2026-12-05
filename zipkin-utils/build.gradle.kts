description = "Zipkin distributed tracing utilities"

dependencies {
    api(libs.brave)
    api(libs.zipkin.core)
    api(libs.zipkin.reporter)
}
