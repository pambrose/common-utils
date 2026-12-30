@file:OptIn(
    org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class,
    org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class,
)

import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask
import com.vanniktech.maven.publish.JavaPlatform
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import com.vanniktech.maven.publish.SourcesJar
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import info.solidsoft.gradle.pitest.PitestPluginExtension
import io.kotest.framework.gradle.KotestGradleExtension
import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.GroupingEntityType
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.kotlin.dsl.withType
import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTargetWithSimulatorTests
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsRootPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.konan.target.Family
import org.jmailen.gradle.kotlinter.KotlinterExtension
import org.jmailen.gradle.kotlinter.tasks.ConfigurableKtLintTask

// Build-classpath dependencies with advisories, raised until the plugins that bring them do. None reaches a published
// module, but the Dependencies workflow reports the build classpath, so the alerts, and dependency review, would see
// them. Kover 0.9.11's HTML reporter brings FreeMarker 2.3.32 (GHSA-27j2-h3m2-8237, critical, fixed in 2.3.35), and
// Dokka 2.3.1's Gradle plugin Jackson 2.22.4 (CVE-2026-142547 in jackson-core; CVE-2026-142546, CVE-2026-142548 and
// CVE-2026-150521 in jackson-databind; fixed in 2.23.1). Jackson's module metadata aligns its other modules to the
// raised core and databind. raiseToolDependencies() does the same for the tools' own worker classpaths.
buildscript {
    dependencies {
        constraints {
            classpath(libs.freemarker)
            classpath(libs.jackson.core)
            classpath(libs.jackson.databind)
        }
    }
}

plugins {
    // Gradle reads a BOM published only as a POM, as Jackson's is, as a platform just where this plugin is applied. The
    // modules get it from their Kotlin or Java plugin; without it here, the root's Dokka classpaths would leave
    // jackson-dataformat-xml and jackson-module-kotlin behind the raised core and databind (see toolConstraints).
    `jvm-ecosystem`
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    // Applied to the root project only; see configureVersions().
    alias(libs.plugins.ben.manes.versions)
    alias(libs.plugins.kotlinter) apply false
    alias(libs.plugins.kotest) apply false
    alias(libs.plugins.detekt) apply false
    // Declared here, like every other module plugin, so it resolves in one classloader rather than
    // separately in each KMP module that applies it.
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.dokka)
    alias(libs.plugins.kover)
    alias(libs.plugins.maven.publish) apply false
    alias(libs.plugins.pitest) apply false
}

// version/group are set in gradle.properties; -PoverrideVersion overrides version
allprojects {
    providers.gradleProperty("overrideVersion").orNull?.let { version = it }
}

val projectName = "common-utils"
val scmHost = "github.com/pambrose/$projectName"
val projectHomepage = "https://$scmHost"
val jvmTargetVersion = libs.versions.jvmTarget.get()
val detektConfigDir = "config/detekt"

// Build-only tool classpaths that bring dependencies with advisories, and the catalog versions raiseToolDependencies()
// constrains them to (read here because a subproject has no `libs` accessor). Each key is the declarable configuration
// that the tool's resolver extends. Dokka 2.3.1 runs its generator, and its HTML publication plugins, on the Jackson
// 2.22.4 described above. Kotlin 2.5.0's Swift export worker, which no module runs, brings OpenTelemetry 1.41.0
// (GHSA-ccrj-gw8r-854m, GHSA-rcgg-9c38-7xpx); only the KMP modules have it. Kotlin 2.5.0's Analysis API, which detekt
// 2.0.0-alpha.8 and ktlint 2.0.0 (kotlinter 6.0.0) run on, brings the same OpenTelemetry, and Guava 33.3.1-jre
// (GHSA-xxph-c9ww-hj94), to every module's detekt and ktlint configurations.
// Drop an entry once the tool's own release brings the catalog's version or later: a version that only fixes the
// advisories named here can have newer ones (`make advisories` checks the catalog's).
val toolConstraints = mapOf(
    "detekt" to listOf(libs.guava, libs.opentelemetry.api),
    "dokkaHtmlGeneratorRuntime" to listOf(libs.jackson.core, libs.jackson.databind),
    "dokkaHtmlPublicationPlugin" to listOf(libs.jackson.core, libs.jackson.databind),
    "ktlint" to listOf(libs.guava, libs.opentelemetry.api),
    "swiftExportClasspath" to listOf(libs.opentelemetry.api),
)

// Like toolConstraints, for a module that has no fixed release under its own coordinates: each maps it to the catalog
// library that replaces it. The same Analysis API brings org.lz4:lz4-java 1.7.1 (GHSA-cmp6-m4wj-q63q and seven more
// advisories). The project moved to at.yawk.lz4, which declares the org.lz4 capability and fixes them all; org.lz4's
// last release, 1.8.1, only relocates there.
val toolSubstitutions = mapOf(
    "detekt" to mapOf("org.lz4:lz4-java" to libs.lz4.java),
    "ktlint" to mapOf("org.lz4:lz4-java" to libs.lz4.java),
)

val stdlibOptIns = listOf(
    "kotlin.contracts.ExperimentalContracts",
    "kotlin.time.ExperimentalTime",
    "kotlin.concurrent.atomics.ExperimentalAtomicApi",
)

// Markers declared by libraries, keyed to the jar that declares them. The compiler warns about an opt-in
// whose marker is not on the classpath, so the JVM modules opt in only where that jar is a compile dependency.
val libraryOptIns = mapOf(
    "kotlinx.coroutines.ExperimentalCoroutinesApi" to "kotlinx-coroutines-core",
    "kotlinx.serialization.ExperimentalSerializationApi" to "kotlinx-serialization-core",
)

val experimentalOptIns = stdlibOptIns + libraryOptIns.keys

val returnValueCheckerArg = "-Xreturn-value-checker=check"

// Kotlin 2.5 turns the checker on by default, so test compilations have to switch it off explicitly.
val returnValueCheckerOffArg = "-Xreturn-value-checker=disable"

// Experimental in Kotlin 2.4: enables `[a, b]` collection-literal syntax. Applied to
// every compilation (main and test) since the syntax is used in both.
val collectionLiteralsArg = "-Xcollection-literals"

fun DokkaExtension.configureHtml() {
    pluginsConfiguration.html {
        homepageLink.set(projectHomepage)
        footerMessage.set(projectName)
    }
}

dokka {
    moduleName.set(projectName)
    configureHtml()
}
raiseToolDependencies()

// Coverage floors, enforced through `check` (and so through CI's `./gradlew build`). They sit a few points
// below the current figures (kept in AGENTS.md's Coverage section) so that ordinary drift does not trip them. `make build`
// passes -x koverVerify, since that target is documented as building without tests.
//
// The project-wide rule alone has a lot of slack: every module except core-utils, service-utils,
// ktor-server-utils and guava-utils is small enough to lose all of its coverage without pulling the aggregate
// under 90%. The per-package line rule closes most of that gap.
// It stops at lines on purpose: `response` has four branches, two of them compiler-generated and unreachable,
// so a per-package branch floor would fail for no reason.
kover {
    reports {
        verify {
            rule("project-wide line and branch floors") {
                bound {
                    minValue = 90
                    coverageUnits = CoverageUnit.LINE
                    aggregationForGroup = AggregationType.COVERED_PERCENTAGE
                }
                bound {
                    minValue = 80
                    coverageUnits = CoverageUnit.BRANCH
                    aggregationForGroup = AggregationType.COVERED_PERCENTAGE
                }
            }
            rule("per-package line floor") {
                groupBy = GroupingEntityType.PACKAGE
                bound {
                    minValue = 90
                    coverageUnits = CoverageUnit.LINE
                    aggregationForGroup = AggregationType.COVERED_PERCENTAGE
                }
            }
        }
    }
}

// Force patched versions of vulnerable transitive npm packages in the JS/wasmJs test
// toolchains (Dependabot: ws DoS, serialize-javascript RCE/DoS/XSS, jsdiff DoS, js-yaml DoS,
// glob traversal after cancellation and unbounded ignore-pattern brace expansion, minimatch
// DoS, quadratic wildcard compile time and a proto-key cache bypass). The toolchain requests them with
// pins/ranges that cannot reach the fixed versions on their own — or, for js-yaml, with a range
// that yarn will not re-resolve while the lockfile already holds a satisfying-but-vulnerable
// entry. mocha 11 asks for glob ^10 and minimatch ^9, and no release of either line is fixed,
// so these pins cross majors; mocha uses only APIs both still export (glob's hasMagic, sync and
// Glob, and minimatch's minimatch). minimatch is the only package that uses brace-expansion, and
// minimatch 11 asks for the already patched ^5.0.12, so brace-expansion needs no pin: one at
// 2.x would hand minimatch 11 an API without the `expand` export it calls. See the "Kotlin
// Multiplatform Notes" section of AGENTS.md for the procedure when changing these; the upgrade
// tasks silently no-op unless the generated package.json files are deleted first.
val yarnResolutions = mapOf(
    "ws" to "8.23.0",
    "serialize-javascript" to "7.1.3",
    "diff" to "8.0.3",
    "js-yaml" to "4.3.2",
    "glob" to "14.0.6",
    "minimatch" to "11.0.10",
)

// The settings script declares ivy repositories for the Node.js/Yarn/Binaryen distributions
// and uses FAIL_ON_PROJECT_REPOS; unsetting each toolchain env spec's downloadBaseUrl stops
// the Kotlin plugin registering equivalent project-level repositories (which that mode would
// reject). Clear the convention too — set(null) alone falls back to it.
fun Property<String>.unsetDownloadBaseUrl() {
    convention(null as String?)
    set(null as String?)
}

plugins.withType<NodeJsRootPlugin> {
    the<NodeJsEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
}

plugins.withType<WasmNodeJsRootPlugin> {
    the<WasmNodeJsEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
}

plugins.withType<BinaryenPlugin> {
    the<BinaryenEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
}

// The per-project NodeJs plugins register their own env spec (and distribution repository)
// on each subproject with a JS or wasmJs target, so the root-level unset does not cover them.
subprojects {
    plugins.withType<NodeJsPlugin> {
        the<NodeJsEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
    }
    plugins.withType<WasmNodeJsPlugin> {
        the<WasmNodeJsEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
    }
}

plugins.withType<YarnPlugin> {
    the<YarnRootEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
    the<YarnRootExtension>().apply {
        yarnResolutions.forEach { (pkg, version) -> resolution(pkg, version) }
    }
}

plugins.withType<WasmYarnPlugin> {
    the<WasmYarnRootEnvSpec>().downloadBaseUrl.unsetDownloadBaseUrl()
    the<WasmYarnRootExtension>().apply {
        yarnResolutions.forEach { (pkg, version) -> resolution(pkg, version) }
    }
}

// The java-platform module that pins every other module's version. It has no code, so it gets none of the
// Kotlin, lint, coverage or docs configuration below; see configureBom().
val bomModuleName = "common-utils-bom"
val mavenPublishPluginId = libs.plugins.maven.publish.get().pluginId

// Modules built with kotlin("multiplatform"); all other modules stay kotlin("jvm").
val kmpModuleNames = setOf(
    "core-utils",
    "json-utils",
    "ktor-client-utils",
)

// The KMP targets whose artifacts get published, besides each module's root multiplatform artifact. A build run with
// -PpublishedTargetsOnly, as every publishing target in the Makefile and the Test workflow's local publish are,
// declares only these (see declareKmpTargets()), so its publications, and the targets its root Gradle module metadata
// names, are these alone. Every other build declares every target, so CI still compiles and tests them all.
val publishedKmpTargets = setOf("jvm", "js")
val publishedTargetsOnly = providers.gradleProperty("publishedTargetsOnly").isPresent

// Applied to the JVM modules only; the KMP modules apply the multiplatform plugin in their own plugins block.
val kotlinJvmPluginId = libs.plugins.kotlin.jvm.get().pluginId

// The test dependencies addJvmTestDependencies() gives every JVM module. The KMP modules declare the same libraries in
// their own build scripts.
val kotestRunner = libs.kotest.runner.junit5
val logbackClassic = libs.logback.classic

// JVM modules that get on-demand mutation testing (`make mutation`). Start with the modules whose tests
// mostly run code without checking its result; add others once their reports are worth reading.
val mutationModuleNames = setOf(
    "exposed-utils",
    "guava-utils",
)
val pitestPluginId = libs.plugins.pitest.get().pluginId
val kotestPitest = libs.kotest.extensions.pitest
val pitestEngineVersion = libs.versions.pitest.get()

val sharedPluginIds = listOf(
    libs.plugins.kotlinter,
    libs.plugins.detekt,
    libs.plugins.dokka,
    libs.plugins.kover,
    libs.plugins.maven.publish,
).map { it.get().pluginId }

subprojects {
    if (name == bomModuleName) {
        configureBom()
        return@subprojects
    }

    val isKmp = name in kmpModuleNames

    if (!isKmp)
        pluginManager.apply(kotlinJvmPluginId)
    sharedPluginIds.forEach(pluginManager::apply)

    if (isKmp) {
        // The multiplatform plugin itself is applied by each KMP module's own plugins
        // block; targets and publishing can only be configured once it is present.
        pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            configureKotlinMultiplatform()
            configurePublishing(isKmp = true)
        }
        // The kotest plugin queries customGradleTask without a default in some code
        // paths; false means "wire specs into the standard Gradle test tasks".
        pluginManager.withPlugin("io.kotest") {
            extensions.configure<KotestGradleExtension> {
                customGradleTask.set(false)
            }
        }
    } else {
        configureKotlinJvm()
        addJvmTestDependencies()
        configurePublishing(isKmp = false)
    }

    if (name in mutationModuleNames)
        configurePitest()

    configureTestTasks()
    configureTestJdk()
    configureKotlinter()
    configureDetekt()
    configureDokka()
    raiseToolDependencies()
    registerShippedDependencies(isKmp)

    rootProject.dependencies.add("dokka", rootProject.dependencies.project(path))
    rootProject.dependencies.add("kover", rootProject.dependencies.project(path))
}

configureVersions()

fun Project.configureKotlinJvm() {
    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(jvmTargetVersion.toInt())

        // KGP's ABI validation (experimental, API as of 2.4): `check` runs checkKotlinAbi against the dumps
        // committed under <module>/api, and `./gradlew updateKotlinAbi` rewrites them after an intended API
        // change. It guards the Java-facing surface (the @JvmName/@JvmMultifileClass facades and the @JvmStatic
        // bridges), which Kotlin callers never touch.
        abiValidation()

        sourceSets.all {
            stdlibOptIns.forEach {
                languageSettings.optIn(it)
            }
        }

        tasks.withType<KotlinCompile>().configureEach {
            // A local copy, so the provider below does not capture the build script (configuration cache).
            val markerJars = libraryOptIns.toMap()
            val jarNames = libraries.elements.map { jars -> jars.map { it.asFile.name } }
            compilerOptions.optIn.addAll(
                jarNames.map { names ->
                    markerJars.filterValues { jar -> names.any { it.startsWith(jar) } }.keys
                },
            )
        }

        // Run the unused-return-value checker over production code only. Kotest's
        // assertion DSL (e.g. shouldBe) returns its receiver, and tests intentionally
        // discard that result, so applying the checker to the test source set would
        // emit only false-positive warnings. Since Kotlin 2.5 the checker is on by
        // default, so the test compilation turns it off rather than just omitting it.
        tasks.named<KotlinCompile>("compileKotlin") {
            compilerOptions {
                freeCompilerArgs.add(returnValueCheckerArg)
            }
        }
        tasks.named<KotlinCompile>("compileTestKotlin") {
            compilerOptions {
                freeCompilerArgs.add(returnValueCheckerOffArg)
            }
        }

        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions {
                freeCompilerArgs.add(collectionLiteralsArg)
            }
        }
    }
}

// A JVM module's test dependencies, at the catalog's versions: Kotest's JUnit Platform runner, kotlin-test (left
// unversioned, so it follows the Kotlin plugin), and logback-classic at runtime, so code that logs through SLF4J
// (directly or through kotlin-logging) has a binding in the tests.
fun Project.addJvmTestDependencies() {
    dependencies.add("testImplementation", kotestRunner)
    dependencies.add("testImplementation", "org.jetbrains.kotlin:kotlin-test")
    dependencies.add("testRuntimeOnly", logbackClassic)
}

fun Project.configureKotlinMultiplatform() {
    extensions.configure<KotlinMultiplatformExtension> {
        jvmToolchain(jvmTargetVersion.toInt())

        // As in configureKotlinJvm(), plus a klib dump for the non-JVM targets. A host that cannot compile some
        // target keeps that target's declarations from the committed dump (keepLocallyUnsupportedTargets is on
        // by default), so regenerate the dumps on macOS, which compiles every target.
        abiValidation()

        declareKmpTargets()

        sourceSets.configureEach {
            experimentalOptIns.forEach {
                languageSettings.optIn(it)
            }
        }

        // Same production-only unused-return-value rule as the JVM modules, applied
        // to every target's main compilation and switched off in its test compilation
        // (tests discard Kotest assertion results). The metadata compilations of the
        // shared main source sets keep Kotlin 2.5's default, which is on.
        targets.configureEach {
            compilations.configureEach {
                val checkerArg = when (name) {
                    "main" -> returnValueCheckerArg
                    "test" -> returnValueCheckerOffArg
                    else -> null
                }
                compileTaskProvider.configure {
                    compilerOptions {
                        checkerArg?.let(freeCompilerArgs::add)
                        freeCompilerArgs.add(collectionLiteralsArg)
                    }
                }
            }
        }

        // Xcode installs the iOS simulator runtime by default, but not the watchOS/tvOS
        // ones; macOS + iOS simulator runs already exercise the Apple targets.
        targets.withType<KotlinNativeTargetWithSimulatorTests>()
            .matching { it.konanTarget.family == Family.WATCHOS || it.konanTarget.family == Family.TVOS }
            .configureEach {
                tasks.named("${name}Test") { enabled = false }
                // Disabling the test task alone still links its test binary under check and allTests.
                val linkTask = "linkDebugTest${name.replaceFirstChar { it.uppercase() }}"
                tasks.matching { it.name == linkTask }.configureEach { enabled = false }
            }
    }

    configureKmpTests()
}

// Declares every KMP target, or with -PpublishedTargetsOnly only those in publishedKmpTargets.
fun KotlinMultiplatformExtension.declareKmpTargets() {
    val targets = mapOf<String, () -> Unit>(
        "jvm" to { jvm() },
        "js" to { js { nodejs() } },
        "wasmJs" to { wasmJs { nodejs() } },
        "macosArm64" to { macosArm64() },
        "iosArm64" to { iosArm64() },
        "iosX64" to { iosX64() },
        "iosSimulatorArm64" to { iosSimulatorArm64() },
        "tvosArm64" to { tvosArm64() },
        "tvosSimulatorArm64" to { tvosSimulatorArm64() },
        "watchosArm64" to { watchosArm64() },
        "watchosSimulatorArm64" to { watchosSimulatorArm64() },
        "watchosDeviceArm64" to { watchosDeviceArm64() },
        "linuxX64" to { linuxX64() },
        "linuxArm64" to { linuxArm64() },
        "mingwX64" to { mingwX64() },
    )
    check(targets.keys.containsAll(publishedKmpTargets)) {
        "publishedKmpTargets names targets that aren't declared: ${publishedKmpTargets - targets.keys}"
    }
    targets.filterKeys { !publishedTargetsOnly || it in publishedKmpTargets }.values.forEach { it() }
}

// Every module's JVM tests (the JVM modules' `test`, the KMP modules' `jvmTest`) run on JUnit Platform, which Kotest
// needs, and log each test's outcome, what it wrote to standard error, and a failure's full stack trace.
fun Project.configureTestTasks() {
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events = setOf(TestLogEvent.PASSED, TestLogEvent.SKIPPED, TestLogEvent.FAILED, TestLogEvent.STANDARD_ERROR)
            exceptionFormat = TestExceptionFormat.FULL
            showStandardStreams = false
        }
    }
}

// `-PtestJdk=<version>` runs the JVM tests (the JVM modules' `test`, the KMP modules' `jvmTest`) on that JDK rather
// than on the 17 toolchain, which still compiles everything, so the tests exercise 17 bytecode on a newer runtime. The
// Weekly workflow runs them on 21 and 25. Without the property nothing changes. java-base registers the toolchain
// service; a KMP module applies it only once its own plugins block has run, after this.
fun Project.configureTestJdk() {
    val testJdk = providers.gradleProperty("testJdk").orNull ?: return
    pluginManager.withPlugin("java-base") {
        val launcher = extensions.getByType<JavaToolchainService>().launcherFor {
            languageVersion.set(JavaLanguageVersion.of(testJdk))
        }
        tasks.withType<Test>().configureEach {
            javaLauncher.set(launcher)
        }
    }
}

// A KMP module's test tasks, kept out of configureKotlinMultiplatform() to hold it under detekt's LongMethod limit.
fun Project.configureKmpTests() {
    // Eight test JVMs at once on a developer's machine and one on GitHub's hosted runners, which run every CI job, so
    // the timing-sensitive specs don't race other JVMs for CPU there. GitHub Actions sets RUNNER_ENVIRONMENT in every
    // job. This covers the KMP modules only: the JVM modules' test tasks keep Gradle's default of one fork.
    val testForks = if (providers.environmentVariable("RUNNER_ENVIRONMENT").orNull == "github-hosted") 1 else 8

    tasks.withType<Test>().configureEach {
        maxParallelForks = testForks
    }

    // Kotest discovers commonTest specs on the non-JVM targets too, but a target whose
    // test binary contains no specs (e.g. a module whose specs are all JVM-bound) must
    // not fail on empty discovery.
    tasks.withType<AbstractTestTask>().configureEach {
        if (this !is Test) {
            failOnNoDiscoveredTests.set(false)
        }
    }
}

// Kotlinter (org.jmailen.kotlinter, applied to every module through sharedPluginIds): a checkstyle report for tools
// and a plain one for people.
fun Project.configureKotlinter() {
    extensions.configure<KotlinterExtension> {
        reporters = arrayOf("checkstyle", "plain")
    }
    // Only hand-written sources are linted. In the KMP modules the kotest plugin generates spec-launcher sources via KSP
    // that do not follow the ktlint style.
    val buildDirFile = layout.buildDirectory.get().asFile
    tasks.withType<ConfigurableKtLintTask>().configureEach {
        exclude { it.file.startsWith(buildDirFile) }
    }
}

// PIT mutation testing for the modules in mutationModuleNames. It runs only when asked for (`make mutation` or
// `./gradlew pitest`): the plugin does not hook pitest into `check`, and a run takes minutes. Kotest specs need
// the Kotest PIT plugin on the test classpath. Reports go to <module>/build/reports/pitest/index.html.
fun Project.configurePitest() {
    pluginManager.apply(pitestPluginId)
    dependencies.add("testImplementation", kotestPitest)
    extensions.configure<PitestPluginExtension> {
        pitestVersion.set(pitestEngineVersion)
        targetClasses.set(listOf("com.pambrose.common.*"))
        // Some specs live outside com.pambrose.common (e.g. com.pambrose.util.ZipExtensionTests), and PIT
        // otherwise looks for tests only in the targetClasses packages.
        targetTests.set(listOf("com.pambrose.*"))
        threads.set(4)
        outputFormats.set(listOf("HTML", "XML"))
        timestampedReports.set(false)
    }
}

fun Project.configureDetekt() {
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        autoCorrect.set(false)
        parallel.set(true)
        basePath.set(rootProject.layout.projectDirectory)
        val sharedConfig = rootProject.file("$detektConfigDir/detekt.yml")
        if (sharedConfig.exists()) {
            config.setFrom(sharedConfig)
        }
        // No baseline: the code has no findings to suppress. A single shared baseline file cannot work here, since
        // every module's baseline task would write the same path, so fix a new finding or @Suppress it instead.
    }
    tasks.withType<Detekt>().configureEach {
        jvmTarget.set(jvmTargetVersion)
        reports {
            html.required.set(true)
            checkstyle.required.set(true)
            sarif.required.set(false)
            markdown.required.set(false)
        }
    }
    // The aggregate runs the type-resolving tasks (detektMain/detektTest, or detektMainJvm/detektTestJvm on a KMP
    // module) and the detekt<SourceSet>SourceSet tasks of the source sets they leave out (a KMP module's js, wasmJs
    // and native ones), so each file is analyzed once, with type resolution wherever a JVM compilation builds it.
    // Its own default sources (src/main/kotlin, src/test/kotlin) are the JVM tasks' too, so it analyzes nothing.
    tasks.named<Detekt>("detekt") {
        setSource(emptyList<Any>())
        val repeated by lazy {
            jvmCompiledSourceSetNames().map { "detekt${it.replaceFirstChar(Char::uppercaseChar)}SourceSet" }.toSet()
        }
        dependsOn(tasks.withType<Detekt>().matching { it.name != "detekt" && it.name !in repeated })
    }
}

// The Kotlin source sets the module's JVM compilations build, which the type-resolving detekt tasks analyze.
fun Project.jvmCompiledSourceSetNames(): Set<String> {
    val jvmTargets =
        extensions.findByType<KotlinMultiplatformExtension>()?.targets?.withType<KotlinJvmTarget>()?.toList()
            ?: listOfNotNull(extensions.findByType<KotlinJvmProjectExtension>()?.target)
    return jvmTargets.flatMap { it.compilations }.flatMap { it.allKotlinSourceSets }.map { it.name }.toSet()
}

fun Project.configureDokka() {
    extensions.configure<DokkaExtension> {
        configureHtml()
    }
}

// Applies toolConstraints and toolSubstitutions to each of their configurations this project has, whenever its plugin
// creates it. A replacement is constrained too, for a release of the tool that asks for it by its own coordinates.
fun Project.raiseToolDependencies() {
    val constraintHandler = dependencies.constraints
    configurations.matching { it.name in toolConstraints || it.name in toolSubstitutions }.configureEach {
        val configurationName = name
        toolConstraints[configurationName].orEmpty().forEach { constraintHandler.add(configurationName, it) }
        toolSubstitutions[configurationName].orEmpty().forEach { (original, replacement) ->
            val target = replacement.get()
            constraintHandler.add(configurationName, target)
            resolutionStrategy.dependencySubstitution {
                substitute(module(original))
                    .using(module("${target.module}:${target.versionConstraint.requiredVersion}"))
                    .because("$original has no fixed release; ${target.module} replaces it")
            }
        }
    }
}

// The libraries in this resolved graph. allComponents leaves out a dependency that failed to resolve, as when Maven
// Central answers 429, and says nothing of it, so fail instead of letting an advisory check pass on a short list.
fun ResolutionResult.libraries(): List<ModuleComponentIdentifier> {
    allDependencies.filterIsInstance<UnresolvedDependencyResult>().firstOrNull()?.let { throw it.failure }
    return allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
}

// Registers `shippedDependencies`, which prints every library the module's JVM consumers get at runtime, one
// "<module> <group>:<artifact>:<version>" a line, for scripts/check-advisories.py (`make advisories`). The versions
// are the ones Gradle resolves: Maven takes the nearest declaration, so its users can get an older version of a library
// that no module declares. The js artifacts' Kotlin libraries come from the same projects at the same versions, so they
// are not listed, and neither are the npm packages those name, Ktor's ws and kotlinx-datetime's @js-joda/core: each is
// an exact version, which only the consumer can raise (see ktor-client-utils/README.md).
fun Project.registerShippedDependencies(isKmp: Boolean) {
    val moduleName = name
    tasks.register("shippedDependencies") {
        val classpath = configurations.named(if (isKmp) "jvmRuntimeClasspath" else "runtimeClasspath")
        val lines = classpath.map { configuration ->
            configuration.incoming.resolutionResult.libraries()
                .map { "$moduleName ${it.group}:${it.module}:${it.version}" }
                .sorted()
        }
        doLast { lines.get().forEach(::println) }
    }
}

// The root project's `shippedDependencies` adds the libraries the build raises for its own tools: they ship to no one,
// but an advisory can cover the version they were raised to. Reading the build classpath's constraints also lists the
// Kotlin libraries that Gradle itself constrains there.
tasks.register("shippedDependencies") {
    val buildClasspath = buildscript.configurations.getByName("classpath")
    val constrained = buildClasspath.dependencyConstraints.map { it.module }.toSet()
    val raisedForBuild =
        buildClasspath.incoming.resolutionResult.libraries()
            .filter { it.moduleIdentifier in constrained }
            .map { "${it.moduleIdentifier}:${it.version}" }
    val raisedForTools =
        (toolConstraints.values.flatten() + toolSubstitutions.values.flatMap { it.values }).map { "${it.get()}" }
    val lines = (raisedForBuild + raisedForTools).distinct().map { "build $it" }
    doLast { lines.forEach(::println) }
}

fun Project.configurePublishing(isKmp: Boolean) {
    extensions.configure<MavenPublishBaseExtension> {
        val javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml")
        val sourcesJar = SourcesJar.Sources()
        configure(
            if (isKmp)
                KotlinMultiplatform(javadocJar = javadocJar, sourcesJar = sourcesJar)
            else
                KotlinJvm(javadocJar = javadocJar, sourcesJar = sourcesJar),
        )
    }
    configureCoordinatesAndPom()
}

// Constrains every published module to this build's version. The KMP modules are listed by their root
// coordinates, which Gradle consumers resolve to the right variant, and by their -jvm artifacts, which Maven
// consumers depend on directly.
fun Project.configureBom() {
    pluginManager.apply("java-platform")
    pluginManager.apply(mavenPublishPluginId)

    dependencies {
        constraints {
            rootProject.subprojects
                .filter { it.name != bomModuleName }
                .sortedBy { it.name }
                .forEach { module ->
                    add("api", "${module.group}:${module.name}:${module.version}")
                    if (module.name in kmpModuleNames)
                        add("api", "${module.group}:${module.name}-jvm:${module.version}")
                }
        }
    }

    extensions.configure<MavenPublishBaseExtension> {
        configure(JavaPlatform())
    }
    configureCoordinatesAndPom()
}

// Coordinates, POM metadata, Central upload and signing, shared by the code modules and the BOM.
fun Project.configureCoordinatesAndPom() {
    extensions.configure<MavenPublishBaseExtension> {
        coordinates(project.group.toString(), project.name, project.version.toString())

        pom {
            name.set(provider { project.name })
            description.set(provider { project.description })
            url.set(projectHomepage)
            licenses {
                license {
                    name.set("Apache License 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0")
                }
            }
            developers {
                developer {
                    id.set("pambrose")
                    name.set("Paul Ambrose")
                    email.set("paul@pambrose.com")
                }
            }
            scm {
                connection.set("scm:git:https://$scmHost.git")
                developerConnection.set("scm:git:ssh://git@$scmHost.git")
                url.set(projectHomepage)
            }
        }

        publishToMavenCentral(automaticRelease = true)

        // Signing needs an in-memory key, which the Makefile's publish targets export. Calling
        // signAllPublications() unconditionally would break `make publish-local`, since that publishes the
        // release version with no key and the signing task then fails with "No configured signatory".
        // The risk worth catching is an *unsigned upload to Central*, which Central rejects only after the
        // fact, so guard that path explicitly instead. A blank key counts as missing: it is what an empty or failed
        // export leaves, and signing with it would fail later with a less clear error.
        val hasSigningKey = providers.gradleProperty("signingInMemoryKey").orNull?.isNotBlank() == true
        if (hasSigningKey) {
            signAllPublications()
        }
        tasks.matching { it.name.contains("MavenCentral") }.configureEach {
            doFirst {
                require(hasSigningKey) {
                    "Publishing to Maven Central requires a signing key: set ORG_GRADLE_PROJECT_signingInMemoryKey " +
                        "to a non-blank key, as `make publish-snapshot` and `make publish-maven-central` do."
                }
            }
        }
    }
}

// The versions plugin is applied to the root project alone. Its dependencyUpdates task merges every module's
// dependencies into one report, and adds the plugins declared in the root plugins block, which sit on the root
// buildscript classpath where no module's task looks. The settings plugin would also cover the settings plugins, but
// a settings plugins block cannot read the version catalog.
fun Project.configureVersions() {
    // A pre-release qualifier is a `.` or `-` delimiter followed by a known unstable
    // keyword. `m\d` matches milestones (`-M1`/`.M2`) without catching stable classifiers
    // like `-macos`/`-MR1`, and the `[.-]` delimiter catches both dash-style (`-alpha`)
    // and dot-style (Netty's `.Beta1`) qualifiers while leaving `-jre`/`.Final` stable.
    // The second alternative catches Python-style qualifiers with no delimiter, such as
    // Jython's `2.7.5b1`: an `a`, `b` or `rc` between two digits.
    val preReleaseQualifier =
        Regex("""[.-](rc|beta|alpha|m\d|cr|snapshot|eap|dev|milestone|pre)|\d(a|b|rc)\d""", RegexOption.IGNORE_CASE)

    fun isNonStable(version: String): Boolean = preReleaseQualifier.containsMatchIn(version)

    tasks.withType<DependencyUpdatesTask>().configureEach {
        notCompatibleWithConfigurationCache("the dependency updates plugin is not compatible with the configuration cache")
        // Reject a pre-release candidate only when the current version is stable. For
        // dependencies we intentionally track on a pre-release line (e.g. a detekt
        // alpha), newer pre-releases are still surfaced as available updates.
        rejectVersionIf {
            isNonStable(candidate.version) && !isNonStable(currentVersion)
        }

        // Prints only what is behind and what could not be checked. The plugin's own report, which
        // `make versions-all` asks for with --output-formatter=plain, first lists every dependency already up to
        // date, for a handful of updates. The plugin names the declaring projects only when their versions differ.
        outputFormatter {
            val behind = outdated.dependencies.sortedBy { "${it.group}:${it.name}" }
            if (behind.isEmpty()) println("All dependencies are up to date")
            behind.forEach { d ->
                val latest = with(d.available) { release ?: milestone ?: integration }
                val projects = d.projects.orEmpty()
                val declaredIn = if (projects.isEmpty()) "" else projects.joinToString(prefix = " (", postfix = ")")
                println(" - ${d.group}:${d.name} ${d.version} -> $latest$declaredIn")
            }
            unresolved.dependencies.sortedBy { "${it.group}:${it.name}" }.forEach {
                println(" ? ${it.group}:${it.name}:${it.version} could not be checked")
            }
            if (gradle.current.isUpdateAvailable) {
                println(" - Gradle ${gradle.running.version} -> ${gradle.current.version}")
            }
        }
    }
}
