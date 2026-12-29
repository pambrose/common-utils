@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

// A consumer of this repository's artifacts as published to the local Maven repository. The Test workflow publishes
// them to ~/.m2; `make ci` publishes them to build/ci-m2 and passes the same -Dmaven.repo.local here. The consumer
// resolves them as a user's Gradle build does, the KMP modules through their Gradle module metadata and the JVM
// modules through the BOM, and compiles against them for each published target: the main build's publishedKmpTargets,
// jvm and js, which every publish (-PpublishedTargetsOnly) limits the KMP modules to. It then runs each module on its
// own, once on the classpath its Gradle module metadata gives and once on the one its POM gives. The ABI dumps cover
// the declarations; this covers the POMs and module metadata that ship them, which nothing else reads before a release.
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

val ownGroup = "com.pambrose.common-utils"

fun artifact(module: String) = "$ownGroup:$module"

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

// What a consumer has to add to a module for ModuleSmoke.kt to use it: ktor-client-utils brings no HTTP engine, and
// exposed-utils no database. The engine is named by its -jvm artifact, which works for a consumer of POMs too.
val consumerDependencies =
    mapOf(
        "exposed-utils" to libs.h2.get().toString(),
        "ktor-client-utils" to "io.ktor:ktor-client-cio-jvm:${libs.versions.ktor.get()}",
    )

// settings.gradle.kts has the repositories that serve only configurations with this attribute.
val pomOnly = Attribute.of("smoke.pom-only", Boolean::class.javaObjectType)

// The runtime classpath of a consumer whose only dependency from this repository is module, so that no other module
// covers for something it leaves out. With fromPom it is resolved as a tool that ignores Gradle module metadata would,
// which is all a Maven consumer has, and takes a KMP module by its -jvm artifact, as one must. Gradle still resolves a
// conflict to the highest version where Maven takes the nearest, so this is not all of Maven's behavior.
fun consumerClasspath(
    module: String,
    fromPom: Boolean,
): NamedDomainObjectProvider<ResolvableConfiguration> {
    val name = "$module-${if (fromPom) "pom" else "metadata"}"
    val declared = configurations.dependencyScope("$name-dependencies")
    dependencies {
        declared(platform("${artifact(bomModule)}:$commonUtilsVersion"))
        declared(artifact(if (fromPom && module in kmpModules) "$module-jvm" else module))
        consumerDependencies[module]?.let { declared(it) }
    }
    return configurations.resolvable("$name-classpath") {
        extendsFrom(declared.get())
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment.STANDARD_JVM),
            )
            attribute(KotlinPlatformType.attribute, KotlinPlatformType.jvm)
            if (fromPom) attribute(pomOnly, true)
        }
    }
}

// Every component the configuration resolves to.
fun componentsOf(
    classpath: NamedDomainObjectProvider<ResolvableConfiguration>,
): Provider<Set<ResolvedComponentResult>> =
    classpath.flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
        generateSequence(setOf(root)) { found ->
            (found + found.flatMap { it.dependencies }.filterIsInstance<ResolvedDependencyResult>().map { it.selected })
                .takeIf { it.size > found.size }
        }.last()
    }

// Components as group:module to version, without the -jvm that a POM names a KMP library's artifact by.
fun versions(components: Iterable<ResolvedComponentResult>): Map<String, String> =
    components.mapNotNull { it.id as? ModuleComponentIdentifier }
        .filter { it.group != ownGroup }
        .associate { "${it.group}:${it.module.removeSuffix("-jvm")}" to it.version }

val smokeClasses = kotlin.jvm().compilations.named("main").map { it.output.allOutputs }
val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

val moduleTasks =
    (jvmModules + kmpModules).flatMap { module ->
        val (metadata, pom) = listOf(false, true).map { consumerClasspath(module, fromPom = it) }
        val runs =
            listOf("Metadata" to metadata, "Pom" to pom).map { (source, classpath) ->
                tasks.register<JavaExec>("run$source-$module") {
                    javaLauncher.set(launcher)
                    mainClass.set("smoke.ModuleSmokeKt")
                    classpath(smokeClasses, classpath)
                    args(module)
                }
            }

        // Each library this repository's modules declare, constraints included, must resolve to the same version from
        // the POM: a version raised by a Gradle constraint, or a dependency left out of the POM, would never reach a
        // Maven consumer, and running the module may not show it.
        val declaredVersions =
            componentsOf(metadata).map { components ->
                val own = components.filter { (it.id as? ModuleComponentIdentifier)?.group == ownGroup }
                val declared = own.flatMap { it.dependencies }.filterIsInstance<ResolvedDependencyResult>()
                versions(declared.map { it.selected })
            }
        val pomVersions = componentsOf(pom).map { versions(it) }
        val comparison =
            tasks.register("comparePom-$module") {
                doLast {
                    val fromPom = pomVersions.get()
                    val differences =
                        declaredVersions.get()
                            .filter { (library, version) -> fromPom[library] != version }
                            .map { (name, version) -> "\n  $name: $version, but ${fromPom[name]} from the POM" }
                    check(differences.isEmpty()) {
                        "$module's POM gives other versions than its Gradle metadata:${differences.joinToString("")}"
                    }
                }
            }
        runs + comparison
    }

tasks.register("smokeTest") {
    group = "verification"
    description = "Compiles against the locally published artifacts for every target, then runs each module."
    dependsOn("compileKotlinJs", "runJvm", moduleTasks)
}
