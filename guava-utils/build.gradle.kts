description = "Google Guava extension utilities"

dependencies {
    api(libs.guava)
    // KLogger is a parameter of the public Service.genericServiceListener.
    api(libs.kotlin.logging)

    implementation(libs.kotlinx.coroutines)

    testImplementation(libs.mockk)
    // ListAppender, to assert the level BooleanMonitor's log actions use.
    testImplementation(libs.logback.classic)
    // KCallable.returnType, to assert genericServiceListener's declared return type.
    testImplementation(libs.kotlin.reflect)
}
