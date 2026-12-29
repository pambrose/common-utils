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

// Set on the configurations that resolve a module as a build tool that reads only POMs does (see build.gradle.kts).
val pomOnly = Attribute.of("smoke.pom-only", Boolean::class.javaObjectType)

// Reads a module's POM and never the Gradle module metadata next to it, and serves only the pomOnly configurations.
fun MavenArtifactRepository.pomsOnly(repositoryName: String) {
    name = repositoryName
    metadataSources {
        mavenPom()
        ignoreGradleMetadataRedirection()
    }
    content { onlyForAttribute(pomOnly, true) }
}

dependencyResolutionManagement {
    repositories {
        // Only the local Maven repository may serve this repository's own artifacts. Without the filter, a version
        // that is already on Maven Central (gradle.properties names the last release until the next bump) would be
        // taken from there whenever the local copy is missing, and the check would pass without testing anything.
        exclusiveContent {
            // Listed first, so a pomOnly configuration, which both serve, takes the POM.
            forRepositories(mavenLocal { pomsOnly("mavenLocalPoms") }, mavenLocal())
            filter { includeGroup("com.pambrose.common-utils") }
        }
        mavenCentral { pomsOnly("mavenCentralPoms") }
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
