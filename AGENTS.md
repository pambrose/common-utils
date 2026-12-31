# AGENTS.md

This file provides guidance to AI coding agents (such as Claude Code) when working with code in this repository.

## Project Overview

Multi-module Kotlin/Java utility library (19 modules, plus the `common-utils-bom` platform) providing common functionality for various frameworks and use
cases. Published on Maven Central.

Three modules are Kotlin Multiplatform (KMP): **core-utils**, **json-utils**, and **ktor-client-utils**. They target
JVM, JS, wasmJs, and Native (iOS/macOS/tvOS/watchOS/Linux/Windows), and every build compiles and tests all of them, but
since 6.1.0 only the jvm and js artifacts are published (see `publishedKmpTargets` below). Portable code lives in
`src/commonMain`, JVM-bound code in `src/jvmMain` (the JVM artifact keeps the full pre-KMP API). All other modules are
plain Kotlin/JVM. Most depend on core-utils' jvm variant via ordinary project dependencies. json-utils, email-utils,
recaptcha-utils, script-utils-common (and through it the script-utils-* engines) and service-utils export it as `api`.
grpc-utils takes it as `implementation`, since no core-utils type is in its public API. guava-utils, redis-utils and
zipkin-utils do not depend on it, and declare what they use themselves (kotlin-logging, kotlinx-coroutines), as `api`
where it is in their API (guava-utils' `KLogger`). jetty-utils, dropwizard-utils, prometheus-utils, exposed-utils and
ktor-server-utils do not depend on core-utils (they declare kotlin-logging directly where they log), and neither does
ktor-client-utils. Don't add core-utils to a module for one helper: as `api`, every consumer inherits its whole `api`
surface.

## Common Development Commands

Run `make help` for a self-documenting list of every target.

### Testing

- `make tests` - Run `./gradlew --rerun-tasks check` (lint + tests)
- `make ci` - Run the CI jobs this host can run, one after another, with the commands a pull request's run uses:
  `make zizmor`, `make actionlint`, `build`, `make smoke-test`, `koverXmlReport`, the macOS and iOS simulator tests
  on macOS, and `:dokkaGenerate`. The native-windows job, the Codecov upload and the Dependencies and Weekly
  workflows do not run locally. Up-to-date and cached task results are reused, so use `make tests` to rerun every
  check
- `make advisories` - Check every Maven dependency the modules ship, and the versions the build raises its own Gradle
  tools' dependencies to, against GitHub's advisory database and the security advisories published in each dependency's
  own GitHub repository; see the Dependencies workflow notes below. It doesn't cover npm packages. It needs a logged-in
  `gh`. `make release` runs it, and so does the Weekly workflow
- `make smoke-test` - Publish locally (into `build/ci-m2`, not `~/.m2`) and run the `smoke-test/` consumer build
  against it; see "Published-artifact smoke test" below
- `make test-jdks` - Run every JVM test on JDK 21 and then 25 (the Makefile's `TEST_JDKS`, which matches the Weekly
  workflow's `newer-jdk` matrix) rather than the 17 toolchain that compiles them. It reruns only the test tasks
- `./gradlew test jvmTest -PtestJdk=25` - Run every JVM test on one other JDK (here 25)
- `./gradlew test` - Run all JVM-module tests
- `./gradlew :MODULE_NAME:test` - Run tests for a JVM module (e.g., `./gradlew :redis-utils:test`)
- `./gradlew :MODULE_NAME:test --tests "ClassName"` - Run a specific test class in a JVM module
- KMP modules (core-utils, json-utils, ktor-client-utils) have no `test` task; use `jvmTest`
  (e.g., `./gradlew :core-utils:jvmTest`, filter with `--tests "ClassName"`) or `allTests` for every
  host-runnable target. `commonTest` Kotest specs execute on every host-runnable target (JVM,
  Node.js for js/wasmJs, and macOS/iOS simulators); JVM-bound specs live in `jvmTest`.

### Code Quality

- `./gradlew formatKotlin` - Auto-format code. Use the aggregate task: KMP modules name their kotlinter
  tasks per source set (`formatKotlinCommonMain`, `formatKotlinJvmTest`, …), so
  `formatKotlinMain formatKotlinTest` silently skips core-utils, json-utils and ktor-client-utils.
- `make mutation` - PIT mutation testing (`./gradlew pitest`) for the modules in the root script's
  `mutationModuleNames` (currently exposed-utils and guava-utils). Not part of `check`; the Weekly workflow runs it,
  and guava-utils alone takes a couple of minutes. Reports: `<module>/build/reports/pitest/index.html`.
- `make zizmor` - Audit `.github/` (workflows and `dependabot.yml`) with [zizmor](https://docs.zizmor.sh/), the
  same check the `zizmor` workflow runs in CI. It takes `GH_TOKEN`, or else gh's token, for the online audits, and
  runs only the offline ones without either.
- `make actionlint` - Check the workflows with [actionlint](https://github.com/rhysd/actionlint) (and shellcheck
  over their `run:` scripts, when it is installed), the target the `actionlint` workflow runs. It needs Go: it runs
  the Makefile's `ACTIONLINT_VERSION` with `go run`, which Dependabot doesn't track, so bump it by hand.

### API compatibility

- Every module has KGP's built-in ABI validation enabled (`abiValidation()`, experimental). `check` runs
  `checkKotlinAbi` against the dumps committed under `<module>/api/` (`<module>.api` for the JVM, plus
  `<module>.klib.api` for the KMP modules' other targets).
- After an intended public API change, run `make abi-update` (`./gradlew updateKotlinAbi`) and commit the
  changed dumps with the change. Do it on macOS: a host that cannot compile some native target copies that
  target's declarations from the committed dump instead of regenerating them.
- The DSL is the 2.4 one (`abiValidation()` is a function; 2.2's `enabled` property is gone). It comes with the
  Kotlin Gradle plugin, so a bump of the catalog's `kotlin` (see below) can change it.

### Publishing

- `make publish-snapshot` - Publish `-SNAPSHOT` to Maven Central (requires the `GPG_SIGNING_KEY_ID` env var, the
  `gradle-signing-password` keychain entry (account `gpg-signing`), and the `maven-central-username` and
  `maven-central-password` keychain entries (account `maven-central`))
- `make publish-maven-central` - Publish and release to Maven Central (same prerequisites). It publishes only while
  HEAD is the Makefile's `RELEASE_SHA` (HEAD when make started, or the commit `make release` passes down) and the
  working tree is clean
- `make release` - Release the version in `gradle.properties` once its release PR (the version bump, CHANGELOG,
  RELEASE_NOTES, README and llms.txt) has merged into `develop`: `make release-check`, then `make release-review`,
  then `make advisories` and `make tests`, then a confirmation prompt, `make publish-maven-central`,
  `make release-tag`, which tags the release commit as the version and pushes the tag, and `make release-promote`,
  which fast-forwards `master` to it (see Branches). A tag on that commit that creating the GitHub release first already made is reused. When the GitHub release
  doesn't exist yet, it prints the `gh release create` command. A tag ruleset ("Protect tags") blocks moving or
  deleting any tag, so fixing a wrong release tag means disabling the ruleset first. It needs the publish targets' prerequisites and a
  logged-in `gh`. It records HEAD as `RELEASE_SHA` when it starts and exports it to every step: `release-check`
  verifies that commit, and the publish, tag and promote steps refuse to run once HEAD has moved off it or the working
  tree is no longer clean, however long `make tests` and the prompt took. Run on its own, `make release-tag` (or
  `make release-promote`) checks against HEAD as it was when it started; `make release-tag RELEASE_SHA=<full sha>`
  names the commit
- `make release-promote` - Fast-forward `master` to the release commit once it's tagged as the version, with a push
  that is never forced, so a `master` that moved since `release-check` is refused rather than overwritten. The KDocs
  workflow then deploys the release's KDocs. `master`'s branch protection lets only an admin push to it
- `make release-check` - Publishes nothing; fails unless the checkout is fit to publish the version. The version is
  final (no `-SNAPSHOT`, `-rc`, `-beta` or `-alpha`), the tree is clean, HEAD is `origin/develop` (the Makefile's
  `RELEASE_BRANCH`; `master` for a hotfix), and `origin/master` has no commit HEAD lacks, so the release can
  fast-forward it. CHANGELOG.md
  and RELEASE_NOTES.md have a dated section for it, and the latter links the diff from the previous release.
  README.md and llms.txt mention it and no longer give the previous version in a coordinate, a Maven `<version>` or
  llms.txt's Version line. No tag of the version is on another commit, here or on GitHub. Every CI check on HEAD
  passed, and each job in the Makefile's `RELEASE_REQUIRED_JOBS` ran and passed, so renaming a CI job means updating
  that list. No vulnerability that GitHub's advisory database knows of ships, whatever its ecosystem or severity
  (`make advisories`, a later step, covers the ones it lacks): Maven alerts cover the artifacts'
  dependencies and the build classpath, npm ones the JS toolchain `make tests` runs, and Actions ones the CI that
  vouches for the commit. Dependabot's alerts are only for `master`, the last release, so an open one passes only when
  GitHub's dependency-graph comparison of `master` and the release commit shows the release removing a vulnerable
  version from that alert's manifest; a vulnerable version the release adds fails it too. Dismissing an alert that
  doesn't apply, with a reason, on GitHub takes it off the list. Every
  check is of `RELEASE_SHA`, which must be HEAD. Finally, no artifact of the version is on Maven Central yet. The
  artifact list comes from
  `settings.gradle.kts` and `kmpModuleNames`, so adding a module needs no Makefile change
- `make release-review` - Lists every commit since the previous release (CHANGELOG.md's section below the version's)
  with the merged pull request it came from and who opened it, and the build and CI files they change (the Makefile's
  `RELEASE_REVIEW_PATHS`), then asks before going on. `make release` runs it after `release-check` and before
  `make advisories` and `make tests`, which run the release's code (the build scripts, for the first) on the host whose
  keychain holds the publishing secrets. So don't add a step that runs Gradle to `release-check`. It is there for
  a pull request merged with a stolen GitHub token. Since such a token can also edit CHANGELOG.md and create a tag, the
  previous release must be on Maven Central and its tag on `origin/master`, and its CHANGELOG.md heading must be a plain
  `X.Y.Z` version (the Makefile's `read_prev_release`, which `release-check` uses too): a heading such as
  `[6.0.0/core-utils-6.0.0.pom#]` would pass the Maven Central check, since curl drops the URL's fragment, while
  naming a tag the token could create. A commit marked `!` is not GitHub's own
  merge of a pull request into `develop` or `master` (verified, committed by `web-flow`), so it was pushed rather than
  merged; after a hotfix, the merge of `master` made locally on the merge-master-into-develop branch shows as one too.
  Subjects are printed as printable ASCII, every other byte as `?`, so a pull request's title can't rewrite the
  terminal or disguise itself with a C1 control, a bidirectional override or a zero-width character, and a count follows
  the list. It runs from the checkout's own Makefile, which those commits could change as well, so a `make release`
  that never stops at it is a reason to stop too
- The Maven Central credentials are a user token's name and password from central.sonatype.com. The Makefile reads
  them from the macOS keychain and passes them only to the publishing commands, as
  `ORG_GRADLE_PROJECT_mavenCentralUsername` and `ORG_GRADLE_PROJECT_mavenCentralPassword`; keep them out of
  `~/.gradle/gradle.properties`, which every Gradle build on the machine reads. The entries are shared by every repository that publishes this way. Add them once with
  `security add-generic-password -a maven-central -s maven-central-username -U -w` (and the same for
  `maven-central-password`), which prompts for the value so it stays out of the shell history. Both publish targets
  and `release-check` check the entries first through `_check-maven-central-env`, which names a missing entry, and
  `_check-gpg-env`, which fails the same way on a missing `gradle-signing-password` (the signing key must have a
  passphrase). Both look an entry up by its attributes (`keychain_has`) without reading its value, so an entry whose
  access control asks before every read prompts only when the publish reads it. The publish recipes then resolve each secret (`GPG_ENV`, `MAVEN_CENTRAL_ENV`) as a separate shell
  assignment and export it, stopping before `./gradlew` if a command fails or prints nothing. Don't go back to prefix
  assignments (`VAR="$(...)" ./gradlew`): a failing substitution there still runs Gradle, with the secret set to `""`.
- The publish runs pass `PUBLISH_GRADLE_OPTS`. `--no-daemon` keeps the secrets in a single-use daemon that exits
  with the build, where a daemon would keep them in its environment for up to 3 idle hours;
  `-Pkotlin.compiler.execution.strategy=in-process` means no Kotlin daemon inherits them; `--no-configuration-cache`
  keeps whatever the configuration reads from them out of `.gradle/configuration-cache`; and `-Dorg.gradle.jvmargs`
  is `gradle.properties`' value plus `-XX:-HeapDumpOnOutOfMemoryError`, since a dump would hold the secrets. Keep these
  options on any new target that exports a secret, and don't replace them with `./gradlew --stop`, which stops every
  daemon of this Gradle version (other checkouts', the IDE's) but not the Kotlin daemon. `*.hprof` is git-ignored:
  `org.gradle.jvmargs` turns on `-XX:+HeapDumpOnOutOfMemoryError` with no `HeapDumpPath` (no absolute path suits a
  committed file on every OS), and a Gradle daemon's working directory is the checkout while it builds it, so an OOM
  leaves `java_pid<N>.hprof` at the root.

## Branches

Pull requests go to `develop`, never `master`: open them with `gh pr create --base develop`, since GitHub offers
`master`, the default branch, as the base. Branch from, plan against, and rebase onto `origin/develop`. `master` holds
the last release: GitHub shows it to visitors (the README and llms.txt, with their install coordinates), the KDocs
workflow deploys GitHub Pages from it, the scheduled workflows run on it, and Dependabot reads `dependabot.yml` from
it and raises its alerts against its dependencies. Only `make release` moves it, fast-forwarding it to the release
commit on `develop` (`make release-promote`), so never squash, merge, or rebase `develop` into it, which would leave
the two histories apart. The `Base Branch` workflow fails a pull request into `master` from any branch but a `hotfix/`
one, and `master`'s branch protection requires it. Both branches' protection requires `test`, `review` and
GitGuardian, strictly, so a pull request goes behind when its base moves. On `develop` it binds admins too, so nothing
reaches it but a pull request whose checks have passed: no direct push, and no `gh pr merge --admin`. `master`'s does
not, because `make release-promote` pushes the release to it as an admin.

Because GitHub reads them from `master`, a change to `dependabot.yml`, to `cleanup.yml` or `weekly.yml`, or to a
workflow's `schedule` takes effect at the next release. Dependabot's version updates go to `develop`
(`target-branch`), but its security updates always open against `master`, whatever the config says: retarget each with
`gh pr edit <number> --base develop`. Its alerts stay open until a release carries the fix to `master`;
`make release-check` judges them against the release commit instead (see Publishing).

A fix the last release can't wait for goes to `master` from a `hotfix/` branch
(`git switch -c hotfix/<name> origin/master`, then `gh pr create --base master`). For a patch release, bump the
version and the release files on the hotfix branch too, and once it's merged, run `make release RELEASE_BRANCH=master`
from an up-to-date `master` checkout; `make release-promote` then has nothing to push. Then merge `master` into
`develop`, so `develop` again holds everything `master` does and the next release can fast-forward it:

```bash
git fetch origin
git switch --no-track -c merge-master-into-develop origin/develop
git merge --no-ff origin/master
git push -u origin merge-master-into-develop
gh pr create --base develop
```

Where the changelogs conflict, keep `develop`'s `Unreleased` section above the hotfix's. Merge that pull request with
a merge commit (`gh pr merge <number> --merge`), never a squash, which would leave `master`'s commits out of
`develop`'s history. Don't open it from `master` itself: `master` lacks `develop`'s commits, so the strict protection
holds it back, and GitHub's **Update branch** button would merge `develop` into `master`. `make release-check` fails a
release that couldn't fast-forward `master`.

## Architecture

### Build Configuration

The root `build.gradle.kts` applies a shared set of plugins to every subproject and defines several inline configuration functions, including:

- `configureKotlinJvm()` - JVM 17 target, experimental opt-ins (kotlin/jvm modules)
- `addJvmTestDependencies()` - `kotest-runner-junit5` and `kotlin-test` as `testImplementation` and `logback-classic`
  as `testRuntimeOnly`, at the catalog's versions (kotlin/jvm modules)
- `configureTestTasks()` - JUnit Platform and the test log (each test's outcome, standard error, full stack traces)
  for every `Test` task (all modules)
- `configureKotlinMultiplatform()` - full KMP target list, opt-ins, and, through `configureKmpTests()`, the `jvmTest` forks (modules listed in `kmpModuleNames`).
  Its `declareKmpTargets()` declares only the targets in `publishedKmpTargets` (jvm and js) when the build runs with
  `-PpublishedTargetsOnly`, which every Gradle run that publishes passes: the Makefile's publish targets and
  `make smoke-test` (through `PUBLISHED_TARGETS_ONLY`) and the Test workflow's local publish. Leaving a target
  undeclared, rather than skipping its publish task, keeps it out of the root artifact's Gradle module metadata too,
  which would otherwise point consumers at an artifact that was never uploaded. Other builds declare every target. A
  target added to `publishedKmpTargets` needs its artifact suffix in the Makefile's `MAVEN_ARTIFACTS` and a target in
  `smoke-test/`. A source-set block for a target that a publishing build leaves out must use
  `matching { it.name == "…" }`, as ktor-client-utils' `nativeTest` does, since the accessor fails when the source set
  doesn't exist. Don't run `updateKotlinAbi` with the property, which would drop the other targets from the dumps.
  `configureKmpTests()` also runs their test tasks in up to eight forks, or in one on GitHub-hosted runners (detected
  through `RUNNER_ENVIRONMENT`), so the timing-sensitive specs don't race other test JVMs for CPU in CI; the JVM
  modules keep Gradle's default of one fork
- `configurePublishing(isKmp)` - Maven publication setup: vanniktech maven-publish with the `KotlinJvm` or `KotlinMultiplatform` platform, POM metadata, and `signAllPublications()` applied **only when a `signingInMemoryKey` is present and not blank**. Signing unconditionally breaks `make publish-local`, which publishes to the local Maven repo with no signatory configured; a `doFirst` guard on every `*MavenCentral*` task fails the build with an explanatory message when the key is missing or blank, so an unsigned Central upload still cannot happen
- `configureDokka()` - per-module Dokka HTML configuration (homepage link and footer), shared with the root `dokka` block
- `configureBom()` - turns `common-utils-bom` into a `java-platform` with a constraint on every other module (and
  on the KMP modules' `-jvm` artifacts), published through the same POM setup; it skips all the Kotlin, lint,
  coverage and docs configuration
- `configureVersions()` - pre-release filtering and the compact report formatter for the ben-manes `dependencyUpdates`
  task, which only the root project applies
- `configurePitest()` - applies `info.solidsoft.pitest` and the Kotest PIT plugin to the modules in
  `mutationModuleNames`, and sets the PIT engine to the catalog's `pitest` version, since the plugin's own default
  lags. `targetTests` is widened to `com.pambrose.*` because some specs live outside `com.pambrose.common`. The
  catalog's `pitest-command-line` library is there only so Dependabot tracks that version: the plugin adds the
  dependency itself
- `configureTestJdk()` - with `-PtestJdk=<version>`, sets every `Test` task's `javaLauncher` to that JDK's
  toolchain, so the JVM tests run 17 bytecode on a newer runtime; without the property it does nothing. It waits for
  `java-base`, which a KMP module applies only after the root's `subprojects` block has run

The `kmpModuleNames` set in the root build script decides which modules build with `kotlin("multiplatform")`; everything else gets `kotlin("jvm")`.

Testing and linting are configured in the root build script itself; the build applies no convention plugins (it
used `com.pambrose.testing` and `com.pambrose.kotlinter` from
[`pambrose-gradle-plugins`](https://github.com/pambrose/pambrose-gradle-plugins) until they were inlined).

- Every module's `Test` tasks run on JUnit Platform with the same test log (`configureTestTasks()`). The JVM modules
  get their test dependencies from `addJvmTestDependencies()`; the KMP modules declare the same ones (and Kotest's
  framework engine and assertions) in their own `build.gradle.kts`. All of them come from the catalog, so every
  module, the `mutationModuleNames` ones included, and the Kotest Gradle plugin test on the catalog's Kotest; bump it
  in the catalog alone.
- Every module, JVM and KMP, applies `org.jmailen.kotlinter` (it is in `sharedPluginIds`), and `configureKotlinter()`
  sets its checkstyle and plain reporters and keeps generated sources under `build/` out of the lint.

Dependency-update reporting uses the `io.github.ben-manes.versions` plugin (the id it publishes under as of 0.57.0;
earlier releases used `com.github.ben-manes.versions`), configured by the inline `configureVersions()`: its
`isNonStable` filter rejects a pre-release candidate only when the current version is stable, so dependencies
intentionally tracked on a pre-release line still surface updates. It recognizes a qualifier after a `.` or `-`
(`-alpha.6`, `.Beta1`) and a Python-style one with no delimiter (Jython's `2.7.5b1`). Only the root project applies
the plugin, so `dependencyUpdates` runs once, there, and merges every module's dependencies (gathered by a
`partialDependencyUpdates` task in each) into one report. That report also covers the plugins in the root `plugins`
block, which sit on the root buildscript classpath, where a module's own task never looks. Keep the plugin off the
modules: applied there, each module would print a report of its own, and none of them would list a plugin. The foojay
resolver in `settings.gradle.kts` is still not checked: only the plugin's settings form covers settings plugins, and a
settings `plugins` block cannot read the version catalog, so look for a newer foojay by hand. The `outputFormatter` in
`configureVersions()` makes `make versions` print only what is behind and what could not be checked, naming the
declaring projects when their versions differ; `make versions-all` passes `--output-formatter=plain` for the plugin's
full report, up-to-date dependencies included.

The full report lists `org.junit.platform:junit-platform-launcher` as "contributed by a plugin into the
'testRuntimeOnly' configuration". No build script declares it: the pitest plugin, applied to the
`mutationModuleNames` modules, adds it from a `withDependencies` hook at the JUnit Platform version already on the
test classpath, which Kotest's runner sets (1.13.4 with Kotest 6.3.0). It follows Kotest, so don't pin it
separately; its 1.14.x/6.x candidates become relevant once Kotest moves.

Detekt is applied directly in the root `build.gradle.kts` via `configureDetekt()`. Since 2.0.0-alpha.7 the plugin
makes two kinds of analysis task: type-resolving ones for each JVM compilation (`detektMain`/`detektTest` on JVM
modules, `detektMainJvm`/`detektTestJvm` on KMP modules, which take in `commonMain`/`commonTest` too) and a
`detekt<SourceSet>SourceSet` task per source set, without type resolution. The aggregate `detekt` task, which `check`
runs, depends on the type-resolving tasks and on the source-set tasks of the source sets they leave out (a KMP module's
js, wasmJs and native ones, found by `jvmCompiledSourceSetNames()`), so each file is analyzed once, with type
resolution wherever a JVM compilation builds it. The aggregate's own source is emptied, since by default it analyzes
`src/main/kotlin` and `src/test/kotlin` again; it reports `NO-SOURCE`. Optional shared config lives at
`config/detekt/detekt.yml` (auto-detected if present). It counts only `\"` and `\\` toward `StringShouldBeRawString`
(`ignoredCharacters`), since a raw string can't hold the tests' CRLF HTTP requests.
There is no baseline, since the code has no findings to suppress: fix a new finding or `@Suppress` it. A shared
baseline file cannot work in this build, because every module's `detektBaseline*` tasks would write the same
path, so there is no `make detekt-baseline` either.

Version catalog in `gradle/libs.versions.toml` manages all dependency versions.

The catalog's `kotlin` version governs the `kotlin-scripting-*` artifacts, `kotlin-reflect` and the Kotlin plugin
ids. It was held at 2.4.10 until `KotlinScript` stopped binding each variable as its own engine binding: the JSR-223
engine turns every binding into a script property typed by the value's runtime class, and 2.4.20 cannot declare one
for a generic Java class such as `ArrayList`. Variables now live in a single non-generic `ScriptVariables` holder,
so `:script-utils-kotlin:test` passes on 2.4.20 and later (most recently 2.5.0). Re-run that suite on every Kotlin
bump all the same.

It also governs the compiler: the Kotlin plugin ids are the only thing that puts `kotlin-gradle-plugin` on the
buildscript classpath (`./gradlew buildEnvironment` shows it). A build plugin that brought a newer one would win,
since the classpath takes the higher version, and would change the compiler, and the resolved JS toolchain npm
versions, without touching the catalog. Check `buildEnvironment` when adding a build plugin: core-utils exports
`kotlin-reflect` as `api`, so a compiler ahead of the catalog would publish a POM pairing its stdlib with an older
reflect.

Dependabot (`.github/dependabot.yml`) opens weekly version-update PRs for the Gradle ecosystem (catalog
libraries and plugins, plus the Gradle wrapper) and for GitHub Actions. Kotlin updates get their own group, since
they move the scripting artifacts, `kotlin-reflect` and the plugin ids together. Its `ignore` rules stop version updates
only: with `target-branch` set, security updates don't read the entry, so one still opens a PR, against `master`, to
retarget. `io.netty:netty-tcnative-boringssl-static` gets no version update at all, because it tracks the version
grpc-java pins for the grpc release in use (see the tcnative note below; bump it by hand alongside grpc). Jackson
(`com.fasterxml.jackson.core` and `.datatype`) gets patch updates only, since it is declared just to raise the versions
Resend and Dropwizard Metrics bring (see the Jackson note below); a new Jackson line, for a fix that exists only there,
is a hand bump. The rest of `io.netty` gets patch updates only for the same reason (see the Netty note below).
`org.jetbrains.kotlinx:kotlinx-datetime` gets patch updates only too, which holds it at 0.8.x. Nothing in this repo
needs its `-0.6.x-compat` line (exposed-utils uses `exposed-jodatime`, and core-utils' API uses `kotlin.time.Instant`),
but core-utils exports kotlinx-datetime as `api`, so consumers inherit it: keep the compat artifacts so a consumer that
also uses a library linked against the deprecated `kotlinx.datetime.Instant` (such as `exposed-kotlin-datetime` 0.61.0)
keeps working. 0.9's compat artifacts no longer do that: 0.9.1 lacks three functions that library calls. The suffix
itself needs no ignore rule, since Dependabot only proposes candidates carrying the same one. Dependabot updates the
wrapper files but not the catalog's `gradle-wrapper` entry that `make upgrade-wrapper` reads, so that entry goes stale
after a Dependabot wrapper bump. Both ecosystems set a 7-day `cooldown`, so a version update is proposed only once its
release is a week old; security updates are not delayed. Keep it at 7 or more: zizmor's `dependabot-cooldown` audit
fails CI below that.

`gradle-wrapper.properties` carries a `distributionSha256Sum`, so the wrapper verifies every distribution it
downloads; `make upgrade-wrapper` fetches the new release's published checksum and passes it to both wrapper runs,
and a wrapper bump from any other route must update it too. `gradlew` and `gradlew.bat` are text in
`.gitattributes` (not `binary`), so changes to them show up in diffs and PR reviews. The workflows pin every
action to a commit SHA with the release in a trailing comment, and every job sets `timeout-minutes`. The repository
requires the pinning (Actions' `sha_pinning_required`, since 2026-12-05), nested actions included, so a workflow that
references an action by tag fails. Its default workflow token is read-only, so a job that writes declares it.
`zizmor.yml` audits the workflows and `dependabot.yml` on every push and pull request, and any finding at the
default persona fails the job. Findings show as annotations rather than going to code scanning, so the job needs
only `contents: read`. The zizmor version comes from the pinned action release, so it moves with Dependabot's bumps
of that action. `actionlint.yml` runs `make actionlint` on the same triggers, for correctness rather than security
(expression types, action inputs, shellcheck over `run:` scripts); the runner image supplies Go and shellcheck. Run
`make zizmor` and `make actionlint` before pushing a workflow change.

`settings.gradle.kts`' `pluginManagement` searches the Gradle Plugin Portal, then Maven Central. The build has no
Gradle dependency verification (`gradle/verification-metadata.xml`): Dependabot cannot update that file, so every
version-update PR would fail until it was regenerated by hand. The wrapper's `distributionSha256Sum`, the SHA-pinned
actions and the yarn lockfiles' integrity hashes cover narrower risks instead.

Every job in `test.yml` that runs Gradle, and `weekly.yml`'s `newer-jdk`, uploads `**/build/reports/` and
`**/build/test-results/` as a `reports-<job>` artifact when it fails, kept 14 days, so a failure can be read in the
HTML reports.

The `test` job stops its Gradle and Kotlin daemons once `build` has passed. They hold about 13.5 GB of a hosted
runner's 16 GB by then (the Gradle daemon's `-Xmx8g`, which the Kotlin daemon inherits), and when the publish step
reused them, its Dokka workers ran the runner out of memory and swap, which ends the job with "The runner has
received a shutdown signal" or "lost communication with the server" and no error from the build. Pull requests
skip that Dokka run, so only pushes to `develop` and `master` (and a run started by hand) failed this way.

Only runs on `develop` save CI caches; the comment above `test.yml`'s jobs says why. Give a new job that uses
setup-gradle the same `cache-read-only` line, since the default saves from `master` instead; a job with no cache of its
own on `develop` restores another job's. The build cache is among them, so a pull request's build takes the results of
tasks whose inputs it doesn't change, tests included, from `develop`'s last run. Runs on `master`, and pull requests
into it, start with no cache. `gh cache list` shows what there is.

The Codecov upload has a job of its own, `codecov` in `test.yml`. It authenticates with a GitHub OIDC token
(`use_oidc: true`), so no Codecov secret is stored. Only that job holds `id-token: write`, so the permission never
reaches a job that runs the build, which compiles Dependabot-proposed versions. A pull request from a fork gets no
OIDC token, and the action uploads its report tokenless instead. `test` saves the aggregated
`build/reports/kover/report.xml` as the `kover-report` artifact (7 days); `codecov` checks out the repository without running anything from it (the
uploader's file list maps the report's package paths to files), downloads the report and uploads that one file
(`disable_search: true`, `plugins: noop`). It is not in `RELEASE_REQUIRED_JOBS`, since a failed upload doesn't fail
it (`fail_ci_if_error: false`) and `test` enforces the coverage floors; a failed `codecov` job still blocks
`release-check`, like any failed check on HEAD.

`dependencies.yml` gives GitHub the resolved dependency graph. GitHub's own graph reads only the catalog and the
build scripts, so without it Dependabot sees none of the transitive dependencies (Netty, Jackson, protobuf, ...)
that consumers inherit. It runs on pushes to `develop` and `master` and on pull requests, in three jobs:
- `dependency-graph` runs `gradle/actions/dependency-submission` with `generate-and-upload`: it resolves every
  configuration of every project, build plugins and test classpaths included, and saves the graph as an artifact.
  It runs the checkout's build scripts, so it gets only `contents: read`.
- `submit` downloads that artifact and submits it (`download-and-submit`), the only job with `contents: write`, and
  runs nothing from the checkout. A pull request from a fork can never get a write token, so it is skipped there.
  This replaces the action's documented `workflow_run` pair, a trigger zizmor's `dangerous-triggers` audit flags.
- `review` (pull requests only) runs `dependency-review-action`, which fails the pull request if it adds a
  dependency with a known vulnerability. The Gradle graph gives no dependency a scope, which the action reads as
  `runtime`; `fail-on-scopes` lists `unknown` too, so the check cannot quietly pass if GitHub ever reports them as
  that. For a fork's pull request it falls back to the declared dependencies. It is a required check on `develop`
  and `master`, with `test` and GitGuardian, so renaming the job means updating both branches' protection.

The graph covers every configuration, the build classpath and tools' worker classpaths included, so a vulnerable
dependency of a build plugin or tool raises an alert like a published one. Where the newest release of the plugin or
tool still brings one, the root build script raises it to a catalog version, and each raise names the advisory and
when to drop it, which is once the tool brings the catalog's version or later: a version that only fixes the advisory
named may have newer ones, as OpenTelemetry 1.67.0 and lz4 1.11.4 did.
- The `buildscript` block constrains the build classpath: FreeMarker (Kover 0.9.11's HTML reporter brings 2.3.32,
  GHSA-27j2-h3m2-8237, critical) and Jackson's `jackson-core` and `jackson-databind` (Dokka 2.3.1's plugin brings
  2.22.4, the last of its line, whose four CVEs are fixed in 2.23.1 and, on the 2.21 line, in 2.21.10). Jackson's
  module metadata aligns its other modules to those two through `jackson-bom`, which is published only as a POM.
  Gradle reads such a BOM as a platform just in a project with the `jvm-ecosystem` plugin, so the root project, which
  has no Kotlin or Java plugin, applies that one itself; without it, the root's Dokka classpaths would mix two Jackson
  versions.
- `toolConstraints`, applied to the root and every module by `raiseToolDependencies()`, constrains the declarable
  configuration that a tool's worker-classpath resolver extends: the KMP modules' `swiftExportClasspath` (Kotlin
  2.5.0's Swift export worker, which no module runs, brings OpenTelemetry 1.41.0) and every module's `detekt` and
  `ktlint` (detekt 2.0.0-alpha.8 and kotlinter 6.0.0's ktlint 2.0.0 run on Kotlin 2.5.0's Analysis API, which brings
  Guava 33.3.1-jre and OpenTelemetry 1.41.0 too), and Dokka's `dokkaHtmlGeneratorRuntime` and
  `dokkaHtmlPublicationPlugin` (Jackson again). A new entry needs a key that the tool's plugin creates as a
  declarable configuration; `:<module>:resolvableConfigurations` shows what a resolver extends.
- `toolSubstitutions`, applied the same way, replaces a module that has no fixed release under its own coordinates
  with a catalog library: the Analysis API's `org.lz4:lz4-java` 1.7.1 becomes `at.yawk.lz4:lz4-java`, where the
  project moved (org.lz4's last release, 1.8.1, only relocates there). A constraint can't do it, since no org.lz4
  version is free of the advisories. The replacement is constrained too, for an Analysis API that asks for it by name.

The submitted graph puts every configuration of the build in one manifest, which GitHub names `settings.gradle.kts`,
so that is the file an alert or the review names whichever project resolved the package; `./gradlew
buildEnvironment` and `:<module>:dependencies` show where it comes from (run each project's report on its own: with
`org.gradle.parallel` the combined report interleaves). The review also names only some of the vulnerable versions
it finds on a run, and a different set each time, so check a whole graph against GitHub's advisory database
(`gh api -X GET /advisories -f ecosystem=maven -f affects=<group:artifact@version,...>`, which takes many packages
per call) rather than fixing what one run shows.

That database can lack an advisory that a project has published only in its own repository, and then nothing above
reports it: on 2026-12-28 it had none of the four that Jackson published for 2.22.4, nor any of the 37 in Netty's
repository that cover the 4.2.17.Final grpc-utils 6.1.0 brings. `make advisories` reads those repositories too. It runs
the `advisories` task of the `com.pambrose.advisories` plugin (the `pambrose-gradle-plugins` repo), applied to the root
project, which checks what every module's JVM consumers get at runtime. The root build script's `advisories` block adds
the versions in `toolConstraints`, `toolSubstitutions` and the `buildscript` block. The plugin has the list of which
repository publishes each library's advisories, and a library that isn't in it fails the check: add a
`repository("group:name", "owner/repository")` line to the block. Maintainers type an advisory's version range by hand,
so one the plugin can't read counts as a match unless the shipped version is at or above the patched one. For a match
that doesn't apply, add `ignore("GHSA-...", "the reason")`. A low or medium advisory with no fixed version is listed and
doesn't fail. A dependency that fails to resolve fails the check too.

The check has two limits. The versions are the ones Gradle resolves, while a Maven consumer can get an older version of
a library that no module declares: `smoke-test/build/maven-projects/<module>/classpath.txt` shows those after
`make smoke-test`. And it leaves out npm packages. The js artifacts bring their consumers Ktor's `ws` and
kotlinx-datetime's `@js-joda/core`, both at an exact version. Don't declare a newer one with `npm(...)`: the Kotlin plugin
fails a consumer's build when two exact versions of a package differ, so only the consumer can raise one, with a yarn
resolution (`ktor-client-utils/README.md` shows how for `ws`). The `yarnResolutions` pins only run this build's own tests,
and new `glob` and `minimatch` advisories come out most weeks, so Dependabot's alerts on `kotlin-js-store/` cover them.

`make release` runs it on the release commit, and `weekly.yml`'s `advisories` job on `master`, so an advisory published
since the last release shows up between releases. That job then fails every week until a release carries the fix, or the
`ignore` line, to `master`. No pull request runs it, since a newly published advisory would fail unrelated ones.

On the first pull request after the workflow arrived, master had no snapshot, so the review counted every resolved
package as added and waited out its 5-minute `retry-on-snapshot-warnings-timeout`; once a branch's pushes submit, a
pull request into it is compared against its base's snapshot. `make release-check` compares `master`'s snapshot with
the release commit's the same way.

`weekly.yml` runs on Mondays at 06:53 UTC and by hand. `newer-jdk` runs the JVM tests on JDK 21 and 25 through
`-PtestJdk` (setup-java installs the JDK alongside 17, and setup-gradle makes it visible to Gradle's toolchain
lookup), `advisories` runs `make advisories` (see the Dependencies workflow notes above), and `mutation` runs
`./gradlew pitest` and uploads the reports, which no score threshold fails.
`test.yml` also runs on Mondays (06:41 UTC), so a runner image change that breaks the build shows up between pull
requests. A scheduled run tests `master`, the last release, and leaves its checks on `master`'s HEAD, so if one
fails, `make release-check` refuses to release that commit (a hotfix, or a `develop` with nothing new) until a rerun
passes. Run either by hand from the Actions tab to check `develop`. `RELEASE_REQUIRED_JOBS` lists `test.yml`'s `test`,
`native-apple` and `native-windows`, and none of `weekly.yml`'s jobs.

#### Published-artifact smoke test

`smoke-test/` is a separate Gradle build, not included in `settings.gradle.kts`, that consumes the artifacts the
`test` job publishes to the local Maven repository (`make smoke-test` publishes them to `build/ci-m2` and passes
the same `-Dmaven.repo.local`). It resolves the KMP modules through their Gradle module metadata and the JVM
modules, versionless, through the BOM, and compiles for jvm and js (the published targets: both publish with
`-PpublishedTargetsOnly`). The ABI dumps check declarations; this checks the POMs and module metadata that ship them.
- Each module also runs on its own, on the runtime classpath of a consumer that depends on nothing else from this
  repository, so another module can't cover for a dependency it leaves out. `runGradle-<module>` runs it on the
  classpath Gradle resolves from the module metadata, and `runMaven-<module>` on the one Maven resolves from the POM.
  `compareMaven-<module>` fails when Maven gives a library that the modules declare another version than Gradle does, as
  it would for one raised by a Gradle constraint. The code they run is the module's object in
  `smoke-test/src/jvmMain/kotlin/smoke/ModuleSmoke.kt`. It must call something that needs the module's libraries, since
  loading a class doesn't link them: core-utils 6.1.0 passed the old load-a-class check without the SLF4J that its
  logging needs. A module that brings kotlin-logging or SLF4J without SLF4J 2.x fails before its object runs. Each run
  has two minutes.
- `resolveWithMaven` runs Maven itself, once for all the modules, because Gradle resolves a version conflict to the
  highest version where Maven takes the nearest declaration. The build downloads the Maven release and the dependency
  plugin that the catalog names (`maven`, `mavenDependencyPlugin`), so nothing needs installing, and ignores the user's
  `settings.xml`. Maven reads the published artifacts from the local repository (`maven.repo.local.tail`) and keeps its
  own downloads, about 200 MB, in `smoke-test/build/maven-repository`. The classpaths it gives are in
  `smoke-test/build/maven-projects/<module>/classpath.txt`, the place to look when raising a transitive dependency.
- It reads the version from `gradle.properties`, the modules from `settings.gradle.kts` and `kmpModuleNames`, and
  Kotlin from the catalog, so a new module is resolved without an edit, and `smokeTest` fails until `ModuleSmoke.kt` has
  an object for it.
- `exclusiveContent` lets only the local repository serve `com.pambrose.common-utils`. Until the version is bumped,
  `gradle.properties` names a release that is on Maven Central, and without the filter a missing local artifact
  would quietly come from there. `resolveWithMaven` gives Maven the same rule as a groupId filter for `central`.
- Its `settings.gradle.kts` repeats the root's foojay resolver version; bump both together.

CodeScene (project 7520 on codescene.io, whose badge the README shows) reviews every pull request through its
`CodeScene Access` GitHub App, so no workflow runs it. Its PR integration uses the Bare Minimum profile: the check
fails when a change lowers a hotspot's Code Health, adds new code that is not healthy, or breaks a critical Code
Health rule. CodeScene comments only on a pull request that fails a gate or that it rates as higher risk, and posts
its findings as a PR review. The profile lives in the project's configuration on codescene.io, not in the repository,
and the check is not required on `develop` or `master`. A finding can be suppressed from the results page that the
check links to.

Codacy (`gh/pambrose/common-utils` on app.codacy.com) analyzes master and every pull request, as the
`Codacy Static Code Analysis` check, which is not required on either branch. Its GitHub App posts the check, but the
repository's `api.codacy.com` webhook (push and pull request events) is what triggers it, so keep that webhook: while
it was deleted, from 2026-12-18 to 2026-12-20, no pull request got the check. Its tool settings live on
codacy.io, not in the repository. Its detekt reads `config/detekt/detekt.yml` (the tool's configuration-file
setting), so it reports what the local detekt tasks do, with one difference: it also analyzes the Gradle build
scripts, which they skip, so a function in a `*.gradle.kts` file has to stay under the same 60-line `LongMethod`
limit. That detekt predates detekt 2's rule renames (its pattern list still has `CommentOverPrivateFunction`, detekt
2's `DocumentationOverPrivateFunction`), so a rule configured under a name only detekt 2 knows may not take effect
there. Stylelint checks the CSS, such as email-utils' `css/email.css`, with Codacy's own pattern set, which wants one
declaration per line in a rule that has several.

`cleanup.yml` runs every Monday at 07:23 UTC and deletes workflow runs older than 90 days, always keeping the 10
newest of each workflow that still exists. A workflow whose file was removed keeps none, since no new run would ever
push its last ones out; the job learns which workflows exist from the workflows listing. GitHub expires a run's logs after the repository's 90-day retention (the maximum), but it
never deletes the run record, so the cutoff matches the retention: a deleted run never takes logs that would still
exist. Caches and artifacts are left alone, because GitHub already evicts caches unused for 7 days and artifacts
expire on their own, each after the retention its upload sets. Run it by hand from the Actions tab with `dry-run` checked to list the runs it would delete.
Deleting a run also drops its check results from old commits and pull requests.

`netty-tcnative-boringssl-static`'s main jar holds no native code: its POM pulls the per-platform jars in as
classifier dependencies on itself, which Gradle drops. `grpc-utils/build.gradle.kts` therefore lists the classifier
jars explicitly, and `OpenSslTests` fails if OpenSSL does not load. When a tcnative bump changes the classifiers its
POM lists, update that list to match. The catalog deliberately runs tcnative ahead of grpc's pin (2.0.87.Final
against the 2.0.81.Final that grpc 1.86.0 still names), so don't move it back to match; a later grpc bump is the
time to bring the two together again.

No module uses Netty itself either, beyond the TLS types in grpc-netty's API, but grpc-utils declares it: grpc 1.86.0
brings 4.2.17.Final, which advisories in Netty's own repository cover, one of them critical. The catalog's `netty`
raises it through the three Netty modules grpc-netty's POM declares, in the same scopes, and those bring every
other Netty module at their own version. Check that list when grpc changes, stay on the Netty line grpc is built
against, and drop the declarations once grpc brings the catalog's version or later. grpc-utils raises the Guava that
grpc-stub brings the same way.

kotlin-logging logs through SLF4J but doesn't declare it, so a module that logs declares `slf4j-api` `runtimeOnly`,
unless core-utils or guava-utils brings it. Without it, the first logger a consumer's code reaches fails with
`NoClassDefFoundError`. Don't leave it to another library either: Jedis and Dropwizard Metrics bring 1.7.36, which finds
no 2.x provider and so discards every log line. That is why dropwizard-utils declares it without logging anything itself:
Maven can give an application the nearest version for all of its logging. Logback, which every module's tests use, hides
both from them, so the smoke test, which doesn't have it, checks for both.

recaptcha-utils declares `kotlinx-serialization-json-io` `runtimeOnly`, though it doesn't use it, to keep it at the
version of `kotlinx-serialization-json`: Ktor's JSON converter brings an older one, which Maven would keep, and the two
don't work together. email-utils declares the OkHttp that Resend uses, to turn off its redirects. Keep the catalog's
`okhttp` at the version Resend brings or later: Maven gives consumers the declared version, even an older one. On a minor
or major OkHttp bump, check that the new one still has every OkHttp member that `resend-java` calls (`javap -c` lists
them), since the tests send only one kind of request.

No module uses Jackson itself, but email-utils and service-utils declare it: Resend brings 2.21.6 and Dropwizard
Metrics' `metrics-json` 2.12.7, both with `jackson-core` and `jackson-databind` advisories, and consumers get them at
runtime. The catalog's `jackson` (and `jacksonAnnotations`, which has carried only the minor version since 2.20; keep
it at `jackson`'s minor) raises them. They are direct dependencies rather than a `jackson-bom` platform because a BOM
imported in a published POM does not reach a Maven 3 consumer's transitive dependencies, while a direct one wins as
the nearer. Maven does not align Jackson's modules the way Gradle does from Jackson's module metadata, so email-utils
lists every Jackson module Resend uses; check that list when Resend changes. service-utils also uses
`jackson-datatype-jdk8`, since Jackson from 2.16 refuses to write an `Optional` without it, and a health check's details
can hold one, which the 2.12.7 that Metrics brings wrote. Once Resend and Metrics bring the catalog's version or later,
the declarations can go. email-utils raises Resend's JSON-java (`org.json:json` 20250517, GHSA-ghc9-756g-vrcv) to the catalog's `orgJson` the same way. A
build-only tool's vulnerable dependencies are raised separately, Dokka's Jackson to the same catalog version, so rerun
`./gradlew :dokkaGenerate` on a Jackson bump; see the Dependencies workflow notes.

### Experimental Kotlin Features

These opt-ins are enabled project-wide:

- `kotlin.contracts.ExperimentalContracts`
- `kotlinx.coroutines.ExperimentalCoroutinesApi`
- `kotlin.time.ExperimentalTime`
- `kotlin.concurrent.atomics.ExperimentalAtomicApi`
- `kotlinx.serialization.ExperimentalSerializationApi`

The three stdlib markers are applied to every source set. The two library markers (`libraryOptIns` in the root
build script, keyed to the jar that declares each one) are applied on the KMP modules unconditionally, but on the
JVM modules only to a `KotlinCompile` task whose classpath holds that jar, since the compiler warns about an
opt-in whose marker it cannot resolve. A new library-declared marker belongs in `libraryOptIns`, not
`stdlibOptIns`.

Additionally, the experimental `-Xcollection-literals` compiler flag is enabled on every compilation
(JVM and KMP, main and test) so `[...]` collection-literal syntax can be used in place of `listOf(...)` /
`mutableListOf(...)`. It does not reach the Gradle build scripts (`*.gradle.kts`), which must keep using
`listOf(...)`. The flag is experimental in Kotlin 2.4 and may need revisiting on a future Kotlin
upgrade (if the syntax changes or the feature stabilizes and the flag can be dropped).

The `-Xreturn-value-checker=check` flag is applied to **production compilations only** — `compileKotlin` on
the JVM modules, and each target's `main` compilation on the KMP ones — so discarding a non-Unit result is
reported as a warning. Test sources are excluded deliberately: Kotest's assertion DSL returns its receiver
and tests discard it, which would yield nothing but false positives. Since Kotlin 2.5 the checker is on by
default, so leaving the flag off is not enough: `compileTestKotlin` and each KMP target's `test` compilation pass
`-Xreturn-value-checker=disable`. The KMP metadata compilations of shared main source sets pass neither and get
the default, which is on. When a result really is meant to be ignored, consume it with `val _ = ...` rather than
turning the flag off.

Atomics come from `kotlin.concurrent.atomics` (`AtomicInt`, `AtomicLong`, `AtomicBoolean`,
`AtomicReference`) everywhere — `src` and `test`, JVM-only modules included. Use the
`load()`/`store()`/`compareAndSet()`/`incrementAndFetch()` idiom rather than the Java
`get()`/`set()`/`incrementAndGet()` names, and note that `AtomicReference` has no no-arg constructor
(pass an explicit `null`). Do not reintroduce `java.util.concurrent.atomic` imports; on the JVM the Kotlin
types are typealiases to the Java ones, so there is nothing to gain from the Java API.

### Kotlin Multiplatform Notes

- `kotlin-js-store/` holds the Node/Yarn lockfiles for the JS and wasmJs toolchains; commit changes to it
  (run `./gradlew kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock` when JS dependencies change).
- Vulnerable transitive npm packages are pinned through the `yarnResolutions` map in the root build script,
  which feeds `YarnRootExtension.resolution(...)`. That map is the only fix for a Dependabot alert on
  `kotlin-js-store/`: Dependabot raises the alert but its security-update job aborts with
  "`/kotlin-js-store/wasm/package.json` not found", since those directories hold lockfiles only, so no fix PR
  ever arrives. Gotchas when changing it:
  - The map is **not** a tracked input to `rootPackageJson`, so that task stays `UP-TO-DATE` and reuses a
    stale `build/js/package.json`. The upgrade tasks then re-resolve against the *old* resolutions and report
    `BUILD SUCCESSFUL` while changing nothing. Always `rm -f build/js/package.json build/wasm/package.json`
    first, then run the two upgrade tasks, then confirm the new pin actually landed — check the `resolutions`
    block of the regenerated `build/js/package.json` and diff `kotlin-js-store/`. An empty lockfile diff
    means the pin did not take, not that nothing needed fixing.
  - A resolution only rewrites the lockfile when it changes the resolved version. yarn v1 will not re-resolve
    an entry that still satisfies its range, so bumping a package already inside its requested range (the
    usual shape of a CVE fix) requires the explicit pin — `kotlinUpgradeYarnLock` alone will not do it.
  - The map is shared by both toolchains, so a pin for a package only one of them uses still adds a bare
    pin-only entry (plus its transitives) to the other's lockfile. `diff`, `serialize-javascript`, `js-yaml`,
    `glob` and `minimatch` (with `brace-expansion` and glob's other transitives) are all pin-only entries in
    `kotlin-js-store/wasm/yarn.lock` — their presence there does not mean the wasm toolchain actually pulls them
    in.
  - A pin can cross a major version when the requested line has no fixed release, as `glob` (15.x for mocha's
    ^10) and `minimatch` (11.x for its ^9) do. Check that the package asking for it uses only APIs the new major
    still exports, and since a passing `jsNodeTest` may never reach that code (Gradle hands mocha exact file
    paths), call those APIs directly against `build/js/node_modules`. A pin also covers every copy of the
    package, so drop or move an older pin whose only dependent the new one replaces: `brace-expansion` was pinned
    to 2.1.7 for minimatch 9, and left in place it would give minimatch 11, which asks for 5.x, an API
    without the `expand` export it calls.
- Verify JS/wasm toolchain changes with `./gradlew jsNodeTest --rerun wasmJsNodeTest --rerun`; without
  `--rerun` these tasks report `UP-TO-DATE` and verify nothing.
- `settings.gradle.kts` uses `FAIL_ON_PROJECT_REPOS` repositories mode with ivy repositories for the Node.js,
  Yarn, and Binaryen distributions; the root build script unsets every toolchain env spec's `downloadBaseUrl`
  (root and per-subproject) so the Kotlin plugin never registers project-level repositories.
- The mixed common/JVM files (`StringExtensions`, `MiscExtensions`, `MiscFuncs` in core-utils) are split across
  `commonMain` and `jvmMain` using `@file:JvmName` + `@file:JvmMultifileClass` so the compiled JVM facade classes
  (and therefore the published JVM ABI) are unchanged.
- core-utils' `jsMain`, `wasmJsMain` and `nativeMain` hold only the `actual`s of `internal expect` declarations that
  let `commonMain` code allow for a platform difference, such as `regexHasAtomicGroups`: JavaScript's `RegExp` has no
  atomic groups, while Wasm shares Native's regex engine, which does. Keep such declarations `internal`, so they stay
  out of the ABI dumps.
- watchOS/tvOS simulator test tasks are disabled (host Xcode lacks those simulator runtimes); Apple coverage
  comes from macOS and iOS simulator test tasks.
- Put specs for `commonMain` code in `commonTest`, so they run on every platform, not only in `jvmTest`. The
  platforms really do differ in places (JS prints `1.0` as `1`, parses numbers with unary `+`, and its
  `substring` clamps bad indices instead of throwing). core-utils' `commonTest` has a `testPlatform` value
  (`expect` in `TestPlatform.kt`, `actual` in `jvmTest`, `jsTest`, `wasmJsTest` and `nativeTest`) for pinning
  such results per platform. When a spec moves, the JVM-only remainder keeps the `…JvmTests` name, because a
  class name cannot appear in both `commonTest` and `jvmTest`.
- CI (`.github/workflows/test.yml`) runs the native tests on three hosts. The `test` job (ubuntu) runs
  `linuxX64Test` through `build`. `native-apple` (macos-latest) runs `macosArm64Test iosSimulatorArm64Test`.
  `native-windows` runs `mingwX64Test`. `iosX64Test` is skipped on arm64 hosts, and `linuxArm64` has no test
  task at all.
- core-utils bundles no IANA time-zone database: `DateUtils` resolves only `TimeZone.currentSystemDefault()`
  and UTC, so named zones (which need the `@js-joda/timezone` npm package on JS/wasm) stay a consumer
  concern. Keep new common code zone-neutral to preserve this — a hardcoded named zone would force the tz
  database into every JS/wasmJs consumer.

### Testing Notes

- A spec's `init` only calls `private fun <topic>Tests()` functions, each registering one group of related tests
  and staying under detekt's 60-line `LongMethod` limit. CodeScene counts a whole `init` as one method and reports
  it as a Large Method once it passes about 70 lines of code. Add a test to the group it belongs with, and start a
  new group when that one would pass the limit. Kotest runs a `StringSpec`'s tests in registration order, so tests
  that share mutable state keep their original order across groups.
- All tests are hermetic: no network, no external services. gRPC tests use the in-process transport and
  committed self-signed PEM fixtures (`grpc-utils/src/test/resources/tls/`); Exposed tests use in-memory H2;
  Redis tests mock Jedis with MockK; `blockingGet` tests run against a loopback JDK `HttpServer`.
- `RecaptchaService.httpClient` is `internal` (not private) as a test seam: module tests swap in a
  MockEngine-backed client to fake Google's siteverify endpoint, restoring the original in a `finally`. It is `null`
  until the first verification builds the client, so an app with reCAPTCHA disabled opens no CIO selector.
- ktor-client-utils declares no client engine, so its client-creating `commonTest` specs rely on one supplied
  by the test source sets: CIO is a `jvmTest` and `nativeTest` dependency, and js/wasmJs fall back to the Js
  engine bundled in ktor-client-core. Kotlin/Native has no such fallback, so dropping CIO from `nativeTest`
  makes those specs fail there with "Failed to find HTTP client engine implementation".
- service-utils tests configure admin and metrics servers with port 0 and read the port the OS chose from
  the `internal` `boundPort` test seam on `MetricsService`, `ServletService` and `KtorServletService`.
  Don't pick a free port by opening and closing a `ServerSocket(0)`: another test JVM
  (`org.gradle.parallel=true`) can take it before the server binds. `boundPort` is set when the server
  starts and keeps its value after it stops, so a test can check the port was released.
- Any server those tests send requests to binds to `127.0.0.1` (`LOOPBACK` in `ServiceTestSupport.kt`),
  never to every interface. On macOS, `SO_REUSEADDR` lets another app (seen with a local desktop app) bind
  `127.0.0.1` to the same port as a wildcard listener. That more specific listener then takes the test's
  loopback connections, which fail with `HTTP/1.1 header parser received no bytes`. For the same reason, a
  socket that holds a port or checks that one is free (`occupiedLoopbackPort()`, `shouldBeReleased()`) must
  bind the same address as the server.
- Since 6.0.0 an admin or metrics server whose `host` is `null` binds 127.0.0.1 (`DEFAULT_HOST` in
  `BindAddress.kt`). A test that needs every interface sets `host = "0.0.0.0"` and sends that server no requests.
  Filters on the Ktor admin server come from `ServletFilters.kt`, which wraps each servlet, not from
  ktor-server-utils. The Jetty servers start through `startOrStop()`, because Jetty doesn't stop what it started when
  `Server.start()` fails.
- Guava's `awaitTerminated()`, which `stopSync()` and `close()` wait on, returns as soon as a service is TERMINATED,
  and its thread calls the listeners only after that, so the service's "Terminated" line can come after the call
  returns. `GenericServiceTests`' `capturingServiceLogs` records every service in the package, and the lifecycle tests
  check its exact lines, so a test that stops a service just before them uses `whileRunning` or
  `stopAndAwaitListeners()` (`ServiceTestSupport.kt`), which return once the listeners have run.
- ktor-server-utils' `HerokuHttpsRedirect` specs share `helloApp`, `rawRedirect` and `location` from
  `HerokuHttpsRedirectTestSupport.kt`. `ktor-server-forwarded-header` is a test-only dependency, there to test how
  `XForwardedHeaders`/`ForwardedHeaders` change the request host.
- grpc-utils' `GrpcTransportSecurityTests` temporarily sets the `javax.net.ssl.trustStore*` system properties so the
  committed test certificate becomes the JVM default trust store (the JDK rereads them each time a trust manager is
  initialized), and restores them afterwards, which relies on the module's specs not running concurrently in one JVM.
  `GrpcDsl.channel`'s `tlsContext` defaults to `null`, which means TLS with the JVM default trust store, so
  `PLAINTEXT_CONTEXT` (equal to any `TlsContext` without an `SslContext`) always means plaintext.
- `ResendWebhookVerificationTests` signs deliveries with the Svix scheme itself (`v1,` and the Base64 HMAC-SHA256 of
  `id.timestamp.body`, keyed by the Base64 part of `whsec_…`); if a resend-java bump changes `Webhooks.verify`, update
  that helper. `RecaptchaConfig`'s `recaptchaExpectedHostnames`, `recaptchaMinScore` and `recaptchaExpectedAction`
  have default bodies, so a strict `mockk<RecaptchaConfig>` used with `validateRecaptcha` must stub them.
- script-utils-java's `ClosingJavaScriptEngine` copies java-scriptengine 2.0.0's `compile` (to close the file
  manager it never closes) and calls `JavaCompiledScript`'s package-private constructor by reflection. On a
  java-scriptengine bump, compare it with upstream's `compile`, rerun `ClosingJavaScriptEngineTests` and
  `JavaScriptFileDescriptorTests`, and drop the subclass once upstream closes the file manager. Timed-evaluation tests
  use scripts that sleep for a very long time, so a timeout that doesn't work fails a time bound; never use a busy
  loop, which ignores interrupts and spins until the test JVM exits.
- `script-utils-kotlin` runs the Kotlin compiler **in-process** (the JSR-223 engine compiles every
  snippet), so its test task sets `maxHeapSize = "2g"` in the module's own `build.gradle.kts`; nothing
  else sets a test heap, so every other module uses Gradle's 512m default. Leave that setting in place.
  When that worker runs short of heap the failure does not look like an OOM — it surfaces as
  `IllegalStateException: Could not read file: ...kotlin-stdlib-<ver>.jar!/...class` wrapped in a
  `FileAnalysisException`, with the `OutOfMemoryError` several `Caused by` levels down. Note also that
  `maxHeapSize` is not part of Gradle's build-cache key, so a cached result can be served straight
  across a heap change; use `--rerun-tasks` when verifying anything heap-related.
- The same module's build script excludes `org.jetbrains.kotlin.*` from Kover's instrumentation. Kover's agent
  instruments every class the test JVM loads (its only default excludes are `android.*`, `com.android.*` and
  `jdk.internal.*`) and adds a synthetic coverage field to each. Since Kotlin 2.5.0 the compiler's `PsiTokenUtils`
  initializer reads every field of `KtNodeTypes` reflectively as an `IElementType`, so an instrumented compiler fails
  every snippet with `ClassCastException: [Z cannot be cast to ...IElementType` (inside an
  `ExceptionInInitializerError`). Keep the exclusion; it costs no reported coverage.

### Coverage

Kover verification rules live in the root `build.gradle.kts`:

- **Project-wide rule:** 90% line and 80% branch across the aggregated report.
- **Per-package rule:** 90% line in every package.

They are floors, not targets, and this is the one place the current figures are kept (the root build script and
`codecov.yml` point here). As of 6.2.0 the project sits at 99.1% line and 94.3% branch, and the weakest package
by line coverage is `script` at 97.9%.

- **Why a per-package rule:** without it, any module smaller than about 200 lines (all but core-utils,
  service-utils, ktor-server-utils and guava-utils) could lose all its coverage without failing the aggregate.
- **Why no per-package branch floor:** `response` has only four branches, two of them compiler-generated and
  unreachable, so it sits at 50%.
- Raise any floor only after lifting the weakest packages, or the next unrelated PR goes red.
- Packages span modules (`com.pambrose.common.dsl` lives in seven), so the per-package rule is not a
  per-module guarantee.

`koverVerify` runs as part of `check`, so `./gradlew build` and CI enforce the floors. `make build` passes
`-x koverVerify` on purpose: that target is documented as building without tests, and `koverVerify` depends on
the instrumented test tasks.

Tables, both sorted weakest branch coverage first:

- `make coverage-packages`: line and branch coverage per package.
- `make coverage-modules`: the same per module. It maps each report source file back to its module.

`docs/TEST_COVERAGE_REVIEW_2026-09-16.md` tracked the known test gaps (`TC-001`…`TC-083`); all 83 were fixed
before the 4.1.0 release (#187–#199). If a later review adds items, update its tracker as they are fixed, as with
the code review doc.

Codecov (`codecov.yml`):

- It gets the same aggregated Kover XML report, uploaded by `test.yml`'s `codecov` job.
- Its patch target is 90%.
- It defines one component per module, so its `component_management` list must be kept in step with
  `settings.gradle.kts` when a module is added or removed.

### Package Structure

All modules use: `com.pambrose.common.*`

### Version Management

- Project version and group live in `gradle.properties`; override the version at publish time with
  `-PoverrideVersion=...` (used by the Makefile snapshot/publish targets).
- Versioning policy (the practice since 4.0.0): a minor release stays binary compatible, but may carry
  source-breaking changes, such as a return type becoming nullable or a narrower exception type, each listed
  under "Changed" in the CHANGELOG. A signature is not removed or changed in the ABI dump without a major
  release: keep the old one as a `@Deprecated(level = DeprecationLevel.HIDDEN)` overload. A new property on a
  public data class changes both its constructor and its generated `copy`, so keep a hidden overload of each (Kotlin
  allows an explicit `copy` with other parameters), give it the old defaults so its `$default` bridge survives, and
  add the property last so `componentN` keeps its meaning; test the old signatures by reflection. A `HIDDEN`
  deprecation compiles the declaration as synthetic, which changes its dump line; when the line must stay as it is,
  as for a narrower return type, keep the old body as a `@PublishedApi internal` function with the old `@JvmName`
  and mark the new Kotlin-facing one `@JvmSynthetic`. 6.0.0 removed every such shim, so the 5.5.0 tag has the
  last examples (`MetricsConfig` and `MetricsConfigTests`, `GrpcDsl.server`, `genericServiceListener`). A major
  release removes them, and delivers whatever the deprecations announced for it. A
  declaration that could never be called successfully (for example one that always threw) may be dropped in a
  minor release, with a CHANGELOG note. One deliberate exception: the 5.1.1 patch release dropped
  `DateUtils.toCreated`, which only Canvas Cache used, and the inline two-receiver `with(a, b)`; it is not a precedent
  for removing signatures outside a major release.
