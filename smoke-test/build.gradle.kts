@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

// A consumer of this repository's artifacts as published to the local Maven repository. The Test workflow publishes
// them to ~/.m2; `make ci` publishes them to build/ci-m2 and passes the same -Dmaven.repo.local here. The consumer
// resolves them as a user's Gradle build does, the KMP modules through their Gradle module metadata and the JVM
// modules through the BOM, and compiles against them for each published target: the main build's publishedKmpTargets,
// jvm and js, which every publish (-PpublishedTargetsOnly) limits the KMP modules to. It then runs each module on its
// own, once on the classpath Gradle gives it from its module metadata and once on the one Maven gives it from its POM.
// The ABI dumps cover the declarations; this covers the POMs and module metadata that ship them, which nothing else
// reads before a release.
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
// exposed-utils no database. The engine is named by its -jvm artifact, as Maven needs.
val consumerDependencies =
    mapOf(
        "exposed-utils" to libs.h2.get().toString(),
        "ktor-client-utils" to "io.ktor:ktor-client-cio-jvm:${libs.versions.ktor.get()}",
    )

// The runtime classpath of a Gradle consumer whose only dependency from this repository is module, so that no other
// module covers for something it leaves out.
fun consumerClasspath(module: String): NamedDomainObjectProvider<ResolvableConfiguration> {
    val declared = configurations.dependencyScope("$module-dependencies")
    dependencies {
        declared(platform("${artifact(bomModule)}:$commonUtilsVersion"))
        declared(artifact(module))
        consumerDependencies[module]?.let { declared(it) }
    }
    return configurations.resolvable("$module-classpath") {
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
        }
    }
}

/**
 * Has Maven resolve the runtime classpath of a project for each of [modules], which depends on that module and nothing
 * else from this repository, and writes it to `<module>/classpath.txt` in [projects]. Maven settles a version conflict
 * by the nearest declaration, where Gradle takes the highest version, so only Maven shows what its users get.
 */
@DisableCachingByDefault(because = "The artifacts in the published repository change without a change of version")
abstract class ResolveWithMaven : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val maven: DirectoryProperty

    /** The dependency plugin that writes the classpaths, as `group:artifact:version`. */
    @get:Input
    abstract val dependencyPlugin: Property<String>

    /** The BOM each project imports, as `group:artifact:version`. */
    @get:Input
    abstract val bom: Property<String>

    /** Each module's dependencies, as `group:artifact` or `group:artifact:version`, by its name. */
    @get:Input
    abstract val modules: MapProperty<String, List<String>>

    @get:Internal
    abstract val javaHome: DirectoryProperty

    /** The Maven repository that the main build published to. Maven only reads it. */
    @get:Internal
    abstract val published: DirectoryProperty

    /** Where Maven keeps what it downloads, so that a later run needs no download. */
    @get:Internal
    abstract val repository: DirectoryProperty

    @get:OutputDirectory
    abstract val projects: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun resolve() {
        writeProjects()
        // Only the published repository may serve this repository's own artifacts: a version that is on Maven Central
        // too would otherwise be taken from there when the local copy is missing, and nothing would be tested.
        val (group, _, version) = bom.get().split(":")
        val ownDownloads = repository.dir(group.replace('.', '/')).get().asFile
        ownDownloads.deleteRecursively()
        execOperations.exec {
            environment("JAVA_HOME", javaHome.get().asFile.path)
            commandLine(
                maven.file("bin/mvn").get().asFile.path,
                "--batch-mode",
                "--quiet",
                "--file=${projects.file("pom.xml").get().asFile}",
                // Nothing from the settings.xml of whoever runs this, such as a mirror or a profile.
                "--settings=${projects.file("settings.xml").get().asFile}",
                "-Dmaven.repo.local=${repository.get().asFile}",
                "-Dmaven.repo.local.tail=${published.get().asFile}",
                "${dependencyPlugin.get()}:build-classpath",
                "-Dmdep.includeScope=runtime",
                "-Dmdep.outputFile=classpath.txt",
            )
        }
        check(!ownDownloads.exists()) {
            "Maven downloaded these $group artifacts, so ${published.get()} has no $version of them: " +
                ownDownloads.list().orEmpty().sorted().joinToString()
        }
    }

    // One project for each module, and a parent that imports the BOM and builds them all in one run of Maven.
    private fun writeProjects() {
        val directory = projects.get().asFile
        directory.deleteRecursively()
        val parent = "<groupId>smoke</groupId><artifactId>parent</artifactId><version>1</version>"
        val moduleNames = modules.get().keys.joinToString("") { "<module>$it</module>" }
        val imported = dependency(bom.get(), "<type>pom</type><scope>import</scope>")
        write(directory.resolve("settings.xml"), "<settings/>")
        write(
            directory.resolve("pom.xml"),
            project(
                "$parent<packaging>pom</packaging><modules>$moduleNames</modules>" +
                    "<dependencyManagement><dependencies>$imported</dependencies></dependencyManagement>",
            ),
        )
        modules.get().forEach { (module, coordinates) ->
            val dependencies = coordinates.joinToString("") { dependency(it) }
            write(
                directory.resolve("$module/pom.xml"),
                project(
                    "<parent>$parent</parent><artifactId>$module-consumer</artifactId>" +
                        "<dependencies>$dependencies</dependencies>",
                ),
            )
        }
    }

    private fun write(
        file: File,
        text: String,
    ) {
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    private fun project(content: String) =
        """<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>$content</project>"""

    private fun dependency(
        coordinates: String,
        more: String = "",
    ): String {
        val parts = coordinates.split(":")
        val version = parts.getOrNull(2)?.let { "<version>$it</version>" }.orEmpty()
        return "<dependency><groupId>${parts[0]}</groupId><artifactId>${parts[1]}</artifactId>" +
            "$version$more</dependency>"
    }
}

/**
 * Fails when Maven gives a consumer of [module] another version of a library in [declared] than Gradle does. A version
 * raised by a Gradle constraint, or a dependency left out of the POM, never reaches a Maven consumer, and running the
 * module may not show it.
 */
@DisableCachingByDefault(because = "It only compares")
abstract class CompareWithMaven : DefaultTask() {
    @get:Input
    abstract val module: Property<String>

    /** The version Gradle gives of each library, by its `group:artifact`. */
    @get:Input
    abstract val declared: MapProperty<String, String>

    /** What [ResolveWithMaven] wrote for the module. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val classpath: RegularFileProperty

    @TaskAction
    fun compare() {
        // A Maven repository keeps a jar in group/as/directories/artifact/version/.
        val versionDirectories =
            classpath.get().asFile.readText().trim().split(File.pathSeparator).map { File(it).parentFile }

        // A POM names a KMP library's artifact with a -jvm that Gradle's metadata leaves out.
        fun mavenVersion(library: String): String? {
            val artifactPath = "/" + library.substringBefore(':').replace('.', '/') + "/" + library.substringAfter(':')
            return versionDirectories
                .firstOrNull { it.parentFile.invariantSeparatorsPath.removeSuffix("-jvm").endsWith(artifactPath) }
                ?.name
        }

        val differences =
            declared.get()
                .filter { (library, version) -> mavenVersion(library) != version }
                .map { (library, version) -> "\n  $library: $version, but ${mavenVersion(library)} from Maven" }
        check(differences.isEmpty()) {
            "Maven gives ${module.get()}'s users other versions than Gradle does:${differences.joinToString("")}"
        }
    }
}

val smokeClasses = kotlin.jvm().compilations.named("main").map { it.output.allOutputs }
val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

// Maven itself comes from Maven Central, so every machine resolves with the release that the catalog names.
val mavenDistribution = configurations.dependencyScope("mavenDistribution")
val mavenZip = configurations.resolvable("mavenZip") { extendsFrom(mavenDistribution.get()) }

dependencies {
    mavenDistribution("${libs.maven.distribution.get()}:bin@zip")
}

val installMaven =
    tasks.register<Sync>("installMaven") {
        from(zipTree(mavenZip.flatMap { it.elements }.map { it.single() })) {
            // Without the zip's apache-maven-<version> directory.
            eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
            includeEmptyDirs = false
        }
        into(layout.buildDirectory.dir("maven"))
    }

val resolveWithMaven =
    tasks.register<ResolveWithMaven>("resolveWithMaven") {
        maven.set(layout.dir(installMaven.map { it.destinationDir }))
        dependencyPlugin.set(libs.maven.dependency.plugin.get().toString())
        bom.set("${artifact(bomModule)}:$commonUtilsVersion")
        modules.set(
            // Maven takes a KMP module by its -jvm artifact.
            (jvmModules.associateWith { artifact(it) } + kmpModules.associateWith { "${artifact(it)}-jvm" })
                .mapValues { (module, coordinates) -> listOfNotNull(coordinates, consumerDependencies[module]) },
        )
        javaHome.set(launcher.map { it.metadata.installationPath })
        // Where mavenLocal() looks too.
        published.fileProvider(
            providers.systemProperty("maven.repo.local")
                .orElse(providers.systemProperty("user.home").map { "$it/.m2/repository" })
                .map { File(it) },
        )
        repository.set(layout.buildDirectory.dir("maven-repository"))
        projects.set(layout.buildDirectory.dir("maven-projects"))
    }

val moduleTasks =
    (jvmModules + kmpModules).flatMap { module ->
        val gradleClasspath = consumerClasspath(module)
        val mavenClasspath = resolveWithMaven.flatMap { it.projects.file("$module/classpath.txt") }
        val runs =
            listOf("Gradle", "Maven").map { tool ->
                tasks.register<JavaExec>("run$tool-$module") {
                    javaLauncher.set(launcher)
                    mainClass.set("smoke.ModuleSmokeKt")
                    args(module)
                    classpath(smokeClasses)
                    if (tool == "Gradle") {
                        classpath(gradleClasspath)
                    } else {
                        // Read once Maven has run: the configuration cache would read a classpath set here before that.
                        inputs.file(mavenClasspath)
                        doFirst {
                            val jars = mavenClasspath.get().asFile.readText().trim().split(File.pathSeparator)
                            (this as JavaExec).classpath(jars)
                        }
                    }
                }
            }
        val comparison =
            tasks.register<CompareWithMaven>("compareMaven-$module") {
                this.module.set(module)
                classpath.set(mavenClasspath)
                // Each library that this repository's modules declare, constraints included.
                declared.set(
                    gradleClasspath.map { configuration ->
                        configuration.incoming.resolutionResult.allComponents
                            .filter { (it.id as? ModuleComponentIdentifier)?.group == ownGroup }
                            .flatMap { it.dependencies }
                            .filterIsInstance<ResolvedDependencyResult>()
                            .mapNotNull { it.selected.id as? ModuleComponentIdentifier }
                            .filter { it.group != ownGroup }
                            .associate { "${it.group}:${it.module.removeSuffix("-jvm")}" to it.version }
                    },
                )
            }
        runs + comparison
    }

tasks.register("smokeTest") {
    group = "verification"
    description = "Compiles against the locally published artifacts for every target, then runs each module."
    dependsOn("compileKotlinJs", "runJvm", moduleTasks)
}
