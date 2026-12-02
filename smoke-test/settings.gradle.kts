// A standalone build, not part of the main one: see build.gradle.kts.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention").version("1.0.0")
}

dependencyResolutionManagement {
    repositories {
        // Only the local Maven repository may serve this repository's own artifacts. Without the filter, a version
        // that is already on Maven Central (gradle.properties names the last release until the next bump) would be
        // taken from there whenever the local copy is missing, and the check would pass without testing anything.
        exclusiveContent {
            forRepository { mavenLocal() }
            filter { includeGroup("com.pambrose.common-utils") }
        }
        mavenCentral()
    }
    // The main build's catalog, so the consumer compiles with the same Kotlin.
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "smoke-test"
