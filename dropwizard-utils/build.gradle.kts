description = "Dropwizard framework integration utilities"

dependencies {
    // metrics-healthchecks brings metrics-core with it.
    api(libs.dropwizard.healthcheck)
    // Metrics logs through SLF4J and brings 1.7, which finds no 2.x provider, such as a current Logback. Maven takes the
    // nearest declaration, so an application could get that version for all of its logging, and log nothing.
    runtimeOnly(libs.slf4j.api)
}
