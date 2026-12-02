import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension

description = "Kotlin scripting engine utilities"

dependencies {
    // script-utils-common already exports core-utils as `api`.
    api(project(":script-utils-common"))

    runtimeOnly(libs.kotlin.scripting)
}

// These tests run the Kotlin compiler in-process (the JSR-223 engine compiles every snippet), so the
// worker needs far more heap than Gradle's 512m default. Exceeding it surfaces as a misleading
// "Could not read file: ...kotlin-stdlib.jar!/...class" from the compiler rather than as a plain
// OutOfMemoryError, so leave this set even if the suite happens to fit on the current Kotlin release.
tasks.test {
    maxHeapSize = "2g"
}

// Kover's agent instruments every class the test JVM loads, the in-process compiler's included, and gives each
// one a synthetic coverage field. Since Kotlin 2.5.0 the compiler's PsiTokenUtils initializer reads every field
// of KtNodeTypes reflectively as an IElementType, so an instrumented KtNodeTypes fails it with
// "ClassCastException: [Z cannot be cast to IElementType" and every script then fails to compile. Coverage of
// the compiler is never reported anyway, so leave its classes alone.
extensions.configure<KoverProjectExtension> {
    currentProject {
        instrumentation {
            excludedClasses.add("org.jetbrains.kotlin.*")
        }
    }
}
