@file:OptIn(
    org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class,
    org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class,
)

// A consumer of this repository's artifacts as published to the local Maven repository. The Test workflow publishes
// them to ~/.m2; `make ci` publishes them to build/ci-m2 and passes the same -Dmaven.repo.local here. The consumer
// resolves them as a user's Gradle build does, the KMP modules through their Gradle module metadata and the JVM
// modules through the BOM, and compiles against them for each target a Linux host publishes. `runJvm` then loads a
// class from every JVM module. The ABI dumps cover the declarations; this covers the POMs and module metadata that
// ship them, which nothing else reads before a release.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

fun mainBuildFile(name: String) = providers.fileContents(layout.projectDirectory.file("../$name")).asText.get()

// The version the main build publishes.
val commonUtilsVersion =
    mainBuildFile("gradle.properties").lineSequence()
        .first { it.startsWith("version=") }
        .substringAfter('=')
        .trim()

// Every published module, read from the main build's settings and its kmpModuleNames as the Makefile reads them, so a
// new module is resolved here without an edit.
val kmpModules =
    Regex("""(?s)val kmpModuleNames = setOf\((.*?)\)""")
        .find(mainBuildFile("build.gradle.kts"))
        ?.groupValues
        ?.get(1)
        ?.let { names -> Regex("""["]([^"]+)["]""").findAll(names).map { it.groupValues[1] }.toSet() }
        ?: error("kmpModuleNames not found in the main build script")
val bomModule = "common-utils-bom"
val jvmModules =
    mainBuildFile("settings.gradle.kts").lineSequence()
        .mapNotNull { Regex("""^include\("([^"]+)"\)""").find(it.trim())?.groupValues?.get(1) }
        .filter { it !in kmpModules && it != bomModule }
        .toList()

fun artifact(module: String) = "com.pambrose.common-utils:$module"

kotlin {
    jvmToolchain(17)

    jvm {
        binaries {
            executable {
                mainClass.set("smoke.MainKt")
            }
        }
    }
    js { nodejs() }
    wasmJs { nodejs() }
    linuxX64()

    sourceSets {
        commonMain.dependencies {
            kmpModules.forEach { implementation("${artifact(it)}:$commonUtilsVersion") }
        }
        jvmMain.dependencies {
            // Versionless, as the BOM's users declare them.
            implementation(project.dependencies.platform("${artifact(bomModule)}:$commonUtilsVersion"))
            jvmModules.forEach { implementation(artifact(it)) }
        }
    }
}

tasks.register("smokeTest") {
    group = "verification"
    description = "Compiles against the locally published artifacts for every target, then runs the JVM consumer."
    dependsOn("compileKotlinJs", "compileKotlinWasmJs", "compileKotlinLinuxX64", "runJvm")
}
