# Release Notes

Release history for `common-utils`. Entries are sorted from newest to oldest.
Release details are sourced from [GitHub Releases](https://github.com/pambrose/common-utils/releases).

---

## v6.2.0 — 2026-12-31

A minor release that raises vulnerable libraries consumers inherit, among them Netty and Jackson, and fixes log output
that some applications lost. It is binary compatible with 6.1.0: the only change to the public API is a new
`Route.servlet` overload. **If your application still logs through an SLF4J 1.7 binding, read the first behavior change
before upgrading.**

### Behavior changes

- **SLF4J 1.7 bindings stop working**: every module that logs, and dropwizard-utils, now brings `slf4j-api` 2.0.20,
  which ignores a binding made for 1.7. An application that logs through Logback 1.2, `slf4j-simple` 1.7 or
  `log4j-slf4j-impl`, and has no other library that asks for SLF4J 2, loses all of its log output, with an "SLF4J(W)"
  warning on stderr. Move to a provider for SLF4J 2, such as Logback 1.5 or `log4j-slf4j2-impl`, or hold
  `org.slf4j:slf4j-api` at 1.7.36 in your build.
- **`ResendService.sendEmail` doesn't follow redirects**: it throws a `ResendException` for one instead. Resend sends
  none, but a gateway in front of it can, and the page it led to then stood in for Resend's reply.

### Security

- **Netty 4.2.22.Final** (grpc-utils): grpc 1.86.0 brings 4.2.17.Final, which 37 advisories in Netty's own repository
  cover, one critical and 15 high. GitHub's advisory database has none of them, so Dependabot doesn't report them. If
  you use grpc-utils, upgrade.
- **Jackson 2.23.1** (email-utils and service-utils): fixes four medium severity advisories in 2.22.4. They matter to
  an application that parses JSON with the Jackson it inherits.
- **Guava 33.8.0-jre** (grpc-utils), in place of the 33.7.2-android that grpc brings, fixes a low severity advisory.
- **Zipkin collector key**: `ZipkinReporterService` named its sender thread after the full collector URL, so a key in
  the query string showed in the admin server's `/threaddump`, in `jstack` output and in log lines with the thread's
  name. It no longer does. If your collector URL has a key and you have shared or stored thread dumps, consider
  replacing the key.
- **`ws` on Node.js**: Ktor 3.6.3 brings `ws` 8.20.1, which six high severity advisories cover, and a library can't raise
  it. An application that opens WebSockets on Node.js should, as the
  [ktor-client-utils README](https://github.com/pambrose/common-utils/blob/master/ktor-client-utils/README.md) shows.

### Highlights

- **Logging works without extra dependencies**: redis-utils' consumers could get Jedis' SLF4J 1.7.36, which finds no
  current logging provider and discards every line, and in an application with no SLF4J of its own, the first call that
  logged failed with `NoClassDefFoundError`. Seeing the logs still takes a provider, such as Logback.
- **Fixes for Maven builds**: with dropwizard-utils, Maven could give an application SLF4J 1.7.36 for all of its logging,
  and with recaptcha-utils, mismatched kotlinx.serialization versions that make Ktor's `jsonIo()` fail in the
  application's own code. reCAPTCHA verification wasn't affected.
- **Health checks**: a check whose `details` hold an `Optional` no longer breaks the whole `/healthcheck` response.
- **`sendEmail` and unreadable replies**: a 2xx reply that can't be read logs a warning instead of throwing a
  `NullPointerException`, so a caller that retries doesn't send the email twice.
- **Zipkin shutdown**: a service with Zipkin enabled stops at once when no span was reported, instead of waiting a
  second.
- **`Route.servlet` context attributes**: the new `contextAttributes` parameter configures servlets that read their
  settings from the `ServletContext`, such as Dropwizard's `MetricsServlet()`.
- **Release checks**: `make advisories` checks every library that ships against GitHub's advisory database and each
  project's own advisories, and the smoke test runs each module alone on the classpaths that Gradle and Maven give it.

### Dependency bumps

- `resend-java` 4.35.0 → 4.36.0 (email-utils, `api`)
- Netty 4.2.17.Final → 4.2.22.Final and Guava 33.7.2-android → 33.8.0-jre (grpc-utils)
- Jackson 2.22.4 → 2.23.1 (email-utils and service-utils, runtime)
- `slf4j-api` 2.0.20 (new, runtime, in the modules that log and dropwizard-utils)
- `kotlinx-serialization-json-io` 1.13.0 (new, recaptcha-utils, runtime), `jackson-datatype-jdk8` 2.23.1 (new,
  service-utils) and `okhttp` 5.4.0 (now declared by email-utils, at the version `resend-java` brings)
- Build only: OpenTelemetry 1.68.0 → 1.69.0, `at.yawk.lz4:lz4-java` 1.15.0 → 1.17.1, and the npm packages `minimatch`
  11.0.10 → 11.0.25, `js-yaml` 4.3.2 → 4.3.3 and `ws` 8.23.0 → 8.23.4

**Full Changelog**: https://github.com/pambrose/common-utils/compare/6.1.0...6.2.0

---

## v6.1.0 — 2026-12-20

A minor release that publishes the multiplatform modules for JVM and JS only, and updates libraries that consumers
inherit, among them Ktor, Exposed and `resend-java`. No library code or public API changed, so it is binary compatible
with 6.0.0 for JVM and JS consumers. **If you use the wasmJs or Native artifacts, stay on 6.0.0**, the last release
that has them.

### Behavior changes

- **No wasmJs or Native artifacts**: core-utils, json-utils and ktor-client-utils publish only their JVM (`-jvm`) and
  JS (`-js`) artifacts, besides the root multiplatform artifact. A build that targets wasmJs, iOS, macOS, tvOS,
  watchOS, Linux or Windows can't resolve 6.1.0 for those targets. JVM and JS builds need no change, and neither do
  users of the other modules. The code is still built and tested on every one of those targets.

### Highlights

- **Ktor 3.6.3**: the client reads a 304 response that carries a nonzero `Content-Length` without a length mismatch,
  and `ContentEncoding` no longer fails on 304, 204 and HEAD responses.
- **Exposed 1.6.2**: fixes to how SQL is rendered, among them that MySQL and MariaDB string literals escape
  backslashes and that a query comment rejects block-comment delimiters.
- **`resend-java` 4.35.0**: new automation statuses and a `skip_repeats` step, and a `topic_id` on
  `CreateEmailOptions`.
- **Release process**: pull requests go to a `develop` branch, and `master` holds the last release. `make release`
  lists the commits and build files a release brings and asks before it runs them, and the Codecov upload uses a
  short-lived OIDC token instead of a stored secret.
- **Simpler build**: the Gradle build no longer uses the `pambrose-gradle-plugins` convention plugins.

### Dependency bumps

- `ktor` 3.6.2 → 3.6.3 (ktor-client-utils, ktor-server-utils, recaptcha-utils and email-utils, `api`)
- `exposed` 1.6.1 → 1.6.2 (exposed-utils, `api`)
- `resend-java` 4.33.0 → 4.35.0 (email-utils, `api`)
- `netty-tcnative-boringssl-static` 2.0.86.Final → 2.0.87.Final (grpc-utils, runtime)
- JSON-java 20260814 → 20261213 (email-utils, runtime)
- Tests only: `kotest` 6.2.7 → 6.3.0, `logback` 1.6.8 → 1.6.10 and `h2` 2.5.252 → 2.6.260
- Build only: Gradle 9.9.3 → 9.9.4, detekt 2.0.0-alpha.7 → 2.0.0-alpha.8, Dokka 2.3.0 → 2.3.1, kotlinter 5.7.0 →
  6.0.0 and KSP 2.3.14 → 2.3.15

**Full Changelog**: https://github.com/pambrose/common-utils/compare/6.0.0...6.1.0

---

## v6.0.0 — 2026-12-06

A major release that fixes every item of the
[OWASP security audit of 2026-12-04](https://github.com/pambrose/common-utils/blob/master/docs/SECURITY_AUDIT_2026-12-04.md)
and delivers what 5.x deprecated for 6.0.0. Three of the fixes change an insecure default: gRPC channels use TLS, the
admin and metrics servers bind loopback, and content sources no longer follow redirects. It is **not binary
compatible** with 5.x, so code compiled against 5.x must be recompiled. Code that compiles against 5.5.0 without
deprecation warnings still compiles, apart from the source changes below.

### Breaking changes

- **gRPC channels default to TLS**: `GrpcDsl.channel` without a `tlsContext` verifies the server against the JVM's
  default trust store, where it used plaintext (SA-029). A channel to a plaintext server now fails with `UNAVAILABLE`;
  pass `tlsContext = PLAINTEXT_CONTEXT` to keep plaintext. `server()` keeps plaintext as its default.
- **Admin and metrics servers bind loopback**: with no `host`, they listen on `127.0.0.1` instead of every interface
  (SA-011). Set `host = "0.0.0.0"` where Prometheus or a health checker connects from another host or container.
- **No redirects**: `UrlSource`, `GitHubFile`, `GitLabFile` and `AbstractRepo.file` throw `ProtocolException` on a 3xx
  instead of following it (SA-002); pass `followRedirects = true` to follow redirects as before.
- **Removed, as 5.x announced**: the 23 hidden overloads that kept older signatures linking; the empty public
  companion objects of `VerboseCountDownLatch`, `AbstractEngine` and four services; the `genericServiceListener`
  method that returned the mutable `ServiceListenerHelper` to Java; core-utils as a dependency of guava-utils,
  redis-utils and zipkin-utils (declare it yourself if you use it); and json-utils' `JsonElementUtils`, so json-utils
  no longer exports kotlin-logging.
- **Source changes**: a service's `initBlock` passed positionally no longer compiles, since the new `filters` comes
  before it; Java code calling a constructor or `copy` that gained a parameter passes every argument; a
  `RecaptchaConfig` implementation that already declares one of the new members needs `override`; and Java code
  calling a content source's `getContent()`, or an expression pool's `blockingEval`, must catch or declare the
  checked exceptions they now declare.

### Highlights

- **Security**: all 36 audit items are fixed. Among them, the admin `/healthcheck` no longer sends a failing check's
  exception and stack trace to clients (SA-010), `Route.servlet` answers a failing servlet with an empty `500`
  (SA-006), `toPattern` and `asRegex()` no longer backtrack catastrophically on a hostile glob (SA-001), and
  `parseJson` errors no longer quote the input (SA-005).
- **Authentication for the admin and metrics servers**: servlet `Filter`s in `AdminConfig.filters`,
  `MetricsConfig.filters` or a service's `filters` run in front of every endpoint, on the Jetty and Ktor servers
  (SA-011). The service-utils README gives a Basic-auth filter.
- **Bounded fetches**: `fetchTimeout` and `maxBytes` on `UrlSource` and the repository sources, with
  `java.time.Duration` forms for Java callers (SA-002).
- **Timed script evaluation**: the script pools' timed `eval` overloads interrupt a runaway script, discard its
  instance and refill its place (SA-017). Java callers pass `blockingEval` a `java.time.Duration`.
- **Verified webhooks and stricter reCAPTCHA**: `ResendWebhookMsg.verifyAndDecode` checks the Svix signature before
  decoding (SA-022), and recaptcha-utils can check the reply's hostname, v3 score and action (SA-024).
- **Smaller additions**: `HerokuHttpsRedirect`'s `allowedHosts`, `ZipkinConfig.scheme`, redis-utils' `escapeGlob()`,
  and default `false` values for every `MetricsConfig` exporter flag.
- **Fixes**: a servlet's writer obtained before `reset()` writes to the body again (lost since 5.4.0), and
  `ScriptEngine.resetContext()` no longer empties bindings a caller installed; the library's own script classes
  still empty theirs.
- **Release and repository hardening**: publishing keeps the signing key and Central token out of long-lived daemons,
  `make release` publishes and tags only the commit it verified, and the repository requires SHA-pinned actions,
  protects tags and takes vulnerability reports privately (`SECURITY.md`).

### Dependency bumps

- Jetty 12.1.15 → 12.1.16 (jetty-utils, `api`)
- `resend-java` 4.32.0 → 4.33.0 (email-utils, `api`), which URL-encodes contact and suppression ids in request paths
- `minimatch` 11.0.9 → 11.0.10 in the JS toolchain (build only)
- `ktor-server-forwarded-header` (new, tests only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.5.0...6.0.0

---

## v5.5.0 — 2026-12-02

A minor release that moves to Kotlin 2.5.0 and raises vulnerable dependencies that consumers inherited. It is binary
compatible with 5.4.0. The KMP modules no longer publish a `watchosArm32` variant, since Kotlin 2.5.0 dropped that
target. email-utils and service-utils now declare the Jackson and JSON-java that consumers get at runtime, at versions
no advisory affects, where Resend and Dropwizard Metrics, even in their newest releases, brought vulnerable ones. CI
now submits the full resolved dependency graph, so Dependabot alerts cover transitive dependencies, and it reviews
each pull request's dependency changes, smoke-tests the published artifacts and runs weekly checks.

### Highlights

- **Security: consumers' Jackson and JSON-java raised**. email-utils got Jackson 2.21.6 and JSON-java 20250517 from
  Resend 4.32.0, and service-utils got Jackson 2.12.7 from Dropwizard Metrics 4.2.40. Both modules now declare Jackson
  2.22.4 at runtime, and email-utils JSON-java 20260814, clearing high-severity `jackson-core` and `jackson-databind`
  advisories (GHSA-7hhh-6rmp-j9qf, GHSA-p6pp-m3f8-5c89, GHSA-cxp5-3px4-pw24, GHSA-wv8q-qhhj-9h54) and
  GHSA-ghc9-756g-vrcv. They are direct dependencies rather than a BOM, so they win for Maven consumers too. No API
  change.
- **Kotlin 2.5.0**: every module is compiled by Kotlin 2.5.0, and core-utils' `kotlin-reflect` (`api`) and the
  `kotlin-scripting-*` artifacts move with it.
- **Dependency graph and review**: a new Dependencies workflow submits the resolved Gradle graph (about 1,000
  packages, where GitHub read only the catalog's 87), so Dependabot alerts now cover transitive dependencies, and
  `dependency-review-action` fails a pull request that adds a vulnerable dependency. The vulnerable build tools'
  dependencies it exposed (FreeMarker from Kover, Jackson from Dokka, OpenTelemetry from Kotlin's Swift export) are
  raised in the build.
- **More CI**: a consumer build smoke-tests the published artifacts through the BOM and the Gradle module metadata
  for jvm, js, wasmJs and linuxX64; a weekly workflow runs the JVM tests on JDK 21 and 25 and PIT mutation testing;
  actionlint checks the workflows; failed jobs upload their reports.
- **JS toolchain alerts closed**: the `glob`, `minimatch` and `ws` pins in the JS test toolchain move to patched
  releases. Build only.

### Behavior changes

- **No `watchosArm32` variant**: core-utils, json-utils and ktor-client-utils no longer publish one. The other watchOS
  targets are unchanged.
- **wasmJs number parsing**: core-utils' `isFloat`/`isDouble` (and their negations) accept a trailing `f`/`d` and
  hexadecimal floating-point literals on wasmJs, as on the JVM and Native, because Kotlin 2.5.0's stdlib parses them
  there. JS still differs.

### Dependency bumps

- Kotlin 2.4.21 → 2.5.0
- Jackson 2.22.4 (`jackson-annotations` 2.22) in email-utils and service-utils, and JSON-java 20260814 in
  email-utils, at runtime (new declarations raising Resend's and Dropwizard Metrics')
- `jython-standalone` 2.7.4 → 2.7.5
- detekt 2.0.0-alpha.6 → 2.0.0-alpha.7 (build only)
- `glob` 14.0.2 → 14.0.6, `minimatch` 11.0.1 → 11.0.9 and `ws` 8.21.0 → 8.23.0 in the JS toolchain (build only)
- MockK 1.14.12 → 1.14.13 (tests only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.4.0...5.5.0

---

## v5.4.0 — 2026-11-28

A minor release with security fixes, fixes from the November code review, and dependency updates. It is binary
compatible with 5.3.0, but several functions now reject input they used to accept. `HerokuHttpsRedirect` no longer allows an open redirect, `toObjectSecure` closes
four ways around its allow-list, and redis-utils refuses URLs that would have connected without TLS. Almost every
other item of the November code review is fixed too: resource leaks, concurrency races, servlet protocol errors,
script-utils type generation, and a long tail of edge cases. grpc 1.86.0
switches channels to the rewritten pick-first load balancer, Jedis 8.1.0 adds Redis 8.12 commands, and Ktor 3.6.2
brings bug fixes. `make release` and `make release-check` script the release itself.

### Highlights

- **Security fixes**: the seven items in phase 1 of the November code review (`docs/CODE_REVIEW_2026-11-27.md`).
  - **Open redirect** (high): with `host` set, `HerokuHttpsRedirect` turned `GET @evil.example/phish` into a redirect to
    `https://<host>@evil.example/phish`, which a browser opens on evil.example. Such targets now get
    `400 Bad Request`.
  - **`toObjectSecure`**: checks each class name before loading it, rejects arrays of blocklisted classes and dynamic
    proxies whose interfaces are not allowed, and checks a top-level `String`, `Class` or `ObjectStreamClass`.
  - **`maskUrlCredentials`**: masks every URL in CSV or compact JSON, not just the first of two URLs separated by a
    comma or quote.
  - **Jetty error pages**: the admin and metrics servers show only the status, not the servlet name or the
    exception.
  - **Redis URLs**: only `redis` and `rediss` are accepted, so `tls://` no longer connects in plaintext, an
    escaped `:` stays in the user name, and a password with an unescaped `/` can no longer leak through an error
    message.
  - **jetty-utils error pages**: `servletContextHandler` shows only the status on its error pages by default.
- **Code review fixes**: leaks (a failed service start, a Redis connect cancelled midway, script engines kept alive by
  their old bindings, a GC listener added by every `SystemMetrics.forget()`), races (`RecaptchaService.close()`,
  `AbstractScript.params`), the servlet bridge's `304`/`204` responses and committed-response handling, and
  script-utils' type declarations. The full list is in the CHANGELOG.
- **New API**: `InstrumentedThreadFactory.unregister()`, and `java.time.Duration` overloads for guava-utils'
  `GenericMonitor` and `VerboseCountDownLatch` waits.
- **grpc 1.86.0**: grpc-utils exports `grpc-stub` and `grpc-netty` as `api`. Channels use the rewritten pick-first
  load balancer by default (gRFC A62, with A61's dual-stack support), unary and server-streaming calls defer
  deserializing the request until the client half-closes, and Netty gets transport fixes
  ([1.86.0](https://github.com/grpc/grpc-java/releases/tag/v1.86.0)).
- **Jedis 8.1.0**: redis-utils exports Jedis as `api`. It adds the Redis 8.12 commands (`ZMOVE`, `BITRANGEINTARRAY`,
  set member expiration and the `BLESS` family) and Smart Client Handoffs
  ([8.1.0](https://github.com/redis/jedis/releases/tag/v8.1.0)).
- **Ktor 3.6.2**: bug fixes for the client, the server and CIO, which ktor-client-utils, ktor-server-utils,
  recaptcha-utils and email-utils export as `api` ([3.6.2](https://github.com/ktorio/ktor/releases/tag/3.6.2)).
- **Release targets**: `make release-check` fails unless the checkout is fit to publish its version, checking the
  version files, the git state, CI and Maven Central. `make release` runs it, then every check, asks, publishes to
  Maven Central and tags the commit.
- **JS toolchain alerts closed**: `glob` and `minimatch` are pinned to patched versions in the JS test toolchain,
  closing two Dependabot alerts. Build only, with no effect on consumers.

### Behavior changes

- **`HerokuHttpsRedirect` returns 400** for a request target that is neither `/path?query` nor an absolute
  `http://` or `https://` URI, and, when `host` is not set, for a request whose host is not a host name or IP
  literal. An absolute-form target now redirects to its own path and query. A configured `host` that is not a host
  name or IP literal (with an optional port) makes `install` throw. Set `host` unless an upstream router only
  forwards requests for your own domains.
- **`toObjectSecure` rejects more**: a name that is not allow-listed gets `SecurityException` even when the class
  does not exist (it used to be `ClassNotFoundException`), and reading a top-level `String`, `Class` or
  `ObjectStreamClass` needs that class in `allowedClasses`. A serialized `null` throws `ClassCastException`.
- **Redis URLs**: any scheme but `redis` or `rediss`, a port outside 1-65535, and a database index that is not
  `/<digits>` throw `IllegalArgumentException` before anything connects.
- **jetty-utils error pages**: a `servletContextHandler` error page shows only the status, reason phrase and URI, and
  a `sendError` message is replaced by the reason phrase. Set `errorHandler` in the block to use your own.
- **Servlet bridge**: `1xx`, `204`, `205` and `304` responses carry no body, `Content-Length` or made-up
  `Content-Type`, and `sendError` or `sendRedirect` on a committed response throws `IllegalStateException`.
- **gRPC `bindAddress`**: a blank or unresolvable address throws when the server is built; `""` used to bind
  127.0.0.1.
- **Allocation metrics**: `jvm_memory_pool_allocated_bytes_total` is one counter per process, shared by every
  registry, and continues across `clear()` and `forget()`.
- **Source changes for some callers**: guava-utils' `unzip` and `withLock` declare checked exceptions for Java,
  `genericServiceListener` returns `Service.Listener` to Kotlin, TlsUtils' builder functions no longer declare
  `SSLException`, json-utils exports `kotlin-logging`, and script-utils-java renders `out`/`in` type arguments as
  wildcards.
- **Narrower dependencies**: zipkin-utils, redis-utils, guava-utils and grpc-utils no longer export core-utils, and
  prometheus-utils no longer exports `prometheus-metrics-instrumentation-jvm`. Both stay on the runtime classpath, so
  compiled code is unaffected; declare them yourself if your code uses them directly.
- **Deprecated**: six empty public `Companion` objects, which 6.0.0 makes private.
- **Pick-first load balancing**: a grpc-utils channel that uses the default pick-first policy now runs grpc's
  rewritten implementation, which follows gRFCs A62 and A61 (pick-first improvements and dual-stack support).
- **Smart Client Handoffs on RESP3**: a redis-utils client built from a URL with `?protocol=3` reacts to the
  maintenance notifications Redis Cloud and Redis Software send, with relaxed timeouts and early reconnects. Clients
  on RESP2, the default, are unchanged.
- **Truncated streamed responses fail**: the Ktor client fails on a streamed response that ends before its declared
  length instead of reading it as complete (KTOR-6905).
- **Jedis pipeline read failures**: `Pipeline.sync()` reports a read failure to the caller.

### Dependency bumps

- `grpc` 1.85.1 → 1.86.0 (`netty-tcnative-boringssl-static` 2.0.86.Final stays ahead of the 2.0.81.Final it pins)
- `jedis` 8.0.2 → 8.1.0
- `ktor` 3.6.1 → 3.6.2 (bug fixes)
- `resend` 4.31.0 → 4.32.0 (filters received emails by recipient and date)
- `glob` 10.5.0 → 14.0.2 and `minimatch` 9.0.9 → 11.0.1 in the JS toolchain (build only; closes two Dependabot
  alerts)
- Gradle 9.9.2 → 9.9.3 (build only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.3.0...5.4.0

---

## v5.3.0 — 2026-11-23

A minor, binary-compatible release. A service-utils service can run inside a host application without registering a
JVM shutdown hook of its own, and services log less at INFO. core-utils adds `runCatchingInterruptible` on the JVM.
Dependency updates bring consumers Guava's hash-flooding fix and fixes for several netty-tcnative native bugs.

### Highlights

- **Embedded services**: `AbstractGenericService` has a `protected open val registersShutDownHook`, `true` by
  default. A service that runs inside a host application, which stops it after its own work, overrides it to return
  `false`, and `startUp()` then registers no JVM shutdown hook that would stop the service on `SIGTERM` in parallel
  with the host's own shutdown. The service stops when `stopSync()` or `close()` is called.
- **`runCatchingInterruptible`** (core-utils, JVM only): works like `runCatchingCancellable`, but also rethrows
  `InterruptedException`, for use around blocking calls. The JVM clears a thread's interrupt flag when it throws that
  exception, so a `Result` that caught it would lose the interruption.
- **Guava security fix**: `guava` 33.8.0-jre's `HashBiMap` and `LinkedHashMultimap` value sets defend against hash
  flooding ([GHSA-v5x9-67m3-7m56](https://github.com/google/guava/security/advisories/GHSA-v5x9-67m3-7m56)).
  guava-utils and service-utils export Guava as `api`, so consumers pick up the fix by upgrading.
- **netty-tcnative fixes**: grpc-utils ships `netty-tcnative-boringssl-static` 2.0.86.Final, which fixes several
  native memory leaks and an out-of-bounds read in ALPN protocol selection, wipes session ticket keys before freeing
  them, and validates the ALPN and NPN protocol lists.
- **Publishing credentials from the keychain**: `make publish-snapshot` and `make publish-maven-central` read the
  Maven Central user token from the macOS keychain, as they already read the signing key's passphrase, so it no
  longer needs to be in `~/.gradle/gradle.properties`.

### Behavior changes

- **Less logging at INFO**: service-utils logs one INFO line per lifecycle milestone (each service running or
  terminated, and all of a service's services healthy or stopped) and anything that went wrong. Feature setup, such
  as "Metrics service disabled" and "Adding service", moves to DEBUG, and guava-utils' `genericServiceListener` logs
  the starting and stopping transitions at DEBUG. Enable DEBUG for those loggers to see the old lines.
- **Shutdown hook output goes to the logger**: the hook's "shutting down" and "shut down complete" lines log at INFO
  through the `com.pambrose.common.service.AbstractGenericService` logger instead of going to stderr. A logging
  framework that stops itself in a shutdown hook of its own, such as Log4j 2 by default, can drop them.
- **Serializer exceptions are no longer wrapped**: with kotlinx.serialization 1.13.0, which json-utils and email-utils
  export as `api`, an exception thrown by a serializer, including a custom serializer or a `@Serializable` constructor,
  reaches the caller as thrown, as before 5.1.2, rather than wrapped in a `JsonException`. Malformed input and missing
  fields still fail with a `SerializationException`.
- **Ktor 3.6.1**: a malformed request path fails with a `BadRequestException` again, as before 3.6.0.
- **macOS 11 or later for tcnative**: the macOS native library in netty-tcnative 2.0.85.Final and later needs macOS 11
  or later.
- email-utils' default stylesheet puts each declaration on its own line. Emails render as before, but the stylesheet
  embedded in each one is longer by the added whitespace.

### Dependency bumps

- `kotlinx-serialization-json` 1.12.0 → 1.13.0
- `guava` 33.7.2-jre → 33.8.0-jre (security fix)
- `netty-tcnative-boringssl-static` 2.0.84.Final → 2.0.86.Final (stays ahead of the 2.0.81.Final that grpc 1.85.1
  pins)
- `ktor` 3.6.0 → 3.6.1, `exposed` 1.6.0 → 1.6.1, `jetty` 12.1.14 → 12.1.15 (bug fixes)
- `resend` 4.29.0 → 4.31.0
- `kotlin-logging` 8.0.4 → 8.0.7
- `kotest` 6.2.6 → 6.2.7, `mockk` 1.14.11 → 1.14.12, `logback` 1.6.6 → 1.6.8 (tests only)
- `pambrose-gradle-plugins` 1.1.8 → 1.1.10, Dokka 2.2.0 → 2.3.0, `ksp` 2.3.12 → 2.3.14,
  `io.github.ben-manes.versions` 0.66.0 → 0.67.0, PIT 1.30.1 → 1.30.2, Gradle 9.8.2 → 9.9.2 (build only)
- `actions/setup-java` 6.3.0, `gradle/actions/setup-gradle` 6.4.1, `zizmorcore/zizmor-action` 0.8.1 (CI only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.2.0...5.3.0

---

## v5.2.0 — 2026-10-28

A minor, binary-compatible release. prometheus-utils' `SystemMetrics` can forget what it registered with a registry,
so a registry that is cleared and reused gets its metric sets back.

### Highlights

- **`SystemMetrics.forget(registry)`**: `initialize` remembers each metric set it registered, per registry, and
  never registered one again once `PrometheusRegistry.clear()` had removed it. A test harness that clears and reuses
  the default registry between specs can now call `forget` after clearing it, and the next `initialize` registers the
  sets again. `forget` unregisters nothing and leaves other registries alone; `registry` defaults to the default
  registry.

### Dependency bumps

- `serialize-javascript` 7.0.5 → 7.1.3 in the JS and wasm toolchains (build only; closes two Dependabot alerts for
  GHSA-m5mm-p8h7-m29v)
- `actions/setup-java` 6.1.0, `zizmorcore/zizmor-action` 0.7.1 (CI only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.1.2...5.2.0

---

## v5.1.2 — 2026-10-25

A patch release of dependency updates, including an Exposed SQL injection fix that exposed-utils passes on to
consumers. There are no API changes.

### Highlights

- **Exposed SQL injection fix**: `exposed` 1.5.1 binds the string arguments of `locate()`, `concat()`,
  `groupConcat()`, `match()` and the JSON `extract()`, `exists()` and `contains()` as query parameters instead of
  concatenating them into the SQL ([EXPOSED-909, EXPOSED-1093](https://github.com/JetBrains/Exposed/blob/main/CHANGELOG.md#151)).
  exposed-utils exports Exposed as `api`, so consumers pick up the fix by upgrading. This release ships Exposed 1.6.0.
- **Workflow-run cleanup**: a scheduled `Cleanup` workflow deletes workflow runs older than 90 days every Monday,
  keeping the 10 newest of each workflow that still exists.
- **Shorter dependency report**: `make versions` prints one report for the whole build, listing only the
  dependencies and plugins with newer versions; `make versions-all` prints the full report. The Gradle plugins are now
  checked too.
- **Local CI run**: `make ci` runs the CI jobs a local host can run, with the commands a pull request's run uses. Only
  the Windows native tests and the Codecov upload are left out.
- **AGENTS.md**: CLAUDE.md is renamed to AGENTS.md.

### Behavior changes

- An argument to one of those Exposed functions that the caller escaped itself, for example by doubling its single
  quotes, now reaches the database with the escaping intact. Pass such arguments unescaped.
- With kotlinx.serialization 1.12.0, which json-utils and email-utils export as `api`, every exception thrown during
  JSON deserialization reaches the caller as a `JsonException`, still a `SerializationException`, and deeply nested
  input fails with a `JsonDecodingException` instead of a stack overflow.

### Dependency bumps

- `exposed` 1.5.0 → 1.6.0 (1.5.1 is a security fix)
- `grpc` 1.84.1 → 1.85.1 (deferred request deserialization, an xDS certificate thread-safety fix, and a fix for
  GOAWAY frames with unrecognized error codes; Netty 4.2.17; `netty-tcnative-boringssl-static` 2.0.84.Final stays
  ahead of its 2.0.81.Final pin)
- `kotlinx-serialization-json` 1.11.0 → 1.12.0
- `prometheus` 1.9.0 → 1.10.0
- `kotest` 6.2.5 → 6.2.6, `logback` 1.6.5 → 1.6.6 (tests only)
- `resend` 4.28.0 → 4.29.0 (adds an inboxes API and per-request timeouts)
- `brace-expansion` 2.1.4 → 2.1.7 in the JS and wasm toolchains (build only; closes six Dependabot alerts)
- `pambrose-gradle-plugins` 1.1.7 → 1.1.8, `io.github.ben-manes.versions` 0.65.0 → 0.66.0, PIT 1.22.1 → 1.30.1,
  Gradle 9.8.1 → 9.8.2 (build only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.1.1...5.1.2

---

## v5.1.1 — 2026-10-08

A patch release: dependency updates, including a Guava security fix that guava-utils and service-utils pass on to
consumers, and Kotlin 2.4.21. It also drops two core-utils functions: `DateUtils.toCreated`, a Canvas Cache-specific
helper, so it is not binary compatible for code that called it, and the inline two-receiver `with(a, b)`.

### Highlights

- **Guava security fix**: `guava` 33.7.2-jre fixes
  [GHSA-xxph-c9ww-hj94](https://github.com/google/guava/security/advisories/GHSA-xxph-c9ww-hj94). guava-utils and
  service-utils export Guava as `api`, so consumers pick up the fix by upgrading.
- **CI security audit**: a new `zizmor` workflow audits the GitHub Actions workflows and the Dependabot config on every
  push and pull request, and `make zizmor` runs the same audit locally. Dependabot version updates now wait out a
  7-day cooldown; security updates are not delayed.

### Breaking

- core-utils `DateUtils.toCreated` is removed. It formatted a label specific to Canvas Cache and has moved back there;
  callers can write `"(Created ${toMMDDYYYYHHMM()})"`. Code compiled against 5.1.0 that calls it fails with
  `NoSuchMethodError`.
- core-utils' two-receiver `with(a, b) { ... }` is removed. It was `inline`, so compiled Kotlin callers keep working;
  source that calls it can nest the standard library's `context(a) { context(b) { ... } }` instead.

### Dependency bumps

- `guava` 33.7.1-jre → 33.7.2-jre (security fix)
- Kotlin 2.4.20 → 2.4.21 (compiler, `kotlin-reflect` and the `kotlin-scripting-*` artifacts)
- `grpc` 1.84.0 → 1.84.1
- `netty-tcnative-boringssl-static` 2.0.81.Final → 2.0.84.Final (ahead of grpc 1.84.1's 2.0.81.Final pin)
- `jetty` 12.1.13 → 12.1.14
- `jedis` 8.0.1 → 8.0.2
- `resend` 4.27.0 → 4.28.0
- `pambrose-gradle-plugins` 1.1.6 → 1.1.7, `kover` 0.9.9 → 0.9.11, `io.github.ben-manes.versions`
  0.64.0 → 0.65.0, Gradle 9.8.0 → 9.8.1 (build only)
- `logback` 1.6.4 → 1.6.5 (tests only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.1.0...5.1.1

---

## v5.1.0 — 2026-09-27

A minor, binary-compatible release. service-utils services can now turn on the buffer pool, JIT compilation and
native memory metrics that 5.0.0 added to `SystemMetrics`.

### Highlights

- **service-utils `MetricsConfig` export flags**: `bufferPoolExportsEnabled`, `compilationExportsEnabled` and
  `nativeMemoryExportsEnabled`, all `false` by default and placed after `host`, reach the matching
  `SystemMetrics.initialize` parameters. A `GenericService` or `GenericKtorService` can therefore export
  `jvm_buffer_pool_{used_bytes,capacity_bytes,used_buffers}`, `jvm_compilation_time_seconds_total` and the native
  memory metrics. The native memory metrics appear only when the JVM runs with `-XX:NativeMemoryTracking=summary`
  (or `detail`).

### Behavior changes

- Java code calling the `MetricsConfig` constructor or `copy` now passes all 13 arguments. The 10-argument forms
  stay in the ABI, hidden, so code compiled against 5.0.0 keeps working. Kotlin calls compile unchanged.

### Dependency bumps

- `resend` 4.26.0 → 4.27.0 (email-utils exports it as `api`)
- `h2` 2.5.250 → 2.5.252 (exposed-utils test scope only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/5.0.0...5.1.0

---

## v5.0.0 — 2026-09-25

A major release. prometheus-utils and service-utils move to the Prometheus Java client 1.x, which changes their
API and some exposed metric names. The release also fixes all 93 items from the 2026-09-24 code review of 4.1.0
(`docs/CODE_REVIEW_2026-09-24.md`), and narrows the public API and the published dependencies. Read **Migrating from
4.x: Prometheus Java client 1.x** and **Upgrading from 4.x** before bumping.

### Highlights

- **Prometheus Java client 1.9.0 (breaking)**: prometheus-utils and service-utils drop the unmaintained 0.16.0
  `simpleclient` for `prometheus-metrics-*` 1.9.0. Registries are `PrometheusRegistry`, the `PrometheusDsl` blocks
  receive the 1.x builders, and several JVM metric names change. `SystemMetrics` gains buffer pool, JIT compilation
  and native memory metrics, and `MetricsService` can serve any registry.
- **New `common-utils-bom`**: one `platform(...)` or `<scope>import</scope>` line aligns every module on the same
  version, including the `-jvm` artifacts of the multiplatform modules.
- **Security fixes**:
  - core-utils `toObjectSecure` bounds array lengths and object references by the payload size. Before, a
    35-byte payload could allocate 80 MB, and a 1.7 KB one could take a minute of CPU.
  - email-utils `isValidEmail` no longer throws `StackOverflowError` on a long address.
  - service-utils' Jetty admin server no longer reveals its version or stack traces, and a blank `threadDumpPath`
    no longer serves the thread dump at `/`.
- **Scripting**: script-utils-kotlin binds variables through a single holder, which lifts the Kotlin 2.4.10 hold.
  Pooled Kotlin evaluators are about four times faster, because they reset every 20 returns instead of every
  return. Lambdas, JDK-internal classes, nested imports and failed resets no longer break later evaluations, and
  reading a shared script's declarations while another thread adds a variable is safe.
- **grpc-utils retry default restored**: 4.1.0 turned off grpc's transparent retries on every channel that
  never set `enableRetry`; channels get grpc's own default back.
- **Ktor servlet bridge**: HEAD responses no longer carry a body, which had corrupted pipelined keep-alive
  connections on the Ktor admin endpoints, and more of the servlet request and response API is implemented.
- **Silent wrong behaviour fixed**:
  - json-utils parsing and integer accessors are strict and give the same result on every platform.
  - exposed-utils `upsert` rejects conflict targets it cannot honour.
  - `GenericValueWaiter` returns at once for a zero or negative timeout.
  - redis-utils' suspending helpers no longer block the caller's thread.
- **New options**:
  - `JettyDsl.server(port, host)` and `GrpcDsl.server(bindAddress = …)` bind a single address.
  - `java.time.Duration` overloads for Java callers of `startSync`/`stopSync` and `UrlSource`.
  - Timeouts on repository file sources.
  - json-utils `longValue`.
- **Build and CI**:
  - The wrapper distribution is checksum-verified, and CI actions are pinned to commit SHAs.
  - CI publishes to the local Maven repository, so broken publications show up before a release. Pull requests
    skip rendering the javadoc jars, since the KDocs workflow already runs Dokka for each one.
  - Gradle 9.8.0.

### Migrating from 4.x: Prometheus Java client 1.x

prometheus-utils and service-utils now build on the Prometheus Java client 1.9.0. Its types are in both modules'
public API and are exported as `api`, so code that touches a registry or a metric changes, and so do some of the
series Prometheus scrapes.

#### Dependencies

All at 1.9.0. No `simpleclient` artifact is left on your classpath. If your own code uses the 0.x API, keep
`io.prometheus:simpleclient:0.16.0` declared yourself. That alone compiles, but those metrics then silently drop out of
`MetricsService`'s endpoint and any other 1.x registry; to keep serving them, also bridge them as described under
"Migrating incrementally".

| 0.16.0                                       | 1.9.0                                                         | Brought in by                                                                               |
|----------------------------------------------|---------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| `io.prometheus:simpleclient`                 | `io.prometheus:prometheus-metrics-core`                       | prometheus-utils (`api`); service-utils exports only its `prometheus-metrics-model` (`api`) |
| `io.prometheus:simpleclient_hotspot`         | `io.prometheus:prometheus-metrics-instrumentation-jvm`        | prometheus-utils (`api`)                                                                    |
| `io.prometheus:simpleclient_servlet_jakarta` | `io.prometheus:prometheus-metrics-exporter-servlet-jakarta`   | service-utils (`implementation`)                                                            |
| `io.prometheus:simpleclient_dropwizard`      | `io.prometheus:prometheus-metrics-instrumentation-dropwizard` | service-utils (`implementation`)                                                            |

service-utils now exports `prometheus-metrics-model` as `api`, since `MetricsService` takes a `PrometheusRegistry`.

#### Code

- **Registry type.** Every `registry` parameter takes `io.prometheus.metrics.model.registry.PrometheusRegistry`
  (default `PrometheusRegistry.defaultRegistry`) instead of `io.prometheus.client.CollectorRegistry`.
- **`PrometheusDsl` builders.** The blocks receive the 1.x builders from `io.prometheus.metrics.core.metrics` and
  return the 1.x `Counter`, `Gauge`, `Histogram` and `Summary`. `labelNames(...)` stays on the builder; a labelled
  child is `labelValues(...)` rather than `labels(...)`; histogram `buckets(...)` becomes `classicUpperBounds(...)`;
  and there is no `namespace()` or `subsystem()`, so put the full name in `name(...)`.

  ```kotlin
  // 4.x
  val requests =
    PrometheusDsl.counter(CollectorRegistry.defaultRegistry) {
      name("requests_total")
      help("Requests")
      labelNames("method")
    }
  requests.labels("GET").inc()

  // 5.0
  val requests =
    PrometheusDsl.counter(PrometheusRegistry.defaultRegistry) {
      name("requests_total")
      help("Requests")
      labelNames("method")
    }
  requests.labelValues("GET").inc()
  ```

- **`SamplerGaugeCollector`** implements the 1.x `io.prometheus.metrics.model.registry.Collector`. It still
  registers itself when constructed and is still removed with `registry.unregister(collector)`. `collect()` returns a
  `GaugeSnapshot` and `describe()` is gone. The hidden `(name, help, labelNames, data)` constructor is removed.
- **`SystemMetrics.initialize`** adds `enableBufferPoolExports`, `enableCompilationExports` and
  `enableNativeMemoryExports`, all `false` by default, after the six existing flags. Kotlin calls compile unchanged
  unless they pass `registry` positionally. Java callers of the overload that takes a registry now pass nine
  booleans before it instead of six. `enableMemoryPoolsExports` now also registers the per-pool allocation counter.
  The native memory metrics appear only when the JVM runs with `-XX:NativeMemoryTracking=summary` (or `detail`).
- **`MetricsService`** takes an optional `registry` (between `host` and `initBlock`) to serve something other than
  the default registry. Trailing-lambda and named calls compile unchanged; an `initBlock` passed as the fourth
  positional argument must be named. The constructor has no `@JvmOverloads`, so Java callers now pass all five
  arguments. The endpoint is now served by the 1.x `PrometheusMetricsServlet`: the
  Prometheus text format by default, OpenMetrics when the `Accept` header asks for it, with the same `Content-Type`
  values as before for plain and OpenMetrics 1.0 scrapes. It can also answer protobuf (and OpenMetrics 2.0, when
  enabled) if the `Accept` header asks for one of those, which 0.16 never could.

#### Metric names and series

Check dashboards, alerts and recording rules for these:

| 4.x (client 0.16.0) | 5.0 (client 1.9.0) |
|---|---|
| `jvm_memory_bytes_used`, `_committed`, `_max`, `_init` | `jvm_memory_used_bytes`, `jvm_memory_committed_bytes`, `jvm_memory_max_bytes`, `jvm_memory_init_bytes` |
| `jvm_memory_pool_bytes_used`, `_committed`, `_max`, `_init` | `jvm_memory_pool_used_bytes`, `jvm_memory_pool_committed_bytes`, `jvm_memory_pool_max_bytes`, `jvm_memory_pool_init_bytes` |
| `jvm_info` (OpenMetrics family `jvm`) | `jvm_runtime_info` (OpenMetrics family `jvm_runtime`) |
| `<name>_created` for every counter, histogram and summary | not exposed |
| Dropwizard `Counter` as a gauge `<name>` | a counter `<name>_total` |

- The `_created` series are gone from both formats. The client's
  `io.prometheus.exporter.include_created_timestamps=true` property brings them back. The client reads it once, at
  first use: set it as a system property, in `prometheus.properties`, or through the
  `IO_PROMETHEUS_EXPORTER_INCLUDE_CREATED_TIMESTAMPS` environment variable.
- Dropwizard counters are the ones `AbstractGenericService` bridges from its `MetricRegistry`. Dropwizard timers,
  histograms, meters and gauges keep their shape.
- New, and only when enabled: `jvm_buffer_pool_used_bytes`, `jvm_buffer_pool_capacity_bytes`,
  `jvm_buffer_pool_used_buffers`, `jvm_compilation_time_seconds_total`, the native memory metrics, and, under
  `enableMemoryPoolsExports`, `jvm_memory_pool_allocated_bytes_total{pool}` (updated after each GC).
- Unchanged: label names, the garbage collector, thread, class loading, process and memory-pool-collection metrics,
  and the series of `PrometheusDsl` metrics, `SamplerGaugeCollector` and `InstrumentedThreadFactory` (apart from
  `_created`).
- Only code that matches the scrape text, rather than Prometheus itself, will notice the format details: OpenMetrics
  output has `# UNIT` lines, label lists lose their trailing comma, `_bucket` and `_count` values print as integers,
  and families are sorted by name.

#### 1.x client behaviour

- Any non-empty UTF-8 string is a valid metric name, such as `queue-depth`; the exposition formats escape it.
- A registry accepts a second metric with the same name and different label names when its type, help and unit
  match. The same name with the same label names still throws `IllegalArgumentException`.
- Calling the client's own `JvmMetrics.builder().register()` after `SystemMetrics.initialize` on the same registry
  throws part-way and may leave some of its metrics registered; a retry is a no-op, because `JvmMetrics` marks the
  registry done before registering. The other order works: `SystemMetrics` skips the sets
  already present with a warning. Use one or the other.
- A name collision between two collectors on the same registry — two `AbstractGenericService` instances sharing a
  Dropwizard metric name, or a Dropwizard metric matching a native metric of the same type — fails every scrape of
  that registry with an HTTP 500 instead of serving duplicate or merged families, unlike 0.16.

#### Migrating incrementally

A consumer with its own 0.x instrumentation can keep serving it through `MetricsService` or another 1.x registry
while it migrates. Keep `io.prometheus:simpleclient:0.16.0` declared (the bridge declares it only as `provided`), add
`io.prometheus:prometheus-metrics-simpleclient-bridge:1.9.0`, and register a `SimpleclientCollector`.

```kotlin
// The 0.x default registry, exposed through the 1.x default registry
SimpleclientCollector.builder().register()

// Or explicit registries
SimpleclientCollector.builder().collectorRegistry(oldRegistry).register(newRegistry)
```

### Upgrading from 4.x

- **Removed from the public API.** These are now internal or private, and nothing outside the library needs them:
  - `KtorServletRequest` and `KtorServletResponse`: mount servlets with `Route.servlet`.
  - `ExposedUtils`, `RedisUtils.RedisInfo` and `RecaptchaService.RecaptchaResponse`.
  - The companion objects of `LambdaServlet`, `VersionServlet`, `SamplerGaugeCollector` and `ResendService`.
- **Read-only now.**
  - service-utils `jmxReporter`, `metricsService`, `zipkinReporterService` and `servletService` can no longer be
    reassigned.
  - script-utils-common `AbstractScript.valueMap` is a read-only `Map`, and `AbstractEnginePool.channel` is
    private.
- **Dependencies you may need to declare yourself.** Each of these used to arrive transitively:
  - **kotlinx-serialization-json:** core-utils no longer exports it on any platform.
  - **kotlin-logging (JS, wasm and native):** core-utils now exports it on the JVM only.
  - **core-utils:** jetty-utils, dropwizard-utils and ktor-client-utils no longer depend on it, and
    prometheus-utils and exposed-utils depend on kotlin-logging instead.
  - **grpc-protobuf and grpc-services:** grpc-utils no longer ships them. A missing one fails at runtime, not
    at compile time.
  - **ktor-server-call-logging and ktor-server-compression:** service-utils no longer ships them. They also fail
    only at runtime.

### Behavior changes

- json-utils `String.toJsonElement` is deprecated in favour of `parseJson`.
  - `parseJson` rejects unquoted non-JSON tokens.
  - `intValue` accepts only JSON integers.
- `ServletGroup.addServlet` adds a missing leading slash, so `"ping"` and `"/ping"` register the same endpoint.
- jetty-utils `LambdaServlet` and `VersionServlet` no longer append a line separator to the body.
- recaptcha-utils builds a new HTTP client when verifying after `close()`, instead of failing every request.
- prometheus-utils `SamplerGaugeCollector` rejects an empty metric name and invalid or repeated label names at
  construction.
- grpc-utils rejects a missing host or out-of-range port for the Netty transport with a clear message.
- exposed-utils `KotlinSqlLogger` logs at debug level.
- guava-utils `GenericMonitor` warns that a negative `maxWait` is deprecated.
- core-utils `SingleAssignVar.singleAssign` is deprecated in favour of `AtomicDelegates.singleSetReference`.
- ktor-server-utils' POM marks the servlet API optional, so Maven consumers no longer get it at runtime.

### Dependency changes

- Prometheus Java client 0.16.0 → 1.9.0 (`simpleclient*` → `prometheus-metrics-*`; see the migration section)
- `kotlin-scripting-*` 2.4.10 → 2.4.20
- `resend` 4.25.0 → 4.26.0
- Removed from published dependencies: `grpc-protobuf`, `grpc-services`, `ktor-server-call-logging`,
  `ktor-server-compression`
- Gradle wrapper 9.7.1 → 9.8.0
- `gradlePlugins` 1.1.5 → 1.1.6 (build-only)
- `versions` 0.63.1 → 0.64.0 (build-only)
- `logback` 1.6.3 → 1.6.4 (tests only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/4.1.0...5.0.0

---

## v4.1.0 — 2026-09-16

### Highlights

- **grpc-utils loads OpenSSL under Gradle**: `netty-tcnative-boringssl-static` keeps its native code in
  per-platform jars that its POM pulls in as classifier dependencies, and Gradle ignores those entries. Gradle
  builds therefore never loaded OpenSSL, and TLS silently ran on the JDK provider. grpc-utils now declares the
  `linux-x86_64`, `linux-aarch_64`, `osx-x86_64`, `osx-aarch_64` and `windows-x86_64` jars, so Gradle consumers
  get the BoringSSL provider, as Maven consumers already did, along with about 6 MB of extra runtime jars.
- **redis-utils URL handling**: a URL without a port, such as `redis://host`, connects to 6379. Before, the port
  reached Jedis as -1, so every such connection failed and `withRedis` passed `null` to its block. A URL that can
  never work now throws `IllegalArgumentException` up front, and the message no longer repeats the URL or its
  password.
- **recaptcha-utils verification**: a siteverify reply with a non-2xx status fails verification, even when its
  body parses as `{"success": true}`. After `RecaptchaService.close()`, `validateRecaptcha` responds
  `400 reCAPTCHA verification failed` instead of leaking a `CancellationException`, and each call reads the
  config keys once.
- **json-utils numbers are the same everywhere**: `doubleValue`, `doubleValueOrNull` and `isNumber` accept only
  JSON number syntax (plus `NaN` and `±Infinity`). Each platform's own parser had accepted different extras, such
  as `1.5f` on the JVM, `0x10` on JS, and `+1` or `.5` everywhere. `getByPath` also returns `null`, as documented,
  when the path runs into a value that is not an object.
- **ktor-server-utils servlet bridge**: a malformed content type from a servlet falls back to
  `application/octet-stream` instead of turning the response into a 500. A `Content-Type` header now sets the
  content type and charset, as it does in a servlet container, and the servlet's `Content-Length`,
  `Transfer-Encoding` and `Upgrade` headers are no longer passed through.
- **Scripting fixes**: script-utils-kotlin and script-utils-java can bind object arrays such as `Array<Int>`,
  and script-utils-java declares `Array<*>` as `java.lang.Object[]`. Both used to generate declarations that did
  not compile, breaking every later evaluation. A script-utils-common pool no longer hangs when resetting an
  instance throws.
- **core-utils fixes**:
  - `maxLength` and `obfuscate` no longer split an emoji or any other surrogate pair.
  - `singleToDoubleQuoted` trims surrounding whitespace and escapes backslashes.
  - `Int.lpad` pads a negative number after its sign.
  - `UrlSource` accepts infinite and very long timeouts, and rounds a sub-millisecond one up instead of turning
    it into "no timeout".
- **prometheus-utils**: `InstrumentedThreadFactory` registers its metrics all or nothing, so a name conflict no
  longer leaves it permanently unbuildable.
- **Test coverage and CI**: all 83 items in the new test coverage review (`docs/TEST_COVERAGE_REVIEW_2026-09-16.md`)
  are fixed.
  - **Platforms:** common specs run on JS, wasmJs and Native as well as the JVM, and CI adds macOS/iOS and
    Windows native jobs.
  - **Coverage:** Kover enforces a per-package line floor, and the Makefile prints line and branch coverage per
    package and per module.
  - **API checks:** `check` compares the public API against committed Kotlin ABI dumps.
  - **Mutation testing:** PIT runs on demand with `make mutation`.

### Behavior changes

- script-utils-common `ScriptUtils.globalBindings` and `bindings(scope)` return `Bindings?`, because a context
  created with `nullGlobalContext = true` has no global bindings. Reading them used to throw a
  `NullPointerException`. Kotlin callers now need a null check; compiled code is unaffected.
- core-utils `trimEnds` and `maxLength` throw `IllegalArgumentException` for a length that does not fit.
  `MiscFuncs.waitForPortAvailable` throws it for a port outside `0..65535`, and `UrlSource` throws it for a
  negative timeout.
- redis-utils throws `IllegalArgumentException` for a malformed URL, a URL without a host, a non-numeric
  database index or an unknown `protocol`.
- json-utils `doubleValue` throws `NumberFormatException` for text that is not a JSON number;
  `doubleValueOrNull` returns `null` and `isNumber` returns `false`.

### Dependency bumps

- `ktor` 3.5.2 → 3.6.0
- `resend` 4.24.0 → 4.25.0
- `versions` 0.61.0 → 0.63.1 (build-only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/4.0.0...4.1.0

---

## v4.0.0 — 2026-09-15

### Highlights

- **Publishing, build and CI hygiene**:
  - **POM scopes:** grpc-netty and java-scriptengine are `api`, so consumers can compile against the Netty
    and `Isolation` types these modules expose; `kotlin-reflect` aligns with the 2.4.20 compiler; and
    ktor-server-utils no longer publishes `core-utils`, which it used only to reach the kotlin-logging
    facade — now a direct `implementation` dependency. Declare core-utils yourself if you were picking it
    up through that module.
  - **Publishing:** a Central publish without a signing key fails before upload, and the SCM
    `developerConnection` carries the `git@` user.
  - **CI:** least-privilege tokens, superseded PR runs cancelled, and Pages rights confined to the deploy job.
  - **Docs:** llms.txt and CLAUDE.md corrected, and stale top-level files removed.

- **Deserialization hardening (core-utils)**: `toObjectSecure` no longer allows every class by default.
  Before this change, omitting `allowedClasses` switched the allow-list off, leaving only a short blocklist
  against gadget chains. The README nonetheless recommended the function for untrusted data. The
  allow-list is now required and must be non-empty. A JEP 290 filter also caps object nesting at 32 levels
  and array lengths at the 10 MB payload cap, rejecting oversized arrays before they are allocated. The
  filter merges with any JVM-wide `jdk.serialFilter` rather than replacing it.
- **Ktor health check endpoint fixed (ktor-server-utils, service-utils)**: `GenericKtorService`'s admin
  `/healthcheck` endpoint returned 500 on every request. `Route.servlet` called the servlet's no-arg
  `init()`, so Dropwizard's `HealthCheckServlet`, which does its setup in `init(ServletConfig)`, never
  initialized. Servlets mounted with `Route.servlet` are now initialized through `init(ServletConfig)`,
  as a container does. They receive a minimal config and a `ServletContext` that supports attributes and
  logging.
- **service-utils compile classpath fixed**: `GenericService` and `GenericKtorService` expose types from
  their sibling modules. For example, `AbstractGenericService` extends `GenericExecutionThreadService`,
  and the API also exposes `HealthCheckRegistry`, `MetricRegistry`, `JmxReporter`, `Tracing`, and Ktor
  `Application`. Those modules were published with `runtime` scope, so a consumer's subclass failed to
  compile with "Cannot access class". `guava-utils`, `dropwizard-utils`, `zipkin-utils`, `jetty-utils`,
  `ktor-server-utils`, and `metrics-jmx` now have `compile` scope.

- **core-utils correctness fixes**: ten review findings are fixed.
  - **Exception payloads:** `toObjectSecure` can deserialize them again. A `java.lang.Runtime` blocklist
    prefix had blocked every `RuntimeException`.
  - **URL masking:** `maskUrlCredentials` no longer invents credentials when the path or query contains an `@`.
  - **Globs:** they escape regex metacharacters.
  - **`Long.length`:** it is exact near powers of ten.
  - **`toISO8601`:** it keeps the seconds on a round minute.
  - **Two-digit years:** they wrap correctly, and `versionDesc` no longer prints `12/31/-31`.
  - **`singleSetReference`:** it compares values rather than references.
  - **`typeParameterCount`:** it reads the object's own class.
  - **`ContentRoot.file`:** it resolves relative paths against the root.
  - **GitLab sources:** they read raw content instead of the HTML viewer page.

- **More core-utils fixes**: fourteen lower-severity review findings are fixed.
  - **`UrlSource`:** it has connect and read timeouts and no longer uses the deprecated `URL(String)`.
  - **Resource lookup:** `getBanner` and `readResourceFile` use the thread context classloader, so they work
    in servlet containers and plugin hosts.
  - **`readProperties`:** it documents its format, skips `!` and indented comments and empty keys, and
    applies nothing when a file is missing.
  - **`waitForPortAvailable`:** it reports whether the port freed up.
  - **`repeatWithSleep`:** it skips the trailing sleep.
  - **`toByteArray`:** it is no longer deprecated.
  - **`captureStdout`:** it uses UTF-8.
  - **Tests:** the core-utils suite drops about 40 million brute-force assertions.
- **json-utils accessors that mean what they say**: the typed accessors reject JSON `null`, and
  `booleanValue` is strict. The `OrNull` variants are null-safe on type as well as on missing keys, so they
  are genuinely safe for untrusted input.
  - **Arrays:** `size` works on them.
  - **`deepCopy`:** it handles non-finite numbers.
  - **Reformatting strings:** the new `reformatJson()` replaces the ambiguous `String.toJsonString()`.
  - **ktor-client-utils:** `blockingGet` accepts an existing `httpClient` and `expectSuccess`.
- **A more complete servlet bridge (ktor-server-utils)**: `sendError`, `sendRedirect`, request
  attributes, and `getPathInfo()` work, so unsupported HTTP methods return `405` instead of `500`.
  - **Lifecycle:** servlets are destroyed when the application stops.
  - **Character encoding:** the servlet's charset is honored.
  - **`HerokuHttpsRedirect`:**
    - **Host:** without a configured host, it keeps the request's host instead of redirecting to
      `https://localhost`.
    - **Exclusions:** they match the path, not the query string.
- **More robust service lifecycle (service-utils)**:
  - **Paths:** Jetty admin and metrics paths work with a leading slash.
  - **Failures:** a failed startup stops the sub-services that had already started, and a failing sub-service
    no longer stops `shutDown()` from stopping the rest.
  - **Zipkin:** queued spans are sent before the reporter closes, and `ZipkinConfig.serviceName` is used.
  - **Binding:** a new `host` setting binds the admin and metrics servers to one interface.
- **Metrics and servlet fixes (prometheus-utils, dropwizard-utils, jetty-utils)**:
  - **Registries:** Prometheus factories accept an explicit `CollectorRegistry`. `SystemMetrics.initialize`
    tolerates exporters that are already registered and adds newly requested ones.
  - **Backlog checks:** `newBacklogHealthCheck` can read a live size.
  - **Servlets:** `LambdaServlet` and `VersionServlet` send UTF-8 and let a failing lambda become a `500`.
- **Waiting and service fixes (guava-utils)**:
  - **Conditional values:** a zero timeout sees a condition that already holds, and every `set` wakes waiters.
  - **Monitors:** retrying waits respect `maxWait`, and a throwing guard's exception reaches the caller.
  - **Zip:** `unzip(maxBytes)` can reject gzip bombs.
  - **Docs:** zipkin-utils and redis-utils have READMEs.
- **Scripting fixes (script-utils)**:
  - **Pools:** they survive cancelled borrowers, reject invalid sizes, and can be closed.
  - **Evaluators:** they reject JVM-termination calls, and their pools no longer accumulate REPL history.
  - **Bindings:** `Regex`, `listOf`, and nested generics bind, variables added after an evaluation are bound, and
    names are validated.
  - **Kotlin scripts:** `System.currentTimeMillis()` and other `java.lang.System` calls work again.
- **Module fixes (email-utils, recaptcha-utils, redis-utils, exposed-utils)**:
  - **Webhooks:** Resend's documented payloads decode, bounce classification included.
  - **Redis:** a URL's database index, protocol and TLS scheme are honored, and an unreachable server takes
    the documented null path.
  - **reCAPTCHA:** cancellation is no longer reported as a failed verification, and `remoteip` carries an IP.
  - **Exposed:** a SQL NULL column reads back as `null`, and `upsert` validates its conflict index.
- **gRPC fixes (grpc-utils)**:
  - **TLS:** a server context built from `serverTlsContext` carries ALPN, so gRPC's Netty server accepts it.
  - **Retry:** `enableRetry = false` actually disables retry, which grpc-java turns on by default, and the
    in-process transport honors the retry and authority options.
  - **Shutdown:** a non-positive `shutdownWithJvm` timeout fails when the hook is registered, and the hook
    forces the server down even when the graceful path throws.
  - **Client TLS:** the trust path is optional, falling back to the JVM trust store.

### Breaking changes

- `ByteArray.toObjectSecure` requires a non-empty `allowedClasses`, which now has no default.
  - **Calls that omitted the argument:** they no longer compile, and code built against 3.2.3 must be
    recompiled.
  - **An explicit empty set:** it now throws `IllegalArgumentException`.
  - **Java callers:** they always passed both arguments and are unaffected.
- `toObjectSecure` rejects streams that exceed the new depth and array-length limits with
  `InvalidClassException`.
- `ContentRoot.file(path)` resolves a relative path against the root instead of using it as given.
  Absolute paths and full URLs are unchanged. Callers that pre-prefix a relative root must drop the prefix.
- `GitLabRepo.rawSourcePrefix` and `GitLabFile` URLs use GitLab's `/-/raw/` path instead of the `/-/blob/`
  HTML page.
- `typeParameterCount` counts the object's own class's type parameters rather than its superclass's type
  arguments. This affects the script engines' `add()` validation: `Pair` needs type parameters, while
  `Properties` needs none.
- `toPattern`/`asRegex` treat regex metacharacters in a glob literally. Only `*` and `?` are wildcards.
- `singleSetReference` counts a `null` assignment as its one set. It also rejects a `compareValue` that
  differs from `initValue`, and `compareValue` now defaults to `initValue`.
- `atomicInteger()`/`atomicLong()` default to `0` instead of `-1`.
- `MiscFuncs.waitForPortAvailable` returns `Boolean` (a changed JVM signature, so compiled callers must be
  rebuilt).
- `toPath`/`join`/`toRootPath` skip empty elements and strip multi-character separators.
- `GitHubRepo.rawSourcePrefix`/`GitHubFile` for non-`github.com` domains use GitHub Enterprise's
  `HOSTNAME/raw/` path, and a repository name containing `github.com` is no longer rewritten.
- json-utils accessor behavior changes:
  - **Plain accessors:** they throw on JSON `null`, and `booleanValue` accepts only `true`/`false`.
  - **`OrNull` accessors:** they return `null` on a type mismatch.
  - **`isNumber`:** it is `false` for quoted numbers.
  - **`isEmpty()`:** it is `true` for JSON `null`.
  - **Paths:** they ignore empty segments.
- `HerokuHttpsRedirect.host` is `String?` and defaults to the request's host instead of `"localhost"`.
- service-utils services must call their init method exactly once before starting.
- The service-utils Dropwizard exporter is registered with Prometheus only while the service runs.
- `InstrumentedThreadFactory.newThread` returns `Thread?`.
- dropwizard-utils `MetricsUtils` and `MetricsDsl.healthCheck` are `@JvmStatic`; recompile code built against
  earlier versions.
- guava-utils `ConditionalValue.set` no longer suspends; recompile code built against earlier versions.
- guava-utils `GenericIdleService.startSync`/`stopSync` take `timeout` (default 30 s) instead of `maxWait` (15 s).
- guava-utils `GenericMonitor` retrying waits treat `Duration.ZERO` as a single check and reject timeouts below 1 ms.
- guava-utils `GenericValueWaiter.currValue` has a private setter, `EMPTY_BYTE_ARRAY` is private, and
  `ServiceListenerHelper.starting` no longer accepts `null`.
- script-utils-kotlin removes `com.pambrose.common.script.System` and `KotlinScript.importDecls`.
- script-utils generated code and `add` messages use fully-qualified type names, and `add` rejects invalid names.
- script-utils `AbstractEngine.engine` is deprecated.
- email-utils `Parameters.getEmail` normalizes addresses, redis-utils rejects `maxPoolSize = 0` and stops
  sending the placeholder password `none`, recaptcha-utils propagates `CancellationException`, and
  exposed-utils validates `upsert` conflict indexes and returns `null` for SQL NULL columns.
- grpc-utils `serverTlsContext` carries ALPN, the client trust path is optional, `enableRetry = false`
  disables retry, and `streamObserver` is declared to return `StreamObserver<T>`.

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.2.3...4.0.0

---

## v3.2.3 — 2026-09-07

### Highlights

- **Kotlin scripting held at 2.4.10**: Kotlin 2.4.20 regressed the JSR-223 K2 REPL that
  `script-utils-kotlin` uses. Binding a value whose runtime class is a generic Java class (`ArrayList`,
  `LinkedHashMap`, `HashMap`) via `ScriptEngine.put()` makes *every* subsequent `eval()` fail to compile —
  including snippets that never reference the binding — with `One type argument expected for 'class
  ArrayList<E>'`. The declaration the engine generates for the binding drops its type arguments;
  non-generic bindings (`String`, `Int`, user classes) are unaffected. Bisect: 2.3.10, 2.4.0 and 2.4.10
  pass, 2.4.20 fails. There is no caller-side workaround, since `put()` itself triggers it. The pin covers
  the `kotlin-scripting-*` artifacts, where the bug lives; the project is still compiled by 2.4.20, which
  `pambrose-gradle-plugins` 1.1.4 brings in on the buildscript classpath.
- **script-utils-kotlin test heap**: those tests run the Kotlin compiler in-process and had been relying on
  Gradle's default 512m test-worker heap. 2.4.20's compiler exceeds it, and the failure surfaces as a
  misleading `Could not read file: ...kotlin-stdlib.jar!/...class` rather than a plain `OutOfMemoryError`.
  Now pinned to `maxHeapSize = "2g"`.
- **Security pins**: `brace-expansion` 2.1.4 and `js-yaml` 4.3.1 are pinned through `yarnResolutions`,
  closing two Dependabot DoS alerts against the JS/wasm toolchains. Build-only.
- **Gradle 9.7.1**: wrapper bumped from 9.6.1.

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

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.2.2...3.2.3

---

## v3.2.2 — 2026-07-31

### Highlights

- **All-Kotlin atomics**: the last four files still using `java.util.concurrent.atomic` now use
  `kotlin.concurrent.atomics`, so the whole codebase shares one atomics idiom
  (`load()`/`store()`/`compareAndSet()`). core-utils' `SingleAssignVar` gives `AtomicReference` an explicit
  `null` initial value and reads through `load()`; the redis-utils and service-utils tests switch to
  `AtomicInt`/`AtomicBoolean`. On the JVM these Kotlin types are typealiases to their Java counterparts, so
  the published API and runtime behavior are unchanged.
- **Plugin id move**: the ben-manes dependency-updates plugin is applied as `io.github.ben-manes.versions`
  (was `com.github.ben-manes.versions`), matching where it is published. Build-only.

### Dependency bumps

- `grpc` 1.83.0 → 1.83.1
- `ktor` 3.5.1 → 3.5.2
- `gradlePlugins` 1.1.0 → 1.1.1 (build-only)
- `versions` 0.54.0 → 0.57.0 (build-only)
- `logback` 1.5.38 → 1.6.1 (test runtime only)
- `h2` 2.3.232 → 2.4.240 (exposed-utils test scope only)
- `mockk` 1.14.9 → 1.14.11 (test scope only)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.2.1...3.2.2

---

## v3.2.1 — 2026-07-25

### Highlights

- **Collection literals**: adopt Kotlin 2.4's `[...]` collection-literal syntax across every module
  (`src` and `test`). The experimental `-Xcollection-literals` compiler flag is enabled on all JVM and KMP
  compilations (main and test), and eligible `listOf(...)` and `mutableListOf(...)` call sites are converted
  to bracket literals — each `mutableListOf` conversion carries an explicit `MutableList<T>` on the variable,
  and `emptyList()` is intentionally left unchanged. The change is source-only and ABI-neutral: no published
  bytecode signature changes, so Maven Central consumers are unaffected. The flag is experimental in
  Kotlin 2.4 and may require source revisiting on a future Kotlin bump.

### Dependency bumps

- `kover` 0.9.8 → 0.9.9
- `grpc` 1.82.2 → 1.83.0
- `kotest` 6.2.2 → 6.2.3

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.2.0...3.2.1

---

## v3.2.0 — 2026-07-14

### Highlights

- **Kotlin 2.4.10**: the build toolchain moves from Kotlin 2.4.0 to 2.4.10 (patch-level compiler and
  standard-library updates); common-utils' own source and published API are unchanged.
- **Cleaner test build**: the grpc-utils test suite no longer emits the `io.grpc.Attributes.keys()`
  deprecation warning. It is suppressed narrowly while keeping the assertion, since gRPC offers no public
  replacement for enumerating attribute keys.

### Dependency bumps

- `kotlin` 2.4.0 → 2.4.10

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.1.0...3.2.0

---

## v3.1.0 — 2026-07-10

### Highlights

- **New `DateUtils` object (core-utils)**: multiplatform date/time parsing, US-style formatting, and
  duration/age helpers built on kotlinx-datetime, with KDoc on every member. `localDateNow`/
  `localDateTimeNow` default to the system time zone rather than a hardcoded region, so core-utils bundles no
  IANA time-zone database into JS/wasmJs consumers; callers needing a fixed zone pass one explicitly.
- **Moved (source-incompatible)**: `toFullDateString` and `abbrevDayOfWeek` are now members of `DateUtils`
  rather than top-level `com.pambrose.common.util` functions — update the corresponding member imports.
- **Formatter fixes**: `toFullDateString` drops the misleading hardcoded `PST` label; `toLogString` left-pads
  milliseconds (`.005`, not `.500`); `toMMDDYYYYHHMM` zero-pads the hour.
- **Zone-aware formatting**: a new `toFullDateString(timeZone)` overload appends the DST-aware UTC offset
  (e.g. `-04:00`, or `Z` for zero) — the numeric offset rather than an ambiguous letter abbreviation like
  `EST`/`EDT`; the no-argument overload is unchanged.

### Dependency bumps

- `logback` 1.5.32 → 1.5.38
- `grpc` 1.82.1 → 1.82.2

**Full Changelog**: https://github.com/pambrose/common-utils/compare/3.0.0...3.1.0

---

## v3.0.0 — 2026-07-09

### Highlights

- **Kotlin Multiplatform (core-utils, json-utils, ktor-client-utils)**: The three modules are now KMP, targeting JVM, JS, wasmJs, and Native (iOS/macOS/tvOS/watchOS/Linux/Windows). Portable code moved to `commonMain` and JVM-bound code to `jvmMain`, keeping the published JVM API unchanged; the mixed files are split with `@file:JvmName` + `@file:JvmMultifileClass` so the compiled JVM facade classes stay binary-identical. The remaining 16 framework modules stay Kotlin/JVM and consume core-utils' jvm variant transparently. The Intel-based Apple targets (`macosX64`, `tvosX64`, `watchosX64`), which Kotlin 2.4 deprecates for removal, are not published; Apple platforms are covered by the Arm64 device/simulator targets.
- **Why 3.0.0 (breaking changes)**: Non-Gradle (Maven) consumers of the three KMP modules must now depend on the `-jvm` artifact (e.g. `core-utils-jvm`); Gradle consumers resolve the correct variant from the root coordinate automatically. `KtorDsl.blockingGet(...)` became a JVM-only extension function — qualified call sites compile unchanged, but the compiled symbol moved from `KtorDsl` to `KtorDslJvmKt` (binary-incompatible for this one function), and member-import call sites must switch to `import com.pambrose.common.dsl.blockingGet`.
- **Test coverage**: Aggregate JVM instruction coverage raised from 83.5% to 98.7% with new hermetic Kotest specs across every module — in-process gRPC and TLS-context fixtures, mocked-Jedis Redis tests, H2 in-memory Exposed tests (including the custom `upsert`), servlet adapter and concurrency-waiter tests, and an injectable HTTP client seam in `RecaptchaService` so verification responses are testable without network access.
- Portable Kotest specs now execute on every host-runnable target (JVM, Node.js for js/wasmJs, and macOS/iOS simulators) via the Kotest Gradle plugin.

### Build & tooling

- Build-script cleanups: aggregate detekt tasks wired via `tasks.named()`, kotlinter excludes unified on the
  `ConfigurableKtLintTask` supertype with the excluded path derived from the build directory, watchOS/tvOS
  simulator test disabling keyed on `konanTarget.family`, and shared publishing/compiler-flag values hoisted.
- Node.js/Yarn/Binaryen toolchain distributions resolve from settings-level ivy repositories under
  `FAIL_ON_PROJECT_REPOS` (toolchain `downloadBaseUrl`s are unset, so the Kotlin plugin registers no
  project-level repositories); `kotlin-js-store/` lockfiles are now tracked.

### Dependency bumps

- `jetty` 12.1.10 → 12.1.11
- `kotest` 6.2.1 → 6.2.2
- Security (npm test toolchain): Yarn resolutions force `ws` 8.21.0, `serialize-javascript` 7.0.5, and
  `diff` 8.0.3, clearing all five Dependabot alerts on the JS/wasmJs lockfiles (dev-time only).

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.9.3...3.0.0

---

## v2.9.3 — 2026-07-03

### Highlights

- **New scope & property helpers (core-utils)**: A two-receiver `with(a, b) { ... }` that exposes both arguments as context parameters — each keeping its distinct type, unlike a `vararg` — and `readProperties(...)`, which loads `key=value` files into JVM system properties.
- **Correct pre-release filtering for `make versions`**: The `dependencyUpdates` stable-version filter moved inline into `configureVersions()` (replacing the `com.pambrose.stable-versions` convention plugin) and now uses a delimiter-anchored regex. It recognizes dot-separated qualifiers like Netty's `.Beta1` while leaving classifier versions such as guava's `-jre` stable, and only rejects a pre-release candidate when the current version is stable — so dependencies intentionally tracked on a pre-release line (e.g. detekt alphas) still surface updates.
- **Return-value checker on production code**: Kotlin's `-Xreturn-value-checker=check` is enabled for `compileKotlin` (test sources excluded to avoid Kotest DSL false positives).

### Dependency bumps

- Gradle wrapper 9.5.1 → 9.6.1
- `detekt` 2.0.0-alpha.4 → 2.0.0-alpha.5
- `gradlePlugins` 1.0.14 → 1.1.0
- `mavenPublish` 0.36.0 → 0.37.0
- `grpc` 1.82.0 → 1.82.1
- `ktor` 3.5.0 → 3.5.1
- `exposed` 1.3.0 → 1.3.1
- `redis` 7.5.2 → 7.5.3

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.9.2...2.9.3

---

## v2.9.2 — 2026-06-14

### Highlights

- **Suspending response blocks**: The `respondWith` and `redirectTo` helpers (ktor-server-utils), on both `ApplicationCall` and `RoutingContext`, now take a `suspend () -> String` block, so the body/redirect-target lambda can call suspending functions directly. The change is source-compatible — existing non-suspending lambdas still work, since `() -> String` is a subtype of `suspend () -> String`.

### Dependency bumps

- `detekt` 2.0.0-alpha.3 → 2.0.0-alpha.4

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.9.1...2.9.2

---

## v2.9.1 — 2026-06-11

### Highlights

- **Native Exposed upsert**: `Table.upsert` is now a thin convenience overload of Exposed's own `upsert`. The hand-rolled `UpsertStatement` (with its custom `prepareSQL` building the `ON CONFLICT` clause) is gone — the overload simply forwards a unique `Index`'s columns as the conflict keys, so named index definitions stay the single source of truth while Exposed generates the SQL.
- **gRPC 1.82.0**: Bumped gRPC and pinned `netty-tcnative-boringssl-static` to the matching 2.0.75.Final.

### Breaking changes

- `Table.upsert` takes only a unique `Index` as the conflict target (`upsert(conflictIndex = myUniqueIndex) { ... }`); the `conflictColumn` parameter and the custom `UpsertStatement` class have been removed. Callers that passed a single column should pass a single-column unique index. The lambda receiver is now Exposed's `org.jetbrains.exposed.v1.core.statements.UpsertStatement<Long>`.

### Dependency bumps

- `grpc` 1.81.0 → 1.82.0
- `netty-tcnative-boringssl-static` pinned to 2.0.75.Final (catalog alias `netty-ssl` → `netty-tcnative`)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.9.0...2.9.1

---

## v2.9.0 — 2026-06-03

### Highlights

- **Codebase-review hardening sweep**: A systematic review across all modules drove a large batch of correctness fixes — a leaked JVM shutdown hook in the service lifecycle, a metrics race in `InstrumentedThreadFactory`, modulo bias in `random()`, an UPSERT that emitted invalid SQL, concurrent-waiter clobbering in `GenericValueWaiter`/`BooleanWaiter`, and more.
- **Service base-class consolidation**: `GenericService` and `GenericKtorService` were ~95% identical; their shared machinery now lives in a new `AbstractGenericService<T>` base class, with each subclass keeping only its servlet-hosting specifics. Public API is unchanged.
- **Scripting exit guards centralized**: A new `ScriptGuards` (in script-utils-common) unifies JVM-termination detection across the Kotlin and Java engines and broadens it to cover `exitProcess` and `Runtime.exit`/`halt`. Documented prominently as best-effort guards against *accidental* termination, **not** a security sandbox.
- **Detekt 2.0 static analysis**: Wired Detekt 2.0.0-alpha.3 (plugin id `dev.detekt`) into every subproject with full type resolution, HTML/checkstyle reports per module, and a tailored `config/detekt/detekt.yml`. `make detekt` is a first-class target and `make lint` includes it.
- **Kotlin 2.4.0**: Upgraded to the final Kotlin 2.4.0 release.

### Breaking changes

- `JavaScript.eval`/`evalScript` now return `Any?` instead of `Any`, so a null script result is returned honestly (fixing a `NullPointerException` on `eval("null")`). Binary-compatible; source-breaking only for Kotlin callers that bound the result to a non-null type — exactly the call sites that previously hit the runtime NPE. Aligns `JavaScript` with `KotlinScript`/`PythonScript`.
- `KtorServletRequest.getContentType()` now returns `String?` and yields `null` when no `Content-Type` header is present, matching the `HttpServletRequest` contract (previously returned `"*/*"`).
- Removed the always-false `isJava6` public val from `guava-utils`.

### Bug fixes

- `ContentSource.GitLabFile` resolves against `repo.domainName` instead of a hardcoded `gitlab.com`, so self-hosted GitLab instances work.
- `ListUtils.listPrint` quotes String elements per element, fixing a `ClassCastException` on mixed-type lists.
- `AbstractExprEvaluator.compute()` returns `Any?` and propagates null instead of throwing.
- `String.singleToDoubleQuoted()` now escapes inner double quotes per its KDoc.
- `AbstractGenericService` removes its JVM shutdown hook on `shutDown()`, fixing a hook leak (one hook per service instance for the life of the JVM).
- `UpsertStatement` emits `DO NOTHING` when every inserted column is part of the conflict key, instead of a dangling `DO UPDATE SET` that PostgreSQL rejects.
- `SamplerGaugeCollector` validates label sizes at construction (fail-fast); `collect()` guards the user-supplied sampler with `runCatching` and reports `Double.NaN` instead of aborting the whole scrape.
- `GenericValueWaiter`/`BooleanWaiter` support concurrent waiters, with the satisfied-wait liveness bug and throwing-predicate starvation both fixed and regression-tested.
- `ZipExtensions.unzip()` decodes non-gzipped bytes explicitly as UTF-8.
- `String.obfuscate()` requires `freq > 0` instead of throwing `ArithmeticException`.
- `MiscJavaFuncs.random(int)`/`random(long)` use the unbiased `nextInt`/`nextLong(bound)` and reject `bound <= 0`; `sleepMillis` restores the interrupt flag when interrupted.
- `KtorServletResponse` headers are now case-insensitive per RFC 9110 §5.1.

### New features

- `ByteArray.zip()` GZIP overload mirroring `String.zip()`, avoiding a redundant UTF-8 re-encode for callers that already hold bytes.
- Broader `isValidEmail()`: accepts plus-addressing (`user+tag@example.com`), long TLDs (`.travel`, `.email`), and single-character domain labels (`user@x.io`), while still rejecting clearly invalid input.

### Refactoring & internals

- Removed `LameBooleanWaiter` (a redundant duplicate of `BooleanWaiter`).
- Dead-code sweep across eight modules (unreachable branches, dead fallbacks, a shipped `Example.kt` demo, stale suppressions).
- Idiomatic-Kotlin and small performance cleanups (single-pass JSON path walks, a cached default `Json`, `joinToString` hex building, `toXOrNull()` numeric checks), each behavior-equivalence verified.
- Refactored four convoluted-logic targets (`Duration.format`, `BooleanMonitor`, `JavaScript.javaEquiv`, `KtorServletRequest` parameter access) with characterization tests.

### Documentation

- KDoc accuracy fixes across dropwizard-utils, recaptcha-utils, exposed-utils, json-utils, redis-utils, and script-utils-common.

### Tests

- Added `grpc-utils` tests: `TlsUtilsTests` (11 cases) and `ServerExtensionsTests` (5 cases) covering trust/cert/key validation, `TlsContext.desc()` branches, `PLAINTEXT_CONTEXT`, graceful-shutdown ordering, and the `require(timeout > 0)` precondition. Added `mockk` to `grpc-utils` test dependencies.
- Added tests for open coverage gaps across six modules.
- Dropped redundant `runBlocking { }` wrappers from suspend Kotest test bodies in script-utils-kotlin, script-utils-java, and redis-utils.

### Static analysis, coverage & tooling

- Wired **Detekt** into every subproject via `configureDetekt()` with HTML/checkstyle reports per module and auto-detection of an optional `config/detekt/detekt.yml` and shared `config/detekt/baseline.xml`. Added a tailored `config/detekt/detekt.yml`, activated `LongMethod`, suppressed `IgnoredReturnValue`, and resolved the type-resolution findings surfaced across eight modules. Added `make detekt` / `make detekt-baseline`.
- Added Kover coverage subcommands: `coverage-html`, `coverage-log`, `coverage-verify`, `coverage-open`, `coverage-packages`, `coverage-clean`. `make coverage` now generates both HTML and XML. Moved the `coverage-packages` inline Python to `scripts/coverage-packages.py`.
- Organized `gradle/libs.versions.toml` into functional categories and centralized the Gradle wrapper version and JVM target (17) under a `# Toolchain` section, consumed from both `build.gradle.kts` and the `Makefile`.
- Consolidated duplicated string literals in `build.gradle.kts` into named vals.
- Added `make help`, a self-documenting target list parsed from `## description` comments, plus fail-fast guards when `VERSION` / `GRADLE_VERSION` cannot be parsed. Passed `ORG_GRADLE_PROJECT_signingInMemoryKeyId` in `GPG_ENV`, and dropped the unused `compile` Makefile alias.

### Dependency bumps

- Added **Detekt** plugin `2.0.0-alpha.3` (`dev.detekt`)
- Gradle wrapper 9.5.0 → 9.5.1
- `kotlin` 2.3.21 → 2.4.0
- `kotlinx-coroutines` 1.10.2 → 1.11.0
- `ktor` 3.4.3 → 3.5.0
- `exposed` 1.2.0 → 1.3.0
- `jetty` 12.1.8 → 12.1.10
- `redis` 7.5.0 → 7.5.2
- `logging` 8.0.1 → 8.0.4
- `dropwizard` 4.2.38 → 4.2.39
- Added `h2` 2.3.232 as a test dependency

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.8.2...2.9.0

---

## v2.8.2 — 2026-05-02

### Highlights

- **Coverage with Kover + Codecov**: Added Kotlinx Kover with aggregated HTML and XML reports across all modules, a `codecov.yml`, and a CI upload to Codecov. Patch coverage is gated at 70% on PRs.
- **Improved test coverage**: Lifted line coverage from ~52% to ~62% across the repository.
- **Gradle wrapper 9.5.0 + GPG validation**: Bumped the wrapper to 9.5.0, added GPG environment validation in the publish targets, deduplicated Dokka configuration, and bumped project version to 2.8.2.

### Build improvements

- Moved `group` and `version` from `build.gradle.kts` to `gradle.properties`; preserved `-PoverrideVersion` for the Makefile snapshot/publish targets and updated the Makefile to read `VERSION` from `gradle.properties`.
- Switched property reads (`overrideVersion`, `signingInMemoryKey`) to `providers.gradleProperty(...)` for modern Gradle idiom.
- Hoisted Kover excludes to a single shared list reused by the root aggregator and the per-project filter.
- Derived the POM SCM and homepage URLs from a shared `scmHost` constant; wrapped `pom.name` in a provider for consistency with `description`.
- Enabled `org.gradle.parallel=true`; passed `--no-parallel` to `versioncheck` (the `manes` plugin is not parallel-safe).

### Bug fixes

- Replaced deprecated `DefaultJedisClientConfig.ssl(Boolean)` with `sslOptions(SslOptions.defaults())` (Jedis 7.4.2+).
- Fixed functional bugs in Redis, Python script handling, Banner, SystemMetrics, and Zipkin.

### Dependency bumps

- `kover` 0.9.1 → 0.9.8
- `grpc` 1.80.0 → 1.81.0
- `netty-tcnative` 2.0.76.Final → 2.0.77.Final

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.8.1...2.8.2

---

## v2.8.1 — 2026-04-24

### Highlights

- **Kotlin 2.3.21**: Bumped Kotlin to 2.3.21.
- **Gradle build cleanup**: Moved shared configuration into the `allprojects` block, scoped Dokka per-subproject, simplified repository declarations, and adopted dependency bundles in `gradle/libs.versions.toml`.
- **API scopes**: Promoted inter-module dependencies to the `api` configuration so transitive resolution is correct for consumers.

### Housekeeping

- Dropped the stale Kover target.
- Refreshed dependency versions in `gradle/libs.versions.toml`.

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.8.0...2.8.1

---

## v2.8.0 — 2026-04-22

### Highlights

- **Jetty 12 (EE11)**: Upgraded `jetty-utils` to Jetty 12 with the EE11 servlet API. Imports moved from `org.eclipse.jetty.servlet.*` to `org.eclipse.jetty.ee11.servlet.*`.
- **Convention plugins**: Migrated to [`com.pambrose` Gradle convention plugins](https://github.com/pambrose/pambrose-gradle-plugins) (`pambrose.kotlinter`, `pambrose.testing`, `pambrose.stable-versions`). Bumped to `pambrose-gradle-plugins:1.0.14`, which provides `kotest-runner-junit5` and `kotlin-test` as default `testImplementation` dependencies, removing per-module duplication across all 19 modules.
- **Consolidated build**: Subproject plugin application moved to the root `build.gradle.kts`. Dokka aggregation lives at the root, and `configureKotlin()` / `configurePublishing()` apply JVM 17 toolchain, experimental opt-ins, and Maven publication metadata uniformly.
- **API vs implementation**: Promoted several dependencies to the `api` configuration where their types appear in public signatures, ensuring consumers get correct transitive resolution.

### Breaking changes

- `jetty-utils` consumers must update imports from `org.eclipse.jetty.servlet.*` to `org.eclipse.jetty.ee11.servlet.*` and align to Jetty 12 APIs.

### Housekeeping

- Added `RELEASE_NOTES.md` index and `.superset/` ignore.
- Removed unused version catalog entries and cleaned up per-module build scripts.

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.7.1...2.8.0

---

## v2.7.1 — 2026-04-17

### Changes

- Improve Maven publishing metadata (fix missing POM description)
- Consolidate Dokka docs in root project with GitHub Pages deployment for KDocs
- Add comprehensive KDoc documentation across all modules
- Add Claude Code GitHub Workflow integration
- Add Codacy badge, Tests badge, and reorder README badges
- Reduce Gradle heap size

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.7.0...2.7.1

---

## v2.7.0 — 2026-04-04

### Maven Central Migration

This release migrates artifact publishing from JitPack to Maven Central.

#### Breaking Changes

- **Group ID changed**: `com.github.pambrose.common-utils` → `com.pambrose.common-utils`
- **Package renamed**: `com.github.pambrose.common.*` → `com.pambrose.common.*`
- **JitPack no longer supported** — use Maven Central instead

#### Migration

Update your dependencies from:

```kotlin
implementation("com.github.pambrose.common-utils:core-utils:2.6.4")
```

to:

```kotlin
implementation("com.pambrose.common-utils:core-utils:2.7.0")
```

No custom repository declaration is needed — Maven Central is the default in Gradle and Maven.

#### Changes

- Migrate artifact publishing from JitPack to Maven Central (group: `com.pambrose.common-utils`)
- Add Vanniktech Maven Publish plugin with POM metadata and GPG signing
- Rename packages from `com.github.pambrose` to `com.pambrose` across all modules
- Disable root project publishing to prevent stale artifacts
- Remove `jitpack.yml` and `common-utils-bom` module
- Remove all BOM dependencies in favor of explicit version refs
- Add ~78 new tests across 9 modules (ktor-client-utils, ktor-server-utils, prometheus-utils, guava-utils, service-utils, email-utils, jetty-utils, recaptcha-utils, script-utils-common)
- Add MockK and ktor-client-mock test dependencies
- Add GitHub Actions CI workflow for build and lint
- Update all documentation to reflect Maven Central coordinates
- Update copyright headers to 2026
- Update dependencies

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.6.4...2.7.0

---

## v2.6.4 — 2026-04-01

- Release 2.6.4: dependency updates, CHANGELOG, and README badges (#85)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.6.3...2.6.4

---

## v2.6.3 — 2026-03-19

- Extract JitPack URLs into Makefile variables (`JITPACK_BUILD_LOG`, `JITPACK_API_URL`)
- Update dependencies: gRPC 1.80.0, Resend 4.13.0
- Update `CODE_REVIEW.md` dependency versions and move to `docs/`
- Bump version references across all module READMEs and docs

---

## v2.6.2 — 2026-03-16

- Convert all tests from JUnit 5 to Kotest StringSpec across all modules
- Upgrade Gradle wrapper to 9.4.0
- Update Kotlin to 2.3.20
- Update Redis dependency to 7.4.0
- Dependency updates and codebase improvements

---

## v2.6.1 — 2026-03-04

- 2.6.1 (#82)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.6.0...2.6.1

---

## v2.6.0 — 2026-03-01

- 2.6.0 (#81)

**Full Changelog**: https://github.com/pambrose/common-utils/compare/2.5.3...2.6.0

---

## v2.5.3 — 2026-02-09

- More jitpack.io issues

---

## v2.5.2 — 2026-02-08

- More jitpack.io issues

---

## v2.5.1 — 2026-02-08

- Fix jitpack.io problem

---

## v2.5.0 — 2026-02-08

- Fix byte array encoding in hashing functions to use UTF-8 charset
- Fix `IndexOutOfBoundsException` in Redis `userInfo` parsing and add tests
- Fix logger message handling to ensure proper function invocation and add tests for null database scenarios
- Fix `Atomic` class to use internal value for thread-safe operations and add tests for lambda-based logging methods
- Fix `resetContext` to clear `valueMap` and `typeMap` to prevent state leakage between pool users and add tests for verification
- Fix shutdown hook to wait for service termination and add verification tests
- Fix `Atomic` class to enforce read-only value access and add verification tests for MD5/SHA-256 hashing
- Fix `AtomicDelegates` to throw an exception if property is already set during `compareAndSet` operation
- Fix `AtomicDelegatesTests` to throw `IllegalStateException` for invalid value assignments and update `criticalSection` to return block result
- Fix `linesBetween` function to handle invalid start and end indices and improve URL masking logic
- Fix `JsonElement.isEmpty` function to correctly handle `JsonObject`, `JsonArray`, and `JsonPrimitive` types
- Fix `BugFixVerificationTests` to validate behavior of `isEmpty`, `criticalSection`, and `linesBetween` functions
- Fix `toMap` function to handle nested arrays and mixed types in `JsonElement`
- Fix `AbstractExprEvaluator.eval` to safely handle non-Boolean results with meaningful error messages
- Fix race conditions in `BooleanWaiter` and `LameBooleanWaiter`, and improve `isZipped` handling for byte arrays
- Refactor `LameBooleanWaiter` to use `coroutineScope` for structured concurrency and improve cancellation handling
- Fix `isZipped` function to ensure proper size check before accessing byte array elements
- Fix `minEvictableIdleDuration` in `RedisUtils` to correctly evict connections idle for 1 minute
- Fix `build_time` key in JSON output to remove unnecessary colon
- Fix `Duration` formatting to handle negative values correctly
- Fix `Short` multiplication operator to correctly handle type conversion
- Fix duration formatting for negative values and update timeout handling to use `Duration.INFINITE`
- Add bug summary documentation for identified issues and fixes
- Add example script for Kotlin expression evaluation
- Bump project version to 2.4.15 and update dependency versions in documentation
- Update Kotlin and logging versions in `libs.versions.toml`
- Add `@Synchronized` annotation to `import` method in `JavaScript.kt`
- Refactor `Atomic` class to use internal mutex instance for locking
- Add `waitForPortAvailable` function to check port availability with retries
- Update ktlint import ordering rule and bump ktor and logback versions
- Refactor `RedisUtils` to replace `JedisPool` with `RedisClient` and update related methods
- Refactor `BugFixVerificationTests` to replace `JedisPool` with `RedisClient` in test cases
- Refactor `IOExtensionsTests` and `JavaScript` to use `Int` instead of `Integer` for type handling
- Refactor `JavaScript.kt` to update type handling for `Int` and `Integer`
- Refactor `ResendService` to use `runCatching` for error handling in `sendEmail`
- Refactor `BugFixVerificationTests` to add a comment in the `startUp` method for clarity

---

## v2.4.14 — 2026-02-05

- Downgrade ktor to 3.3.3

---

## v2.4.13 — 2026-02-05

- Fix maven bom issue

---

## v2.4.11 — 2026-02-05

- Update grpc, nettyTcNative, and redis versions in `libs.versions.toml`; add `refresh` target in Makefile
- Add `ExceptionUtils` with cancellable `runCatching` and rethrow functionality

---

## v2.4.10 — 2026-01-29

- Update library versions and increase project version to 2.4.10
- Update Gradle to 9.3.0, bump Logback to 1.5.24, and remove obsolete Codebeat badge
- Add OpenSpec documentation and commands for spec-driven development
- Update library versions for Ktor, Resend, and Serialization in `libs.versions.toml`

---

## v2.4.9 — 2025-12-17

- Fix the problem with jitpack.io artifacts

---

## v2.4.8 — 2025-12-16

- Update jars and upgrade to Kotlin 2.3.0

---

## v2.4.7 — 2025-11-07

- Update jars

---

## v2.4.6 — 2025-10-25

- Update to Kotlin 2.2.21
- Update jars

---

## v2.4.5 — 2025-09-10

- Update jetty version to 10.0.26 in `libs.versions.toml`
- Update dropwizard, kotest, kotlin, logging, nettyTcNative, redis, and resend versions in `libs.versions.toml`

---

## v2.4.4 — 2025-08-27

- Update dependency versions in `libs.versions.toml` and adjust plugin application in `build.gradle.kts`

---

## v2.4.3 — 2025-08-21

- Upgrade Gradle to 9.0.0 and update library dependencies to use BOMs
- Add `common-utils-bom` module with dependency constraints and publishing configuration

---

## v2.4.2 — 2025-08-18

- Update dependencies to version 2.4.2 and add `EmailUtils` and `ResendService`
- Refactor `Email` class and improve formatting in various files
- Add data classes for email message handling: `Bounce`, `Click`, `Data`, `Header`, and `ResendWebhookMsg`
- Add reCAPTCHA utility module with configuration and verification service
- Refactor reCAPTCHA service logging and update build configuration for Kotlin serialization

---

## v2.4.1 — 2025-08-16

- Update dependencies
- Change implementation to api for java and python scripting libraries in `build.gradle.kts`

---

## v2.4.0 — 2025-08-11

- Update library versions for compatibility and performance improvements
- Remove `corex-utils` module and update `README.md` to reflect changes
- Update library versions for kotest, logging, and redis
- Update datetime library version for compatibility with 0.6.x
- Fix formatting of datetime library version in `libs.versions.toml`
- Update kotest version to 6.0.0.M14 and upgrade JVM target to 17
- Upgrade Java version to 17 in configuration files

---

## v2.3.11 — 2025-06-25

- Update jars
- Convert to `build.gradle.kts`
- Convert to using `libs.versions.toml`
- Fix 2.2.0 issue
- Refactor `build.gradle.kts` scripts
- Add `json-utils` module

---

## v2.3.10 — 2025-03-23

- Refactor atomic operations to use `kotlin.concurrent.atomics` and update library versions

---

## v2.3.9 — 2025-03-21

- Update jars
- Update copyright
- Refactor dependencies to use `rootProject` libraries

---

## v2.3.8 — 2024-12-20

- Update jars

---

## v2.3.7 — 2024-12-11

- Clean up `Version` class

---

## v2.3.6 — 2024-12-11

- Add `Version2` with build time value

---

## v2.3.5 — 2024-12-10

- Update gRPC jars

---

## 2.3.4 — 2024-12-06

- Update exposed jar

---

## v2.3.3 — 2024-12-03

- Update jars

---

## v2.3.2 — 2024-11-30

- Replace `PipelineCall` with `RoutingContext` in ktor code

---

## v2.3.1 — 2024-11-28

- Change minimum Java version from 17 to 11

---

## v2.3.0 — 2024-11-28

- Update to ktor 3.0.1

---

## v2.2.0 — 2024-11-27

- Update to Kotlin 2.1.0

---

## v2.1.3 — 2024-11-27

- Add options to Redis pool

---

## v2.1.2 — 2024-11-11

- Add max wait secs to Redis pool

---

## v2.1.1 — 2024-11-09

- Revert Redis jar

---

## v2.1.0 — 2024-10-18

- Update jars
- ktlint cleanup

---

## v2.0.0 — 2024-06-11

- Update klogger and kotlin jars

---

## v1.51.0 — 2024-05-08

- Update jars

---

## v1.50.0 — 2024-03-23

- Update jars

---

## v1.44.2 — 2024-01-07

- Fix issue with evaluating Java script

---

## v1.44.1 — 2024-01-07

- Add a verbose flag for evaluating Java scripts

---

## v1.44.0 — 2024-01-07

- Upgrade to Kotlin 1.9.22

---

## v1.43.0 — 2023-12-12

- Create 1.43.0 branch
- kotlinter cleanup
- Update project dependencies (Gradle, Dropwizard, Exposed, gRPC, and others)
- Refactor gRPC DSL to enhance code readability (channel/server creation abstracted into private utility functions)
- Refactor JavaScript utilities code structure (introduces private synchronized `evalScriptInternal` to avoid repetition, widens scope of `clazz`)

---

## v1.42.1 — 2023-11-02

- Fix regression in `ContentSource.kt`

---

## v1.42.0 — 2023-11-01

Update jars:

- kotlin 1.9.20
- grpc 1.59.0
- dropwizard 4.2.21
- exposed 0.44.1
- guava 32.0.1-jre
- ktor 2.3.5
- redis 5.0.2

Update to kotlinter 4.0.0.

---

## v1.41.0 — 2023-08-23

- Update kotlin, exposed, grpc, and logback jars

---

## v1.40.0 — 2023-08-02

- Update exposed, coroutines, ktor, redis, and grpc jars

---

## v1.39.9 — 2023-07-12

- Fix release issue

---

## v1.39.0 — 2023-07-07

- Update to Kotlin 1.9.0

---

## v1.38.0 — 2023-05-16

- Update jars

---

## v1.37.0 — 2023-05-07

- Update coroutines to 1.7.0

---

## v1.36.0 — 2023-05-04

- Update to Kotlin 1.8.21

---

## v1.35.0 — 2023-04-10

- Update jars

---

## v1.34.1 — 2023-02-02

- Fix logger issue in `Banner.kt`

---

## v1.34.0 — 2023-02-02

- Update jars

---

## v1.33.0 — 2023-01-01

- Upgrade to Kotlin 1.8.0

---

## v1.32.0 — 2022-12-15

- Update gRPC, Jetty, and ktor jars

---

## v1.31.0 — 2022-11-20

- Update jars

---

## v1.30.0 — 2022-10-12

- Update jars

---

## v1.29.0 — 2022-10-02

- Update to Kotlin 1.7.20
- Update jars

---

## 1.28.0 — 2022-07-10

- Update to Kotlin 1.7.10
- Update jars

---

## v1.27.0 — 2022-06-11

- Upgrade to Kotlin 1.7.0

---

## v1.26.0 — 2022-05-31

- Remove redundant `String` lowercase and uppercase functions
- Add `PipelineCall` typealias
- Upgrade jars

---

## v1.25.0 — 2022-04-29

- Code cleanup
- Update Kotlin to 1.6.21
- Update jars

---

## v1.24.0 — 2022-04-12

- Upgrade to Ktor 2.0

---

## v1.23.0 — 2022-04-01

- Update jars
- Add `String.toLower()` and `String.toUpper()`
- Update to Kotlin 1.6.20

---

## v1.22.0 — 2022-02-22

- Upgrade jars

---

## v1.21.0 — 2022-01-13

- Upgrade to ktor 2.0
- Update jars

---

## v1.20.0 — 2021-12-14

- Update to Kotlin 1.6.10
- Update jars

---

## v1.19.0 — 2021-11-16

- Upgrade to Kotlin 1.6.0
- Upgrade jars

---

## v1.18.0 — 2021-08-27

- Upgrade jars

---

## v1.17.0 — 2021-08-25

- Update jars

---

## v1.16.0 — 2021-07-16

- Update jars

---

## v1.15.0 — 2021-06-27

- Fix problem with missing sources

---

## v1.14.0 — 2021-06-24

- Upgrade jars

---

## v1.13.0 — 2021-06-21

- Upgrade jars
- Fix jitpack.io install issue with Gradle 7.0

---

## v1.12.0 — 2021-06-02

- Upgrade jars

---

## v1.11.0 — 2021-05-26

- Upgrade to Kotlin 1.5.10
- kotlinter cleanup

---

## v1.10.0 — 2021-05-21

- Update jars

---

## v1.9.0 — 2021-05-01

- Lambda cleanup
- Upgrade to Kotlin 1.5.0
- Code cleanups
- Update copyright

---

## v1.8.1 — 2021-04-24

- Update jars

---

## v1.7.0 — 2021-02-03

- Add `String.maxLength()`
- Update `HttpClient` calls to include `expectSuccess`
- Add gRPC `enableRetry` support
- Update to Kotlin 1.4.30

---

## v1.6.0 — 2020-12-15

- Upgrade Kotlin to 1.4.21
- Fix problem with kotlin bindings requiring a tmp name
- Add `ExprEvaluators` and Pools
- Upgrade jars

---

## v1.5.0 — 2020-12-05

- Exclude default user from Redis `auth()` call
- Add `ContentSource.quotedSource`
- Make `GLOBAL` bindings nullable
- Cast Kotlin engine to `KotlinJsr223JvmLocalScriptEngine`
- Upgrade jars

---

## v1.4.0 — 2020-10-08

- Add config options to ktor http client
- Convert `withHttp{}` to return value
- Upgrade to Kotlin 1.4.10
- Add non-nullable version of Redis pool requests
- Make stacktrace printing optional in Redis pools
- Add `exposed-utils`

---

## v1.3.0 — 2020-08-28

- Add script pools
- Add properties to Redis pools
- Default salt value on digests
- Update to Kotlin 1.4.0
- Update to ktor 1.4.0
- Add isolation to `JavaScriptEngine`
- Make scripts resettable
- Add support for multiple URLs with Redis pools
- Add timeout support to ktor client

---

## v1.2.0 — 2020-08-14

- Add Kotlin 1.4.0-rc support

---

## v1.1.20 — 2020-08-13

- Add `isNotNull()` and `isNull()`
- Add `String.isNotQuoted()`
- Add `String.isNotSingleQuoted()` and `String.isNotDoubleQuoted()`
- Add `String.isNotBracketed()`
- Add `String.isInt()` and `String.isDouble()`
- Add `OwnerType` to `GitHubRepo`
- Add Histogram support to `prometheus-utils`

---

## v1.1.19 — 2020-08-13

- Fix jar creation

---

## v1.1.18 — 2020-07-01

- Update jars

---

## v1.1.17 — 2020-05-31

- Add `GitHubRepo`
- Add `HerokuHttpsRedirect.kt`
- Add SHA256 encoding
- Add `isNotValidEmail()`
- Add `RedisUtils.kt`

---

## v1.1.16 — 2020-05-04

- Add support for Java and Python script processing

---

## v1.1.15 — 2020-03-07

- Upgrade ktor
- Upgrade jars

---

## v1.1.14 — 2019-12-19

- Update grpc jar

---

## v1.1.13 — 2019-12-15

- Fix unzip dropping newlines

---

## v1.1.12 — 2019-12-15

- Add `script-utils`
- Add delegate `atomicInteger()`
- Add `String.zip()` and `ByteArray.unzip()` extensions
- Add gRPC Server extensions

---

## v1.1.11 — 2019-12-05

- Add hostname to log msg

---

## v1.1.10 — 2019-12-04

- Add `times` extension
- Add gRPC TLS support

---

## v1.1.9 — 2019-12-01

- Update jars
- Clean up `build.gradle` files

---

## v1.1.8 — 2019-11-22

- Convert `genericServiceListener()` to `Service.genericServiceListener()`

---

## v1.1.7 — 2019-11-20

- Add ability for admin servlet customization

---

## v1.1.6 — 2019-11-18

- Add `MetricRegistry` to `GenericService`
- Rename `KtorUtils` to `KtorExtensions`

---

## v1.1.5 — 2019-11-17

_No release notes recorded._

---

## v1.1.4 — 2019-11-16

_No release notes recorded._

---

## v1.1.3 — 2019-11-15

- Update kotlin jar

---

## v1.1.2 — 2019-11-15

- Add jetty, prometheus, ktor, grpc, zipkin, and dropwizard utils

---

## v1.1.1 — 2019-11-14

_No release notes recorded._

---

## v1.1.0 — 2019-11-14

_No release notes recorded._

---

## v1.0.6 — 2019-11-13

_No release notes recorded._

---

## v1.0.5 — 2019-11-11

_No release notes recorded._

---

## v1.0.4 — 2019-11-10

- Add thread with latch option

---

## v1.0.3 — 2019-11-07

- Upgrade guava jar to 28.1

---

## v1.0.2 — 2019-11-04

- Replace guava with kotlin objects
- Add `HostInfo` class for returning host information
- Add duration tests

---

## v1.0.1 — 2019-10-26

- Clean up extensions
- Add host extensions

---

## 1.0.0 — 2019-10-22

Initial release.
