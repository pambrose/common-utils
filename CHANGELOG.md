# Changelog

All notable changes to Common Utils are documented in this file.

## [Unreleased]

### Dependency changes

- email-utils raises the OkHttp that `resend-java` 4.36.0 brings from 5.4.0 to 5.5.1. It rejects eight compromised eMudhra
  intermediate certificates, its hostname verifier rejects hosts that fail IP canonicalization, and timeouts apply while
  an HTTP/1 request body is flushed ([change log](https://github.com/square/okhttp/blob/master/CHANGELOG.md)). Every OkHttp
  member that `resend-java` calls is still there.
- Build only: OpenTelemetry 1.69.0 → 1.69.1, which the root build script gives detekt, ktlint and the Swift export
  worker, KSP 2.3.15 → 2.3.16, and PIT 1.30.2 → 1.31.1, which needs Java 17 to run
- Build only: two npm packages that the JS and wasm test toolchains use, pinned through `yarnResolutions`. `glob`
  14.0.6 → 15.0.20 closes eight Dependabot alerts, two each for GHSA-ph72-6qx5-m2gq, GHSA-c2rc-mfgr-7g6v,
  GHSA-hp5p-9wvv-f553 and GHSA-w4g8-mp59-hhc3 (medium and low), and fixes GHSA-c239-qjhw-c3qg (low). `minimatch`
  11.0.25 → 11.0.31 fixes GHSA-j45f-28x4-x885 (low). Both were taken two days after their release, inside the usual 7-day
  cooldown. `lru-cache` and `minipass`, which only `glob`'s dependencies used, leave the lockfiles.
- `codecov/codecov-action` 7.1.1 → 7.2.0 (CI)

## [6.2.0] - 2026-12-31

This minor release raises vulnerable libraries that consumers inherit, among them Netty and Jackson, and fixes log
output that some applications lost. It is binary compatible with 6.1.0: the only change to the public API is a new
`Route.servlet` overload. An application that still logs through an SLF4J 1.7 binding has to move to a provider for
SLF4J 2 (see Changed).

### Security

- grpc-utils raises the Netty its consumers get from the 4.2.17.Final that grpc 1.86.0 brings to 4.2.22.Final. Netty's
  own repository lists 37 advisories that cover 4.2.17.Final, one critical and 15 high; GitHub's advisory database has
  none of them, so Dependabot reports nothing. Some need no credentials: a 14-byte compressed header block, for
  instance, made a `GrpcDsl.server` write a 10 MB line to its log, at WARNING, and 4.2.22.Final rejects it. A gRPC
  client or server on 6.1.0 can get the fix now by declaring `io.netty:netty-codec-http2`, `netty-handler-proxy` and
  `netty-transport-native-unix-common` 4.2.22.Final itself.
- grpc-utils raises the Guava its consumers get from grpc-stub's 33.7.2-android to 33.8.0-jre, the version guava-utils
  already ships (GHSA-v5x9-67m3-7m56, low severity).
- email-utils and service-utils raise the Jackson their consumers get at runtime from 2.22.4 to 2.23.1
  (`jackson-annotations` 2.22 → 2.23). 2.22.4 is affected by four medium severity advisories: in `jackson-core`,
  CVE-2026-142547 (hash collisions between long property names read from bytes), and in `jackson-databind`,
  CVE-2026-142546 (nested polymorphic values buffered again at every level), CVE-2026-142548 (default typing ignores
  `BLOCK_UNSAFE_POLYMORPHIC_BASE_TYPES`) and CVE-2026-150521 (polymorphic deduction accepts a class name from the
  input). Jackson closed the 2.22 line when 2.23.0 came out, so 2.22.4 gets no fix. Resend and Dropwizard Metrics use
  none of the affected features, so this matters to a consumer that parses JSON with the Jackson it inherits. No
  public API changes.
- service-utils' `ZipkinReporterService` no longer shows the collector's key in a thread name. The thread that sends the
  spans was named after the full collector URL, so a key in its query string could be read from the admin server's
  `/threaddump`, a `jstack` dump, and any log line that has the thread's name. The name now holds the same shortened URL
  as `toString()`. If your collector URL has a key and you have shared or stored thread dumps, consider replacing the key.
- ktor-client-utils on Node.js: Ktor 3.6.3 brings the npm package `ws` 8.20.1, which six high severity advisories cover,
  GHSA-96hv-2xvq-fx4p and GHSA-8862-65x6-997w among them. A library can't raise it, so an application that opens
  WebSockets on Node.js should: see "Raising `ws` on Node.js" in the module's README. 6.1.0 has the same version.

### Changed

- **SLF4J 1.7 bindings stop working**: every module that logs, and dropwizard-utils, now brings `slf4j-api` 2.0.20 (see
  Fixed), which ignores a binding made for 1.7. An application that logs through Logback 1.2, `slf4j-simple` 1.7 or
  `log4j-slf4j-impl`, and has no other library that asks for SLF4J 2, loses all of its log output, with a warning on
  stderr that starts with "SLF4J(W): Class path contains SLF4J bindings targeting slf4j-api versions 1.7.x". Move to a
  provider for SLF4J 2, such as Logback 1.5 or `log4j-slf4j2-impl`, or hold `org.slf4j:slf4j-api` at 1.7.36 in your build.
- email-utils' `ResendService.sendEmail` no longer follows a redirect and throws a `ResendException` for one instead.
  Resend sends none, but a gateway in front of it can, to a sign-in page, for one, whose reply then stood in for Resend's.

### Added

- ktor-server-utils' `Route.servlet` takes optional `contextAttributes`, which it sets in the servlet's
  `ServletContext` before initializing it. A servlet that reads its configuration there, such as Dropwizard's
  `MetricsServlet()`, needed a wrapper to get it.

### Fixed

- redis-utils declares `slf4j-api` 2.0.20 at runtime. Its consumers got the 1.7.36 that Jedis brings, unless something
  else in the application asked for 2.x, and 1.7.36 finds no current logging provider, such as Logback 1.5. It then
  discards every log line, including the errors redis-utils logs when it can't connect. exposed-utils and
  ktor-server-utils declare it too, instead of relying on the version that Exposed and Ktor bring.
- dropwizard-utils declares `slf4j-api` 2.0.20 at runtime too. Metrics brings 1.7.36, and Maven, which takes the nearest
  declaration, could give an application that version for all of its logging. Gradle builds were not affected.
- recaptcha-utils declares `kotlinx-serialization-json-io` 1.13.0 at runtime. With Maven, an application could get the
  1.11.0 that Ktor's JSON converter brings beside `kotlinx-serialization-json` 1.13.0. The two don't work together, so
  Ktor's `jsonIo()` failed on every body. Gradle builds were not affected.
- service-utils' `ZipkinReporterService`, and a service with Zipkin enabled, stops at once when no span was reported.
  It used to wait a second and log "Timed out waiting for in-flight spans to send", though there were none.
- core-utils, guava-utils and prometheus-utils declare `slf4j-api` 2.0.20 at runtime, and so json-utils and grpc-utils
  bring it too. kotlin-logging needs it but leaves it to its users, so in an application with no SLF4J of its own, the
  first call that logs (`waitForPortAvailable`, for one) failed with
  `NoClassDefFoundError: org/slf4j/LoggerFactory`. Seeing the logs still takes a provider, such as Logback.
- service-utils' health check endpoint accepts a check whose `details` hold an `Optional`, and so does Dropwizard's
  `HealthCheckServlet` when an application registers it there. Since 5.5.0 raised Jackson, which refuses an `Optional`
  from 2.16 on, one such check broke the whole response: cut-off JSON from `GenericService` and a 500 from
  `GenericKtorService`. A present value is written as itself and an empty one as `null`.
- email-utils' `ResendService.sendEmail` no longer throws a `NullPointerException` when a 2xx reply can't be read. Resend
  may have sent the email by then, so a caller that retried could send it twice. It now returns, and logs a WARN saying
  that the email may not have been sent, since the reply holds no message id.

### Build & tooling

- `make smoke-test`, and the Test workflow's smoke test, run each module on its own, once on the classpath Gradle gives
  its consumers and once on the one Maven gives them, and fail when the two give a library a module declares different
  versions. Maven itself resolves the POMs, a release that the build downloads, so none needs installing. They used to
  load one class from each module with all of them on one classpath, which passed without the missing SLF4J above. A
  module that brings kotlin-logging or SLF4J without SLF4J 2.x now fails, and each run has two minutes to finish.
- CI saves its caches from `develop`, for the pull requests into it, and from nowhere else. Only `master` saved the
  Gradle ones, so a pull request's build reused less with every change merged since the last release: just after 6.1.0
  the build step took 2 to 5 minutes, and a week later 7 to 12. A pull request that changed the version catalog saved
  its own copy of the Kotlin/Native toolchains, which no other run could use, and those had filled the 10 GB that GitHub
  keeps.
- `make advisories` checks the Maven dependencies that ship against GitHub's advisory database and the security
  advisories in each project's own GitHub repository, which the database can lack. It runs the `com.pambrose.advisories`
  1.3.0 Gradle plugin. `make release` runs it after `make release-review`, and the Weekly workflow runs it on `master`,
  so an advisory published since the last release shows up before the next one.
- The Cleanup workflow stops when listing the workflow runs fails partway, instead of deleting from a short list.
- Dependabot leaves Netty's minor and major version updates to a bump by hand, and kotlinx-datetime's, which holds it at
  0.8.x: consumers inherit it, and 0.9 breaks libraries built against 0.6.x.
- The Test workflow's local publish step decides whether to skip Dokka from the runner's `GITHUB_EVENT_NAME`, not
  from a `${{ }}` expression in its script, which zizmor's `template-injection` audit flagged at its auditor persona.
  The write permissions of the Cleanup and KDocs workflows carry comments saying what each is for.

### Dependency changes

- `resend-java` 4.35.0 → 4.36.0, which email-utils exports as `api`: security checks can be listed, read and rechecked,
  and automations accept a `topic_update` step
  ([v4.36.0](https://github.com/resend/resend-java/releases/tag/v4.36.0)). Its dependencies are unchanged, so it still
  brings Jackson 2.21.6 and JSON-java 20250517, which email-utils raises.
- Build only: the root build script raises the Jackson that Dokka 2.3.1 brings, on the build classpath and on Dokka's
  own generator and HTML publication classpaths, from 2.22.4 to the catalog's 2.23.1 (see Security). The root project
  applies Gradle's `jvm-ecosystem` plugin, so that every Jackson module there moves together. None of it reaches a
  published module.
- service-utils uses `jackson-datatype-jdk8` 2.23.1 internally (see Fixed)
- email-utils uses OkHttp 5.4.0 internally, the version `resend-java` brings (see Changed)
- Build only: OpenTelemetry 1.68.0 → 1.69.0, which the root build script gives detekt, ktlint and the Swift export
  worker (it fixes GHSA-rhhp-9w3f-775x), and `at.yawk.lz4:lz4-java` 1.15.0 → 1.17.1, which it gives detekt and ktlint
  (it fixes GHSA-7hwq-8cqw-2vx2)
- Build only: three npm packages that the JS and wasm test toolchains use, pinned through `yarnResolutions`. `minimatch`
  11.0.10 → 11.0.25 closes two Dependabot alerts (GHSA-p9q2-3w37-w9wr, medium), `js-yaml` 4.3.2 → 4.3.3 fixes
  GHSA-2xrw-5p2q-h55j (high), and `ws` 8.23.0 → 8.23.4 fixes four high severity ones. `minimatch` was taken five days
  after its release, inside the usual 7-day cooldown, so that its alerts don't hold up this release. Consumers still get
  the `ws` that Ktor names (see Security).
- `gradle/actions/setup-gradle` and `gradle/actions/dependency-submission` 6.4.1 → 6.5.0, and
  `actions/upload-pages-artifact` 5.0.0 → 5.0.1 (CI)
- Bump project version to 6.2.0

## [6.1.0] - 2026-12-20

This minor release stops publishing the multiplatform modules' wasmJs and Native artifacts and updates libraries that
consumers inherit. No library code or public API changed, so it is binary compatible with 6.0.0 for JVM and JS
consumers.

### Changed

- core-utils, json-utils and ktor-client-utils publish only their JVM (`-jvm`) and JS (`-js`) artifacts, besides the
  root multiplatform artifact, whose Gradle module metadata now names those two targets alone. The wasmJs, iOS, macOS,
  tvOS, watchOS, Linux and Windows artifacts are no longer published, which cuts a release from 65 artifacts to 26.
  6.0.0 remains the last release with them. The code is still built and tested on every one of those targets, and the
  JVM-only modules are unchanged.

### Build & tooling

- `make test-jdks` runs the JVM tests on JDK 21 and 25, as the Weekly workflow does.
- Pull requests go to a new `develop` branch, and `master` holds the last release. `make release` releases `develop`
  and then fast-forwards `master` to it (`make release-promote`). A new Base Branch check fails a pull request into
  `master` unless it comes from a `hotfix/` branch, and Dependabot's version updates target `develop`. Since
  Dependabot's alerts cover only `master`, `make release-check` judges them against the release commit's dependency
  graph.
- `make release` runs a new `make release-review` before `make tests`. It lists the commits since the previous release
  with the pull request each came from, marking one that was pushed rather than merged, and the build and CI files
  they change, and asks before `make tests` runs them on the host that holds the publishing secrets. It and
  `make release-check` fail unless the previous release's CHANGELOG.md heading is a plain `X.Y.Z` version, since
  both use it in a URL, a tag name or a regex.
- The keychain checks that `make release-check` and the publish targets run first look the entries up without reading
  them, so an entry that asks before every read prompts only when the publish reads it. An empty entry still stops the
  publish before Gradle runs.
- The Codecov upload authenticates with a short-lived GitHub OIDC token instead of the `CODECOV_TOKEN` secret, and only
  the `codecov` job holds the `id-token: write` permission that needs. A pull request from a fork uploads tokenless.
- Every Gradle run that publishes passes `-PpublishedTargetsOnly`, which makes the multiplatform modules declare only
  the targets in the root build script's `publishedKmpTargets`. The Test workflow's local publish and `make smoke-test`
  publish the same set, and the smoke test compiles for jvm and js. `make release-check` also checks that no `-js`
  artifact of the version is on Maven Central yet.
- The root build script no longer raises Dokka's Jackson, on the build classpath or on Dokka's generator and HTML
  publication classpaths: Dokka 2.3.1 brings Jackson 2.22.4 itself, the version the constraints raised it to. The
  FreeMarker and OpenTelemetry raises stay.
- detekt 2.0.0-alpha.8 and kotlinter 6.0.0's ktlint 2.0.0 run on Kotlin 2.5.0's Analysis API, which brings Guava
  33.3.1-jre (GHSA-xxph-c9ww-hj94, high), `org.lz4:lz4-java` 1.7.1 (GHSA-cmp6-m4wj-q63q, GHSA-mcr4-qmvw-px4g and
  GHSA-vqf4-7m7x-wgfc, high, and five more) and OpenTelemetry 1.41.0 (GHSA-ccrj-gw8r-854m, GHSA-rcgg-9c38-7xpx) to
  every module's `detekt` and `ktlint` configurations. The root build script raises Guava and OpenTelemetry there to the catalog's 33.8.0-jre and 1.68.0 and, since org.lz4 has no
  fixed release, substitutes `at.yawk.lz4:lz4-java` 1.15.0, where the project moved, through a new `toolSubstitutions`
  map. None of them reaches a published module.
- The build no longer uses `pambrose-gradle-plugins`: what its `com.pambrose.testing` and `com.pambrose.kotlinter`
  convention plugins did for the JVM modules is now in the root build script, shared with the KMP modules where it
  matches. `configureTestTasks()` runs every module's tests on JUnit Platform with the same test log,
  `addJvmTestDependencies()` gives the JVM modules Kotest's runner, `kotlin-test` and logback-classic from the catalog,
  and every module applies `org.jmailen.kotlinter`, configured by `configureKotlinter()`. The JVM modules' test
  classpaths are unchanged; their lint now also leaves generated sources under `build/` out, as the KMP modules' did.
  The catalog drops `gradlePlugins` and both plugin aliases, and `settings.gradle.kts` drops the filter that let only
  Maven Central serve `com.pambrose` plugins. The Kotlin compiler is now the catalog's `kotlin` alone.
- The Test workflow's `test` job stops its Gradle and Kotlin daemons after `build`. Left running, they held about
  13.5 GB of the runner's 16 GB, and on pushes to `develop` the publish step's Dokka workers then used up the memory
  and swap, which shut the runner down.
- Timing-sensitive tests no longer fail on a busy machine. The linear-time specs for `maskUrlCredentials` and the globs
  compare how the time grows with the input instead of holding it to a fixed bound, and a retry times both inputs
  again. service-utils' lifecycle logging tests wait until a stopped service's listeners have run.

### Documentation

- README states Gradle 9.9.4, and llms.txt JSON-java 20261213. AGENTS.md drops Dokka from the build-only raises and
  gives netty-tcnative as 2.0.87.Final.
- AGENTS.md notes that Codacy's pull request check depends on the repository's `api.codacy.com` webhook, and the
  security audit names KT-92404, the upstream report of SA-021.

### Dependency changes

- JSON-java (`org.json:json`) 20260814 → 20261213, which email-utils declares at runtime to raise the 20250517 that
  Resend brings: bug fixes only, in `JSONPointer` (each token decoded once, `+` kept in URI fragments), strict-mode
  `JSONTokener`, and XML and JSONML escaping and decoding
  ([20261213](https://github.com/stleary/JSON-java/releases/tag/20261213)).
- `netty-tcnative-boringssl-static` 2.0.86.Final → 2.0.87.Final, which grpc-utils uses at runtime, with the same
  per-platform classifiers: BoringSSL can use ML-DSA certificates, ALPN and NPN protocol names are capped at 255 bytes
  and empty ones skipped, and parsing a certificate chain skips PEM blocks that hold no certificate. It stays ahead of
  the 2.0.81.Final that grpc 1.86.0 names.
- `exposed` 1.6.1 → 1.6.2, which exposed-utils exports as `api`: bug fixes, several of them in how SQL is rendered.
  MySQL and MariaDB string literals escape backslashes (EXPOSED-1120), a query comment rejects block-comment
  delimiters (EXPOSED-1121), JDBC metadata queries bind or quote table and schema names (EXPOSED-1136), and displayed
  SQL renders binary values as hex literals (EXPOSED-1124)
  ([1.6.2](https://github.com/JetBrains/Exposed/blob/main/CHANGELOG.md#162)). Its dependencies are unchanged.
- `resend-java` 4.33.0 → 4.35.0, which email-utils exports as `api`: automations accept the `draining`,
  `quota_exceeded` and `skipped` statuses and a `skip_repeats` step, `CreateEmailOptions` takes a `topic_id`, and a
  domain's Domain Connect link can be fetched ([v4.34.0](https://github.com/resend/resend-java/releases/tag/v4.34.0),
  [v4.35.0](https://github.com/resend/resend-java/releases/tag/v4.35.0)). Its dependencies are unchanged, so it still
  brings Jackson 2.21.6 and JSON-java 20250517, which email-utils raises.
- `ktor` 3.6.2 → 3.6.3, which ktor-client-utils, ktor-server-utils, recaptcha-utils and email-utils export as `api`:
  bug fixes and performance improvements. The client reads a 304 response that carries a nonzero `Content-Length`
  without a length mismatch (KTOR-9936), `ContentEncoding` no longer fails on 304, 204 and HEAD responses
  (KTOR-9934), and closing a socket no longer frees its descriptor while a channel coroutine still uses it
  (KTOR-10103) ([3.6.3](https://github.com/ktorio/ktor/releases/tag/3.6.3)). Its dependencies are unchanged apart
  from Ktor's own modules.
- `kotest` 6.2.7 → 6.3.0 (tests only), for every module and the Kotest Gradle plugin. None of its breaking changes
  reaches these specs: they run sequentially, so concurrent specs and tests moving onto several threads changes
  nothing, and none uses `runInParallel`, property tests, an `object` spec or a matcher whose result changed. It still
  runs on JUnit Platform 1.13.4 ([v6.3.0](https://github.com/kotest/kotest/releases/tag/v6.3.0)).
- `logback` 1.6.8 → 1.6.10 (tests only): fixes to `KryoEncoder` and `KryoDecoder`, which no test uses.
- `h2` 2.5.252 → 2.6.260 (tests only)
- Build only: Gradle wrapper 9.9.3 → 9.9.4, detekt 2.0.0-alpha.7 → 2.0.0-alpha.8 (Kotlin 2.5.0's Analysis API, and
  a new `RedundantExplicitOperatorCall` rule, which finds nothing here), Dokka 2.3.0 → 2.3.1, kotlinter 5.7.0 → 6.0.0
  (its first release on ktlint 2.0, here 2.0.0, which asks for no change to the code) and KSP 2.3.14 → 2.3.15.
- Bump project version to 6.1.0

## [6.0.0] - 2026-12-06

This major release fixes every item of the
[OWASP security audit of 2026-12-04](docs/SECURITY_AUDIT_2026-12-04.md), and three of the fixes change an insecure
default, which is why the major version moves. It also delivers what 5.x deprecated for 6.0.0, so it is **not binary
compatible** with 5.x: code compiled against 5.x must be recompiled. Code that compiles against 5.5.0 without
deprecation warnings still compiles, apart from the source changes listed below.

### Breaking changes

- grpc-utils: `GrpcDsl.channel` without a `tlsContext` uses TLS, verifying the server against the JVM's default trust
  store, where it used plaintext (SA-029). grpc-java's own builder defaults to TLS, and two all-default services sent
  their RPCs and `authorization` metadata in cleartext. Such a channel calling a plaintext server now fails with
  `UNAVAILABLE`; pass `tlsContext = PLAINTEXT_CONTEXT` to keep plaintext. The parameter is now nullable, and `null`,
  its default, asks for this TLS, so a wrapper can pass the default through. `server()` keeps plaintext as its default.
- service-utils: an admin or metrics server whose `host` is not set (`AdminConfig`, `MetricsConfig`,
  `ServletService`, `MetricsService`, `KtorServletService`) listens on `127.0.0.1` instead of every interface
  (SA-011). Set `host = "0.0.0.0"` where Prometheus or a health checker connects from another host or container.
- core-utils: `UrlSource`, `GitHubFile`, `GitLabFile` and `AbstractRepo.file` no longer follow HTTP redirects
  (SA-002). A redirect to another host silently undid any validation of the URL the caller had done. A 3xx now throws
  `java.net.ProtocolException`, whose message leaves out the URL's user info, query and fragment; pass
  `followRedirects = true` to follow redirects as before.
- Source compatibility only:
  - Kotlin code that passes a service's `initBlock` as a positional argument rather than a trailing lambda no longer
    compiles, since the new `filters` parameter comes before it. Java code calling a constructor or `copy` that gained
    a parameter (`AdminConfig`, `MetricsConfig`, `ZipkinConfig` and the three services) now passes every argument, as
    with `MetricsConfig` in 5.1.0.
  - A `RecaptchaConfig` implementation that already declares `recaptchaExpectedHostnames`, `recaptchaMinScore` or
    `recaptchaExpectedAction` needs `override`, and a strict MockK mock of it passed to `validateRecaptcha` must stub
    them.
  - core-utils' `ContentSource.content` declares `IOException` (`@Throws`), on the interface and on `FileSource` and
    `UrlSource`, so Java code calling `getContent()` must catch or declare it. Without the declaration, Java could
    not catch the `IOException`s it throws, since `javac` rejects a `catch` of a checked exception that the call does
    not declare.
  - script-utils-common's `AbstractExprEvaluatorPool.blockingEval(expr)` declares `ScriptException` and
    `InterruptedException`, as its new `java.time.Duration` overload does, so Java code calling it must catch or
    declare them.
- Removed, as 5.x announced for 6.0.0 (binary incompatible):
  - The 23 hidden overloads that kept older signatures linking for code compiled against earlier releases. No source
    could call them. They are the constructors and `copy` methods of service-utils' `AdminConfig`, `MetricsConfig`
    and `ZipkinConfig`, and the constructors of `ServletService`, `MetricsService`, `KtorServletService` and
    `ZipkinReporterService`, from before `host`, `filters`, `scheme`, `defaultServiceName` and 5.1.0's metrics flags;
    core-utils' `UrlSource`, `GitHubFile`, `GitLabFile` and `AbstractRepo.file` from before the fetch limits;
    grpc-utils' `GrpcDsl.server` from before `bindAddress`; and ktor-client-utils' `KtorDsl.blockingGet` from before
    `httpClient` and `expectSuccess`.
  - The companion objects of guava-utils' `VerboseCountDownLatch`, script-utils-common's `AbstractEngine` and
    service-utils' `ServletService`, `MetricsService`, `KtorServletService` and `ZipkinReporterService` are private.
    They had no public members, so only code naming `Companion` is affected.
  - guava-utils' `genericServiceListener` returns `Service.Listener` to Java callers too. The method declared to
    return the mutable `GuavaDsl.ServiceListenerHelper`, kept for them since 5.4.0, is gone.
  - guava-utils, redis-utils and zipkin-utils no longer depend on core-utils, which 5.4.0 had moved to the runtime
    classpath only. Declare core-utils yourself if your code uses it.
  - json-utils' deprecated `JsonElementUtils` object is gone, and kotlin-logging, an `api` dependency only for its
    `logger`, is now internal: declare kotlin-logging yourself if your code uses it.

### Security

Phase 1, which needed no public API change:

- service-utils' admin `/healthcheck`, on `GenericService` and `GenericKtorService`, no longer sends a failing check's
  exception to clients (SA-010). Dropwizard's servlet wrote the exception's class, message, every stack frame and
  each cause, so a check that threw, for example, an `SQLException` naming a JDBC URL with its password served that
  text to anyone who could reach the unauthenticated port. A check that fails with an exception (thrown, or returned
  with `Result.unhealthy(e)`) is now reported as `"message": "check failed"` with no `error` object; its own details,
  duration and timestamp are kept, and results without an exception are unchanged. The exception is logged with its
  stack trace by `com.pambrose.common.service.RedactingHealthCheckRegistry`: at WARN when the failure first appears
  or changes, at DEBUG while it repeats, and at INFO when the check recovers. To get Dropwizard's full output back,
  register `HealthCheckServlet(healthCheckRegistry)` at the health check path in `servletInit` (see the service-utils
  README).
- ktor-server-utils' `Route.servlet` answers a servlet that throws, or that sets a header name or value HTTP does not
  allow (a CR or LF in a `sendRedirect` location, for example), with a `500` and an empty body (SA-006). Ktor's
  default handler sent the exception's message, or the invalid value, as the body. This also covers service-utils'
  Ktor admin server (`KtorServletService`). The failure is logged at ERROR, an invalid header by name only, and the
  warning for a content type that does not parse no longer quotes the value either.
- core-utils' `toPattern` and `asRegex()` no longer backtrack catastrophically on a hostile glob (SA-001). Writing
  `.*` for each `*` let the 9-character glob `********b` hold a thread for seconds against 50 characters, about 8
  times longer for each further `*`, and the JDK's regex engine cannot be interrupted. Each segment between two `*`s
  is now matched once, where it first occurs, so matching takes `O(n * m)` steps on every platform: the same glob now
  fails against 100,000 characters in milliseconds. The same strings match as before.
- json-utils' `parseJson` and `reformatJson` errors no longer quote the input (SA-005). kotlinx.serialization's
  default `exceptionsWithDebugInfo` put up to the whole payload, passwords included, in every parse error. The
  library's own messages (the typed accessors', a missing key's, an unquoted token's) now quote at most 20 characters
  of a key or value, with control and line-separator characters escaped, so a crafted key can no longer forge a log
  line.
- service-utils' `ZipkinReporterService.toString()`, which the service logs at INFO when it starts and stops, shows
  only the collector URL's scheme, host, port and path (SA-012). A key in its query string was logged in full.
- redis-utils rejects a URL with an `@` in its query or fragment (SA-026). An unescaped `?` or `#` in a password whose
  start is a number made `java.net.URI` read the user name as the host and that start as the port, so the URL passed
  validation and the connection failure logged both.
- The JS test toolchain's `minimatch` pin moves from 11.0.9 to 11.0.10, clearing GHSA-3924-r96c-gp9w (low, a
  proto-key cache bypass) (SA-030). Build only.

Phases 2 to 4, besides the three new defaults above:

- service-utils' admin and metrics servers can require authentication (SA-011). `/threaddump` (every thread's
  stack), `/healthcheck` and `/metrics` were served to anyone who could reach the port, with no way to add a check.
  Servlet `Filter`s given in `AdminConfig.filters` or `MetricsConfig.filters` (or a service's `filters`) now run in
  front of every endpoint, on the Jetty servers and on the Ktor admin server. The README explains what each endpoint
  reveals and gives a Basic-auth filter, which the tests run against every server. A server bound to a wildcard
  address logs a WARN when it starts, whether the address is spelled `0.0.0.0`, `::` or as IPv4 shorthand the JDK
  reads as `0.0.0.0`, such as `0`.
- service-utils' `ZipkinConfig` gains `scheme`, so spans, which often carry URLs, SQL and user ids, can go to an HTTPS
  collector (SA-013).
- ktor-server-utils' `HerokuHttpsRedirect` without `host` redirects to the request's host, which Ktor's
  `XForwardedHeaders` and `ForwardedHeaders` plugins take from the client's `X-Forwarded-Host`, `X-Forwarded-Server` or
  `Forwarded` header, so a client could pick the redirect's host (SA-007). The docs now say so and recommend always
  setting `host`, and a new `allowedHosts` setting restricts the hosts redirected to when it isn't set. The plugin's
  DEBUG and TRACE lines no longer log query strings, which can carry reset or signing tokens (SA-009).
- core-utils' `UrlSource` (and the repository sources) can bound a fetch: `fetchTimeout` limits the whole fetch, which
  `readTimeout` only did per read, and `maxBytes` the body, which was read whole (SA-002). Both stay unbounded by
  default; set them for untrusted URLs. A caller interrupted while it waits for a bounded fetch abandons it and gets
  an `InterruptedIOException`, with its interrupt status still set. A `fetchTimeout` also caps `connectTimeout` and
  `readTimeout`, an infinite one included, so the thread of an abandoned fetch always ends.
- core-utils' `maskUrlCredentials()` also masks `password=` in query parameters and in `;`-separated JDBC properties,
  and its README no longer claims every connection string is safe to log after it (SA-003). A quote does not end a
  value, since lenient drivers accept one in a password, so in a quoted or JSON URL the mask runs on past the
  closing quote to the next `&` (`;` for a property) or whitespace.
- guava-utils' `unzip(maxBytes)` enforces `maxBytes` on input without a gzip header too, as its KDoc promised (SA-015).
- script-utils-java no longer leaks a file descriptor per classpath jar on each evaluation until GC, which could
  exhaust the process's descriptors (SA-016).
- script-utils' pools gain timed evaluation (SA-017). A plain `eval` runs on the caller's thread, so neither
  `withTimeout` nor cancellation could stop a runaway script, and its instance was lost to the pool. The new timed
  overloads interrupt it, discard its instance and refill its place. An instance whose reset throws is now closed and
  replaced rather than handed to the next borrower (SA-020).
- email-utils' `ResendWebhookMsg.verifyAndDecode` checks a delivery's signature before decoding it, and the README
  leads with it (SA-022). Its examples acted on unverified payloads, so anyone who knew the endpoint could forge
  `email.bounced` events.
- recaptcha-utils can check the reply's hostname, v3 score and action, which Google requires when its domain
  validation is off (SA-024).
- grpc-utils logs a WARN for a plaintext Netty channel to a non-loopback host, and for a plaintext Netty server
  reachable beyond loopback (SA-029).
- redis-utils' `escapeGlob()` makes a `scanKeys` pattern built from request data match literally, so a user id of `*`
  can no longer enumerate other users' keys (SA-027).
- Documentation (SA-004, SA-008, SA-018, SA-019, SA-021, SA-023, SA-025, SA-028): the hash, random and `obfuscate()`
  helpers say what they are not fit for; the `/whoami` example responds with `text/plain`; the script-utils READMEs
  say a pool reset does not isolate interpreter or JVM state, that building an expression from user data is code
  injection, and how to avoid the Kotlin JSR-223 factory's temp-directory race; the email-utils README covers webhook
  replays and validating `getEmail`; the recaptcha-utils README says when the misconfiguration warning appears; and
  exposed-utils' raw-SQL helpers warn against user input in their KDoc.
- Publishing and releasing (SA-031, SA-032, SA-033): the publish recipes run Gradle without a daemon, a Kotlin daemon
  or heap dumps, so no long-lived process keeps the signing key and Central token; `make release-check` fails while a
  Dependabot alert is open; and `make release` publishes and tags only the commit `release-check` verified, in a clean
  tree.
- CI and the build (SA-035, SA-036): the Codecov upload has a job of its own, so `CODECOV_TOKEN` never reaches the job
  that runs the build, and only Maven Central may serve the `com.pambrose` convention plugins.
- A `SECURITY.md` asks for vulnerabilities to be reported through GitHub's private vulnerability reporting (SA-034).

### Added

- core-utils: `fetchTimeout`, `maxBytes` and `followRedirects` on `UrlSource`, `GitHubFile`, `GitLabFile` and
  `AbstractRepo.file`, and, for Java callers, who cannot call the forms taking Kotlin durations, a `UrlSource`,
  `GitHubFile` and `GitLabFile` constructor and an `AbstractRepo.file` overload that take `java.time.Duration`
  timeouts and every limit.
- ktor-server-utils: `HerokuHttpsRedirect`'s `allowedHosts`.
- service-utils: `AdminConfig.filters`, `MetricsConfig.filters`, a `filters` parameter on `ServletService`,
  `MetricsService` and `KtorServletService`, and `ZipkinConfig.scheme`. `MetricsConfig`'s six original exporter
  flags default to `false`, like the three added in 5.1.0, so a config names only the exporters it turns on.
- script-utils-common: `eval(expr, timeout)` and `blockingEval(expr, timeout)` on the expression-evaluator pools, with a
  `blockingEval` overload taking a `java.time.Duration` for Java callers, `eval(timeout) { }` on the script pools, a
  protected `withInstance(timeout, block)`, `ScriptTimeoutException` (a `ScriptException`), and protected
  `AbstractEngine(ScriptEngine)` and `AbstractScript(ScriptEngine, Boolean)` constructors.
- email-utils: `ResendWebhookMsg.verifyAndDecode(rawBody, headers, secret)`, taking Ktor `Headers` or a `Map`.
- recaptcha-utils: `RecaptchaConfig.recaptchaExpectedHostnames`, `recaptchaMinScore` and `recaptchaExpectedAction`
  (members with default bodies, off by default), and `RecaptchaService.checkRecaptchaConfig(config)`, which logs the
  misconfiguration warning at startup.
- redis-utils: `String.escapeGlob()`.

### Changed

- service-utils: monitoring that read `error` or the exception's message from `/healthcheck` now has to read the log,
  or re-register Dropwizard's servlet as above. Status codes are unchanged.
- service-utils: the `all_services_healthy` check logs its `Incorrect state - …` lines at WARN only when the set of
  services not running changes, and at DEBUG otherwise, so polling `/healthcheck` cannot fill the log (SA-014).
- prometheus-utils: a `SamplerGaugeCollector` whose sampler keeps throwing logs the WARN with its stack trace once per
  run of failures, and again only when the failure changes, then DEBUG while it repeats and INFO when it recovers,
  rather than on every scrape (SA-014).
- ktor-server-utils: since `Route.servlet` answers servlet failures itself, a `StatusPages` exception handler no
  longer sees them (a status handler for `500` still runs). They are logged by `com.pambrose.common.servlet` rather
  than Ktor's application logger, at ERROR, a servlet's `IOException` included, which Ktor logged at DEBUG. They name
  the servlet by the name in the config it keeps, which is its class name unless it keeps a config named otherwise. A
  `CancellationException` the servlet throws while its call is active gets the same bare `500`; one from the call's
  own cancellation still propagates.
- core-utils: `toPattern`'s text changes whenever a segment sits between two `*`s, and a run of `*`s is written once
  (`"**"` becomes `^.*$`). On the JVM, Native and Wasm the segment is an atomic group (`"*a?b*"` becomes
  `^(?>.*?a.b).*$`), which adds no capturing group. JavaScript's `RegExp` has no atomic groups, so on Kotlin/JS it is
  a lookahead and a back reference (`^(?=(.*?a.b))\1.*$`), and the `Regex` gains one capturing group per such segment.
- json-utils: a `parseJson` error's `JsonDecodingException.input` is `null`, and the unquoted-token message quotes the
  token in double quotes. `JsonDefaults.json` keeps kotlinx's default, so a consumer decoding with it still gets the
  input in its errors.
- redis-utils: a malformed URL that got the port or protocol message may now get the new one instead.
- core-utils: with `followRedirects = true`, a redirect `HttpURLConnection` never follows (one between http and https,
  or a 308) throws `ProtocolException` instead of returning the redirect page as content, and so does any other 3xx
  response, such as a 304 or one without a `Location`, whose message says it is neither content nor a redirect. For an
  HTTP error status, `content` throws a chained copy of the JDK's exception, with the same type and message.
  `maskUrlCredentials()` scans the string once, where many URLs without credentials made it quadratic.
- guava-utils: `unzip(maxBytes)` throws `IllegalArgumentException` for input without a gzip header that is larger than
  `maxBytes`, which it returned whole.
- ktor-server-utils: `HerokuHttpsRedirect`'s DEBUG and TRACE lines are worded differently, naming the path and the
  redirect's origin, and `install` throws `IllegalArgumentException` for an `allowedHosts` entry that is not a host
  name or IP literal.
- service-utils: a Jetty admin or metrics server whose start fails is stopped, so the filters that started are
  destroyed. The configs' `equals` and `toString` include `filters` and `scheme`. On the Ktor admin server, filters
  cover the built-in and `servletInit` servlets but not routes added in `initKtor`.
- script-utils: a pool calls the factory given to `populate` again to replace an instance whose reset threw or whose
  timed evaluation was abandoned, and a factory failure reaches the borrower who takes the empty place. `isEmpty` is
  true only while every place is borrowed. `JavaScript` builds its engine directly rather than looking it up by the
  `"java"` extension, so the deprecated `engine` property returns script-utils-java's subclass, and on a JRE it fails
  with `ScriptException("No Java compiler is available: run on a JDK")`.
- recaptcha-utils: a verification that a configured check rejects logs a WARN saying which check failed.
- grpc-utils: a TLS channel's INFO line reads "using TLS with the JVM default trust store" when no `tlsContext` was
  given.
- script-utils-common: `ScriptEngine.resetContext()` no longer empties the engine-scope bindings it replaces, which
  5.4.0 made it do (R3-024), since a caller's own or shared bindings were emptied with them. `AbstractScript` and
  `AbstractExprEvaluator`, whose engines' bindings the library owns, still empty them when they reset, so pooled
  engines release the previous user's variables and the Kotlin engine's REPL state as before.

### Bug fixes

- ktor-server-utils: a writer a servlet obtained from the response before `reset()` writes to the body again, as in
  a servlet container, in the charset it was created with. Since 5.4.0, what it wrote after the reset without a
  `println` was lost, so an error page written that way went out empty. `getWriter()` after `reset()` returns the
  same writer while the charset is unchanged.

### Build & tooling

- core-utils has its first `jsMain`, `wasmJsMain` and `nativeMain` source sets, holding the `actual`s of an internal
  flag that says whether the platform's regex engine has atomic groups.
- ktor-server-utils and prometheus-utils use logback-classic in their tests, to assert what is logged, and so does
  grpc-utils. ktor-server-utils also tests with `ktor-server-forwarded-header`.
- `make publish-snapshot` and `make publish-maven-central` run Gradle with `--no-daemon`, `--no-configuration-cache`,
  the in-process Kotlin compiler and heap dumps off; `*.hprof` is git-ignored, since a Gradle daemon's working
  directory is the checkout.
- `make release-check` fails while any Dependabot alert is open. `make release` records HEAD as `RELEASE_SHA` and
  passes it to every step; publishing and tagging refuse to run once HEAD has moved off it or the tree is dirty, and
  `release-tag` tags that commit.
- `test.yml` saves the aggregated Kover report as the `kover-report` artifact, and a new `codecov` job uploads that one
  file, where the uploader's search had sent 20 reports per run.
- `settings.gradle.kts` lets only Maven Central serve the `com.pambrose` plugins (`exclusiveContent`).
- Dependabot proposes only patch updates for Jackson, which email-utils and service-utils declare just to raise the
  versions Resend and Dropwizard Metrics bring.

### Dependency changes

- Jetty 12.1.15 → 12.1.16, which jetty-utils exports as `api`: bug fixes, among them an NPE in Jetty's thread
  strategy.
- `resend-java` 4.32.0 → 4.33.0, which email-utils exports as `api`: it URL-encodes contact and suppression ids in
  request paths, decodes the `email.scheduled` and `email.suppressed` webhook events, and gains per-request options
  and opt-in retries. Its dependencies are unchanged.
- Bump project version to 6.0.0

## [5.5.0] - 2026-12-02

### Security

- email-utils and service-utils raise the Jackson their consumers get at runtime to 2.22.4 (`jackson-annotations`
  2.22), which no advisory affects. email-utils got 2.21.6 from Resend 4.32.0, and service-utils got 2.12.7 from
  Dropwizard Metrics 4.2.40's `metrics-json`; both are the newest releases. Both versions are affected by high
  severity `jackson-core` advisories (GHSA-7hhh-6rmp-j9qf, uncontrolled `StringBuilder` growth on invalid tokens,
  and, for 2.21.6, GHSA-p6pp-m3f8-5c89, a ReDoS in number validation) and `jackson-databind` advisories
  (GHSA-cxp5-3px4-pw24, GHSA-wv8q-qhhj-9h54), and 2.12.7 by more. The two modules declare the Jackson artifacts
  directly, published with runtime scope, so the newer version wins for Gradle consumers and for Maven ones, whom a
  BOM imported in a dependency's POM would not reach. email-utils lists all four Jackson modules Resend uses, so a
  Maven consumer's `jackson-annotations` and `jackson-datatype-jsr310` stay at databind's minor. No public API
  changes.
- email-utils raises the JSON-java (`org.json:json`) its consumers get at runtime from Resend's 20250517 to 20260814,
  the same way. 20250517 is affected by GHSA-ghc9-756g-vrcv (medium), unbounded resource use when `JSONTokener` reads
  a long numeric string; it is fixed in 20260719.

### Changed

- core-utils, json-utils and ktor-client-utils no longer publish a `watchosArm32` variant: Kotlin 2.5.0 no longer
  compiles for that target ([native target tiers](https://kotl.in/native-targets-tiers)). The other watchOS targets
  (`watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64`) are unchanged, and their klib ABI dumps change only
  in the target list.
- On wasmJs, core-utils' `isFloat`/`isDouble` (and `isNotFloat`/`isNotDouble`) accept a trailing `f`/`d` and
  hexadecimal floating-point literals (`0x1p3`), as on the JVM and Native. They call the stdlib's
  `toFloatOrNull`/`toDoubleOrNull`, whose wasmJs parsing changed in Kotlin 2.5.0. JS still differs: it accepts
  hexadecimal integers (`0x10`) and neither of those forms.

### Build & tooling

- script-utils-kotlin's tests keep Kover's agent off the Kotlin compiler's classes (`org.jetbrains.kotlin.*`). The
  agent instruments every class the test JVM loads and adds a synthetic coverage field to each, and Kotlin 2.5.0's
  compiler reads every field of `KtNodeTypes` reflectively as a token type, so every script compile failed with
  `ClassCastException: [Z cannot be cast to IElementType`. Reported coverage is unchanged, since it never included
  compiler classes.
- Test compilations pass `-Xreturn-value-checker=disable`. Kotlin 2.5.0 runs the unused-return-value checker by
  default, so test code, which the build had left unchecked on purpose (Kotest's assertions return their receiver),
  produced 29 warnings. Production compilations still pass `=check`.
- guava-utils' tests declare `kotlin-reflect` as `testImplementation`. A spec reads `KCallable.returnType`, and since
  core-utils, which brings `kotlin-reflect`, is only `runtimeOnly` there, Kotlin 2.5.0 warned that the reflection API
  was missing from the compile classpath.
- service-utils' two lifecycle-logging tests wait for "All ... services healthy" before closing the service, which
  made them fail now and then (on master on 2026-11-28 and 2026-12-02, and once in 300 runs locally). `startSync()`
  returns once the service itself is running, which can be before its ServiceManager has seen every service running;
  closing then could stop a sub-service first, and Guava never calls `healthy()` in that case. Test-only.
- `kotlin-js-store/yarn.lock` follows Kotlin 2.5.0's JS test toolchain: `kotlin-web-helpers` 3.3.0 → 3.5.4, which
  drops `format-util`, and `mocha` 11.7.6 → 11.8.0. mocha 11.8.0 asks for the same `glob` ^10 and `minimatch` ^9
  ranges and calls the same `hasMagic`, `Glob` and `minimatch` APIs, so the 14.x and 11.x pins still serve it.
- Raise the `yarnResolutions` pins for `glob` to 14.0.6 (from 14.0.2) and `minimatch` to 11.0.9 (from 11.0.1),
  closing four Dependabot alerts on the JS and wasm toolchain lockfiles: GHSA-qxr8-q827-836c (medium), where glob's
  `ignore` patterns skipped the `braceExpandMax` limit its main pattern gets, and GHSA-cf2h-pxjq-68xw (high),
  quadratic compile time for long wildcard patterns, a regression in minimatch 11.0.0. Both stay on the majors already
  pinned, so mocha's calls are unaffected. 11.0.9 is the newest minimatch release past the 7-day cooldown Dependabot
  uses here. Build-only, with no effect on consumers.
- Raise the `yarnResolutions` pin for `ws` to 8.23.0 (from 8.21.0), closing two Dependabot alerts on the JS and wasm
  toolchain lockfiles: GHSA-37g9-w4hg-h9qr (high), where a peer that floods pings while not reading made ws buffer
  automatic pongs until the process ran out of memory. ws is the npm dependency Ktor's JS client declares (8.20.1),
  carried by ktor-client-utils' JS and wasmJs test packages. 8.23.0 is the first fixed release; 8.23.1 is still inside
  the 7-day cooldown. Build-only: consumers get the ws version their own Ktor declares.
- A new Dependencies workflow submits the resolved Gradle dependency graph to GitHub, so Dependabot alerts now cover
  transitive dependencies (GitHub's own graph read only the catalog's 87 declared ones, against about 1,000 resolved),
  and runs `dependency-review-action` on pull requests, which fails one that adds a dependency with a known
  vulnerability. The build runs with a read-only token; a separate job, which runs no repository code, submits the
  graph with `contents: write`.
- The Test workflow smoke-tests the artifacts it publishes locally: a separate consumer build (`smoke-test/`,
  `make smoke-test`) resolves them through the BOM and the Gradle module metadata, compiles against them for jvm, js,
  wasmJs and linuxX64, and loads a class from every JVM module. The publish step adds the js, wasmJs and linuxX64
  publications for it. It never falls back to Maven Central for this repository's artifacts.
- Failed CI jobs upload their build reports and JUnit XML as an artifact, kept 14 days.
- A new Weekly workflow runs the JVM tests on JDK 21 and 25 (`-PtestJdk`, through the new `configureTestJdk()`) and
  PIT mutation testing, uploading its reports. The Test workflow also runs weekly, to catch runner image changes.
- A new actionlint workflow (`make actionlint`) checks the workflows for correctness, with shellcheck over their
  `run:` scripts, alongside zizmor's security audit. It is in `RELEASE_REQUIRED_JOBS`.
- The build raises the vulnerable dependencies that the newest Kover, Dokka and Kotlin plugin releases still bring,
  which the newly submitted graph exposed. Build-only: none reaches a published module.
  - The build classpath's FreeMarker goes to 2.3.35 (catalog `freemarker`): Kover 0.9.11's HTML reporter brought
    2.3.32 (GHSA-27j2-h3m2-8237, critical path traversal). Kover's reports render as before.
  - Jackson goes from 2.22.2 to the catalog's 2.22.4 on the build classpath (Dokka 2.3.0's plugin) and in Dokka's
    generator and publication-plugin classpaths, through a new `toolConstraints` map that `raiseToolDependencies()`
    applies in every project. The HTML docs build as before.
  - The KMP modules' Swift export worker classpath, which no build step runs, gets OpenTelemetry 1.68.0 (catalog
    `opentelemetry`) in place of the 1.41.0 that Kotlin 2.5.0's `swift-export-embeddable` brings
    (GHSA-ccrj-gw8r-854m, GHSA-rcgg-9c38-7xpx).
- `make ci` runs actionlint and the smoke test too.
- detekt 2.0.0-alpha.6 → 2.0.0-alpha.7, which turns on `StringShouldBeRawString`, `UseEmptyCounterpart` and
  `ExplicitCollectionElementAccessMethod` by default; the code follows them, and `config/detekt/detekt.yml` counts
  only `\"` and `\\` toward `StringShouldBeRawString`. The aggregate `detekt` task now analyzes each file once: it
  runs the type-resolving tasks and only the source-set tasks of the source sets no JVM compilation builds, where
  alpha.7's new per-source-set tasks had a JVM module's files analyzed three times.
- `zizmorcore/zizmor-action` 0.8.1 → 0.9.2 in the zizmor workflow.

### Documentation

- README and llms.txt state Kotlin 2.5.0. AGENTS.md and the catalog comment say the buildscript classpath takes the
  higher of the catalog's Kotlin plugin and the one `pambrose-gradle-plugins` brings, rather than that the latter
  always wins; since 2.5.0 the catalog's is the higher. AGENTS.md also explains script-utils-kotlin's Kover exclusion.

### Dependency changes

- Kotlin 2.4.21 → 2.5.0: the compiler, `kotlin-reflect`, which core-utils exports as `api`, and the
  `kotlin-scripting-*` artifacts.
- Jackson 2.22.4 (`jackson-annotations` 2.22), declared by email-utils and service-utils, and JSON-java 20260814,
  declared by email-utils, to raise what Resend and Dropwizard Metrics bring; see Security.
- `jython-standalone` 2.7.4 → 2.7.5, which script-utils-python uses as `implementation`.
- MockK 1.14.12 → 1.14.13 (tests only).
- Bump project version to 5.5.0

## [5.4.0] - 2026-11-28

### Security

These fix the security items in `docs/CODE_REVIEW_2026-11-27.md`. Each one rejects some input that 5.3.0 accepted.

- ktor-server-utils `HerokuHttpsRedirect` (R3-011, high): a request target that is not origin-form (`/path?query`)
  no longer becomes part of the redirect's host. With `host` set, `GET @evil.example/phish` redirected to
  `https://<host>@evil.example/phish`, which a browser opens on evil.example. It now gets `400 Bad Request`, as does
  any target that is neither origin-form nor an absolute-form `http://` or `https://` URI. An absolute-form target
  redirects to its own path and query on the redirect host, instead of to a malformed URL. When `host` is not set, a
  request whose host is not a valid host name or IP literal gets 400. The README now advises setting `host` unless an
  upstream router only forwards requests for your own domains. A configured `host` that is not a host name or IP
  literal, with an optional port, makes `install` throw `IllegalArgumentException`.
- core-utils `toObjectSecure` (R3-001): each class name is checked against the allow-list before the class is
  loaded, so a name that is not allowed loads nothing. It gets `SecurityException` whether or not the class exists;
  a missing class used to give `ClassNotFoundException`, which revealed what is on the classpath. Arrays of
  blocklisted classes are rejected even when allow-listed. A dynamic proxy is read only when every interface it
  implements is allow-listed and not blocklisted. A top-level `String`, `Class` or `ObjectStreamClass` result now
  needs its class in `allowedClasses`; a `String` nested in an allowed object still needs none. A serialized `null`
  throws the documented `ClassCastException` instead of a `NullPointerException` (R3-003).
- core-utils `maskUrlCredentials` (R3-002): every URL in the string is masked, also when only a comma or a quote
  separates it from the one before, as in CSV or compact JSON. A URL with no path used to hide the credentials of the
  next one.
- service-utils (R3-015): the Jetty admin and metrics servers' error pages show only the status code, its reason
  phrase and the request URI, in HTML, plain text or JSON. A 404 page named Jetty's servlet holder, and a 500 page
  showed the exception's class, message and causes.
- redis-utils (R3-039): only the `redis` and `rediss` schemes are accepted. `tls://`, `redis+tls://` or a misspelled
  `rediss` connected without TLS and sent the credentials in plaintext; they now throw `IllegalArgumentException`.
  So does a port outside 1-65535, which used to fail only on connecting, or one that is not a number. No error
  message repeats any part of the URL.
- redis-utils (R3-040): an escaped `:` (`%3A`) in a user name stays in the user name, and a user name with no
  password no longer gets a made-up one. The user info is now split before it is decoded, as Jedis does.
- redis-utils (R3-051): the parser checks the database index and the `protocol` itself, so a password with an
  unescaped `/` or `?` can no longer leak through Jedis's `For input string` or `Unknown protocol` messages. The path
  must be empty, `/` or `/<digits>`, and the new messages quote nothing from the URL. Indexes Jedis accepted, such as
  `/-1` and `/+3`, are now rejected.
- jetty-utils (R3-052): `JettyDsl.servletContextHandler` installs an error handler that shows only the status code,
  its reason phrase and the request URI, so a servlet exception's class, message and cause, and the "Powered by
  Jetty" footer, no longer reach the client. The block can set its own handler, or `null` for the server's. A message
  a servlet passes to `sendError(code, msg)` is replaced by the reason phrase.

### Added

- prometheus-utils `InstrumentedThreadFactory.unregister()` removes the factory's three metrics from its registry, so
  a factory with the same name can be registered there again (R3-019).
- guava-utils `java.time.Duration` overloads for `GenericMonitor.waitUntilTrueWithInterruption` (all three forms) and
  `VerboseCountDownLatch.await` (both forms), for Java callers (R3-021).

### Changed

Each of these is source-breaking for some callers, or changes behavior a caller might rely on. All are binary
compatible: no declaration is removed or changed in an ABI dump.

- grpc-utils `GrpcDsl.server` trims `bindAddress` and throws `IllegalArgumentException` when it is blank or does not
  resolve, when the server is built. `""` used to bind 127.0.0.1 silently, and the others failed only at `start()`
  (R3-043).
- grpc-utils `TlsUtils.clientTlsContextBuilder` and `serverTlsContext` no longer declare an `SSLException` they
  cannot throw. Java code that catches only `SSLException` around them no longer compiles (R3-044).
- guava-utils `ByteArray.unzip` declares `IOException`, and `Semaphore.withLock` declares `InterruptedException`, so
  Java callers must catch or declare them (R3-021).
- guava-utils `genericServiceListener` returns `Service.Listener` to Kotlin callers instead of the mutable
  `GuavaDsl.ServiceListenerHelper`. Java callers and compiled code keep the 5.3 method until 6.0.0 (R3-022).
- json-utils exports `kotlin-logging` as `api`. The deprecated `JsonElementUtils.logger` exposes `KLogger`, which a
  consumer's common, JS and wasmJs code could not compile against (R3-008).
- prometheus-utils' `jvm_memory_pool_allocated_bytes_total` is one counter per process, shared by every registry
  that registers it. It counts from the first registration in the JVM and continues across `clear()` and `forget()`
  instead of starting from zero (R3-018).
- ktor-server-utils' servlet bridge sends a `1xx`, `204`, `205` or `304` response without a body, a
  `Content-Length` or a made-up `Content-Type`, and an empty body without a content type gets none. A servlet that
  calls `sendError` or `sendRedirect` after the response is committed gets `IllegalStateException`, and the status
  and header setters do nothing once it is (R3-012, R3-013).
- ktor-server-utils `HerokuHttpsRedirect`'s `excludePrefix` and `excludeSuffix` match an absolute-form target's own
  path, so `GET http://host/health` is excluded exactly when `GET /health` is (R3-050).
- core-utils: `trimEnds` throws `IllegalArgumentException` for a length of 2^30 or more on a too-short string, as for
  any too-short one (R3-004). `isBracketed` returns `false` for a single character (R3-005). `Int.lpad` rejects a
  negative width, `Duration.format(includeMillis = false)` prints a negative duration shorter than a second as
  `0:00:00:00`, and `sleepSecs` rejects a negative time before converting it (R3-006).
- script-utils-java renders `out` and `in` type arguments as `? extends` and `? super`, so a script that relied on
  the old invariant declaration may no longer compile (R3-029). A non-generic inner class of a generic class is
  declared as its nearest nameable supertype, so a script loses that class's own members (R3-027).
- script-utils-common `ScriptEngine.resetContext()` clears the old context's engine bindings (R3-024).
- exposed-utils `upsert` throws `UnsupportedByDialectException` on H2 in MySQL or MariaDB mode before its body
  runs, as it does on MySQL (R3-042).
- zipkin-utils, redis-utils and guava-utils take core-utils as a `runtimeOnly` dependency, and grpc-utils as
  `implementation`, instead of `api`, since none of them exposes a core-utils type (R3-046). core-utils stays on consumers' runtime classpath, so
  compiled code is unaffected, but a consumer that used core-utils, or the libraries it exports (kotlinx-coroutines,
  kotlinx-datetime, kotlin-reflect, kotlin-logging), through one of these modules without declaring it must now add
  it. guava-utils still exports kotlin-logging, which its public API uses.
- prometheus-utils takes `prometheus-metrics-instrumentation-jvm` as `implementation` instead of `api`, since its
  API exposes none of that library's types (R3-047). A consumer that uses its `Jvm*Metrics` classes directly must
  declare it.

### Deprecated

- The six empty public `Companion` objects (`VerboseCountDownLatch`, `AbstractEngine`, `KtorServletService`,
  `MetricsService`, `ServletService`, `ZipkinReporterService`) are deprecated; 6.0.0 makes them private (R3-045).

### Bug fixes

- service-utils: a start that fails to register the JVM shutdown hook stops every sub-service it started (R3-016).
- redis-utils: cancelling a call while it connects closes the new client, and a close failure is kept as suppressed
  instead of being lost (R3-038).
- recaptcha-utils: when a concurrent `RecaptchaService.close()` interrupts a verification before its request
  starts, a caller that was not cancelled gets one retry, then a failed verification, instead of a
  `CancellationException` (R3-035). The `HttpClient` is built on the first verification, so an app with reCAPTCHA
  disabled opens no CIO selector (R3-036).
- prometheus-utils: `SystemMetrics.forget()` and new registries no longer leave a GC notification listener behind on
  every cycle (R3-018).
- ktor-server-utils: `getCookies()` skips cookies whose names the servlet API rejects instead of failing the request
  with a 500 (R3-014).
- script-utils: reset pooled engines no longer keep the previous script's variables reachable (R3-024); `params`
  reads its default type list under the lock `add` uses (R3-025); a value such as `IntStream.of(1, 2)` binds without
  type arguments (R3-026); a pool's `close()` closes every idle instance even when one fails (R3-031); a class without
  a canonical name fails with `ScriptException` instead of `NullPointerException` (R3-029); `KotlinScript.add`
  rejects all-underscore names and `JavaScript.import` rejects primitives, arrays and unnamed-package classes, each of
  which used to break every later evaluation (R3-028, R3-030).

### Build & tooling

- The publish recipes stop before Gradle runs when exporting the signing key or reading a keychain entry fails or
  returns nothing, instead of running Gradle with an empty secret, and `_check-gpg-env` rejects an empty signing
  passphrase. The build treats a blank `signingInMemoryKey` as missing (R3-049).
- service-utils declares `dropwizard-jmx` once, and the single-entry `dropwizard-service` bundle is gone from the
  catalog. The resolved dependencies are unchanged (R3-048).
- prometheus-utils' default-registry tests clean up in a `finally` (R3-020), and script-utils-kotlin's pool contract
  tests cover `resetEvery` (R3-033).
- Cleanups after the review fixes, with no behavior change: the publish recipes read their secrets through two Make
  functions instead of four copied blocks; guava-utils, redis-utils and zipkin-utils declare core-utils `runtimeOnly`,
  so the compiler enforces that they don't use it (the published POMs are unchanged); service-utils' admin and metrics
  servers use jetty-utils' status-only error handler instead of a copy of their own; and
  `KtorServletRequest.getCookies()` skips a name `Cookie` would reject before constructing it, so a `Cookie` header
  full of invalid names no longer costs one exception per name.
- Pin `glob` to 14.0.2 (from 10.5.0) and `minimatch` to 11.0.1 (from 9.0.9) through `yarnResolutions`, closing two
  Dependabot alerts on the JS toolchain lockfile: GHSA-3g3m-2fjr-6pw4 (medium), where glob kept walking the
  filesystem after its `AbortSignal` fired, and GHSA-g3hv-75wg-m249 (medium), a minimatch denial of service through
  brace-pattern amplification. mocha 11.7.6, the only package that uses either, asks for glob ^10 and minimatch ^9,
  which have no fixed release, so the pins cross majors; mocha calls only APIs both still export. The
  `brace-expansion` 2.1.7 pin is gone: minimatch, its only dependent, now asks for the already patched ^5.0.12,
  which resolves to 5.1.0. Build-only, with no effect on consumers.
- `make release` releases the version in `gradle.properties` from master once its release PR has merged. It runs
  `make release-check`, then `make tests`, asks before publishing, publishes and releases to Maven Central, and
  tags HEAD as the version, reusing the tag a GitHub release created first made. When the GitHub release doesn't
  exist yet, it prints the `gh release create` command. `make release-check` publishes nothing; it fails unless the
  checkout is fit to publish: a final version, a clean master at `origin/master`, dated CHANGELOG and RELEASE_NOTES
  sections, README and llms.txt bumped from the previous version, no tag of the version on another commit, every CI
  check and each required CI job passed for HEAD, and no artifact of the version on Maven Central yet.

### Documentation

- README states Gradle 9.9.3.
- AGENTS.md documents `make release` and `make release-check`, notes that a yarn resolution can cross a major
  version, and dates the coverage figures to 5.4.0. Its versioning notes describe the `@PublishedApi internal` plus
  `@JvmName` pattern for keeping a dump line while narrowing a return type, and its testing notes say
  `RecaptchaService.httpClient` is `null` until first use.
- Add `docs/CODE_REVIEW_2026-11-27.md`, a full-repo review with 49 trackable items (R3-001…R3-049): one high, 17
  medium and 31 low, with a phased plan for fixing them. R3-050 to R3-052, three low items found while fixing it,
  were added later. This release fixes all of them except what only a major release can do: R3-022's Java return
  type and R3-045's private companions remain for 6.0.0.
- The two September code reviews, whose items are all fixed, move to `docs/archive/`.
- The ktor-server-utils, core-utils, service-utils and redis-utils READMEs describe the security fixes:
  `HerokuHttpsRedirect`'s `400` responses and why to set `host`, `toObjectSecure`'s checks, error-page contents, and
  which Redis URL schemes and ports are accepted.
- The module READMEs describe the other fixes, and correct the review's documentation items: service-utils' Ktor
  plugins and Zipkin host (R3-017), redis-utils' `RedisInfo` (R3-041), recaptcha-utils' `RecaptchaResponse` (R3-037),
  grpc-utils' TLS functions (R3-044), json-utils' non-finite numbers and a missing import (R3-009, R3-010),
  core-utils' deprecated `singleAssign` (R3-007), zipkin-utils' handler overload and shutdown order (R3-023),
  email-utils' shared HTTP client and webhook verification (R3-034), and script-utils-common's pools (R3-032).
- AGENTS.md and llms.txt list the narrowed dependencies, and json-utils' exported `kotlin-logging`.

### Dependency changes

- `grpc` 1.85.1 → 1.86.0, whose `grpc-stub` and `grpc-netty` grpc-utils exports as `api`. Channels now use the
  rewritten pick-first load balancer (gRFC A62, with A61's dual-stack support) by default, unary and server-streaming
  calls defer deserializing the request until the client half-closes, and Netty gets fixes for stream resets on early
  trailers and for draining a gracefully shut down server connection before closing it
  ([1.86.0](https://github.com/grpc/grpc-java/releases/tag/v1.86.0)). grpc 1.86.0 still names netty-tcnative
  2.0.81.Final, so the catalog's 2.0.86.Final stays ahead of it.
- `ktor` 3.6.1 → 3.6.2, which ktor-client-utils, ktor-server-utils, recaptcha-utils and email-utils export as `api`:
  bug fixes only. The client fails on a streamed response that ends early instead of reading it as complete
  (KTOR-6905), a 204 No Content response no longer carries a `Content-Length` header (KTOR-10111), CIO sends the
  origin-form request target inside an HTTPS proxy tunnel (KTOR-10179), and `ktor-serialization-kotlinx` no longer
  pulls in `kotlinx-datetime` 0.8.0-0.6.x-compat (KTOR-9930) ([3.6.2](https://github.com/ktorio/ktor/releases/tag/3.6.2)).
- `jedis` 8.0.2 → 8.1.0, which redis-utils exports as `api`: Redis 8.12 commands (`ZMOVE`, `BITRANGEINTARRAY`, set
  member expiration and the `BLESS` family) and Smart Client Handoffs, which meet the maintenance notifications Redis
  Cloud and Redis Software send with relaxed timeouts and early reconnects. They are on by default for RESP3
  connections only, so a client redis-utils builds gets them only from a URL with `?protocol=3`. Bug fixes include
  `Pipeline.sync()` reporting read failures to the caller and `monitor()` no longer returning a still-monitoring
  connection to a `JedisPool` ([8.1.0](https://github.com/redis/jedis/releases/tag/v8.1.0)).
- `resend` 4.31.0 → 4.32.0, which email-utils exports as `api`: listing received emails can filter them by recipient
  and date ([4.32.0](https://github.com/resend/resend-java/releases/tag/v4.32.0)).
- Gradle wrapper 9.9.2 → 9.9.3
- Bump project version to 5.4.0

## [5.3.0] - 2026-11-23

### Added

- `runCatchingInterruptible` (core-utils, JVM only) works like `runCatchingCancellable` but also rethrows
  `InterruptedException`, for use around blocking calls. The JVM clears a thread's interrupt flag when it throws that
  exception, so a `Result` that caught it, as `runCatchingCancellable`'s does, loses the interruption.
  `runCatchingCancellable` itself is unchanged, since `InterruptedException` exists only on the JVM. The new function
  shares the `ExceptionUtilsKt` facade class with the common ones, so Java callers find all of them there.
- service-utils' `AbstractGenericService` has a `protected open val registersShutDownHook`, `true` by default. A
  subclass that runs inside a host application, which stops the service after its own work, overrides it to return
  `false`, and `startUp()` then registers no JVM shutdown hook that would stop the service on `SIGTERM`.

### Changed

- service-utils' services log less at INFO: one line per lifecycle milestone (each service running or terminated,
  and all of a service's services healthy or stopped) and anything that went wrong. Feature setup, such as "Metrics
  service disabled", "Enabling JMX metrics" and "Adding service", moves to DEBUG. guava-utils'
  `genericServiceListener`, which every service installs, logs its starting and stopping transitions at DEBUG
  instead of INFO; running, terminated and failed are unchanged.
- The JVM shutdown hook from service-utils' `shutDownHookAction` logs its "shutting down" and "shut down complete"
  lines at INFO, through the `com.pambrose.common.service.AbstractGenericService` logger, instead of printing them
  to stderr. A logging framework that stops itself in a shutdown hook of its own, such as Log4j 2 by default, can
  drop them.
- service-utils' `AbstractGenericService` holds its Dropwizard exporter by the `MultiCollector` interface rather than
  as a `DropwizardExports`, so none of its declarations names a type from service-utils' runtime-only dependencies.
  A consumer's Dokka, which reads the class with the consumer's compile classpath, no longer reports that type as
  unresolved. The field is private, so the API is unchanged.
- email-utils' default stylesheet, `css/email.css`, puts each declaration on its own line, as Codacy's Stylelint asks.
  The rules are unchanged, so emails render as before, though the stylesheet embedded in each one is longer by its
  added whitespace.

### Build & tooling

- `make publish-snapshot` and `make publish-maven-central` read the Maven Central credentials, a user token's name and
  password from central.sonatype.com, from the macOS keychain entries `maven-central-username` and
  `maven-central-password` (account `maven-central`), as they already read the signing key's passphrase. The
  credentials reach only the publishing commands, as `ORG_GRADLE_PROJECT_mavenCentralUsername` and
  `ORG_GRADLE_PROJECT_mavenCentralPassword`, so they no longer need to be in `~/.gradle/gradle.properties`, which
  every Gradle build on the machine reads. A new `_check-maven-central-env` step fails either target before Gradle
  starts when an entry is missing or empty, naming the entry and the `security add-generic-password` command that
  adds it.
- `configureKotlinMultiplatform()` in the root build script hands its test-task setup to a new `configureKmpTests()`,
  bringing it back under detekt's 60-line `LongMethod` limit. Codacy analyzes the build scripts, which the local
  detekt tasks skip, and reported the function at 65 lines after the test-fork setting was added.
- Codacy's detekt reads `config/detekt/detekt.yml` instead of Codacy's own rule set, which reported rules the config
  turns off, such as `LongParameterList` on public API that only a major release could change, and test code the
  config excludes. Codacy now reports what the local detekt tasks do, plus the build scripts. The setting lives on
  codacy.io, and AGENTS.md describes it.
- The KMP modules' test tasks run in up to eight forks on a developer's machine and in one on GitHub-hosted runners,
  which GitHub Actions marks through `RUNNER_ENVIRONMENT`, so the timing-sensitive specs don't race other test JVMs
  for CPU in CI. The JVM modules keep Gradle's default of one fork.
- The workflows move to `actions/setup-java` 6.3.0, `gradle/actions/setup-gradle` 6.4.1 and
  `zizmorcore/zizmor-action` 0.8.1, which runs zizmor 1.32 (#227, #228, #234, #238). setup-java 6.3.0 no longer
  registers its Java problem matcher by default. The matcher turned javac and Maven compiler messages and uncaught
  `Exception in thread` lines into annotations, and the last `test` run on master with it registered had none, so
  CI's annotations are unchanged.

### Documentation

- README states Gradle 9.9.2.
- The core-utils README describes `runCatchingInterruptible` and lists it in the API reference.
- The service-utils README describes embedding a service with `registersShutDownHook`, which lines each service logs
  at INFO, and what its JVM shutdown hook logs. The guava-utils README gives the level at which
  `genericServiceListener` logs each transition.
- llms.txt mentions `runCatchingInterruptible` under core-utils and `registersShutDownHook` under service-utils.
- AGENTS.md describes the Maven Central keychain entries, Codacy's detekt setup and the KMP modules' test forks, gives
  the convention plugins' Kotest and logback defaults as of 1.1.10, and dates the coverage figures to 5.3.0.

### Dependency changes

- `kotlinx-serialization-json` 1.12.0 → 1.13.0, which json-utils and email-utils export as `api`. It reverts 1.12.0's
  exception rework: Json no longer wraps the exceptions thrown by serializers, including custom serializers and
  `@Serializable` constructors, in a `JsonException`, so such an exception reaches the caller as thrown again, as
  before 5.1.2. Malformed input and missing fields still fail with a `SerializationException`, and none of the
  `@Serializable` types in this library throws anything else. `JsonElement.toString` is up to twice as fast
  ([1.13.0](https://github.com/Kotlin/kotlinx.serialization/releases/tag/v1.13.0)).
- `netty-tcnative-boringssl-static` 2.0.84.Final → 2.0.86.Final, a runtime dependency of grpc-utils: fixes for
  several native memory leaks and an out-of-bounds read in ALPN protocol selection, and the macOS native library now
  needs macOS 11 or later
  ([2.0.85.Final](https://github.com/netty/netty-tcnative/compare/netty-tcnative-parent-2.0.84.Final...netty-tcnative-parent-2.0.85.Final)).
  2.0.86.Final wipes session ticket keys before freeing them, validates the ALPN and NPN protocol lists, rejects
  negative certificate-list sizes and session timeouts that do not fit in 32 bits, and keeps the selected credential
  after the handshake completes
  ([2.0.86.Final](https://github.com/netty/netty-tcnative/compare/netty-tcnative-parent-2.0.85.Final...netty-tcnative-parent-2.0.86.Final)).
  It stays ahead of the 2.0.81.Final that grpc 1.85.1 pins.
- `guava` 33.7.2-jre → 33.8.0-jre, which guava-utils exports as `api`: `HashBiMap` and `LinkedHashMultimap`'s value
  sets defend against hash flooding
  ([GHSA-v5x9-67m3-7m56](https://github.com/google/guava/security/advisories/GHSA-v5x9-67m3-7m56)). A few methods of
  `ForwardingMap.StandardValues` became `final` by accident, which Guava says its next release will undo
  ([33.8.0](https://github.com/google/guava/releases/tag/v33.8.0)).
- `ktor` 3.6.0 → 3.6.1, which ktor-client-utils, ktor-server-utils, recaptcha-utils and email-utils export as `api`:
  bug fixes only. A malformed request path fails with a `BadRequestException` again, as before 3.6.0 (KTOR-10023),
  a CIO keep-alive connection no longer hangs when a response fails before writing any bytes (KTOR-10037), and a
  client connection leak is fixed (KTOR-7175) ([3.6.1](https://github.com/ktorio/ktor/releases/tag/3.6.1)).
- `exposed` 1.6.0 → 1.6.1, which exposed-utils exports as `api`: bug fixes, among them a thread-safe JDBC and R2DBC
  transaction context registry (EXPOSED-1097) and `LocalDateTimeColumnType` reading datetimes before the Unix epoch
  correctly ([1.6.1](https://github.com/JetBrains/Exposed/blob/main/CHANGELOG.md#161)). `exposed-jodatime` moves
  joda-time to 2.15.1.
- `jetty` 12.1.14 → 12.1.15, which jetty-utils exports as `api`: bug fixes, among them a positive cookie `Max-Age`
  taking precedence over an expired `Expires`, `HttpCookieUtils` honoring `expires`, and an off-by-one in `HttpURI`'s
  path character validation ([12.1.15](https://github.com/jetty/jetty.project/releases/tag/jetty-12.1.15)).
- `resend` 4.29.0 → 4.31.0, which email-utils exports as `api`: inbox drafts accept `path` attachments, automations'
  send-email steps take a `topic_id`, and domains gain forge activation methods
  ([v4.30.0](https://github.com/resend/resend-java/releases/tag/v4.30.0),
  [v4.31.0](https://github.com/resend/resend-java/releases/tag/v4.31.0)).
- `kotlin-logging` 8.0.4 → 8.0.7, which core-utils' JVM artifact exports as `api`: `logger.at(...)` reports the right
  caller, and `withLoggingContextAsync` keeps its entries off the thread MDC and ignores its now-deprecated
  `restorePrevious` parameter. Nothing in this library calls either.
- `kotest` 6.2.6 → 6.2.7 (tests only), for every module and the Kotest Gradle plugin
- `mockk` 1.14.11 → 1.14.12 (tests only)
- `logback` 1.6.6 → 1.6.8 (tests only)
- `ksp` 2.3.12 → 2.3.14 (build only), which the Kotest Gradle plugin requires
- Dokka 2.2.0 → 2.3.0 (build only)
- `pambrose-gradle-plugins` 1.1.8 → 1.1.10 (build only). 1.1.9 left the convention plugins unchanged, and 1.1.10
  moves `com.pambrose.testing`'s default Kotest and logback to 6.2.7 and 1.6.8, the versions the catalog already
  sets through `configureTestingVersions()`, so every module tests as before. The compiler stays Kotlin 2.4.21.
- `io.github.ben-manes.versions` 0.66.0 → 0.67.0
- PIT (`pitest-command-line`) 1.30.1 → 1.30.2 (mutation testing only)
- Gradle wrapper 9.8.2 → 9.9.2
- Bump project version to 5.3.0

## [5.2.0] - 2026-10-28

### Added

- `SystemMetrics.forget(registry)` (prometheus-utils) forgets which metric sets `initialize` registered with a
  registry, so the next `initialize` registers them again. `initialize` remembers each set it registered, per
  registry, and so never registered a set again once `PrometheusRegistry.clear()` had removed it; a test harness
  that clears and reuses the default registry between specs had no way back short of reflection. `forget` does not
  unregister anything, and leaves what was registered with other registries; `registry` defaults to the default
  registry.

### Build & tooling

- Pin `serialize-javascript` to 7.1.3 (from 7.0.5) through `yarnResolutions`, closing two Dependabot alerts on the JS
  and wasm toolchain lockfiles for GHSA-m5mm-p8h7-m29v (low): an unescaped `</script` at the end of a serialized
  function body allowed cross-site scripting. Build-only, with no effect on consumers.
- The workflows move to `actions/setup-java` 6.1.0 and `zizmorcore/zizmor-action` 0.7.1, which runs zizmor 1.31.1
  (#224).

### Documentation

- The prometheus-utils README describes when to call `SystemMetrics.forget` and lists it in the API reference.
- AGENTS.md dates the tcnative note and the coverage figures to 5.2.0.
- Bump project version to 5.2.0

## [5.1.2] - 2026-10-25

### Build & tooling

- Pin `brace-expansion` to 2.1.7 (from 2.1.4) through `yarnResolutions`, closing six Dependabot alerts on the JS and
  wasm toolchain lockfiles: GHSA-6j4f-fj2g-mc7p and GHSA-qhr7-859c-m2p7 (high) and GHSA-q2hr-2g5m-vwhr (medium).
  Dependabot cannot fix them itself, since `kotlin-js-store/` holds lockfiles but no `package.json`. Build-only, with
  no effect on consumers.
- A new scheduled `Cleanup` workflow deletes workflow runs older than 90 days every Monday, keeping the 10 newest of
  each workflow that still exists. A workflow whose file was removed keeps none, since no new run would ever push its
  last ones out. GitHub expires the logs at 90 days but never deletes the run records. A manual run can be a dry run
  that only lists what it would delete.
- `make versions` prints one report for the whole build, listing only the dependencies and plugins with newer
  versions and any that could not be checked, through a report formatter in `configureVersions()`. The new
  `make versions-all` prints the plugin's full report, up-to-date entries included. The versions plugin is now applied
  to the root project alone, which merges every module's dependencies and also checks the plugins in the root
  `plugins` block. Each module used to run its own report, and none of them looked at the root buildscript, so plugins
  that share no version with a library (KSP, maven-publish, the convention plugins, kotlinter, the PIT plugin and the
  versions plugin itself) were never reported.
- The JVM modules test on the catalog's Kotest and logback, like the KMP modules. `configureTestingVersions()` sets
  them through the `com.pambrose.testing` convention plugin's `pambroseTesting` extension, so a catalog bump no longer
  waits for a convention-plugin release, as Kotest 6.2.6 had to against 1.1.7's 6.2.5. The defaults of 1.1.8 match
  the catalog again.
- The root build script adds each module to the root `dokka` and `kover` configurations through
  `dependencies.project(path)` rather than the `Project` itself, which Gradle 9 deprecates and Gradle 10 rejects.
- The detekt baseline support is gone: `make detekt-baseline`, the shared `config/detekt/baseline.xml` lookup and the
  aggregate `detektBaseline` wiring. No baseline was ever committed, and a shared file could not work, since every
  module's baseline tasks wrote the same path. Without one, `make detekt-baseline` wrote a separate baseline file for
  every source set of every module.
- `make versions` no longer offers a pre-release with no delimiter before its qualifier, such as Jython's `2.7.5b1`,
  as an update to a stable version.
- CodeScene reviews every pull request through its GitHub App, with the Bare Minimum quality gates: the check fails
  when a change lowers a hotspot's Code Health, adds unhealthy new code, or breaks a critical Code Health rule.
- `make ci` runs the CI jobs this host can run, with the commands a pull request's run uses: zizmor, `build`, the
  local publish (into `build/ci-m2` rather than `~/.m2`), the Kover XML report, the Apple tests on macOS and the
  KDocs. The native-windows job and the Codecov upload do not run locally.
- `make mutation` runs PIT 1.30.1 rather than the pitest plugin's default 1.22.1. The catalog's `pitest` version sets
  it, and Dependabot now tracks it.

### Tests

- The 66 specs whose `init` block ran past 70 lines of code, which CodeScene reported as a Large Method, now have
  an `init` that only calls `private fun <topic>Tests()` functions. Each function registers one group of related
  tests and stays under detekt's 60-line `LongMethod` limit. The tests themselves are unchanged. Local declarations
  that several groups use became private members, and tests that share mutable state keep their original order. In
  `JsonIntegrationTest`, a JSON fixture and a `buildJsonObject` builder moved out of the two tests too large for any
  group.

### Documentation

- CLAUDE.md is renamed to AGENTS.md, and the comments in the root build script and `codecov.yml` that point to it
  follow.
- AGENTS.md describes that spec layout, so new tests go into a group rather than back into `init`.
- AGENTS.md notes that a Dependabot alert on `kotlin-js-store/` has to be fixed through `yarnResolutions`, because
  Dependabot's own fix job fails there.
- AGENTS.md describes the `Cleanup` workflow and why it leaves caches and artifacts alone, `make versions-all`,
  `make ci` and the CodeScene pull request check.
- AGENTS.md describes how the convention plugin's Kotest and logback versions follow the catalog, updates the
  tcnative note for grpc 1.85.1, and dates the coverage figures to 5.1.2. The catalog and Dependabot comments on
  tcnative no longer say it must match grpc's pin, which it deliberately runs ahead of.
- service-utils' README says the Prometheus duplicate-family failure it describes still holds in 1.10.0.
- README states Gradle 9.8.2, lists `make ci` and shows a CodeScene code-health badge.

### Dependency changes

- `exposed` 1.5.0 → 1.6.0. 1.5.1 is a SQL injection fix that exposed-utils passes on to consumers through its `api`
  dependencies ([EXPOSED-909, EXPOSED-1093](https://github.com/JetBrains/Exposed/blob/main/CHANGELOG.md#151)). The
  string arguments of `locate()`, `concat()`, `groupConcat()`, `match()` and the JSON `extract()`, `exists()` and
  `contains()` are bound as query parameters instead of being concatenated into the SQL. An argument the caller
  escaped itself, for example by doubling its single quotes, now reaches the database with the escaping intact.
  exposed-utils calls none of these functions itself. 1.6.0 lists no breaking changes; among its JDBC and core fixes,
  batch inserts bind column defaults (EXPOSED-1088) and a DAO entity deleted before flush is no longer inserted
  (EXPOSED-1092) ([1.6.0](https://github.com/JetBrains/Exposed/blob/main/CHANGELOG.md#160)). `exposed-jodatime`
  moves joda-time to 2.14.4.
- `grpc` 1.84.1 → 1.85.1, which grpc-utils exports as `api`. Unary and server-streaming calls defer deserializing the
  request until the client half-closes, and a call cancelled first discards it unread; xDS certificate updates no
  longer risk a `ConcurrentModificationException`; and a GOAWAY frame with an unrecognized HTTP/2 error code no
  longer makes Netty clients throw a `NullPointerException` and leave RPCs hanging until their deadline. grpc-netty
  moves to Netty 4.2.17. grpc 1.85.1 still pins `netty-tcnative-boringssl-static` 2.0.81.Final, so the catalog's
  2.0.84.Final stays ahead of it.
- `kotlinx-serialization-json` 1.11.0 → 1.12.0, which json-utils and email-utils export as `api`. Every exception
  thrown during deserialization, including from custom serializers and `@Serializable` constructors, now reaches the
  caller as a `JsonException`, still a `SerializationException`. JSON nesting depth is limited, so deeply nested input
  fails with a `JsonDecodingException` instead of a stack overflow. Much of the Json and core API is now stable
  ([1.12.0](https://github.com/Kotlin/kotlinx.serialization/releases/tag/v1.12.0)).
- `prometheus` 1.9.0 → 1.10.0, which prometheus-utils and service-utils export as `api`: an option to keep metric
  suffixes in OpenMetrics 2.0, and dependency updates.
- `kotest` 6.2.5 → 6.2.6 (tests only), for every module and the Kotest Gradle plugin.
- `logback` 1.6.5 → 1.6.6 (tests only)
- `resend` 4.28.0 → 4.29.0, which email-utils exports as `api`: an inboxes API, a per-request timeout in
  `RequestOptions`, and `CreateEmailOptions`' builder copying the lists and maps it is given
  ([v4.29.0](https://github.com/resend/resend-java/releases/tag/v4.29.0)).
- `pambrose-gradle-plugins` 1.1.7 → 1.1.8, whose only change is the convention plugin's default Kotest and logback
  (6.2.6 and 1.6.6). The compiler stays Kotlin 2.4.21.
- `io.github.ben-manes.versions` 0.65.0 → 0.66.0
- PIT (`pitest-command-line`) 1.22.1 → 1.30.1 (mutation testing only)
- Gradle 9.8.1 → 9.8.2
- Bump project version to 5.1.2

## [5.1.1] - 2026-10-08

### Breaking

This patch release drops two published signatures, a one-off exception to the versioning policy in CLAUDE.md.

- core-utils `DateUtils.toCreated` is removed. It formatted a label specific to Canvas Cache and has moved back there;
  callers can write `"(Created ${toMMDDYYYYHHMM()})"`. Code compiled against 5.1.0 that calls it fails with
  `NoSuchMethodError`.
- core-utils' two-receiver `with(a, b) { ... }` (`ScopeFunctions.kt`) is removed, with its tests and its core-utils
  README entry. It was `inline`, so Kotlin code already compiled against 5.1.0 carries its body and keeps working;
  source that calls it can nest the standard library's `context(a) { context(b) { ... } }` instead.

### Build & tooling

- A new `zizmor` workflow audits the GitHub Actions workflows and the Dependabot config on every push and pull
  request, and `make zizmor` runs the same audit locally.
- Dependabot version updates now have a 7-day cooldown, as zizmor's `dependabot-cooldown` audit requires, so a
  release is proposed only once it is a week old. Security updates are not delayed.

### Documentation

- llms.txt no longer says the `kotlin-scripting-*` artifacts are pinned to 2.4.10; they have followed the catalog's
  Kotlin version since `KotlinScript` moved its variables into a single `ScriptVariables` holder.
- README and llms.txt state Kotlin 2.4.21, README states Gradle 9.8.1, and README lists `make zizmor` among the
  development commands and zizmor under Code Quality.
- CLAUDE.md covers the `zizmor` workflow and `make zizmor`, the Dependabot cooldown, tcnative running ahead of grpc's
  pin, and the 5.1.1 removals as a one-off exception to the versioning policy, and updates the coverage figures.

### Dependency changes

- `guava` 33.7.1-jre → 33.7.2-jre, a security fix
  ([GHSA-xxph-c9ww-hj94](https://github.com/google/guava/security/advisories/GHSA-xxph-c9ww-hj94)) that guava-utils
  and service-utils pass on to consumers through their `api` dependencies
- Kotlin 2.4.20 → 2.4.21: the compiler (through `pambrose-gradle-plugins`), `kotlin-reflect`, which core-utils
  exports as `api`, and the `kotlin-scripting-*` artifacts
- `grpc` 1.84.0 → 1.84.1
- `netty-tcnative-boringssl-static` 2.0.81.Final → 2.0.84.Final, ahead of the 2.0.81.Final that grpc 1.84.1 pins.
  Its per-platform classifiers are unchanged, so grpc-utils' explicit list still matches.
- `jetty` 12.1.13 → 12.1.14
- `jedis` 8.0.1 → 8.0.2
- `resend` 4.27.0 → 4.28.0
- `pambrose-gradle-plugins` 1.1.6 → 1.1.7, which also moves the convention plugin's test-runtime logback to 1.6.5
- `logback` 1.6.4 → 1.6.5 (tests only)
- `kover` 0.9.9 → 0.9.11
- `io.github.ben-manes.versions` 0.64.0 → 0.65.0
- Gradle 9.8.0 → 9.8.1
- `gradle/actions/setup-gradle` 6.3.0 → 6.4.0 (CI)
- Bump project version to 5.1.1

## [5.1.0] - 2026-09-27

### Added

- service-utils `MetricsConfig` has three new flags, `bufferPoolExportsEnabled`, `compilationExportsEnabled` and
  `nativeMemoryExportsEnabled`, all `false` by default and placed after `host`. `AbstractGenericService` passes them
  to the matching `SystemMetrics.initialize` parameters added in 5.0.0, so a `GenericService` or `GenericKtorService`
  can now export the buffer pool, JIT compilation and native memory metrics too. Native memory metrics appear only
  when the JVM runs with `-XX:NativeMemoryTracking=summary` (or `detail`).

### Changed

- Java code calling the `MetricsConfig` constructor or `copy` now passes all 13 arguments. The 10-argument forms
  stay in the ABI, hidden, for callers compiled against 5.0.0. Kotlin calls compile unchanged.

### Documentation

- The service-utils README example and API reference show the new `MetricsConfig` flags, the prometheus-utils
  README maps each `SystemMetrics` flag to its `MetricsConfig` property, and the root README lists the new metrics.
- CLAUDE.md describes how a public data class gains a property in a minor release (hidden overloads of the old
  constructor and `copy`), in place of an outdated `SamplerGaugeCollector` example, and updates the coverage figures.

### Dependency changes

- `resend` 4.26.0 → 4.27.0
- `h2` 2.5.250 → 2.5.252 (tests only)
- Bump project version to 5.1.0

## [5.0.0] - 2026-09-25

### Breaking

These change the published API or dependency lists, so under the versioning policy in CLAUDE.md they need a major
release.

- prometheus-utils and service-utils move from the Prometheus Java client 0.16.0 (`io.prometheus:simpleclient*`, the
  last and unmaintained 0.x release) to 1.9.0 (`io.prometheus:prometheus-metrics-*`). The client's types appear in
  both modules' public API and are exported as `api`, so imports, the registry type and builder calls change, and
  several exposed metric names change. See [Migrating from 4.x: Prometheus Java client 1.x](#migrating-from-4x-prometheus-java-client-1x).
- ktor-server-utils `KtorServletRequest` and `KtorServletResponse` are internal; mount servlets with `Route.servlet`.
- service-utils `jmxReporter`, `metricsService`, `zipkinReporterService` and `servletService` have private setters.
- script-utils-common `AbstractScript.valueMap` is a read-only `Map`, and `AbstractEnginePool.channel` is private.
- `ExposedUtils`, `RedisUtils.RedisInfo` and `RecaptchaService.RecaptchaResponse` are internal, and the companion
  objects of `LambdaServlet`, `VersionServlet`, `SamplerGaugeCollector` and `ResendService` are private.
- Narrower dependencies. Add any of these yourself if your code used them without declaring them:
  - core-utils no longer exports kotlinx-serialization-json on any platform, nor kotlin-logging on JS, wasm and
    native (the JVM artifact still exports kotlin-logging).
  - jetty-utils, dropwizard-utils and ktor-client-utils no longer depend on core-utils; prometheus-utils and
    exposed-utils depend on kotlin-logging instead of core-utils.
  - grpc-utils no longer ships grpc-protobuf and grpc-services.
  - service-utils no longer ships Ktor's call-logging and compression plugins.

### Migrating from 4.x: Prometheus Java client 1.x

Code changes:

- Dependencies, all at 1.9.0. No `simpleclient` artifact remains on the classpath. If your own code uses the 0.x API,
  keep `io.prometheus:simpleclient:0.16.0` declared yourself. That alone compiles, but those metrics are then no
  longer served by `MetricsService` or any 1.x registry; to keep serving them, also take the incremental path
  below.

  | 0.16.0                                       | 1.9.0                                                         | Brought in by                                                                               |
  |----------------------------------------------|---------------------------------------------------------------|---------------------------------------------------------------------------------------------|
  | `io.prometheus:simpleclient`                 | `io.prometheus:prometheus-metrics-core`                       | prometheus-utils (`api`); service-utils exports only its `prometheus-metrics-model` (`api`) |
  | `io.prometheus:simpleclient_hotspot`         | `io.prometheus:prometheus-metrics-instrumentation-jvm`        | prometheus-utils (`api`)                                                                    |
  | `io.prometheus:simpleclient_servlet_jakarta` | `io.prometheus:prometheus-metrics-exporter-servlet-jakarta`   | service-utils (`implementation`)                                                            |
  | `io.prometheus:simpleclient_dropwizard`      | `io.prometheus:prometheus-metrics-instrumentation-dropwizard` | service-utils (`implementation`)                                                            |

- Every `registry` parameter takes `io.prometheus.metrics.model.registry.PrometheusRegistry` (default
  `PrometheusRegistry.defaultRegistry`) instead of `io.prometheus.client.CollectorRegistry`: `PrometheusDsl`,
  `SamplerGaugeCollector`, `InstrumentedThreadFactory`, `SystemMetrics.initialize`, and the new one on
  `MetricsService`.
- `PrometheusDsl` blocks receive the 1.x builders (`io.prometheus.metrics.core.metrics.Counter.Builder` and so on)
  and return the 1.x `Counter`, `Gauge`, `Histogram` and `Summary`:
  - `labelNames(...)` is unchanged on the builders; a labelled child is `metric.labelValues(...)`, not
    `metric.labels(...)`.
  - Histogram `buckets(...)` is `classicUpperBounds(...)`; summary `quantile(q, err)` is unchanged.
  - There is no `namespace()` or `subsystem()`; put the full name in `name(...)`.
- `SamplerGaugeCollector` implements the 1.x `io.prometheus.metrics.model.registry.Collector` instead of
  `io.prometheus.client.Collector` and `Collector.Describable`: `collect()` returns a `GaugeSnapshot`, `describe()`
  is gone, and `getMetricFamilyDescriptor()` is new. It still registers itself when constructed and is still removed
  with `registry.unregister(collector)`. The hidden `(name, help, labelNames, data)` constructor is removed.
- `SystemMetrics.initialize` has three new flags, `enableBufferPoolExports`, `enableCompilationExports` and
  `enableNativeMemoryExports`, all `false` by default, after the six existing ones and before `registry`. Kotlin
  calls compile unchanged unless they pass `registry` positionally. From Java, the `@JvmOverloads` overload that
  takes a registry now takes nine booleans before it, so a call passing six booleans and a registry needs three more
  `false`s. `enableMemoryPoolsExports` now also registers `JvmMemoryPoolAllocationMetrics`. Each metric set is registered all or nothing.
- service-utils `MetricsService` has a new `registry` parameter, between `host` and `initBlock`, that selects the
  registry to serve. Trailing-lambda and named calls compile unchanged; a call passing `initBlock` as the fourth
  positional argument must name it. The constructor has no `@JvmOverloads`, so Java callers now pass all five
  arguments. The endpoint is served by the 1.x `PrometheusMetricsServlet` instead of
  `MetricsServlet`: the Prometheus text format by default and OpenMetrics when the `Accept` header asks for it, with
  the same `Content-Type` values as before for plain and OpenMetrics 1.0 scrapes. Unlike 0.16, it can also answer
  protobuf (and OpenMetrics 2.0, when enabled) when the `Accept` header asks for one of those instead.
- service-utils now exports `prometheus-metrics-model` as `api`, since `MetricsService`'s signature includes its
  `PrometheusRegistry`.
- `AbstractGenericService` registers the 1.x `DropwizardExports` with `PrometheusRegistry.defaultRegistry` while it
  runs, as before.

Exposed metrics (check dashboards, alerts and recording rules):

- JVM metrics put the unit last (`enableMemoryPoolsExports`):
  - `jvm_memory_bytes_{used,committed,max,init}` → `jvm_memory_{used,committed,max,init}_bytes`
  - `jvm_memory_pool_bytes_{used,committed,max,init}` → `jvm_memory_pool_{used,committed,max,init}_bytes`
  - `jvm_memory_pool_collection_*_bytes`, and the garbage collector, thread, class loading and process metrics, keep
    their names.
- `jvm_info` → `jvm_runtime_info` (OpenMetrics family `jvm` → `jvm_runtime`), with help text `JVM runtime info`.
- The `_created` series of every counter, histogram and summary are no longer exposed, in either format. The
  client's `io.prometheus.exporter.include_created_timestamps=true` property brings them back. The client reads it
  once, at first use: set it as a system property, in `prometheus.properties`, or through the
  `IO_PROMETHEUS_EXPORTER_INCLUDE_CREATED_TIMESTAMPS` environment variable.
- A Dropwizard `Counter` bridged by `AbstractGenericService` is exposed as a counter named `<name>_total`, not a
  gauge named `<name>`. Dropwizard timers, histograms, meters and gauges keep their shape; a meter's help text now
  names the `_total` form.
- New series, only when enabled: `jvm_buffer_pool_{used_bytes,capacity_bytes,used_buffers}`,
  `jvm_compilation_time_seconds_total`, and the native memory metrics, which appear only when the JVM runs with
  `-XX:NativeMemoryTracking=summary` (or `detail`). `enableMemoryPoolsExports` adds
  `jvm_memory_pool_allocated_bytes_total{pool}`, updated after each GC.
- Format details that matter only to code matching the text, not to Prometheus: OpenMetrics output has `# UNIT`
  lines, label lists have no trailing comma, `_bucket` and `_count` values print as integers (`1`, not `1.0`), and
  families are sorted by name.
- Unchanged: `Content-Type` headers, label names, and the series of `PrometheusDsl` metrics,
  `SamplerGaugeCollector` and `InstrumentedThreadFactory` (apart from `_created`).

1.9.0 client behaviour to be aware of:

- Any non-empty UTF-8 string is a valid metric name (`queue-depth`, `a.b`); the exposition formats escape it. Label
  names starting with `__` are still rejected.
- A registry accepts a second metric with the same name and a different set of label names when its type, help
  and unit match. The same name with the same label names still throws `IllegalArgumentException`.
- Calling the client's `JvmMetrics.builder().register()` after `SystemMetrics.initialize` on the same registry throws
  part-way and may leave some of its metrics registered; a retry is a no-op, because `JvmMetrics` marks the registry
  done before registering. The reverse order works: `SystemMetrics` skips the metric sets
  already present with a warning.
- Unlike 0.16, a name collision between two collectors on the same registry (two `AbstractGenericService` instances
  sharing a Dropwizard metric name, or a Dropwizard metric matching a native metric of the same type) fails every
  scrape of that registry with an HTTP 500, rather than serving duplicate or merged families.

Incremental path: a consumer with its own 0.x instrumentation keeps `io.prometheus:simpleclient:0.16.0` declared
(the bridge declares it only as `provided`), adds `io.prometheus:prometheus-metrics-simpleclient-bridge:1.9.0`, and
calls `SimpleclientCollector.builder().register()`
(or `.collectorRegistry(oldRegistry).register(newRegistry)`) to expose its 0.x collectors through the 1.x registry
while it migrates.

### Changed

- Kotlin is no longer held at 2.4.10: the catalog, the `kotlin-scripting-*` artifacts and `kotlin-reflect` all move to
  2.4.20, the compiler the build already used. The regression that caused the hold came from `KotlinScript` binding
  each variable as its own engine binding, which is fixed below.
- script-utils-kotlin `KotlinScript` stores its variables in a single `ScriptVariables` holder, the only engine
  binding, and reads them from it in the generated declarations. `bindings` and `__variables` are now reserved names.
- script-utils `KotlinExprEvaluatorPool` resets an evaluator's context every 20 returns (`resetEvery`), not on every
  return, which made a pooled evaluation about four times slower. `AbstractExprEvaluatorPool` takes `resetEvery`; its
  one-argument constructor keeps resetting on every return.
- service-utils `ServletGroup.addServlet` and `HttpServletGroup.addServlet` add a missing leading slash to the path,
  so `"ping"` and `"/ping"` register one endpoint and the later servlet replaces the earlier one. Before, both were
  registered: the Jetty admin server failed to start with "Multiple servlets map to path /ping", and the Ktor one
  kept serving the first.
- service-utils' Jetty admin and metrics servers no longer send a `Server: Jetty(…)` header or a version on error
  pages, and their error pages no longer include stack traces.
- grpc-utils `GrpcDsl.channel` defaults `enableRetry` to `true`, grpc-java's own default. 4.1.0 made the default
  `false` call `disableRetry()`, which also turned off transparent retries (for example on a refused stream during a
  server restart) on every channel that never mentioned retry.
- json-utils `String.toJsonElement(verbose)` is renamed `parseJson`; the old name is deprecated. It shadowed the
  generic `T.toJsonElement()`, so `"42"` parsed to a number on a `String` but serialized to a string in generic code.
- json-utils `parseJson`, and so `reformatJson`, rejects unquoted tokens that are not JSON literals (`hello`, `007`,
  `+3`, `0x10`) with `SerializationException`. kotlinx's tree parser accepted them, and they were re-encoded
  differently on each platform.
- json-utils `intValue` and `intValueOrNull` accept only JSON integers, as `isNumber` and `doubleValue` already did:
  `007`, `+5` and non-ASCII digits are rejected.
- json-utils: a missing-key error names the key and the keys present instead of quoting the document.
- exposed-utils `upsert(conflictIndex)` throws `IllegalArgumentException` for a functional or partial index, and
  `UnsupportedByDialectException` on MySQL and MariaDB, whose `ON DUPLICATE KEY UPDATE` cannot target one index.
- exposed-utils `KotlinSqlLogger` logs at debug level, like Exposed's own SQL logger, since each statement carries its
  bound values.
- ktor-server-utils: the response a servlet mounted with `Route.servlet` writes to implements the date and int header
  setters, `flushBuffer`, `resetBuffer` and `reset`, ignores `setContentLength`, and accepts the `null` arguments the
  servlet spec defines.
- redis-utils `newRedisClient` accepts -1 (unlimited) for `maxIdleSize`, and warns when `minIdleSize` exceeds it.
- core-utils `Duration.format()` renders `-INFINITE` as the mirror of `INFINITE` instead of overflowing, and a
  negative duration under a millisecond has no sign.
- core-utils `SingleAssignVar.singleAssign` is deprecated in favour of `AtomicDelegates.singleSetReference`.
- core-utils: a repository path counts as a full URL only when it starts with a scheme (`https://…`), not when
  `://` appears anywhere in it.
- guava-utils `GenericMonitor` logs a deprecation warning for a negative `maxWait`, which will stop meaning
  "wait forever" in a future major release.
- prometheus-utils `SamplerGaugeCollector` rejects an empty metric name, an invalid label name and a repeated label
  name (including `a.b` and `a_b`) at construction, rather than producing an exposition Prometheus rejects. The Java
  constructor `(name, help, labelNames, data)`, which threw for any labels, is removed.
- jetty-utils `LambdaServlet` (and so `VersionServlet`) no longer appends a platform line separator to the body.
- recaptcha-utils: a verification after `RecaptchaService.close()` builds a new HTTP client instead of failing,
  so Ktor auto-reload and successive `testApplication`s keep verifying.
- grpc-utils `GrpcDsl.server` and `GrpcDsl.channel` throw `IllegalArgumentException` with a clear message for the
  Netty transport's missing host or out-of-range port, instead of failing inside Netty.

### Added

- `common-utils-bom`, a BOM that aligns every module (and the multiplatform modules' `-jvm` artifacts) on one version.
- json-utils `longValue`, `longValue(vararg keys)` and `longValueOrNull(vararg keys)`.
- core-utils repository files (`GitHubFile`, `GitLabFile`, `AbstractRepo.file`) take connect and read timeouts, and
  `UrlSource` has a constructor taking `java.time.Duration` timeouts for Java callers.
- guava-utils `GenericIdleService` and `GenericExecutionThreadService` have `startSync`/`stopSync` overloads taking
  `java.time.Duration`.
- jetty-utils `JettyDsl.server(port, host)` binds its connector to one address.
- grpc-utils `GrpcDsl.server(bindAddress = …)` listens on one address.
- ktor-server-utils: the request a servlet mounted with `Route.servlet` receives implements `getCookies`,
  `getDateHeader`, `getIntHeader`, `getRequestURL`, `isSecure`, `getCharacterEncoding`, `getContentLength`,
  `getDispatcherType` and `getServletContext`.

### Bug fixes

- script-utils-kotlin `KotlinScript`: binding a lambda or a JDK-internal class (`String.CASE_INSENSITIVE_ORDER`) no
  longer breaks every later evaluation, and a variable named `a_tmp` no longer reads `a`'s value.
- script-utils: a `Charset` or other value whose class sits in an unexported JDK package is declared as an exported
  supertype; the enum behind `Comparator.naturalOrder()` is declared as a `Comparator`; and a lambda or such a
  comparator can be given its type arguments and called.
- script-utils-java `JavaScript.evalScript` no longer leaves extra public fields in the bindings, which broke every later
  evaluation; `import` handles nested classes (and `addImport` is callable from Java); a `NoClassDefFoundError` from
  the script is reported as a `ScriptException`; and `resetForReuse(true)` keeps the global scope the engine needs.
- script-utils pools keep the block's exception when resetting the instance also fails.
- script-utils: `KotlinScript.varDecls`, `AbstractScript.params`, and `JavaScript`'s `varDecls`, `importDecls` and
  `assignIsolation` are synchronized like `add` and `eval`, so using them while another thread adds a variable or an
  import no longer risks a `ConcurrentModificationException`.
- ktor-server-utils `Route.servlet` answers HEAD with GET's headers and no body. Ktor sent the body, so a pipelined
  response after a HEAD was read as part of it; this hit the `GenericKtorService` admin endpoints. TRACE and servlets
  that override `getLastModified` no longer fail with a 500.
- ktor-server-utils `HerokuHttpsRedirect` keeps the query string exactly as sent; it used to reorder and lower-case
  the parameters, breaking signed URLs.
- service-utils `KtorServletService` stops the embedded server when it fails to start, so a port conflict no longer
  leaves Ktor's shutdown hook registered and the servlets undestroyed.
- service-utils `initMetricsAndHealthChecks()` fails fast when called a second time.
- guava-utils `GenericValueWaiter` returns at once for a zero or negative timeout. Under a dispatcher that runs work
  inline, it used to wait until the value next changed.
- redis-utils' suspending helpers connect, ping and close on `Dispatchers.IO` rather than blocking the caller's thread
  for up to the 2-second timeout; connection failures are logged with their cause.
- core-utils `toObjectSecure` bounds array lengths and object references by the size of the payload, and nesting
  at 20 levels (was 32). The old limits let a 35-byte payload allocate 80 MB, a 62-byte `ArrayList` allocate a
  10-million-slot array, and a 1.7 KB nested-`HashSet` payload take about a minute of CPU.
- email-utils `isValidEmail` rejects addresses over 254 characters, local parts over 64 and domain labels over 63
  before running its pattern. An address with a few thousand domain labels threw `StackOverflowError`.
- email-utils `ResendService` creates the Resend emails client once and reuses it. `Resend.emails()` builds a new
  OkHttp client on every call, so each email opened its own connection pool and TLS handshake.
- service-utils `GenericKtorService` treats a blank admin path as disabling that endpoint, as the Jetty variant
  does. It used to normalize `""` to `"/"` first, so a blank `threadDumpPath` served the thread dump at the root.
- core-utils `maskUrlCredentials` masks every URL in a string, not only the first.
- core-utils `criticalSection` restores the flag's previous value, so a nested section no longer clears it early.
- core-utils `join`, `toPath` and `pathOf` no longer double or keep separators between elements.
- core-utils `(-5).lpad(0)` no longer throws, and `waitForPortAvailable` no longer sleeps after its last attempt.

### Build

- `gradle-wrapper.properties` pins `distributionSha256Sum`, and `make upgrade-wrapper` keeps it up to date.
- `gradlew` and `gradlew.bat` are no longer marked `binary` in `.gitattributes`, so their diffs are visible.
- CI actions are pinned to commit SHAs, and every job has a timeout.
- CI publishes to the local Maven repository, so a broken POM or javadoc jar shows up before release; the Linux
  job caches the Kotlin/Native toolchain, and the native caches have restore keys.
- On pull requests the publish step skips rendering the javadoc jars' Dokka HTML, taking seconds instead of over a
  minute. The KDocs workflow already runs Dokka over every module, and pushes to master build the jars in full.
- The JVM modules opt in to `ExperimentalCoroutinesApi` and `ExperimentalSerializationApi` only where the jar that
  declares the marker is on the compile classpath, so the compiler no longer warns about markers it cannot resolve.
- The disabled watchOS/tvOS simulator test tasks no longer link their test binaries.
- `make coverage-clean` also cleans the KMP modules' `jvmTest` results and every module's Kover data.
- ktor-server-utils' POM marks `jakarta.servlet-api` optional, so Maven consumers no longer get it at runtime.
- Detekt's `VariableNaming` exclusions cover the `*Tests.kt` specs.

### Documentation

- `docs/CODE_REVIEW_2026-09-24.md` reviews 4.1.0; all 93 of its items are fixed in this release.
- CLAUDE.md states the versioning policy: a minor release stays binary compatible, and removing or changing a
  signature waits for a major one.
- email-utils documents that `ResendWebhookMsg.decode` handles `email.*` events only, and how to check `type` first.
- The READMEs correct the jetty-utils HTTP method handling, the grpc-utils TLS and shutdown notes, the prometheus-utils
  series names, the service-utils `Compression` example, the module descriptions in llms.txt, and the steps for
  adding a module.
- The CHANGELOG backfills 2.6.3 and 2.6.4 and corrects the 2.7.1 date.
- The prometheus-utils and service-utils READMEs, the root README and llms.txt describe the Prometheus Java client
  1.x API.

### Dependency changes

- Prometheus Java client 0.16.0 → 1.9.0: `simpleclient`, `simpleclient_hotspot`, `simpleclient_servlet_jakarta` and
  `simpleclient_dropwizard` are replaced by `prometheus-metrics-core`, `prometheus-metrics-instrumentation-jvm`,
  `prometheus-metrics-exporter-servlet-jakarta` and `prometheus-metrics-instrumentation-dropwizard`. See Breaking.
- `kotlin-scripting-*` 2.4.10 → 2.4.20, matching the compiler and `kotlin-reflect`.
- `resend` 4.25.0 → 4.26.0
- Removed from the published dependencies: grpc-protobuf, grpc-services, ktor-server-call-logging,
  ktor-server-compression, and (from jetty-utils, dropwizard-utils and ktor-client-utils) core-utils. See Breaking.
- Gradle wrapper 9.7.1 → 9.8.0
- `gradlePlugins` 1.1.5 → 1.1.6 (build-only)
- `versions` 0.63.1 → 0.64.0 (build-only)
- `logback` 1.6.3 → 1.6.4 (tests only)
- Bump project version to 5.0.0

## [4.1.0] - 2026-09-16

### Changed

- core-utils `String.trimEnds(len)` and `String.maxLength(len)` throw `IllegalArgumentException` for a length
  that does not fit. They threw `StringIndexOutOfBoundsException` on the JVM and Native, and returned a wrong
  result on JS, whose native `substring` swaps or clamps bad indices.
- core-utils `MiscFuncs.waitForPortAvailable` throws `IllegalArgumentException` for a port outside `0..65535`,
  instead of retrying it like a busy port and returning `false`. Only I/O failures now count as "busy".
- core-utils `UrlSource` rejects a negative timeout when it is constructed.
- grpc-utils declares the native libraries of `netty-tcnative-boringssl-static` (the `linux-x86_64`,
  `linux-aarch_64`, `osx-x86_64`, `osx-aarch_64` and `windows-x86_64` jars) as runtime dependencies. The main
  tcnative jar holds no native code, and Gradle ignores the POM entries that pull the native jars in, so Gradle
  builds never loaded OpenSSL and TLS silently ran on the JDK provider. Gradle consumers on those platforms now
  get the OpenSSL (BoringSSL) provider, as Maven consumers already did, and about 6 MB of extra runtime jars.
- redis-utils throws `IllegalArgumentException` for a Redis URL that can never work, from `newRedisClient` and
  from the `withRedis` family before the block runs. That covers a malformed URL, a URL with no host, a
  non-numeric database index and an unknown `protocol`. Before:
  - a malformed URL threw `URISyntaxException`, whose message repeated the URL and any password in it. The new
    message leaves the URL out.
  - a URL with no host, such as `localhost:6379` (which parses as the scheme `localhost`), took the `null` path
    like an unreachable server.
- script-utils-common `ScriptUtils.globalBindings` and `ScriptUtils.bindings(scope)` return `Bindings?`. A context
  created with `nullGlobalContext = true` has no global bindings, and reading them threw a `NullPointerException`
  ("getBindings(...) must not be null"). Kotlin callers now need a null check. `engineBindings` is unchanged.

### Bug fixes

- core-utils `String.singleToDoubleQuoted()` drops surrounding whitespace before removing the quotes
  (`"  'x'  "` became `"\" 'x' \""`), and escapes backslashes as well as double quotes.
- core-utils `UrlSource` accepts `Duration.INFINITE` and timeouts longer than `Int.MAX_VALUE` milliseconds
  (about 24.8 days), which it used to convert to a negative `Int` that `URLConnection` rejects. A
  sub-millisecond timeout is rounded up instead of becoming 0, which `URLConnection` treats as no timeout.
- core-utils `Int.lpad` zero-pads a negative number after its sign, as `"%0Nd"` does (`(-1).lpad(4)` is
  `"-001"`, not `"00-1"`). `toMMDDYYYY()` and `toDashedYYYYMMDD()` format negative years accordingly.
- core-utils `String.maxLength` and `String.obfuscate` no longer split a surrogate pair (such as an emoji).
- json-utils `getByPath` returns `null` when the path runs into a value that is not an object, as its KDoc
  promised. `getByPath("a/b")` on `{"a": 1}` or `{"a": null}` threw `IllegalArgumentException`, while
  `getOrNull("a.b")` returned `null` for the same input.
- json-utils `doubleValue`, `doubleValueOrNull` and `isNumber` accept only JSON number syntax, plus `NaN`,
  `Infinity` and `-Infinity`, so they give the same answer on every platform. They used the platform's own
  parser, and each platform accepted different extra text:
  - **JVM and Apple native:** `1.5f`, `1.5d` and hex floats such as `0x1p3`.
  - **JS:** `0x10`, `0b101` and `nan`.
  - **Every platform:** surrounding whitespace, a leading `+`, `.5`, `5.` and `01`.

  For such text, `doubleValue` now throws `NumberFormatException`, `doubleValueOrNull` returns `null` and
  `isNumber` is `false`. A quoted JSON number such as `"2.5"` is still read by `doubleValue`.
- script-utils-kotlin and script-utils-java bind object arrays. An `Array<Int>` registered with `typeOf<Int>()` was
  declared as `kotlin.Any<kotlin.Int>` or `java.lang.Object<java.lang.Integer>`; it is now `kotlin.Array<kotlin.Int>`
  or `java.lang.Integer[]`. Any other value with no public class or interface that takes its registered type
  arguments still falls back to `Any`, but is now declared without them. Before, the generated declaration did not
  compile, so every later evaluation on that instance failed.
- script-utils-java declares a star-projected array type argument (`typeOf<Array<*>>()`) as `java.lang.Object[]`.
  It used to generate `?[]`, which does not compile.
- script-utils-common pools return an instance whose reset throws. Before, the instance was neither returned nor
  closed, so a pool of size 1 then suspended every later borrower forever.
- recaptcha-utils rejects a siteverify reply with a non-2xx status. Before, the status was ignored, so an error
  or redirect whose body parsed as `{"success": true}` passed verification.
- recaptcha-utils `validateRecaptcha` responds `400 reCAPTCHA verification failed` after
  `RecaptchaService.close()`, and logs an error. Before, the closed client's `CancellationException` escaped as
  if the call had been cancelled.
- recaptcha-utils reads each `RecaptchaConfig` key once per call. A config whose getters changed between reads
  could pass the "fully configured" gate and then throw `IllegalArgumentException` from `validateRecaptcha` or
  `recaptchaWidget`.
- redis-utils connects to port 6379 when the URL has no port. The port was passed to Jedis as -1, so every
  connection to `redis://host` failed, and `withRedis` passed `null` to its block even with a server listening.
- prometheus-utils `InstrumentedThreadFactory` registers its three metrics all or nothing. When only a later
  metric name was taken, the constructor threw but left the earlier metrics registered, so building the factory
  kept failing even after the conflict was removed.
- ktor-server-utils `Route.servlet` falls back to `application/octet-stream`, and logs a warning, when a servlet
  sets a content type that does not parse. Before, a servlet that finished normally turned into a 500.
- ktor-server-utils `Route.servlet` drops the servlet's `Content-Length`, `Transfer-Encoding` and `Upgrade`
  headers. Ktor sets `Content-Length` from the body it sends and rejects the other two, so the servlet's values
  were sent twice or failed the call.
- ktor-server-utils `KtorServletResponse` treats a `Content-Type` header as the content type, as a servlet
  container does. `setHeader`/`addHeader` set the content type and character encoding, `getHeader` returns
  `getContentType()`, and the header is no longer listed in `getHeaderNames()`. Before,
  `setHeader("Content-Type", "text/plain; charset=ISO-8859-1")` left the writer on its old charset, so the header
  and the body encoding could disagree.

### Documentation

- core-utils `isFloat`/`isDouble` and `ArrayUtils.asString(FloatArray/DoubleArray)` document where the
  platforms disagree: number parsing (a trailing `f`/`d`, hexadecimal literals) and whole-number formatting
  (`1.0` prints as `1` on JS).
- ktor-client-utils `KtorDsl.newHttpClient` and its README explain that the module declares no client engine.
  js and wasmJs fall back to ktor-client-core's bundled Js engine; JVM and Kotlin/Native consumers must add one
  (CIO, Darwin, Curl or WinHttp), or creating a client fails.

### Build and tests

- Coverage tooling (#187): a per-package Kover line floor, CI jobs for the macOS/iOS and Windows native tests,
  line/branch coverage tables (`make coverage-packages`, `make coverage-modules`), Codecov per-module
  components and a 90% patch target, on-demand PIT mutation testing (`make mutation`), and Kotlin ABI dumps
  checked by `check` (`make abi-update`).
- core-utils specs for common code now run in `commonTest`, so they cover JS, wasmJs and Native as well as the
  JVM, with the results the platforms legitimately disagree on pinned per platform. See
  `docs/TEST_COVERAGE_REVIEW_2026-09-16.md` (TC-008 to TC-021).
- json-utils `JsonIntegrationTest` moves from `jvmTest` to `commonTest`, so it also runs on JS, wasmJs and
  native. It needed the JVM only for `System.currentTimeMillis`, now `kotlin.time.Clock`. Its assertion that the
  lookups finish in under a second is gone: it could flake on a slow runner and checked nothing about the
  results.
- New json-utils specs cover the cases the existing ones missed:
  - `jsonObjectValueOrNull` and `jsonElementListOrNull` returning a value, not just `null`
  - `isString`, `isNumber` and the `OrNull` accessors on an object or array
  - `forEachJsonObject` skipping non-object elements and rejecting a primitive
  - `deepCopy` building new objects and arrays rather than returning the same instances
  - a millisecond timestamp overflowing `intValue`
- script-utils-common has a test-only JSR 223 engine (`fake`), so its base classes and pool contracts are tested
  without starting a compiler. Guard tests in the engine modules keep each termination call in code that never runs,
  and check the guard's own message, so a regressed guard fails a test instead of passing or terminating the test JVM.
  See `docs/TEST_COVERAGE_REVIEW_2026-09-16.md` (TC-073 to TC-083).
- recaptcha-utils tests build their MockEngine client with the production configuration instead of a copy of
  it. New cases cover malformed and non-2xx siteverify replies, v3 fields and a `null` `error-codes`, the site
  key in the widget (and the secret key's absence), a blank `remoteip`, use after `close()`, and how often the
  config is read. Specs that exercised only their own `RecaptchaConfig` literals are removed.
- ktor-client-utils specs that let `KtorDsl` create its own client run on every platform. `jvmTest` and
  `nativeTest` depend on CIO, and js/wasmJs use the bundled Js engine, so the native test binaries no longer
  skip them.
- service-utils and jetty-utils test servers listen on port 0 and bind `127.0.0.1`. service-utils services
  expose the port the OS chose through an `internal` `boundPort` test seam, so parallel test JVMs no longer race
  for a free port, and another local app's loopback listener can no longer take the tests' connections.
- More specs close the remaining gaps in the test coverage review: email-utils payloads and webhooks, grpc-utils
  TLS handshakes and invalid key material, guava-utils monitors, services and value waiters, ktor-server-utils
  redirects and headers, and service-utils lifecycles. See `docs/TEST_COVERAGE_REVIEW_2026-09-16.md`.
- guava-utils `BugFixVerificationTests` wait on conditions instead of fixed delays.

### Dependency bumps

- `ktor` 3.5.2 → 3.6.0
- `resend` 4.24.0 → 4.25.0
- `versions` 0.61.0 → 0.63.1 (build-only)
- Bump project version to 4.1.0

## [4.0.0] - 2026-09-15

### Breaking changes

- grpc-utils publishes `grpc-netty` as `api`, and script-utils-java publishes `java-scriptengine` as `api`.
  Both leaked into the public API — `TlsContext.sslContext`/`TlsContextBuilder.builder` are Netty types, and
  `JavaScript.assignIsolation` takes java-scriptengine's `Isolation` — while the POMs listed them at runtime
  scope, so a consumer touching those members could not compile without adding the dependency itself.
- `kotlin-reflect` has its own catalog version (2.4.20), aligned with the compiler, instead of riding the
  `kotlin` entry held at 2.4.10 for the scripting artifacts. core-utils exports reflect as `api`, so its POM
  previously paired stdlib 2.4.20 with reflect 2.4.10.
- The three script-utils engine modules no longer re-declare `api(project(":core-utils"))`, which
  script-utils-common already exports, and ktor-server-utils drops an `implementation(libs.kotlin.reflect)`
  its sources never used.
- ktor-server-utils no longer publishes `core-utils` as a dependency. It used none of core-utils' own code,
  reaching it only for the `kotlin-logging` facade that core-utils re-exports as `api`; kotlin-logging is now
  declared directly as `implementation`. The POM therefore drops `core-utils-jvm` from `compile` scope and
  lists `kotlin-logging` at runtime scope. Consumers that relied on reaching core-utils transitively through
  ktor-server-utils must now declare `com.pambrose.common-utils:core-utils` themselves. Nothing inside the
  project relied on that path: service-utils, the only dependent, already declares core-utils directly.

- `ByteArray.toObjectSecure` (core-utils) requires an explicit, non-empty `allowedClasses`. The parameter
  used to default to `emptySet()`, which switched the allow-list off entirely and left only a 7-entry
  blocklist between untrusted bytes and known deserialization gadget chains.
  - **Calls that omitted the argument:** they no longer compile. Code compiled against 3.2.3 must be
    recompiled, because the `toObjectSecure$default` synthetic is gone.
  - **An explicit empty set:** it now throws `IllegalArgumentException`.
  - **Java callers:** they always passed both arguments and are unaffected.
- `toObjectSecure` also installs a JEP 290 `ObjectInputFilter`. Streams that nest objects more than 32
  levels deep, or that declare an array longer than the 10 MB payload cap, are rejected with
  `InvalidClassException` before the oversized allocation happens. The filter is merged with any JVM-wide
  `jdk.serialFilter` instead of replacing it.
- `ContentRoot.file(path)` (core-utils) now resolves a relative `path` against the root, as its KDoc and the
  README always described. Before, it ignored the root and used `path` as given.
  - **`FileSystemSource`:** the path resolves against `pathPrefix`, so
    `FileSystemSource("/var/data").file("config.json")` reads `/var/data/config.json`.
  - **Repositories:** the path resolves against `rawSourcePrefix` and begins with the branch name.
  - **Unchanged:** absolute file paths and full URLs pass through as-is. Callers that pass a path already
    prefixed with a *relative* root (for example `FileSystemSource("content").file("content/x")`) must drop
    the prefix. A `"./"` root and absolute roots keep working.
- `GitLabRepo.rawSourcePrefix` and `GitLabFile` URLs now use GitLab's raw-content path
  (`.../-/raw/<branch>/...`). Before, `GitLabFile` pointed at the `/-/blob/` HTML viewer page, so `content`
  returned HTML, and `rawSourcePrefix` was the repository home page.
- `typeParameterCount` (core-utils) now counts the type parameters declared by the object's own class,
  instead of its superclass's type arguments. Generic classes that extend `Object`, such as `Pair`,
  `Triple`, or a user `Box<T>`, report their parameters. Non-generic subclasses of generic classes, such
  as `java.util.Properties`, report 0. The script engines' `add()` validation uses this count: `Pair`
  values now require their type parameters, and `Properties` can be bound without any.
- `String.toPattern` and `asRegex` (core-utils) now escape every regex metacharacter in the glob, not just
  `.`, so only `*` and `?` act as wildcards. Patterns that relied on regex syntax passing through (for
  example a `[abc]` character class) now match those characters literally.
- `AtomicDelegates.singleSetReference` (core-utils) now allows exactly one assignment, and a `null`
  assignment counts as that assignment. `compareValue` defaults to `initValue`, and a `compareValue` that
  differs from `initValue` throws `IllegalArgumentException`, since such a delegate could never be set.
- `AtomicDelegates.atomicInteger()` and `atomicLong()` (core-utils) now default to `0`, not `-1`, so a
  counter declared as `var hits by atomicInteger()` starts at zero.
- `MiscFuncs.waitForPortAvailable` (core-utils) returns `Boolean`: `true` once the port is free, `false` if it
  was still in use after `maxAttempts`. Before, it returned `Unit` and only logged a warning. Call sites that
  ignore the result still compile, but compiled callers must be rebuilt because the JVM signature changed.
- `List<String>.toPath` / `join` / `toRootPath` (core-utils) skip empty elements and strip a whole
  multi-character separator. `["a", "", "b"].join()` is now `a/b` (was `a//b`), and `["a", "::b"].join("::")`
  is `a::b` (was `a:::b`).
- `GitHubRepo.rawSourcePrefix` and `GitHubFile` (core-utils) now build raw-content URLs from their parts.
  - **`github.com`:** a repository name that contains `github.com` is no longer rewritten.
  - **Other domains (GitHub Enterprise Server):** URLs use the `HOSTNAME/raw/OWNER/REPO` path. Before,
    `GitHubFile` always pointed at `raw.githubusercontent.com`, and `rawSourcePrefix` was the repository
    page. Servers with subdomain isolation enabled, which serve raw content from `raw.HOSTNAME`, are not
    detected.
- json-utils accessors reject bad values consistently.
  - **Plain accessors:** `stringValue`, `intValue`, `doubleValue`, and `booleanValue` throw
    `IllegalArgumentException` for a JSON `null`. Before, `stringValue` returned the string `"null"` and
    `booleanValue` returned `false`.
  - **Booleans:** `booleanValue` accepts only `true` and `false` and throws for anything else. It used to
    read `"yes"` or `1` as `false`.
  - **`OrNull` accessors:** they return `null` for a type mismatch (`intValueOrNull` on `"test"`,
    `stringValueOrNull` on an object) instead of throwing.
- json-utils `isNumber` is `false` for a quoted numeric string such as `"42"`, and `isEmpty()` is `true` for
  JSON `null`.
- json-utils `get`, `getOrNull`, and `containsKeys` ignore empty path segments, as `getByPath` already did.
  `get("a..b")` is now the same as `get("a.b")`, and an empty path returns the element itself. Before, the
  lookup was for the key `""`, and it threw.
- `HerokuHttpsRedirect.host` (ktor-server-utils) is now `String?` and defaults to `null`, which keeps the
  host of the incoming request. Before, it defaulted to `"localhost"`, so an install without a `host`
  redirected every visitor to `https://localhost`. Code that reads `host` as a non-null `String` must handle
  `null`.
- service-utils services must call `initServletService()` or `initKtorServletService()` exactly once before
  starting.
  - **Starting without init:** it now fails with a clear `IllegalStateException`. Before, a service with admin,
    metrics, and Zipkin all disabled started anyway, and any other configuration failed with an opaque
    `UninitializedPropertyAccessException`.
  - **Calling init twice:** it throws `IllegalStateException`. Before, it replaced the admin servlet service,
    orphaning the first, and then failed part-way through.
- service-utils registers its Dropwizard exporter with `CollectorRegistry.defaultRegistry` in `startUp()` and
  unregisters it in `shutDown()`. Before, it was registered when the service was built and never removed, so a
  stopped service kept exporting and a second instance added duplicate metric families. Code that reads the
  default registry before the service starts no longer sees those metrics.
- `InstrumentedThreadFactory.newThread` (prometheus-utils) returns `Thread?`. It returns `null` when the delegate
  rejects the thread, as the `ThreadFactory` contract allows, instead of throwing `NullPointerException`. Kotlin
  code that uses the result directly must handle `null`.
- `MetricsUtils` factories and `MetricsDsl.healthCheck` (dropwizard-utils) are `@JvmStatic`, so Java calls them
  without `INSTANCE`. Java and Kotlin source compiles unchanged, but code compiled against earlier versions must
  be recompiled.
- guava-utils `ConditionalValue.set` no longer suspends, so any code can call it. Source compiles unchanged,
  but code compiled against earlier versions must be recompiled.
- guava-utils `GenericIdleService.startSync` and `stopSync` name their parameter `timeout` instead of `maxWait`
  and default to 30 seconds instead of 15, matching `GenericExecutionThreadService`. Calls that name `maxWait`
  must use `timeout`.
- guava-utils `GenericMonitor` retrying waits changed their limits.
  - **`maxWait`:** the two-argument overloads default to `Duration.INFINITE`, and `Duration.ZERO` checks the
    condition once instead of waiting without limit. A negative value still waits without limit.
  - **`timeout`:** a value below 1 ms throws `IllegalArgumentException`. Before, it spun the loop at full CPU.
- guava-utils visibility is tighter.
  - **`GenericValueWaiter`:** `currValue` has a private setter, so subclasses change it only through
    `checkCondition`, and `initValue` is no longer a property.
  - **`EMPTY_BYTE_ARRAY`:** it is private.
  - **`ServiceListenerHelper.starting`:** it no longer accepts `null`.
- The demo `main` functions no longer ship in guava-utils' `ConditionalValueKt`; they moved to test sources.
- script-utils-kotlin no longer has the `com.pambrose.common.script.System` object or `KotlinScript.importDecls`.
  Scripts are no longer prefixed with an import of that object, so `System.currentTimeMillis()`, `System.getenv()`,
  and every other `java.lang.System` member work again. `ScriptGuards` still rejects literal `System.exit(...)`.
- script-utils generated code and messages use fully-qualified type names.
  - **Kotlin casts:** `KotlinScript.varDecls` casts to names such as `java.util.ArrayList<kotlin.Int?>`.
  - **Java fields:** `JavaScript.varDecls` declares types such as `java.util.ArrayList<java.lang.Integer>`, so those
    types no longer need imports.
  - **Messages:** `AbstractScript.params` and the `add` error messages name types the same way.
- script-utils `AbstractEngine.engine` is deprecated. Using the engine directly bypasses variable bindings and context
  resets; use the evaluation and `resetContext` methods instead. Subclasses use the new protected `scriptEngine`.
  `AbstractScript.initialized` is also deprecated, because nothing reads it any more.
- script-utils `add` rejects a variable name that is not a valid identifier or is a reserved word of the script
  language, with a `ScriptException`. Before, such a name produced a confusing compile error, or injected code into
  the generated declarations.
- email-utils `Parameters.getEmail` normalizes the value with `toResendEmail` (lowercase and trim), so an
  address read from a request compares equal to the same address from any other source. Before, the raw
  parameter was wrapped as-is.
- redis-utils `newRedisClient` rejects `maxPoolSize = 0`, which created a pool that could never lend a
  connection, and accepts `UNLIMITED_POOL_SIZE` (-1), which commons-pool2 reads as no limit. Before, `0` was
  accepted and `-1` rejected.
- redis-utils treats the placeholder password `none` as no password, so the default URL
  `redis://user:none@localhost:6379` no longer sends `AUTH none`.
- redis-utils `withRedis`, `withNonNullRedis` and their suspending variants ping the server before running the
  block, so an unreachable server takes the documented null path instead of handing back a client whose first
  command throws.
- recaptcha-utils `validateRecaptcha` lets `CancellationException` propagate instead of reporting a cancelled
  verification as a failed one.
- exposed-utils `upsert(conflictIndex)` throws `IllegalArgumentException` for a non-unique index, or one that
  belongs to another table, instead of failing in the database at runtime.
- exposed-utils `ResultRow.get(index)` returns `null` for a column holding SQL NULL instead of throwing.
- grpc-utils `TlsUtils.serverTlsContext` builds on `GrpcSslContexts.forServer`, so the builder it hands back
  already carries gRPC's ALPN configuration. `NettyServerBuilder.sslContext` rejects a context without ALPN, so
  a context a caller built from that builder was unusable. `buildServerTlsContext` no longer applies
  `GrpcSslContexts.configure` a second time.
- grpc-utils client TLS no longer requires `trustCertCollectionFilePath`. An empty path keeps Netty's default
  trust manager, which verifies against the JVM trust store, so a server with a public-CA certificate works.
  Before, it threw `IllegalArgumentException`, contradicting the README.
- grpc-utils `GrpcDsl.channel` disables retry when `enableRetry = false`. grpc-java enables retry by default
  and the DSL never called `disableRetry()`, so the flag did nothing. The retry, `maxRetryAttempts` and
  `overrideAuthority` options now apply to the in-process transport as well, which ignored them.
- grpc-utils `GrpcDsl.streamObserver` is declared to return `StreamObserver<T>` rather than the
  `StreamObserverHelper<T>` implementation type. Code that named the helper type explicitly must change; DSL
  usage is unaffected.
- grpc-utils `GrpcDsl.channel`'s `tlsContext` defaults to `PLAINTEXT_CONTEXT`, matching `server()`.
- grpc-utils `Server.shutdownWithJvm` rejects a timeout below a millisecond, the resolution it works in, when
  the hook is registered. Before, the check ran inside the hook at JVM exit, where it threw before
  `shutdown()` and left the server running, and a sub-millisecond duration passed registration only to fail
  there.

### Bug fixes

- `koverVerify` now enforces coverage floors instead of passing unconditionally: no verification rules were
  configured, so the `coverage-verify` target and the `check` lifecycle verified nothing. The rule requires
  90% line and 80% branch coverage, set below the weakest package (line 96.0% in `concurrent`, branch 50.0%
  in `response`) rather than at the project's current 98.3% / 89.1%, so a regression such as an untested
  module trips it while ordinary drift does not. `make build` still passes `-x koverVerify`, being documented
  as a build without tests.

- `make build`, documented as "without tests", no longer runs the KMP modules' `jvmTest`: `check` pulls in
  `koverVerify`, which depends on the instrumented test tasks, and `-x test -x allTests` does not cover it.
- `make coverage-clean` cleans the JVM modules' test results too (`cleanTest` alongside `cleanAllTests`,
  which exists only in the KMP modules), and documents that the build cache can restore cleaned results.
- Publishing to Maven Central without a signing key now fails before the upload rather than after Central
  rejects the unsigned artifacts. Signing itself stays conditional on the key being present: making
  `signAllPublications()` unconditional, as first tried, breaks `make publish-local`, which publishes the
  release version with no key and then fails with "No configured signatory".
- The POM's `developerConnection` is `scm:git:ssh://git@github.com/...`, which was missing the `git@` user.
- The `ksp` plugin is declared in the root `plugins {}` block with `apply false`, like every other module
  plugin, so it resolves in one classloader instead of separately in each KMP module.

- grpc-utils `Server.shutdownGracefully` calls `shutdown()` inside its `try`, so `shutdownNow()` in the
  `finally` runs even when `shutdown()` itself throws, as it does on an already-terminated server. Its KDoc
  promised that; the sequence did not. Every caller benefits, and the JVM shutdown hook installed by
  `shutdownWithJvm` now simply delegates to it, swallowing the failure that nothing at JVM exit could observe.
- email-utils webhook models decode the payloads Resend documents. `Data` gained `tags`, `broadcast_id`,
  `message_id` and `template_id`, and `Bounce` gained `subType` and `type`, so a bounce keeps its
  `Permanent`/`Suppressed` classification. `ResendWebhookMsg.decode(body)` ignores unknown fields, so an event
  carrying fields these models do not declare still decodes; a default `Json` threw before. The same
  configured instance is exposed as `ResendWebhookMsg.json`, so a Ktor consumer can register it for
  `call.receive<ResendWebhookMsg>()`.
- email-utils ships the default `css/email.css`, so `email { }` works for a consumer of the published jar. The
  file previously existed only in this module's test resources, and the default threw `IllegalArgumentException`.
- email-utils `sendEmail` logs recipient counts and the Resend message id at info level, never the addresses
  themselves, and no longer logs a failure that it rethrows.
- recaptcha-utils sends `origin.remoteAddress` as `remoteip` instead of `origin.remoteHost`, which can be a
  reverse-DNS hostname and can block on a lookup.
- recaptcha-utils logs a warning the first time reCAPTCHA is enabled with a key missing, instead of passing
  every request silently, and the unreachable inner gate in `verifyRecaptcha` is gone.
- redis-utils reads the database index (`redis://host:6379/3`) and the `?protocol=` setting from the URL. Both
  were dropped, so every connection used database 0.
- redis-utils detects the `rediss://` scheme case-insensitively. Under a Turkish default locale, `REDISS://`
  lowercased to `redıss://`, so TLS was not enabled and the password went out in the clear.
- redis-utils pool helpers treat every `JedisException` as a connection failure, so pool exhaustion, borrow
  validation failures and authentication failures take the documented null path.
- redis-utils pools no longer validate a connection when it is returned, removing a PING round-trip from every
  pooled command.
- exposed-utils `toRowString` renders a row containing SQL NULL instead of throwing, and iterates the row's
  expressions rather than resolving every index through the O(n) lookup.
- exposed-utils `upsert(conflictIndex)` forwards Exposed's `onUpdate`, `onUpdateExclude` and `where` options,
  and its KDoc no longer points at a `PostgresTables.kt` that does not exist.
- script-utils pools no longer lose instances.
  - **Cancelled borrowers:** a borrower cancelled just as an instance was handed to it dropped that instance, shrinking
    the pool until every borrow waited forever. The instance now goes back into the pool.
  - **Sizes:** a size that is not positive throws `IllegalArgumentException`. Before, the pool had no instances and
    every borrow hung.
  - **Closing:** pools are `Closeable`. Closing one closes its instances, closes any borrowed instance when it is
    returned, and makes later borrows throw `ClosedReceiveChannelException`. If creating an instance fails during
    construction, the instances already created are closed. Both pools extend a new `AbstractEnginePool` base, and
    `AbstractExprEvaluatorPool` now uses its `T` type.
- script-utils expression evaluators reject literal JVM-termination calls before evaluating, through a new
  overridable `checkCode`, and their KDoc states that they are not a sandbox. Before,
  `KotlinExprEvaluatorPool(5).blockingEval("kotlin.system.exitProcess(0) == Unit")` terminated the JVM.
  `PythonExprEvaluator` applies the Python checks as well.
- script-utils expression evaluator pools reset each evaluator's context when it is returned, so the Kotlin engine's
  REPL history no longer grows with every expression. Each evaluator also gets its own global bindings instead of
  sharing the `ScriptEngineManager`'s.
- script-utils `KotlinScript` and `JavaScript` bind values whose runtime class cannot be named in code, such as
  `Regex`, `listOf(1, 2)`, `emptyList()`, and nested generic type arguments. They use the nearest public class or
  interface. `JavaScript` also maps `Char`, `Any`, and nested type arguments to valid Java, and reports an engine
  failure such as assigning a variable to an incompatible field as a `ScriptException`.
- script-utils scripts bind a variable added after an evaluation before the next one. Before, `KotlinScript` and
  `PythonScript` failed with an unresolved name, and `JavaScript` silently returned the field's default value. `add`
  and `resetContext` are now synchronized like the evaluation methods.
- script-utils `JavaScript` clears its imports and restores the default isolation when a pool reuses it. Before, one
  borrower's imports accumulated for every later borrower, and its isolation carried over.
- script-utils-python rejects `java.lang.System.exit(...)` and `Runtime.getRuntime().halt(...)`, which terminate the
  JVM from Jython. Methods named `exit` or `quit` can be defined, and the KDoc explains that the checks also match text
  inside string literals and comments.
- script-utils `KotlinScript` and `JavaScript` document that `close()` does nothing, `KotlinScript.eval` and
  `PythonScript.eval` have KDoc, and `JavaScript.evalScript` documents that every variable needs a matching public
  field.
- guava-utils `ConditionalValue` checks its current value before waiting, so a zero or sub-millisecond timeout
  returns `true` when the condition already holds. Before, the timeout was truncated to milliseconds, and a
  non-positive one returned `false` at once.
- guava-utils `ConditionalValue` notifies waiters on every `set`, including one that sets the same object after
  changing it in place. Before, `MutableStateFlow` skipped equal values, so such a waiter blocked until its
  timeout. The KDoc also explains that waiters see only the latest value.
- guava-utils `GenericMonitor` fixes.
  - **Throwing guards:** the untimed waits no longer leave the monitor a second time when the guard throws. The
    guard's exception reaches the caller instead of an `IllegalMonitorStateException`, and a monitor the caller
    holds stays held.
  - **Retry loops:** no attempt waits past `maxWait`, so `timeout = 10s, maxWait = 1s` returns after about
    1 second instead of 10.
  - **State changes:** a new protected `mutate { }` makes a change inside the monitor, and the KDoc explains that
    a change made outside it can strand waiting threads. `BooleanMonitor.set` uses it.
- guava-utils waits no longer truncate sub-millisecond durations: `CountDownLatch.await(Duration)`,
  `VerboseCountDownLatch.await`, and the monitor waits pass nanoseconds. `VerboseCountDownLatch.await` also
  rejects a timeout below 1 ms, which logged in a tight loop.
- guava-utils `startSync` and `stopSync` declare `@Throws(TimeoutException::class)` for Java callers and document
  the `TimeoutException` and `IllegalStateException` they throw.
- guava-utils `GenericValueWaiter.currValue` is `@Volatile`.
- guava-utils `GuavaDsl` listener callbacks can be set again, replacing the earlier one. Before, a second
  assignment threw.
- guava-utils `ByteArray.unzip` takes an optional `maxBytes`, so a gzip bomb can be rejected with
  `IllegalArgumentException` before it exhausts memory. The KDoc also documents the `IOException` thrown for
  corrupt input.
- prometheus-utils factories take an optional `registry`.
  - **Where:** `PrometheusDsl` builders, `SamplerGaugeCollector`, `InstrumentedThreadFactory`, and
    `SystemMetrics.initialize`.
  - **Default:** `CollectorRegistry.defaultRegistry`.
  - **Before:** every metric went to the default registry, so tests could not isolate metrics, and a second
    `InstrumentedThreadFactory` with the same name always threw.
  - **Compatibility:** `@JvmOverloads` keeps the previous signatures.
- `SamplerGaugeCollector` (prometheus-utils) implements `Collector.Describable`, so registering it no longer
  runs the sampler on the constructing thread.
- `SystemMetrics.initialize` (prometheus-utils) survives exporters that are already registered.
  - **Tracking:** it records each exporter per registry, so a repeat call registers exporters requested for the
    first time instead of ignoring them.
  - **Duplicates:** an exporter whose metrics are already registered, for example by
    `DefaultExports.initialize()`, is skipped with a warning.
  - **Before:** the call threw, and after a partial failure every retry failed on the first exporter.
- `InstrumentedThreadFactory` (prometheus-utils) counts a thread as created only when the delegate returns one.
  The comment about the running/terminated invariant is also corrected.
- `newBacklogHealthCheck` (dropwizard-utils) has a `() -> Int` overload that reads the backlog on every check.
  The `Int` form, which captured the size once, is deprecated. Both size checks now report
  `"Large size: N (threshold: T)"`.
- `LambdaServlet` (jetty-utils) runs its lambda before touching the response. Before, it set status `200`
  first, so a throwing lambda produced an empty `200` instead of a `500`.
- `LambdaServlet` and `VersionServlet` (jetty-utils) encode as UTF-8 unless the content type names a charset.
  Before, Jetty assumed ISO-8859-1 for `text/plain` and replaced other characters with `?`.
- `VersionServlet` (jetty-utils) is now a `LambdaServlet`, so the two can no longer drift apart. The
  `JettyDsl.server` and `servletContextHandler` blocks default to `{}`.
- The prometheus-utils README names `io.prometheus:simpleclient_httpserver` as the dependency its `HTTPServer`
  example needs.
- service-utils Jetty admin and metrics paths work with or without a leading slash. Before, a path configured
  as `"/ping"` was registered as `//ping`, so requests for `/ping` got a 404 under `GenericService`, while the
  same configuration worked under `GenericKtorService`.
- service-utils sub-services are released when startup or shutdown fails.
  - **Startup:** when `startUp()` fails, for example because the admin port is taken, it stops the Zipkin,
    metrics, and JMX services that had already started. Before, they kept running, and the metrics server kept
    its port and threads.
  - **Shutdown:** `shutDown()` attempts every step even when one fails, then rethrows the first failure with the
    others suppressed. Before, one failure left the rest running and the shutdown hook registered.
- service-utils `ZipkinReporterService` sends queued spans before closing. Before, spans recorded just before a
  graceful stop were dropped.
- service-utils `ZipkinReporterService` sends span batches after at most 500 ms instead of 1 second. Its flusher
  thread then delivers a batch finished just before a graceful stop within `close()`'s 1-second wait. Before, that
  span could still be dropped, which made `ZipkinReporterServiceTests` flaky.
- service-utils `ZipkinReporterService` has a `defaultServiceName`, taken from `ZipkinConfig.serviceName` and used
  by `newTracing()` when no name is given. Before, `ZipkinConfig.serviceName` was never used.
- service-utils `AdminConfig` and `MetricsConfig` have an optional `host` that binds the admin and metrics
  servers to one interface, such as `"127.0.0.1"`. Before, thread dumps, health details, and `/metrics` were
  always served on every interface. The default, `null`, keeps that behavior.
- service-utils logs a failed service at error level, with its cause. Before, failures were logged at info.
- service-utils builds the Zipkin URL with a single slash when `ZipkinConfig.path` has a leading slash.
- service-utils warns when `addService` is called after the init method. That service never reaches the
  `ServiceManager` or the `all_services_healthy` check, and the KDoc now explains the ordering and that the
  caller starts and stops the services it adds.
- The ktor-server-utils servlet bridge now covers more of the servlet contract.
  - **Responses:** `KtorServletResponse` implements `sendError`, `sendRedirect`, and `isCommitted`. Before,
    they threw `UnsupportedOperationException`, so a request with an unsupported HTTP method returned `500`
    instead of `HttpServlet`'s `405`.
  - **Requests:** `KtorServletRequest.getPathInfo()` returns `null`, and request attributes work.
  - **Lifecycle:** `Route.servlet` calls the servlet's `destroy()` once, when its own application stops.
  - **Character encoding:** a charset set through `setContentType` or `setCharacterEncoding` is used by the
    writer and included in `getContentType()` and the response's `Content-Type`, and it can't change after
    `getWriter()`. Before, the writer ignored it.
- `KtorServletRequest.getParameterMap()` (ktor-server-utils) is case-insensitive, like the other parameter
  accessors, and the documentation states that parameter names are case-insensitive, unlike in a servlet
  container.
- `HerokuHttpsRedirect.excludePrefix`/`excludeSuffix` (ktor-server-utils) match the request path, not the
  URI with its query string. `excludeSuffix(".txt")` no longer fails to exclude `/robots.txt?v=2`.
- `String.toJsonString()` (json-utils) is deprecated in favor of the new `String.reformatJson(prettyPrint)`.
  On a `String`, passing any argument, as in `toJsonString(prettyPrint = true)`, selects the generic overload,
  which serializes the string as a quoted JSON string literal instead of reformatting it.
- json-utils `size` counts array elements as well as object entries; it used to throw for an array.
  `deepCopy()` copies structurally, so it no longer throws on `NaN` or infinite numbers and no longer
  re-parses the whole tree.
- The public `JsonElementUtils.logger` holder (json-utils) is deprecated; the utilities use a private logger.
- `KtorDsl.blockingGet` (ktor-client-utils) accepts `httpClient` and `expectSuccess`, like `withHttpClient`.
  The previous signature is kept as a hidden deprecation, so compiled callers keep linking and calls like
  `blockingGet(url) { … }` still compile. A call that passes `setUp` by position, `blockingGet(url, { … }) { … }`,
  no longer compiles, since `httpClient` now comes second: name the argument, `blockingGet(url, setUp = { … }) { … }`.
- `UrlSource` (core-utils) now applies connect and read timeouts, 10 and 30 seconds by default and
  configurable through new constructor parameters. Before, an unresponsive server blocked the reading thread
  forever. The URL is parsed with `URI(source).toURL()` instead of the deprecated `URL(String)` constructor.
  `content` is still fetched on every access, which the KDoc now documents.
- `getBanner` and `ReadResources.readResourceFile` (core-utils) find resources through the thread context
  classloader.
  - **Why:** before, they used kotlin-logging's and core-utils' own classloaders, so an application's
    resources were not found in servlet containers or plugin hosts.
  - **API:** there is a new `getBanner(filename, classLoader)` overload, and `readResourceFile` takes an
    optional `classLoader` argument.
  - **Compatibility:** `getBanner(filename, logger)` still compiles, and it falls back to the logger's
    classloader.
- `readProperties` (core-utils) handles the malformed lines it used to mishandle.
  - **Comments:** comment lines indented with whitespace or starting with `!` are skipped, instead of being
    set as properties.
  - **Empty keys:** a line with an empty key is skipped instead of throwing.
  - **Missing files:** a missing file now leaves the system properties unchanged. Before, the files ahead of
    it had already been applied.
  - **Docs:** the accepted `key=value` format is now documented.
- `repeatWithSleep` (core-utils) no longer sleeps after the last iteration.
- `toByteArray` (core-utils) is no longer deprecated. It is byte-for-byte identical to `toByteArraySecure`,
  which is now an alias, and serializing was never the unsafe side. The deprecations no longer carry
  `ReplaceWith` hints that produced code that would not compile.
- `captureStdout` (core-utils) encodes and decodes captured output as UTF-8 instead of the platform default
  charset. Its KDoc now warns that it swaps the process-wide `System.out`.
- `hostInfo` (core-utils) resolves the local host once instead of twice.
- Clarify in the KDoc that `withChecksum`/`verifyChecksum` detect accidental corruption only (an unkeyed
  SHA-256 is not tamper-proof), and that `toCsv` does not quote or escape elements.
- `toObjectSecure` no longer rejects every exception payload. The `java.lang.Runtime` blocklist entry
  prefix-matched `java.lang.RuntimeException`, the superclass of all unchecked exceptions, and
  `java.lang.RuntimePermission`. Package entries still match by prefix; single classes now match exactly.
- `maskUrlCredentials` only treats an `@` inside the URL authority as the credential separator.
  `https://api.example.com/users?email=bob@corp.com` used to be logged as `https://*****:*****@corp.com`,
  showing the wrong host and credentials that never existed.
- `Long.length` counts digits with integer arithmetic. The `log10` of a converted `Double` rounded up near
  powers of ten, so values such as `999_999_999_999_999` reported one digit too many.
- `DateUtils.toISO8601` always includes seconds. It used to drop them on a round minute (`08:30Z` instead of
  `08:30:00Z`).
- Two-digit years in `toMMDDYY`, `toFullDateString`, and `toLogString` wrap modulo 100 (`1999` → `99`,
  `2100` → `00`) instead of printing `-1` or `100`. `versionDesc` for a class without `@Version` now reports
  `Build Date: Unknown` instead of formatting epoch 0 as `Wed 12/31/-31 16:00:00`.
- `Route.servlet` (ktor-server-utils) now initializes servlets through `init(ServletConfig)`, as a servlet
  container does, instead of the no-arg `init()`.
  - **Why:** servlets that do their setup in `init(ServletConfig)` never got it. Their
    `getServletConfig()` stayed `null`, and `getServletName()`, `getInitParameter()`, and `log()` threw.
    Dropwizard's `HealthCheckServlet` is one such servlet, so `GenericKtorService`'s admin
    `/healthcheck` endpoint returned 500 on every request.
  - **What the servlet gets:** the config is named after the servlet's class and has no init parameters.
    Its internal `ServletContext` supports attributes and logging, and throws
    `UnsupportedOperationException` for container features such as dynamic registration.
- service-utils now publishes `guava-utils`, `dropwizard-utils`, `zipkin-utils`, `jetty-utils`,
  `ktor-server-utils`, and `metrics-jmx` as `api` (POM scope `compile`) instead of `implementation`
  (`runtime`). Their types appear in service-utils' public API: `AbstractGenericService` extends
  `GenericExecutionThreadService`, and the API also exposes `HealthCheckRegistry`, `MetricRegistry`,
  `JmxReporter`, Brave `Tracing`, Ktor `Application`, and Jakarta servlets. Consumers could not compile a
  subclass of `GenericService` or `GenericKtorService` without declaring those modules themselves.
  `prometheus-utils` and the embedded-server internals stay `runtime`.

### Tests

- The build, publishing, CI and documentation fixes in this release carry no new automated specs; they were
  verified by running the real thing: a full `build` (646 tests, lint and detekt, 0 failures), the generated
  POMs for the scope and version changes, the `make build` task graph for the excluded test tasks, a publish
  to the local repository with and without a signing key, and a YAML parse of both workflows.

- Add grpc-utils regression tests that would have caught the fixes above: a hand-built server context passed
  to `GrpcDsl.server`, ALPN assertions on both server paths, retry verification on the Netty and in-process
  transports, timeout validation and forced shutdown in the JVM hook, the declared `streamObserver` return
  type, and the single-assignment callbacks. The TLS and retry specs previously asserted only `isServer` and
  `authority()`, which neither bug would have broken.
- redis-utils drops the null-path specs that forced the private client factory to throw, a path production
  code cannot reach now that building a client never connects. `RedisConfigTests` covers the real failure
  modes: an unreachable port, an exhausted pool and a rejected password.
- ktor-server-utils `ServletRouteTests` was already covering `init(ServletConfig)`, a 405 from a GET-only
  servlet, non-ASCII output and `destroy()` on application stop, added with the earlier servlet fixes; this
  was verified rather than duplicated.
- Add email-utils, recaptcha-utils, redis-utils and exposed-utils regression tests.
  - **Resend payloads:** the documented `email.bounced` and `email.clicked` payloads decode verbatim.
  - **Logging:** logback `ListAppender` assertions pin what `sendEmail` and the misconfiguration warning log.
  - **reCAPTCHA:** cancellation propagation and the `remoteip` value, through a Ktor test application.
  - **Redis:** URL parsing (database, protocol, TLS scheme under a Turkish locale, placeholder password), pool
    validation, and the null paths for an unreachable server, an exhausted pool and an auth failure.
  - **Exposed:** an H2 table with a nullable column, plus upsert index validation and option forwarding.
- Add script-utils regression tests.
  - **Pools:** a borrower cancelled mid-handoff, invalid sizes, closing, instances returned after close, and a failed
    construction.
  - **Evaluators:** termination calls, context resets, and separate global bindings.
  - **Bindings:** hard-to-name values, variables added after an evaluation, invalid names, and Java type mapping.
  - **Guards:** the termination calls sit in functions or lambdas that are never called, so an unguarded engine
    returns instead of exiting the test JVM.
  - **Existing tests:** the Kotlin guard test uses the real `java.lang.System`, and the Java "illegal calls" test uses
    Java syntax instead of passing only because Python syntax does not compile as Java.
- Add guava-utils regression tests.
  - **Waiting:** zero and sub-millisecond timeouts, a same-object `set`, a throwing guard, and a thread blocked in
    a timed wait being woken by `set`.
  - **Retry limits:** elapsed-time bounds for `maxWait`, a zero `maxWait`, and a rejected sub-millisecond timeout.
  - **Services:** `startSync` timeouts, the `TimeoutException` declarations, and `genericServiceListener` logging.
  - **Stale comment:** a `GenericValueWaiterTests` comment described a removed implementation.
- zipkin-utils `ZipkinDsl` tests assert that the configuration block is applied, and close each `Tracing` with
  `use`, so a failed assertion no longer leaks `Tracing.current()`.
- Strengthen the metrics and servlet tests.
  - **Registries:** prometheus-utils tests assert values read back from a registry instead of `shouldNotBe null`
    on non-null types, including isolated registries and `SystemMetrics` exporter registration.
  - **Servlets:** jetty-utils tests serve `LambdaServlet` and `VersionServlet` from a real Jetty server to check
    the encoding.
  - **Coverage gap:** service-utils gains `HttpServletGroupTests`.
- Test the service-utils servers over HTTP.
  - **Endpoints:** both variants are requested on every admin endpoint and on `/metrics`, with paths configured
    with and without a leading slash. Before, no test issued a request to them.
  - **Lifecycle:** tests cover a startup that fails on an occupied port, a shutdown with a sub-service that fails
    to stop, and the log level of a failure.
  - **Zipkin:** a recording sender shows that stopping sends a just-finished span and that `newTracing()` uses the
    default service name.
  - **Binding:** tests check that a configured `host` refuses connections on other interfaces.
  - **Leak:** `ZipkinReporterServiceShutdownTests` closes the `OkHttpSender` it replaces.
- Cover the ktor-server-utils redirect plugin's actual redirect: the `Location` host, path, and query; a
  temporary redirect; a missing `x-forwarded-proto` header; a custom exclude predicate; and exclusions with a
  query string. Before, the tests asserted only the status code.
- Make the json-utils and ktor-client-utils tests able to fail.
  - **Lenient/strict formats:** the lenient-parsing test decodes into a class, so it sees
    `ignoreUnknownKeys`.
  - **Null handling:** a TODO is replaced with real JSON-null assertions.
  - **Error tests:** use `shouldThrow` instead of try/catch.
  - **Deep copy:** it asserts equality instead of identity.
  - **HTTP helpers:** the `blockingGet` setUp test echoes the header back, `newHttpClient` performs a
    request, and `withHttpClient` is verified to close the client it created.
- Replace the core-utils `length` brute-force sweeps, about 40 million assertions that ran on every KMP
  target, with power-of-ten boundary checks. Tighten the weak `withLineNumbers` and `toAdjustedString`
  assertions to exact output.

### Documentation

- CI hardening: `test.yml` declares `permissions: contents: read` (the repository's default token is
  write-scoped), checks out with `persist-credentials: false`, and cancels superseded PR runs through a
  `concurrency` group. Its redundant Lint step is gone, since `build` already runs lintKotlin and detekt
  through `check`. `kdocs.yml` keeps `pages: write` and `id-token: write` on the `deploy` job alone, so the
  job that builds PR code holds only `contents: read`.
- llms.txt, which exists for AI coding tools, no longer misdescribes modules: five modules labelled
  "Standalone" all declare `api(project(":core-utils"))`; script-utils-java compiles Java, not JavaScript;
  dropwizard-utils has no JMX integration; service-utils depends on six sibling modules, not core-utils
  alone; `getByPath` splits on `/` while `get` takes dot-notation; and guava-utils ships GZIP helpers rather
  than ZIP archiving, with its service lifecycle classes named `GenericIdleService` and
  `GenericExecutionThreadService`.
- CLAUDE.md: the format command is `./gradlew formatKotlin` (the per-source-set names mean
  `formatKotlinMain formatKotlinTest` silently skips all three KMP modules); Dokka HTML setup is attributed
  to `configureDokka()` rather than `configurePublishing`; the `-Xreturn-value-checker=check` flag and its
  production-only scope are documented; and the Dependabot section covers the netty-tcnative and Kotlin
  2.4.20 ignore rules.
- README and llms.txt state Kotlin 2.4.20 with the scripting artifacts pinned to 2.4.10, instead of
  advertising 2.4.10 as the project's Kotlin version.
- Removed stale top-level files: two superseded review documents (`code-review.md` and
  `docs/CODE_REVIEW.md`, the latter dated 2026-03-01 against v2.6.3), `.codeclimate.yml` (checkstyle for a
  single Java file, while the badge is Codacy), `system.properties` (a Heroku buildpack file in an
  undeployed library), and the `.wercker/` entry in `.gitignore` for a directory that no longer exists.

- Add READMEs for zipkin-utils and redis-utils, which llms.txt already linked to.
- Correct the guava-utils README.
  - **`genericServiceListener`:** it only builds a listener, so the example now passes it to `addListener`.
  - **Logging actions:** the `debug`/`info`/`warn`/`error` factories belong to `BooleanMonitor`'s companion, not
    to `GenericMonitor`.
- Fix core-utils README snippets that did not compile or misdescribed behavior.
  - **`Atomic.withLock`:** the lambda now uses its receiver instead of `it`.
  - **`criticalSection`:** it only sets a flag while the block runs; it does not exclude other callers.
  - **Checksums:** they are described as a corruption check.
  - **`waitForPortAvailable`:** it is called as `MiscFuncs.waitForPortAvailable`.
- Correct the core-utils README's `toObjectSecure` example, which did not compile, and document the
  required allow-list and stream limits.
- Add `docs/CODE_REVIEW_2026-09-14.md`, a full-repo code review with 139 enumerated, trackable action items.
  CR-001, CR-038, and CR-124 are the three fixes above.
- Bump project version to 4.0.0

## [3.2.3] - 2026-09-07

### Build & tooling

- Hold the Kotlin scripting artifacts at 2.4.10. Kotlin 2.4.20 regressed the JSR-223 K2 REPL that
  `script-utils-kotlin` uses: binding a value whose runtime class is a generic Java class (`ArrayList`,
  `LinkedHashMap`, `HashMap`) via `ScriptEngine.put()` makes every subsequent `eval()` fail to compile —
  including snippets that never reference the binding — because the declaration generated for the binding
  drops its type arguments. Non-generic bindings are unaffected, and there is no caller-side workaround
  since `put()` itself triggers it. Note the pin governs only the `kotlin-scripting-*` artifacts, not the
  compiler: `pambrose-gradle-plugins` 1.1.4 pulls `kotlin-gradle-plugin` 2.4.20, which wins on the
  buildscript classpath.
- Set `maxHeapSize = "2g"` on the `script-utils-kotlin` test task. Those tests run the Kotlin compiler
  in-process and had been relying on Gradle's 512m default; exceeding it surfaces as a misleading
  `Could not read file: ...kotlin-stdlib.jar!/...class` with the `OutOfMemoryError` buried several
  `Caused by` levels down.
- Bump the Gradle wrapper 9.6.1 → 9.7.1.
- Pin `brace-expansion` to 2.1.4 and `js-yaml` to 4.3.1 through `yarnResolutions`, closing two Dependabot
  DoS alerts. Both are requested by the JS/wasm toolchains with ranges yarn will not re-resolve on its own,
  so the explicit pins are required. Build-only — no effect on consumers.
- Streamline the build and dependency sections of `CLAUDE.md`.

### Dependency bumps

- `grpc` 1.83.1 → 1.84.0
- `exposed` 1.3.1 → 1.5.0
- `jedis` (redis) 7.5.3 → 8.0.1
- `jetty` 12.1.11 → 12.1.13
- `resend` 4.13.0 → 4.23.0
- `dropwizard` 4.2.39 → 4.2.40
- `logback` 1.6.1 → 1.6.3 (test runtime only)
- `h2` 2.4.240 → 2.5.250 (exposed-utils test scope only)
- `kotest` 6.2.3 → 6.2.4 (test scope only)
- `gradlePlugins` 1.1.1 → 1.1.4 (build-only)
- `versions` 0.57.0 → 0.60.0 (build-only)
- `detekt` 2.0.0-alpha.5 → 2.0.0-alpha.6 (build-only)
- Bump project version to 3.2.3

## [3.2.2] - 2026-07-31

### Build & tooling

- Replace the remaining `java.util.concurrent.atomic` uses with `kotlin.concurrent.atomics`, matching the
  `load()`/`store()`/`compareAndSet()` idiom already used in `AtomicDelegates`, `AtomicUtils`,
  `BooleanMonitor`, and `AbstractScript`. In core-utils' `SingleAssignVar`, `AtomicReference` now takes an
  explicit `null` initial value (the Kotlin API has no no-arg constructor) and reads via `load()`; the
  redis-utils and service-utils tests move to `AtomicInt`/`AtomicBoolean`. On the JVM these types are
  typealiases to their Java counterparts, so the published API and runtime behavior are unchanged.
- Move the ben-manes dependency-updates plugin id from `com.github.ben-manes.versions` to
  `io.github.ben-manes.versions`, which is where the plugin is now published. Build-only — no effect on
  consumers.

### Dependency bumps

- `grpc` 1.83.0 → 1.83.1
- `ktor` 3.5.1 → 3.5.2
- `gradlePlugins` 1.1.0 → 1.1.1 (build-only)
- `versions` 0.54.0 → 0.57.0 (build-only)
- `logback` 1.5.38 → 1.6.1 (test runtime only)
- `h2` 2.3.232 → 2.4.240 (exposed-utils test scope only)
- `mockk` 1.14.9 → 1.14.11 (test scope only)
- Bump project version to 3.2.2

## [3.2.1] - 2026-07-25

### Build & tooling

- Adopt Kotlin 2.4 collection-literal syntax (`[...]`) across every module (`src` and `test`). Enable the
  experimental `-Xcollection-literals` compiler flag on all JVM and KMP compilations (main and test), and
  convert eligible `listOf(...)` and `mutableListOf(...)` call sites to bracket literals; each
  `mutableListOf` conversion adds an explicit `MutableList<T>` on the variable, and `emptyList()` is left
  unchanged. Source-only and ABI-neutral — no published signature changes.

### Dependency bumps

- `kover` 0.9.8 → 0.9.9
- `grpc` 1.82.2 → 1.83.0
- `kotest` 6.2.2 → 6.2.3
- Bump project version to 3.2.1

## [3.2.0] - 2026-07-14

### Build & tooling

- Silence the deprecated `io.grpc.Attributes.keys()` warning in the grpc-utils test suite with a scoped
  `@Suppress("DEPRECATION")`. gRPC exposes no public replacement for enumerating attribute keys
  (`keysForTest()` is package-private), so the test's exact-key-set assertion is preserved rather than
  dropped. Test-only — no API or behavior change.

### Dependency bumps

- `kotlin` 2.4.0 → 2.4.10
- Bump project version to 3.2.0

## [3.1.0] - 2026-07-10

### New features

- New `DateUtils` object (core-utils, `DateUtils.kt`) collecting multiplatform date/time helpers built on
  `kotlinx-datetime`: ISO parsing (`parseToLocalDate`/`parseToLocalTime`/`parseToLocalDateTime`),
  `instantNow`/`localDateNow`/`localDateTimeNow`, US-style formatters (`toMMDDYYYY`, `toMMDDYY`, `toMMDD`,
  `toDashedYYYYMMDD`, `toFullDateString`, `toLogString`, `toMMDDYYYYHHMM`, `toCreated`, `toISO8601`,
  `toUTCDateTime`), `abbrevDayOfWeek`, and duration/age helpers (`age`, `toAdjustedString`). Every member is
  KDoc-documented.
- `DateUtils` is time-zone-neutral: `localDateNow`/`localDateTimeNow` default to
  `TimeZone.currentSystemDefault()` instead of a hardcoded region, and no named zone is resolved internally,
  so core-utils pulls no IANA time-zone database into JS/wasmJs consumers. Callers needing a fixed zone pass
  one explicitly (which on JS/wasmJs requires the `@js-joda/timezone` npm package on the consumer side).
- **Moved (source-incompatible)**: `toFullDateString` and `abbrevDayOfWeek`, previously top-level functions in
  `com.pambrose.common.util`, are now members of the `DateUtils` object; update call sites to
  `import com.pambrose.common.util.DateUtils.toFullDateString` (and `.abbrevDayOfWeek`).
- `DateUtils.toFullDateString(timeZone)` overload appends the DST-aware UTC offset for the given zone
  (e.g. `"Mon 04/10/26 14:30:00 -04:00"`, `Z` for a zero offset). kotlinx-datetime exposes the numeric
  offset rather than a letter abbreviation such as `EST`/`EDT`, which is ambiguous across regions; the
  no-argument `toFullDateString()` is unchanged. Resolving a named zone on JS/wasmJs still requires the
  consumer to add `@js-joda/timezone`; fixed-offset and UTC zones need no database.

### Bug fixes

- `DateUtils.toFullDateString` no longer appends a hardcoded `"PST"` suffix, which was incorrect during
  Pacific Daylight Time.
- `DateUtils.toLogString` left-pads the millisecond field, so `5 ms` renders as `.005` (previously `.500`).
- `DateUtils.toMMDDYYYYHHMM` zero-pads the hour, so 9 AM renders as `09:05` (previously `9:05`).

### Build & tooling

- KMP module `Test` tasks configure `testLogging` (PASSED/SKIPPED/FAILED events with full exception format).

### Dependency bumps

- `logback` 1.5.32 → 1.5.38
- `grpc` 1.82.1 → 1.82.2
- Bump project version to 3.1.0

## [3.0.0] - 2026-07-09

### Kotlin Multiplatform conversion

- `core-utils`, `json-utils`, and `ktor-client-utils` are now Kotlin Multiplatform modules targeting JVM, JS,
  wasmJs, and Native (iOS/macOS/tvOS/watchOS/Linux/Windows). Portable code moved to `commonMain`; JVM-bound
  declarations moved verbatim to `jvmMain`, so the published JVM API is unchanged. The mixed files
  (`StringExtensions`, `MiscExtensions`, `MiscFuncs`) are split across source sets with `@file:JvmName` +
  `@file:JvmMultifileClass`, keeping the compiled JVM facade classes binary-identical.
- The remaining 16 framework modules stay Kotlin/JVM and consume `core-utils`' jvm variant transparently.
- **Consumer note (Maven only)**: non-Gradle consumers of the three KMP modules must depend on the `-jvm`
  artifact (e.g. `core-utils-jvm`); Gradle consumers resolve the correct variant from the root coordinate
  automatically.
- **Known deviation**: `KtorDsl.blockingGet(...)` is now a JVM-only extension function on `KtorDsl`
  (`runBlocking` does not exist in common code). Qualified call sites compile unchanged, but the member-import
  form becomes `import com.pambrose.common.dsl.blockingGet`, and the compiled symbol moved from `KtorDsl` to
  `KtorDslJvmKt` (binary-incompatible for this one function).
- `kotlin-logging` dependency switched from the `-jvm` artifact to the multiplatform root artifact
  (JVM consumers resolve the same jar as before).
- Tests: portable Kotest specs moved to `commonTest` and now execute on JVM (JUnit Platform), Node.js,
  wasmJs, and native simulators via the Kotest Gradle plugin (`io.kotest` + KSP); JVM-bound specs stay in
  `jvmTest`. watchOS/tvOS simulator test tasks are disabled (no simulator runtimes installed by default).
- The native target set excludes the Intel-based Apple targets (`macosX64`, `tvosX64`, `watchosX64`), which
  Kotlin 2.4 deprecates for removal (https://kotl.in/native-targets-tiers); Apple platforms are covered by the
  Arm64 device/simulator targets.
- Build: `kmpModuleNames` switch in the root `build.gradle.kts` selects KMP vs JVM configuration;
  settings-level ivy repositories serve the Node.js/Yarn/Binaryen toolchain downloads under
  `FAIL_ON_PROJECT_REPOS` (each toolchain env spec's `downloadBaseUrl` is unset so the Kotlin plugin never
  registers project-level repositories); `kotlin-js-store/` lockfiles are now tracked; Gradle heap raised
  to 8g for Kotlin/Native link tasks.

### Testing

- Aggregate JVM instruction coverage raised from 83.5% to 98.7%; the remaining misses are almost entirely
  unreachable defensive branches. Coverage of the core-utils and ktor-client-utils JVM extensions
  (`blockingGet` against a loopback HTTP server, salted hashes with known-answer vectors) closes the
  codecov patch findings from the multiplatform conversion.
- `RecaptchaService`'s verification `HttpClient` is now an internal, swappable property, giving tests a seam
  to fake Google's siteverify endpoint with a MockEngine-backed client; new tests cover the verification
  success/failure response branches, the outgoing form parameters, and `RecaptchaResponse`'s serializer
  write path. Production behavior and the public API are unchanged.
- New hermetic specs across the JVM modules: in-process gRPC round-trip and TLS-context construction from
  committed self-signed PEM fixtures (grpc-utils), MockK-based servlet adapter and Jedis tests
  (ktor-server-utils, redis-utils), H2 in-memory Exposed tests including the custom `upsert`
  (exposed-utils), latch-handshake concurrency tests (guava-utils), webhook serialization branches
  (email-utils), and Jython pool lifecycle (script-utils-python).

### Build & tooling

- Aggregate `detekt`/`detektBaseline` tasks are wired with `tasks.named()` instead of a name-matching live
  spec; the kotlinter lint/format generated-source excludes collapsed onto the shared
  `ConfigurableKtLintTask` supertype with the excluded path derived from `layout.buildDirectory`
  (separator-safe); watchOS/tvOS simulator test disabling selects targets by `konanTarget.family` instead of
  task-name prefixes; duplicated publishing jar arguments and the `-Xreturn-value-checker` flag hoisted to
  shared values.

### Dependency bumps

- `jetty` 12.1.10 → 12.1.11
- `kotest` 6.2.1 → 6.2.2
- Security: Yarn resolution overrides force patched versions of vulnerable transitive npm packages in the
  JS/wasmJs test toolchains — `ws` 8.20.1 → 8.21.0 (memory-exhaustion DoS), `serialize-javascript`
  6.0.2 → 7.0.5 (RCE + CPU DoS), `diff` 7.0.0 → 8.0.3 (parsePatch DoS) — clearing all five Dependabot
  alerts on the `kotlin-js-store/` lockfiles. Dev-time test infrastructure only; nothing ships in
  published artifacts.
- Bump project version to 3.0.0 (major: the two binary/coordinate deviations above for the KMP modules)

## [2.9.3] - 2026-07-03

### New features

- `with(a, b) { ... }` (core-utils, `ScopeFunctions.kt`): a two-receiver variant of the standard `with` that runs a `context(A, B) () -> R` block with both `a` and `b` available as context parameters. The two type parameters keep each receiver's distinct type, so each can satisfy a separate `context(...)` parameter (a `vararg` would collapse them to their common supertype). For more receivers, add further fixed-arity overloads.
- `readProperties(vararg fileNames)` / `readProperties(List<String>)` (core-utils, `PropertyFunctions.kt`): load `key=value` lines from the given files into JVM system properties via `System.setProperty`, skipping `#`-comment and non-`key=value` lines and failing fast when a file is missing.

### Build & tooling

- Enable Kotlin's unused-return-value checker (`-Xreturn-value-checker=check`) on the production `compileKotlin` task only; test source sets are skipped so Kotest's assertion DSL (which returns its receiver) does not emit false positives.
- Replace the `com.pambrose.stable-versions` convention plugin with a direct `com.github.ben-manes.versions` plugin plus an inline `configureVersions()` helper. Its `isNonStable` filter now uses a delimiter-anchored regex that recognizes dot-separated qualifiers (Netty's `.Beta1`, Spring/Hibernate `.RC1`/`.CR1`) while leaving classifier versions such as guava's `-jre` stable, and it rejects a pre-release candidate only when the current version is stable — so dependencies intentionally tracked on a pre-release line (e.g. detekt alphas) still surface updates. The `DependencyUpdatesTask` is now configured lazily via `configureEach`.

### Dependency bumps

- Gradle wrapper 9.5.1 → 9.6.1
- `detekt` 2.0.0-alpha.4 → 2.0.0-alpha.5
- `gradlePlugins` (pambrose convention plugins) 1.0.14 → 1.1.0
- `mavenPublish` 0.36.0 → 0.37.0
- `grpc` 1.82.0 → 1.82.1
- `ktor` 3.5.0 → 3.5.1
- `exposed` 1.3.0 → 1.3.1
- `redis` 7.5.2 → 7.5.3
- Bump project version to 2.9.3

## [2.9.2] - 2026-06-14

### New features

- `ApplicationCall.respondWith`/`redirectTo` and their `RoutingContext` overloads (ktor-server-utils) now accept a `suspend () -> String` block, so the body/redirect-target lambda can call suspending functions. Existing non-suspending lambdas remain valid, since `() -> String` is a subtype of `suspend () -> String`.

### Dependency bumps

- `detekt` 2.0.0-alpha.3 → 2.0.0-alpha.4

## [2.9.1] - 2026-06-11

### Breaking changes

- `Table.upsert` (exposed-utils) is now a thin overload of Exposed's native `upsert` and takes only a unique `Index` as the conflict target (`upsert(conflictIndex = myUniqueIndex) { ... }`). The hand-rolled `UpsertStatement` class and the `conflictColumn` parameter have been removed; pass a single-column unique index instead of a column. The lambda receiver is now Exposed's `org.jetbrains.exposed.v1.core.statements.UpsertStatement<Long>`.

### Refactoring & internals

- Replace the custom `UpsertStatement` and its `prepareSQL` override with a forwarding call to Exposed's native `upsert`, keeping named index definitions as the single source of truth for conflict columns while letting Exposed generate the `ON CONFLICT` SQL

### Dependency bumps

- `grpc` 1.81.0 → 1.82.0
- `netty-tcnative-boringssl-static` pinned to 2.0.75.Final to match gRPC 1.82.0 (catalog alias `netty-ssl` renamed to `netty-tcnative`)

## [2.9.0] - 2026-06-03

### Breaking changes

- `JavaScript.eval`/`evalScript` now return `Any?` instead of `Any`, so a null script result is returned honestly (fixes a `NullPointerException` on `eval("null")`); binary-compatible, source-breaking only for Kotlin callers that bound the result to a non-null type, and aligns `JavaScript` with `KotlinScript`/`PythonScript`
- `KtorServletRequest.getContentType()` now returns `String?` and yields `null` when no `Content-Type` header is present, matching the `HttpServletRequest` contract (previously returned `"*/*"`)
- Remove the always-false `isJava6` public val from `guava-utils`

### Bug fixes

- `ContentSource.GitLabFile` uses `repo.domainName` instead of a hardcoded `gitlab.com`, so self-hosted GitLab instances resolve correctly
- `ListUtils.listPrint` quotes String elements per element instead of casting the whole list, fixing a `ClassCastException` on mixed-type lists
- `InstrumentedThreadFactory` increments terminated before decrementing running, so a concurrent scrape never sees `running + terminated < created`
- `AbstractExprEvaluator.compute()` returns `Any?` and propagates null instead of throwing on a null expression result
- `String.singleToDoubleQuoted()` now escapes inner double quotes per its KDoc (`te"st` → `"te\"st"`)
- `AbstractGenericService` removes its JVM shutdown hook on `shutDown()`, fixing a hook leak that left one hook registered per service instance for the life of the JVM
- `UpsertStatement` emits `DO NOTHING` when every inserted column is part of the conflict key, instead of generating a dangling `DO UPDATE SET` that PostgreSQL rejects
- `SamplerGaugeCollector` validates `labelNames`/`labelValues` sizes at construction (fail-fast) instead of throwing on every Prometheus scrape; `collect()` now guards the user-supplied sampler with `runCatching` and reports `Double.NaN` instead of aborting the whole scrape
- `GenericValueWaiter`/`BooleanWaiter` support concurrent waiters via per-call `(predicate, continuation)` pairs under a lock, fixing waiters clobbering each other; also fixes a liveness bug where a satisfied wait could stall for the full timeout, and isolates a throwing predicate so it no longer starves the other waiters
- `ZipExtensions.unzip()` decodes non-gzipped bytes explicitly as UTF-8 (was the JVM default charset, which corrupted non-ASCII content on a non-UTF-8 JVM)
- `String.obfuscate()` requires `freq > 0` instead of throwing `ArithmeticException` (divide by zero)
- `MiscJavaFuncs.random(int)`/`random(long)` use the unbiased `nextInt`/`nextLong(bound)`, removing modulo bias and rejecting `bound <= 0`
- `MiscJavaFuncs.sleepMillis` restores the thread interrupt flag when `Thread.sleep` is interrupted
- `KtorServletResponse` backs its header map with a case-insensitive `TreeMap` per RFC 9110 §5.1 / the `HttpServletResponse` contract

### New features

- Add a `ByteArray.zip()` GZIP overload mirroring `String.zip()`, avoiding a redundant UTF-8 re-encode for callers that already hold bytes
- Broaden `isValidEmail()` to accept plus-addressing (`user+tag@example.com`), TLDs longer than four characters (`.travel`, `.email`), and single-character domain labels (`user@x.io`), while still rejecting clearly invalid input

### Refactoring & internals

- Extract `AbstractGenericService<T>` to de-duplicate the ~95% identical `GenericService` and `GenericKtorService` base classes; public API unchanged
- Centralize JVM-termination detection in a new `ScriptGuards` (script-utils-common), broadened to cover `System.exit`, `kotlin.system.exitProcess`, and `Runtime.exit`/`halt` across the Kotlin and Java engines; documented everywhere as best-effort guards against accidental termination, **not** a security sandbox
- Remove `LameBooleanWaiter` (a redundant, lower-quality duplicate of `BooleanWaiter`)
- Dead-code sweep: remove unreachable branches, dead fallbacks, a shipped `Example.kt` demo, and stale suppressions across eight modules
- Idiomatic-Kotlin and small performance cleanups (single-pass JSON path walks, a cached default `Json`, `joinToString` hex building, `toXOrNull()` numeric checks, etc.), each behavior-equivalence verified
- Refactor four convoluted-logic targets (`Duration.format`, `BooleanMonitor` init, `JavaScript.javaEquiv`, and `KtorServletRequest` case-insensitive parameter access) with characterization tests

### Documentation

- KDoc accuracy fixes across dropwizard-utils, recaptcha-utils, exposed-utils, json-utils, redis-utils, and script-utils-common so the public docs match actual behavior

### Tests

- Add `grpc-utils` tests: `TlsUtilsTests` (11 cases) and `ServerExtensionsTests` (5 cases) covering trust/cert/key validation, `TlsContext.desc()`, `PLAINTEXT_CONTEXT`, graceful-shutdown ordering, and the `require(timeout > 0)` precondition; add `mockk` to `grpc-utils` test dependencies
- Add tests for open coverage gaps across six modules (script-utils-kotlin, recaptcha-utils, jetty-utils, email-utils, and others)
- Drop redundant `runBlocking { }` wrappers from suspend Kotest test bodies in script-utils-kotlin, script-utils-java, and redis-utils

### Static analysis & coverage

- Wire **Detekt** into every subproject via `configureDetekt()` in the root `build.gradle.kts`, with HTML/checkstyle reports per module and auto-detection of optional `config/detekt/detekt.yml` and `config/detekt/baseline.xml`; `make lint` now also runs Detekt
- Add a `config/detekt/detekt.yml` tailored for a multi-module utility library (disables threshold-style rules, excludes test code from `EmptyFunctionBlock` / `VariableNaming`); activate `LongMethod`, suppress `IgnoredReturnValue`, and resolve the type-resolution findings surfaced by the upgrade across eight modules
- Add `make detekt` and `make detekt-baseline` targets
- Add Kover coverage subcommands: `coverage-html`, `coverage-log`, `coverage-verify`, `coverage-open`, `coverage-packages`, `coverage-clean`; `make coverage` now generates both HTML and XML
- Move the `coverage-packages` inline Python to `scripts/coverage-packages.py` with a friendlier missing-report error

### Build & tooling

- Tidy Gradle config: organize `gradle/libs.versions.toml` into functional categories, alphabetize the scripting module includes, and dedupe the Kover excludes comment
- Centralize the Gradle wrapper version and JVM target (`17`) under a `# Toolchain` section in `gradle/libs.versions.toml`, consumed from `build.gradle.kts` and the `Makefile`'s `upgrade-wrapper` target
- Consolidate duplicated string literals in `build.gradle.kts` (`common-utils`, `"17"`, `config/detekt`) into named vals
- Add `make help` for a self-documenting target list, parsed from `## description` comments
- Add fail-fast guards in the `Makefile` when `VERSION` or `GRADLE_VERSION` cannot be parsed, instead of silently passing empty strings to publish/wrapper commands
- Pass `ORG_GRADLE_PROJECT_signingInMemoryKeyId` in `GPG_ENV` so the in-memory signing plugin has all three required properties
- Drop the unused `compile` alias from the `Makefile`

### Dependencies

- Add **Detekt** `2.0.0-alpha.3` (plugin id `dev.detekt`), with the aggregate `detekt` task depending on the per-source-set `detektMain`/`detektTest` tasks so analysis runs with full type resolution
- Upgrade Gradle wrapper 9.5.0 → 9.5.1
- Bump `kotlin` 2.3.21 → 2.4.0
- Bump `kotlinx-coroutines` 1.10.2 → 1.11.0
- Bump `ktor` 3.4.3 → 3.5.0
- Bump `exposed` 1.2.0 → 1.3.0
- Bump `jetty` 12.1.8 → 12.1.10
- Bump `redis` 7.5.0 → 7.5.2
- Bump `logging` 8.0.1 → 8.0.4
- Bump `dropwizard` 4.2.38 → 4.2.39
- Add `h2` 2.3.232 as a test dependency
- Bump project version to 2.9.0

## [2.8.2] - 2026-05-02

- Add Kotlinx Kover coverage with aggregated HTML/XML reports across all modules and Codecov upload from CI
- Add `codecov.yml`; gate patch coverage at 70% and silence no-change PR comments
- Improve repository line coverage from ~52% to ~62%
- Upgrade Gradle wrapper to 9.5.0; add GPG environment validation in the publish targets; deduplicate Dokka configuration
- Move `group` and `version` from `build.gradle.kts` to `gradle.properties`; preserve `-PoverrideVersion` for snapshot/publish targets; update `Makefile` to read `VERSION` from `gradle.properties`
- Switch `overrideVersion` and `signingInMemoryKey` reads to `providers.gradleProperty(...)`
- Hoist Kover excludes to a shared list reused by the root aggregator and per-project filter
- Derive POM SCM and homepage URLs from a shared `scmHost` constant; wrap `pom.name` in a provider for consistency with `description`
- Enable `org.gradle.parallel=true`; pass `--no-parallel` to `versioncheck` (manes plugin is not parallel-safe)
- Replace deprecated `DefaultJedisClientConfig.ssl(Boolean)` with `sslOptions(SslOptions.defaults())` (Jedis 7.4.2+)
- Fix functional bugs in Redis, Python script handling, Banner, SystemMetrics, and Zipkin
- Add `CountDownLatch.await(Duration)` extension in `guava-utils`
- Bump `kover` 0.9.1 → 0.9.8, `grpc` 1.80.0 → 1.81.0, `netty-tcnative` 2.0.76.Final → 2.0.77.Final
- Bump project version to 2.8.2

## [2.8.1] - 2026-04-24

- Bump Kotlin to 2.3.21
- Tighten root `build.gradle.kts`: move shared configuration into `allprojects`, scope Dokka per-subproject, simplify repository declarations
- Promote inter-module dependencies to the `api` configuration so consumers get correct transitive resolution
- Drop the stale Kover target
- Refresh dependency versions in `gradle/libs.versions.toml` and adopt dependency bundles
- Bump project version to 2.8.1

## [2.8.0] - 2026-04-22

- Upgrade Jetty to 12 (EE11); move servlet imports from `org.eclipse.jetty.servlet.*` to `org.eclipse.jetty.ee11.servlet.*` (breaking)
- Migrate to `com.pambrose` Gradle convention plugins (`pambrose.kotlinter`, `pambrose.testing`, `pambrose.stable-versions`) at version 1.0.14
- Rely on `pambrose.testing` defaults for `kotest-runner-junit5` and `kotlin-test`; remove per-module test dependency duplication across all 19 modules
- Consolidate subproject plugin application in root `build.gradle.kts`
- Consolidate Dokka aggregation at the root project
- Promote several dependencies to the `api` configuration where their types leak into public signatures
- Clean up per-module build scripts and remove unused version catalog entries
- Add `RELEASE_NOTES.md` release history index
- Add `.superset/` to `.gitignore`
- Bump project version to 2.8.0

## [2.7.1] - 2026-04-17

- Consolidate Dokka docs generation in root project with GitHub Actions workflow
- Fix missing POM description by deferring evaluation with provider
- Improve Maven publishing metadata with per-module POM descriptions
- Add Codacy badge and reorder README badges
- Reduce Gradle heap size
- Clean up code across multiple modules (unused imports, redundant suppressions, formatting)

## [2.7.0] - 2026-04-04

- Migrate artifact publishing from JitPack to Maven Central (group: `com.pambrose.common-utils`)
- Rename packages from `com.github.pambrose.common.*` to `com.pambrose.common.*`
- Add Vanniktech Maven Publish plugin for Maven Central publishing with POM metadata and signing
- Remove `common-utils-bom` module and all BOM dependencies in favor of explicit version refs
- Disable root project publishing to prevent stale artifacts
- Remove `jitpack.yml`
- Add ~78 new tests across 9 modules (ktor-client-utils, ktor-server-utils, prometheus-utils, guava-utils, service-utils, email-utils, jetty-utils, recaptcha-utils, script-utils-common)
- Add MockK and ktor-client-mock test dependencies
- Add GitHub Actions CI workflow for build and lint
- Update all documentation to reflect Maven Central coordinates
- Update copyright headers to 2026
- Upgrade Gradle wrapper to 9.4.1
- Update dependencies

## [2.6.4] - 2026-04-01

- Dependency updates, CHANGELOG, and README badges

## [2.6.3] - 2026-03-19

- Extract JitPack URLs into Makefile variables (`JITPACK_BUILD_LOG`, `JITPACK_API_URL`)
- Update dependencies: gRPC 1.80.0, Resend 4.13.0
- Update `CODE_REVIEW.md` dependency versions and move to `docs/`
- Bump version references across all module READMEs and docs

## [2.6.2] - 2026-03-16

- Convert all tests from JUnit 5 to Kotest StringSpec (~50 test files across all modules)
- Upgrade Kotlin to 2.3.20
- Upgrade Gradle wrapper to 9.4.0
- Update Redis dependency to 7.4.0
- Refactor import statements for consistency
- Enable Gradle configuration caching
- Rename Makefile tasks (`trigger-build` to `trigger-jitpack`, `view-build` to `view-jitpack`)

## [2.6.1] - 2026-03-03

- Update Ktor dependency to 3.4.1

## [2.6.0] - 2026-02-28

- Upgrade Jetty to 11.0.26 and migrate servlet imports to Jakarta
- Add Ktor servlet support and migrate servlet handling from Jetty
- Update Jakarta Servlet API to 6.1.0
- Add string extension functions (`ensureLeadingSlash`, prefix/suffix helpers)
- Add `GenericKtorService` and refactor servlet handling
- Migrate Exposed from 0.61.0 to 1.1.1 (new v1 API, `JdbcTransaction`, `BlockingExecutable`)
- Extract `VERSION` variable in Makefile from `build.gradle.kts`
- Add agent-optimized `llms.txt` for project discoverability
- Update logback, logging, and redis dependencies

## [2.5.3] - 2026-02-09

- Downgrade Gradle wrapper to 9.2.0

## [2.5.2] - 2026-02-08

- Dependency updates

## [2.5.1] - 2026-02-08

- Dependency updates

## [2.5.0] - 2026-02-08

- Dependency updates

## [2.4.14] - 2026-02-05

- Downgrade Ktor to 3.3.3

## [2.4.13] - 2026-02-05

- Dependency updates

## [2.4.11] - 2026-02-05

- Dependency updates

## [2.4.10] - 2026-01-29

- Update Gradle to 9.3.0
- Bump Logback to 1.5.24
- Remove obsolete Codebeat badge
- Add OpenSpec documentation and commands for spec-driven development
- Update Ktor, Resend, and Serialization dependencies

## [2.4.9] - 2025-12-16

- Dependency version updates

## [2.4.8] - 2025-12-16

- Upgrade to Kotlin 2.3.0
- Dependency updates

## [2.4.7] - 2025-11-07

- Upgrade Gradle wrapper to 9.2.0
- Update library versions

## [2.4.6] - 2025-10-25

- Update to Kotlin 2.2.21
- Dependency updates

## [2.4.5] - 2025-09-10

- Update Jetty to 10.0.26
- Update Dropwizard, Kotest, Kotlin, logging, nettyTcNative, Redis, and Resend versions

## [2.4.4] - 2025-08-26

- Update dependency versions and adjust plugin application in build configuration

## [2.4.3] - 2025-08-20

- Upgrade Gradle to 9.0.0
- Update library dependencies to use BOMs
- Add `common-utils-bom` module with dependency constraints and publishing configuration

## [2.4.2] - 2025-08-18

- Update Kotlin to 2.2.10
- Add `email-utils` module with `EmailUtils` and `ResendService`
- Add data classes for email message handling (Bounce, Click, Data, Header, ResendWebhookMsg)
- Add `recaptcha-utils` module with configuration and verification service
- Add Kotlin serialization plugin to build configuration

## [2.4.1] - 2025-08-15

- Update dependencies
- Change `implementation` to `api` for Java and Python scripting libraries

## [2.4.0] - 2025-08-10

- Update library versions for compatibility and performance
- Remove `corex-utils` module
- Upgrade Kotest to 6.0.0.M14
- Upgrade JVM target to 17
- Update datetime library to 0.6.x

## [2.3.11] - 2025-06-25

- Convert to `build.gradle.kts` (Kotlin DSL)
- Convert to using `libs.versions.toml` version catalog
- Add `json-utils` module
- Refactor build scripts
- Dependency updates

## [2.3.10] - 2025-03-22

- Refactor atomic operations to use `kotlin.concurrent.atomics`
- Update library versions

## [2.3.9] - 2025-03-20

- Refactor dependencies to use `rootProject` libraries
- Update copyright
- Dependency updates

## [2.3.8] - 2024-12-19

- Update coroutines, JUnit, Ktor, and Logback jars

## [2.3.7] - 2024-12-11

- Consolidate Version classes

## [2.3.6] - 2024-12-10

- Add `Version2` with build time value

## [2.3.5] - 2024-12-10

- Update gRPC jars

## [2.3.4] - 2024-12-06

- Dependency updates

## [2.3.3] - 2024-12-02

- Dependency updates

## [2.3.2] - 2024-11-29

- Replace `PipelineCall` with `RoutingContext` in Ktor 3.0.1 code

## [2.3.1] - 2024-11-27

- Change minimum Java version from 17 to 11

## [2.3.0] - 2024-11-27

- Update to Ktor 3.0.1

## [2.2.0] - 2024-11-26

- Update Redis pool options

## [2.1.2] - 2024-11-10

- Add max wait seconds to Redis pool

## [2.1.1] - 2024-11-08

- Revert Redis jar

## [2.1.0] - 2024-10-18

- Update jars
- ktlint cleanup

## [2.0.0] - 2024-06-11

- Update klogger and Kotlin jars

## [1.51.0] - 2024-05-07

- Dependency updates

## [1.50.0] - 2024-03-22

- Dependency updates

## [1.44.2] - 2024-01-06

- Fix issue with evaluating Java script

## [1.44.1] - 2024-01-06

- Add verbose flag for executing Java scripts

## [1.44.0] - 2024-01-06

- Dependency updates

## [1.43.0] - 2023-12-11

- Upgrade Kotlin to 1.9.22
- Upgrade Dropwizard, Exposed, gRPC, and other dependencies
- Refactor gRPC DSL to enhance code readability (channel and server creation abstracted into utility functions)
- Refactor JavaScript utilities code structure (add `evalScriptInternal` synchronized function)
- Kotlinter cleanup

## [1.42.1] - 2023-11-01

- Fix regression in `ContentSource.kt`

## [1.42.0] - 2023-11-01

- Upgrade to Kotlin 1.9.20
- Update gRPC to 1.59.0, Dropwizard to 4.2.21, Exposed to 0.44.1
- Update Guava to 32.0.1-jre, Ktor to 2.3.5, Redis to 5.0.2
- Update to Kotlinter 4.0.0

## [1.41.0] - 2023-08-23

- Update Kotlin, Exposed, gRPC, and Logback jars

## [1.40.0] - 2023-08-02

- Update Exposed, coroutines, Ktor, Redis, and gRPC jars

## [1.39.9] - 2023-07-12

- Fix release issue

## [1.39.0] - 2023-07-06

- Update to Kotlin 1.9.0

## [1.38.0] - 2023-05-16

- Update gRPC to 1.55.1 and coroutines to 1.7.1

## [1.37.0] - 2023-05-07

- Update coroutines to 1.7.0

## [1.36.0] - 2023-05-03

- Update to Kotlin 1.8.21

## [1.35.0] - 2023-04-09

- Dependency updates

## [1.34.1] - 2023-02-01

- Fix logger issue in `Banner.kt`

## [1.34.0] - 2023-02-01

- Dependency updates

## [1.33.0] - 2022-12-31

- Update to Kotlin 1.8.0

## [1.32.0] - 2022-12-14

- Update deprecated call

## [1.31.0] - 2022-11-19

- Dependency updates

## [1.30.0] - 2022-10-11

- Dependency updates

## [1.29.0] - 2022-10-02

- Dependency updates

## [1.28.0] - 2022-07-10

- Update to Kotlin 1.7.10
- Dependency updates

## [1.27.0] - 2022-06-11

- Upgrade to Kotlin 1.7.0

## [1.26.0] - 2022-05-31

- Remove redundant String `lowercase` and `uppercase` functions
- Add `PipelineCall` typealias
- Dependency updates

## [1.25.0] - 2022-04-29

- Update Kotlin to 1.6.21
- Code cleanup
- Dependency updates

## [1.24.0] - 2022-04-11

- Upgrade to Ktor 2.0

## [1.23.0] - 2022-04-01

- Add `String.toLower()` and `String.toUpper()`
- Update to Kotlin 1.6.20
- Dependency updates

## [1.22.0] - 2022-02-22

- Dependency updates

## [1.21.0] - 2022-01-13

- Upgrade to Ktor 2.0
- Dependency updates

## [1.20.0] - 2021-12-14

- Update to Kotlin 1.6.10
- Dependency updates

## [1.19.0] - 2021-11-16

- Update to Kotlin 1.6.0
- Dependency updates

## [1.18.0] - 2021-08-27

- Dependency updates

## [1.17.0] - 2021-08-25

- Dependency updates

## [1.16.0] - 2021-07-16

- Dependency updates

## [1.15.0] - 2021-06-26

- Fix missing sources

## [1.14.0] - 2021-06-24

- Dependency updates

## [1.13.0] - 2021-06-20

- Clean up `build.gradle`

## [1.12.0] - 2021-06-02

- Dependency updates

## [1.11.0] - 2021-05-25

- Upgrade to Kotlin 1.5.10
- Add Kotlinter

## [1.10.0] - 2021-05-20

- Release branch created

## [1.9.0] - 2021-05-01

- Upgrade to Kotlin 1.5.0
- Lambda cleanup
- Code cleanups
- Update copyright

## [1.8.1] - 2021-04-24

- Clean up `Banner.kt`
- Clean up `build.gradle`
- Dependency updates

## [1.7.0] - 2021-02-03

- Add `String.maxLength()`
- Update `HttpClient` calls to include `expectSuccess`
- Add gRPC `enableRetry` support
- Update to Kotlin 1.4.30

## [1.6.0] - 2020-12-15

- Upgrade Kotlin to 1.4.21
- Fix problem with Kotlin bindings requiring a tmp name
- Add `ExprEvaluators` and Pools
- Dependency updates

## [1.5.0] - 2020-12-04

- Exclude default user from Redis `auth()` call
- Add `ContentSource.quotedSource`
- Make `GLOBAL` bindings nullable
- Cast Kotlin engine to `KotlinJsr223JvmLocalScriptEngine`
- Dependency updates

## [1.4.0] - 2020-10-08

- Add config options to Ktor HTTP client
- Convert `withHttp{}` to return value
- Upgrade to Kotlin 1.4.10
- Add non-nullable version of Redis pool requests
- Make stacktrace printing optional in Redis pools
- Add `exposed-utils` module

## [1.3.0] - 2020-08-28

- Add script pools
- Add properties to Redis pools
- Default salt value on digests
- Update to Kotlin 1.4.0
- Update to Ktor 1.4.0
- Add isolation to `JavaScriptEngine`
- Make scripts resettable
- Add support for multiple URLs with Redis pools
- Add timeout support to Ktor client

## [1.2.0] - 2020-08-14

- Upgrade to Kotlin 1.4.0-rc

## [1.1.20] - 2020-08-12

- Add `isNotNull()` and `isNull()`
- Add `String.isNotQuoted()`
- Add `String.isNotSingleQuoted()` and `String.isNotDoubleQuoted()`
- Add `String.isNotBracketed()`
- Add `String.isInt()` and `String.isDouble()`
- Add `OwnerType` to `GitHubRepo`
- Add Histogram support to `prometheus-utils`

## [1.1.19] - 2020-07-02

- Fix jar creation

## [1.1.18] - 2020-07-01

- Dependency updates

## [1.1.17] - 2020-05-31

- Add `GitHubRepo`
- Add `HerokuHttpsRedirect.kt`
- Add SHA256 encoding
- Add `isNotValidEmail()`
- Add `RedisUtils.kt`

## [1.1.16] - 2020-05-04

- Add support for Java and Python script processing

## [1.1.15] - 2020-03-07

- Upgrade Ktor
- Dependency updates

## [1.1.14] - 2019-12-19

- Update gRPC jar

## [1.1.13] - 2019-12-15

- Fix `unzip` dropping newlines

## [1.1.12] - 2019-12-15

- Add `script-utils` module
- Add delegate `atomicInteger()`
- Add `String.zip()` and `ByteArray.unzip()` extensions
- Add gRPC Server extensions

## [1.1.11] - 2019-12-04

- Add hostname to log message

## [1.1.10] - 2019-12-03

- Add times extension
- Add gRPC TLS support

## [1.1.9] - 2019-11-30

- Dependency updates
- Cleanup `build.gradle` files

## [1.1.8] - 2019-11-22

- Convert `genericServiceListener()` to `Service.genericServiceListener()`

## [1.1.7] - 2019-11-20

- Add ability for admin servlet customization

## [1.1.6] - 2019-11-17

- Add `MetricRegistry` to `GenericService`
- Rename `KtorUtils` to `KtorExtensions`

## [1.1.5] - 2019-11-17

- Add service classes

## [1.1.4] - 2019-11-15

- Minor updates

## [1.1.3] - 2019-11-15

- Update Kotlin jar

## [1.1.2] - 2019-11-14

- Version update

## [1.1.1] - 2019-11-14

- Minor updates

## [1.1.0] - 2019-11-13

- Break up jars by dependencies (multi-module restructure)

## [1.0.6] - 2019-11-13

- Convert `Int.length` into a property
- Cleanup lambda invocations

## [1.0.5] - 2019-11-11

- Add `Int.length` and `Long.length`

## [1.0.4] - 2019-11-10

- Minor updates

## [1.0.3] - 2019-11-06

- Update Guava jar to 28.1

## [1.0.2] - 2019-11-03

- Replace Guava with Kotlin objects
- Add `HostInfo` class for returning host information
- Add duration tests

## [1.0.1] - 2019-10-26

- Clean up extensions
- Add host extensions

## [1.0.0] - 2019-10-21

- Initial release
- Add `UndocumentedPublicClass` suppress directives
- Fix sleep overflow problem
- Add `@JvmStatic`
- Add `CountDownLatch.countDown {}`
