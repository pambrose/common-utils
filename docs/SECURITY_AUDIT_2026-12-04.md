# OWASP Security Audit — common-utils (2026-12-04)

|                     |                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
|---------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Audit date**      | 2026-12-04                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| **Project version** | 5.5.0                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| **Commit audited**  | `b504201` (`master`, clean tree)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| **Framework**       | [OWASP Top 10:2025](https://owasp.org/Top10/2025/0x00_2025-Introduction/) — A01 Broken Access Control (incl. SSRF) · A02 Security Misconfiguration · A03 Software Supply Chain Failures · A04 Cryptographic Failures · A05 Injection · A06 Insecure Design · A07 Authentication Failures · A08 Software or Data Integrity Failures · A09 Security Logging & Alerting Failures · A10 Mishandling of Exceptional Conditions                                                                                                            |
| **Scope**           | All 19 modules plus `common-utils-bom` (main sources, READMEs, KDoc; tests to establish intent), root and module build scripts, version catalog, wrapper, `Makefile` publish/release targets, all `.github/` workflows and Dependabot config, `kotlin-js-store/` lockfiles, `smoke-test/`, the published 5.5.0 artifacts on Maven Central, and the repository's GitHub settings                                                                                                                                                       |
| **Threat model**    | A library: a finding is real when attacker-influenced input that a consumer would plausibly pass through the API can cause harm, or when a default, an API shape or the documentation steers consumers into insecure use. Evaluating script text in `script-utils` is code execution by design and is not itself a finding.                                                                                                                                                                                                          |
| **Method**          | Six parallel reviewers (core/json, HTTP, service/metrics, script engines, integrations, supply chain/CI). Framework behaviour was checked against cached sources: Ktor 3.6.2, Jetty 12.1.15, Jakarta Servlet 6.1.0, Dropwizard Metrics 4.2.40, Prometheus Java client 1.10.0, grpc-java 1.86.0, Jedis 8.1.0, resend-java 4.32.0, kotlinx-serialization 1.13.0, kotlin-scripting 2.5.0, java-scriptengine 2.0.0, Jython 2.7.5. Findings were reproduced against the built 5.5.0 jars (`jshell`/small programs, live loopback servers on 127.0.0.1); the MEDIUM items and every cited dependency source were re-checked by hand before write-up. Dependencies were checked against GitHub's advisory database. `./gradlew check` was not run. |
| **Related**         | [`CODE_REVIEW_2026-11-27.md`](CODE_REVIEW_2026-11-27.md) (R3-*), [`CODE_REVIEW_2026-09-14.md`](archive/CODE_REVIEW_2026-09-14.md) (CR-*), [`CODE_REVIEW_2026-09-24.md`](archive/CODE_REVIEW_2026-09-24.md) (RV-*) and [`TEST_COVERAGE_REVIEW_2026-09-16.md`](TEST_COVERAGE_REVIEW_2026-09-16.md) (TC-*). Nothing here repeats a closed item; follow-ups name the earlier id.                                                                                                                                                         |

## At a glance

**36 items:** 0 critical · 0 high · 2 medium · 19 low · 15 info.

The earlier security fixes held up under attack: `toObjectSecure` (R3-001), `maskUrlCredentials` on punctuation-separated
URLs (R3-002), `HerokuHttpsRedirect` request-target handling (R3-011, R3-050), the Jetty status-only error pages
(R3-015), Redis scheme validation (R3-039) and script variable-name validation (CR-093) all resisted the probes thrown at
them. No dependency that consumers inherit has a known advisory (186 Gradle-resolved and 169 Maven-resolved runtime
coordinates, 993 graph packages: 0 affected). No secrets are committed.

- **Two medium items:**
  - [SA-010](#sa-010): `GET /healthcheck` on the admin server, unauthenticated and bound to every interface by default,
    returns a failing check's exception type, message, full stack trace and causes. A database check that throws
    `SQLException("... password=hunter2")` serves that text to anyone who can reach the port (reproduced live).
  - [SA-001](#sa-001): `String.toPattern` / `asRegex()` turns each glob `*` into `.*` with no merging or cap, so a 9-character
    user glob `********b` holds a thread for ~14 s on a 60-character subject (reproduced; JDK regex is not
    interruptible).
- **Error-detail and secret leaks (A09/A10):** Ktor servlet bridge 500 bodies ([SA-006](#sa-006)), json-utils parse errors
  ([SA-005](#sa-005)), Zipkin URL tokens at INFO ([SA-012](#sa-012)), a Redis URL misparse that logs part of the password
  ([SA-026](#sa-026)), and a README overclaim for `maskUrlCredentials` ([SA-003](#sa-003)).
- **Insecure defaults and missing checks (A01/A02/A04/A07):** admin/metrics servers bind every interface with no auth
  hook ([SA-011](#sa-011)), gRPC defaults to plaintext ([SA-029](#sa-029)), Zipkin is http-only ([SA-013](#sa-013)),
  reCAPTCHA cannot check `hostname`/`score`/`action` ([SA-024](#sa-024)), the redirect host follows `X-Forwarded-Host`
  ([SA-007](#sa-007)), and `UrlSource` follows cross-host redirects with unbounded reads ([SA-002](#sa-002)).
- **Resource exhaustion (A06/A10):** each `JavaScript` evaluation leaks a file descriptor per classpath jar until GC
  ([SA-016](#sa-016)); a running script evaluation cannot be timed out or cancelled ([SA-017](#sa-017)); unhealthy
  services log a WARN per unauthenticated request ([SA-014](#sa-014)).
- **Supply chain and release (A03/A08):** the `minimatch` yarn pin sits inside an advisory published today
  ([SA-030](#sa-030), dev toolchain only); vulnerable dependencies block neither merge nor release ([SA-032](#sa-032));
  publish secrets can persist in Gradle/Kotlin daemon environments ([SA-031](#sa-031)).

### OWASP Top 10:2025 coverage

| Category                                   | Items                                                                    | Notes                                                                                                   |
|--------------------------------------------|--------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| A01 Broken Access Control (incl. SSRF)     | SA-002, SA-007, SA-011, SA-018                                           | No path traversal: classpath readers and `KtorServletContext` serve nothing from the filesystem.        |
| A02 Security Misconfiguration              | SA-006, SA-010, SA-011, SA-029, SA-034                                   | No `Server`/`X-Powered-By` headers; Jetty error pages status-only (R3-015 holds).                       |
| A03 Software Supply Chain Failures         | SA-030, SA-032, SA-036                                                   | 0 advisories on runtime deps; actions SHA-pinned and verified; wrapper checksum verified.               |
| A04 Cryptographic Failures                 | SA-004, SA-013, SA-029                                                   | `rediss` uses full hostname verification; gRPC client verifies hostnames; IDs/salts use `SecureRandom`. |
| A05 Injection                              | SA-001, SA-008, SA-019, SA-027, SA-028                                   | No code injection through script names/types/imports; Ktor rejects CRLF in bridged headers.             |
| A06 Insecure Design                        | SA-016, SA-017, SA-024                                                   |                                                                                                         |
| A07 Authentication Failures                | SA-024                                                                   | reCAPTCHA fails closed on every error path.                                                             |
| A08 Software or Data Integrity Failures    | SA-021, SA-022, SA-023, SA-031, SA-033, SA-035                           | `toObjectSecure` bypasses from R3-001 stay closed; Central artifacts correctly signed.                  |
| A09 Security Logging & Alerting Failures   | SA-003, SA-005, SA-009, SA-012, SA-014, SA-026                           | API keys, reCAPTCHA secret and Redis passwords otherwise never logged.                                  |
| A10 Mishandling of Exceptional Conditions  | SA-001, SA-002, SA-006, SA-010, SA-014, SA-015, SA-017, SA-020, SA-025   | `runCatchingCancellable`/`Interruptible` rethrow correctly; nothing else fails open.                    |

## How to track progress

- IDs (`SA-001` … `SA-036`) are stable. **Never renumber.** If an item is dropped, close it as won't-fix instead of
  deleting it.
- Status lives only in the checklist below:
  - `- [ ]` open
  - `- [x]` done, with `— fixed in #NNN` or a commit SHA appended
  - `- [x]` won't fix, with `— won't fix: <reason>` appended
  - `- [ ]` in progress, with `— in progress (#NNN)` appended
- [Details](#details) holds the evidence and the suggested fix, and carries no status.
- Items marked *(PLAUSIBLE)* were traced in code or sources but not reproduced; confirm them before fixing.
- Quick counts:

  ```bash
  grep -c '^- \[x\] \*\*SA-' docs/SECURITY_AUDIT_2026-12-04.md   # closed
  grep -c '^- \[ \] \*\*SA-' docs/SECURITY_AUDIT_2026-12-04.md   # open
  grep    '^- \[ \] \*\*SA-.*`MEDIUM`' docs/SECURITY_AUDIT_2026-12-04.md   # open medium-severity
  ```

---

## Issues

### core-utils
- [x] **SA-001** `MEDIUM` · A05/A10 — `toPattern` / `asRegex()` glob conversion allows catastrophic backtracking (ReDoS) on user-supplied wildcards ([details](#sa-001)) — fixed in #257
- [x] **SA-002** `LOW` · A01/A10 — `UrlSource` follows cross-host redirects, has no overall deadline and reads unbounded bodies ([details](#sa-002)) — fixed in #258
- [x] **SA-003** `LOW` · A09 — README says `maskUrlCredentials()` makes connection strings safe to log; JDBC query/semicolon/Oracle forms pass through unmasked ([details](#sa-003)) — fixed in #258
- [x] **SA-004** `INFO` · A04 — Hash, random and `obfuscate()` helpers are documented in ways that invite security use they are not fit for ([details](#sa-004)) — fixed in #258

### json-utils
- [x] **SA-005** `LOW` · A09 — Parse and accessor error messages repeat raw payload content (secrets, line breaks) despite the stated no-content rule ([details](#sa-005)) — fixed in #257

### ktor-server-utils
- [x] **SA-006** `LOW` · A02/A10 — `Route.servlet` lets servlet exceptions reach Ktor's default 500, whose body is the exception message; also reaches service-utils' `KtorServletService` (follows R3-015) ([details](#sa-006)) — fixed in #257
- [x] **SA-007** `LOW` · A01 — `HerokuHttpsRedirect` without `host` redirects to `X-Forwarded-Host` / `Forwarded` when those plugins are installed, and the docs say Heroku's router makes the fallback safe (follows R3-011) ([details](#sa-007)) — fixed in #258
- [x] **SA-008** `INFO` · A05 — README `/whoami` example reflects the client-controlled host into a `text/html` response ([details](#sa-008)) — fixed in #258
- [x] **SA-009** `INFO` · A09 — `HerokuHttpsRedirect` logs full request targets (query strings with tokens) at DEBUG/TRACE ([details](#sa-009)) — fixed in #258

### service-utils (and prometheus-utils)
- [x] **SA-010** `MEDIUM` · A02/A10 — `/healthcheck` returns failing checks' exception type, message, stack trace and causes to unauthenticated clients (follows R3-015) ([details](#sa-010)) — fixed in #257
- [x] **SA-011** `LOW` · A01/A02 — Admin and metrics servers bind every interface by default, are unauthenticated, offer no way to add auth, and the docs don't warn (follows CR-053) ([details](#sa-011)) — fixed in #258
- [x] **SA-012** `LOW` · A09 — `ZipkinReporterService.toString` logs the full collector URL, query-string tokens included, at INFO on start and stop ([details](#sa-012)) — fixed in #257
- [x] **SA-013** `LOW` · A04 — `ZipkinConfig` hard-codes `http://`, so spans from a `GenericService` cannot be sent over TLS ([details](#sa-013)) — fixed in #258
- [x] **SA-014** `LOW` · A09/A10 — Each unauthenticated `/healthcheck` (and each `/metrics` scrape with a throwing sampler) adds a WARN line while unhealthy ([details](#sa-014)) — fixed in #257

### guava-utils
- [x] **SA-015** `INFO` · A10 — `ByteArray.unzip(maxBytes)` does not apply the limit to input that is not gzipped ([details](#sa-015)) — fixed in #258

### script-utils (common / java / kotlin / python)
- [x] **SA-016** `LOW` · A06 — Each `JavaScript` evaluation leaves one file descriptor per classpath jar open until GC (java-scriptengine never closes its file manager) ([details](#sa-016)) — fixed in #258; reported upstream as [eobermuhlner/java-scriptengine#22](https://github.com/eobermuhlner/java-scriptengine/issues/22)
- [x] **SA-017** `LOW` · A06/A10 — A running evaluation cannot be timed out or cancelled, so a runaway script holds its pool slot forever ([details](#sa-017)) — fixed in #258
- [x] **SA-018** `INFO` · A01 — Pool resets clear bindings only; Jython interpreter and JVM-global state carry over, yet the READMEs promise "full isolation" ([details](#sa-018)) — fixed in #258
- [x] **SA-019** `INFO` · A05 — Evaluators have no data channel, the README's deny-list guard example models text filtering as a restriction, and the Kotlin README lacks a Security section ([details](#sa-019)) — fixed in #258
- [x] **SA-020** `INFO` · A10 — An instance whose reset threw is returned to the pool ([details](#sa-020)) — fixed in #258
- [x] **SA-021** `INFO` · A08 — Upstream: Kotlin's default JSR-223 factory unpacks fat-jar classpaths into a racy temp directory *(PLAUSIBLE)* ([details](#sa-021)) — documented in #258; the workaround #258 gave proved not to work under K2, and #261 corrected the README (unpacking reproduced, race not); reported upstream as KT-92404 (a private YouTrack security issue)

### email-utils
- [x] **SA-022** `LOW` · A08 — README's main webhook examples act on unverified payloads, and its ContentNegotiation route makes verification impossible ([details](#sa-022)) — fixed in #258
- [x] **SA-023** `INFO` · A08 — README omits webhook replay de-duplication (`svix-id`) and validating `Parameters.getEmail` input ([details](#sa-023)) — fixed in #258

### recaptcha-utils
- [x] **SA-024** `LOW` · A06/A07 — Verification discards `hostname` (and v3 `score`/`action`), and the API offers no way to check them ([details](#sa-024)) — fixed in #258
- [x] **SA-025** `INFO` · A10 — README says the enabled-but-misconfigured (fail-open) warning appears "at startup"; it appears only on first use ([details](#sa-025)) — fixed in #258

### redis-utils
- [x] **SA-026** `LOW` · A09 — An unescaped `#` or `?` in a password with an all-digit prefix passes validation, dials the wrong host and logs the password prefix (follows R3-051) ([details](#sa-026)) — fixed in #257
- [x] **SA-027** `INFO` · A05 — `scanKeys` patterns built from request data allow glob injection, with no escaping helper or warning ([details](#sa-027)) — fixed in #258

### exposed-utils
- [x] **SA-028** `INFO` · A05 — `CustomExpr` / `dateTimeExpr` / `customDateTimeConstant` KDoc says "raw SQL" without an injection warning ([details](#sa-028)) — fixed in #258

### grpc-utils
- [x] **SA-029** `LOW` · A02/A04 — `GrpcDsl.channel` and `server` default to plaintext, reversing grpc-java's TLS default, and the README has no security section (follows CR-119) ([details](#sa-029)) — fixed in #258

### Build, CI & release
- [x] **SA-030** `LOW` · A03 — `yarnResolutions` pins `minimatch` 11.0.9, inside GHSA-3924-r96c-gp9w (JS/wasm test toolchain only) ([details](#sa-030)) — fixed in #257
- [x] **SA-031** `LOW` · A08 — Publishing secrets exported to `./gradlew` can persist in long-lived Gradle/Kotlin daemon environments; `*.hprof` is not git-ignored ([details](#sa-031)) — fixed in #258
- [x] **SA-032** `LOW` · A03 — Known-vulnerable dependencies block neither a merge nor `make release` ([details](#sa-032)) — fixed in #258 (release gate); `review` made a required check on 2026-12-05
- [x] **SA-033** `LOW` · A08 — `make release` does not re-check HEAD and a clean tree before publishing and tagging *(PLAUSIBLE)* ([details](#sa-033)) — fixed in #258
- [x] **SA-034** `INFO` · A02 — Repository settings: write-default workflow token, Actions may approve PRs, no tag ruleset, stale secret, no private vulnerability reporting ([details](#sa-034)) — fixed in #258 (SECURITY.md) and the repository settings on 2026-12-05
- [x] **SA-035** `INFO` · A08 — `CODECOV_TOKEN` is present in the job that runs the build ([details](#sa-035)) — fixed in #258
- [x] **SA-036** `INFO` · A03 — No Gradle dependency verification metadata, unfiltered plugin portal, unpinned toolchain download checksums, no release provenance ([details](#sa-036)) — fixed in #258

---

## Plan: order of fixes

Rules used to order the work:
1. Unauthenticated exposure and input an outsider controls come first.
2. Then secret leaks into logs, and resource exhaustion.
3. Additive API hardening (new parameters or overloads, ABI dumps grow but nothing breaks) goes in a minor release.
4. Docs-only items ride along with the code PR for the same module.
5. Changing an insecure default is a behaviour change that existing deployments may rely on, so it waits for `6.0.0`
   (per `AGENTS.md`'s versioning policy), with a WARN log and docs in 5.x.

Per the review-phase workflow, each phase ships as **one PR** with one commit per step.

### Phase 1 — Exposure and log leaks (patch release, 5.5.1)

| Step | Items                  | Why now                                                                                                                                                                                       |
|------|------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1    | SA-010, SA-014         | Unauthenticated `/healthcheck` leaks exception messages and stacks. Wrap the registry so thrown checks report a generic message; log state changes only. Decide whether to offer opt-in detail. |
| 2    | SA-006                 | Catch servlet exceptions in `Route.servlet`, respond 500 with no body (rethrow `CancellationException`). Fixes `KtorServletService` too.                                                        |
| 3    | SA-001                 | Merge runs of `*`, cap wildcard count, document bounding untrusted patterns. No ABI change.                                                                                                     |
| 4    | SA-005, SA-012, SA-026 | Message hygiene: `exceptionsWithDebugInfo = false` + truncated, control-stripped keys/values; Zipkin `toString` drops query/userinfo; reject Redis URLs with `@` in query/fragment.               |
| 5    | SA-030                 | Bump the `minimatch` pin to 11.0.10 using the `AGENTS.md` lockfile procedure (an alert will fire otherwise and Dependabot cannot fix `kotlin-js-store/`).                                       |

### Phase 2 — Additive hardening (5.6.0)

| Step | Items                  | Notes                                                                                                                                                                                          |
|------|------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 6    | SA-024, SA-025         | `RecaptchaConfig` gains optional `expectedHostnames` / `minScore` / `expectedAction` (members with default bodies); README states v2 support and fixes the "at startup" wording.               |
| 7    | SA-011, SA-013         | service-utils: add a servlet `Filter`/auth hook and a `ZipkinConfig` scheme property (last, with hidden constructor/`copy` overloads as `MetricsConfig` does); document exposure; WARN on wildcard bind. |
| 8    | SA-016, SA-017, SA-020 | script-utils: close the javac file manager via a `JavaScriptEngine` subclass; add `eval(expr, timeout)` overloads that evict stuck instances; replace an instance whose reset threw.            |
| 9    | SA-002, SA-007         | `UrlSource` overload with `followRedirects` / `maxBytes` (and a total deadline); `HerokuHttpsRedirect` docs (and optionally an `allowedHosts` setting).                                         |
| 10   | SA-029 (5.x half)      | grpc-utils README security section; WARN when a Netty channel/server is plaintext and non-loopback.                                                                                            |

### Phase 3 — Docs-only items (with the module's phase 1/2 PR, or one docs PR)

| Step | Items                                                                  | Notes                                                                                     |
|------|------------------------------------------------------------------------|-------------------------------------------------------------------------------------------|
| 11   | SA-003, SA-004, SA-008, SA-009, SA-015, SA-018, SA-019, SA-022, SA-023, SA-027, SA-028 | README/KDoc corrections listed in each item. SA-015 and SA-009 are one-line code changes. |

### Phase 4 — Release process and repository settings (no library release)

| Step | Items                  | Notes                                                                                                                                       |
|------|------------------------|---------------------------------------------------------------------------------------------------------------------------------------------|
| 12   | SA-031, SA-032, SA-033 | `Makefile`: `--no-daemon` publish (or `--stop` around it), `*.hprof` ignore, Dependabot-alert gate and HEAD/clean-tree re-check in `release`. |
| 13   | SA-034, SA-035, SA-036 | GitHub settings (by hand), split the Codecov upload into its own job, decide on dependency verification. SA-021 is reported upstream only.  |

### Phase 5 — Next major (6.0.0): secure defaults

| Step | Items                                   | Notes                                                                                                    |
|------|-----------------------------------------|----------------------------------------------------------------------------------------------------------|
| 14   | SA-029, SA-011, SA-002                  | gRPC channel defaults to TLS; admin/metrics `host` defaults to loopback; `UrlSource` stops following redirects by default. |

**Dependencies between items:**
- SA-010 and SA-014 both touch the health-check wiring in `GenericService` / `GenericKtorService` / `AbstractGenericService`.
- SA-006 fixes the `KtorServletService` half of the service-utils exposure; its test belongs in ktor-server-utils, with a
  service-utils test that the admin 500 is bodyless.
- SA-011's auth hook should land before its 6.0.0 default change, so 5.x users have a migration path.
- SA-016 needs an additive `protected` constructor on `AbstractEngine`; run `make abi-update` on macOS.

---

## Details

### core-utils

<a id="sa-001"></a>
#### SA-001 — `toPattern` / `asRegex()` glob conversion allows catastrophic backtracking (ReDoS)
**Severity:** Medium · **OWASP:** A05:2025 / A10:2025 · **CWE:** CWE-1333, CWE-400 · **Verdict:** confirmed (reproduced against `core-utils-jvm-5.5.0.jar`; re-run during write-up)
**Where:** `core-utils/src/commonMain/kotlin/com/pambrose/common/util/StringExtensions.kt:352-385`; `core-utils/README.md:75-81`

`toPattern` maps every `*` to `.*` and every `?` to `.`, with no merging of consecutive stars and no cap. A glob with k
stars becomes `^.*x.*x…$`, whose failed match costs roughly n^k steps on a backtracking engine. The JDK regex engine
never checks for interruption, so the thread cannot be reclaimed. The README stresses that metacharacters are escaped,
which reads as "safe for user-typed wildcards".

Measured (`Regex.matches`, JDK 17):

| Glob                     | Subject      | Time     |
|--------------------------|--------------|----------|
| `*a` × 6 + `*b`          | `a` × 40     | 53 ms    |
| `*a` × 8 + `*b`          | `a` × 40     | 974 ms   |
| `*******b` (7 stars)     | `a` × 60     | 1,701 ms |
| `********b` (8 stars)    | `a` × 60     | 14,123 ms |

Each extra `*` multiplies the time by about 8. A dozen such requests to a wildcard search box tie up a server's worker
pool. JS and Native also use backtracking engines *(PLAUSIBLE there; not measured)*.

**Fix:**
- Merge runs of `*` into one (glob semantics are unchanged; only `toPattern`'s string changes for `**` inputs).
- Cap the number of wildcards and throw `IllegalArgumentException` above it.
- Document that patterns from untrusted input must be bounded. Optionally add a linear-time `globMatches(text)` that uses
  no regex (additive). Atomic groups would fix it on the JVM but JS RegExp lacks them, so they cannot go in `commonMain`.
- Regression tests: the 8-star case completes under a small bound; `**` and `*` match identically.

<a id="sa-002"></a>
#### SA-002 — `UrlSource` follows cross-host redirects, has no overall deadline and reads unbounded bodies
**Severity:** Low · **OWASP:** A01:2025 (SSRF) / A10:2025 · **CWE:** CWE-918, CWE-770, CWE-400 · **Verdict:** confirmed (loopback JDK `HttpServer` probes)
**Where:** `core-utils/src/jvmMain/kotlin/com/pambrose/common/util/ContentSource.kt:308-314` (KDoc `:269-282`, containment note `:45-47`)

`URI(source).toURL().openConnection()` keeps `HttpURLConnection`'s defaults: same-scheme redirects to any host are
followed, `readTimeout` bounds each read rather than the fetch, and `readBytes()` buffers the whole body. The KDoc asks
callers to validate user-supplied paths, and a redirect silently undoes that validation.

- A 302 from an allow-listed host to an internal `/admin` on another port was followed: `redirect -> INTERNAL-ONLY-RESPONSE`.
- A server trickling one byte every 0.5 s returned after 4,037 ms with `readTimeout = 1s`.
- A 200 MB body under `-Xmx128m` threw `OutOfMemoryError`.

**Fix:** Document the redirect, deadline and size behaviour now. Add an overload with `followRedirects` and `maxBytes`
(and an overall deadline): set `instanceFollowRedirects` on `HttpURLConnection` and read through a bounded stream. This
is additive. Turning redirects off by default waits for 6.0.0.

<a id="sa-003"></a>
#### SA-003 — README overclaims what `maskUrlCredentials()` masks
**Severity:** Low · **OWASP:** A09:2025 · **CWE:** CWE-532 · **Verdict:** confirmed (reproduced)
**Where:** `core-utils/README.md:468`; function at `core-utils/src/commonMain/kotlin/com/pambrose/common/util/StringExtensions.kt:399-430`

The function correctly masks only `user:pass@` in a URL authority, and its KDoc says so. The README's Security Notes say
it "exists so connection strings can be logged without leaking passwords". The common JVM forms keep the password
elsewhere, and all of these came back unchanged:
- `jdbc:postgresql://db:5432/app?user=app&password=s3cret` (also MySQL)
- `jdbc:sqlserver://db:1433;…;password=s3cret`
- `jdbc:oracle:thin:scott/tiger@//db:1521/svc` and `…@db:1521:orcl`
- JSON-escaped `https:\/\/app:s3cret@host` and percent-encoded forms

**Fix:** Reword the README to "URLs with credentials in the authority (`scheme://user:pass@host`)" and list the forms it
does not mask. Optionally mask `password=` parameters too (behaviour change, no ABI change).

<a id="sa-004"></a>
#### SA-004 — Hash, random and `obfuscate()` helpers invite security use they are not fit for
**Severity:** Info · **OWASP:** A04:2025 · **CWE:** CWE-916, CWE-328, CWE-338
**Where:** `core-utils/src/jvmMain/kotlin/com/pambrose/common/util/StringExtensionsJvm.kt:34-64,108-118`; `core-utils/README.md:16,54-57,224-240`; `NumberExtensions.kt:29,36`; `MiscJavaFuncs.java:22-30`; `StringExtensions.kt:441`

- The README says the hashes are not password hashes, but its examples hash `"password".sha256(salt)` and
  `"password".md5(byteSalt)`; the KDoc has no warning.
- `md5Of("a|b", "c") == md5Of("a", "b|c")` (ambiguous join), on top of MD5's chosen-prefix collisions.
- Random helpers use `kotlin.random` / `java.util.Random` with no "not cryptographically secure" note (the `randomId`
  and salt helpers do use `SecureRandom`).
- `obfuscate()` shows half the characters by default and the README groups it with credential redaction.

**Fix:** Docs only: change the example inputs, add KDoc warnings, note `md5Of`'s join ambiguity, and point to `randomId`.

### json-utils

<a id="sa-005"></a>
#### SA-005 — Error messages repeat raw payload content
**Severity:** Low · **OWASP:** A09:2025 · **CWE:** CWE-209, CWE-532, CWE-117 · **Verdict:** confirmed (reproduced)
**Where:** `json-utils/src/commonMain/kotlin/com/pambrose/common/json/JsonElementUtils.kt` — `parseJson` `:431-437`, `JsonDefaults` `:397-404`, messages at `:60`, `:72`, `:85`, `:94`, `:504-510`

- kotlinx-serialization 1.13.0 defaults `exceptionsWithDebugInfo = true`; every parse error then carries
  `JSON input: <excerpt>`, the whole input when under 200 characters. The `parseJson` KDoc warns only about
  `verbose = true`, implying the default path leaks nothing.
- The library's own messages repeat attacker-chosen keys and values verbatim, unbounded and with line breaks (the
  missing-key error lists up to 10 keys; `intValue`/`longValue`/`doubleValue`/`booleanValue` quote the value). This
  contradicts the comment at `:502-503` and the 20-character cap the file applies itself elsewhere.

Reproduced: a truncated `{"user":"alice","password":"hunter2-Secret!","otp":"123456"` fails with
`… JSON input: {"user":"alice","password":"hunter2-Secret!","otp":"123456"`. A key containing
`\n2026-12-04 INFO admin login ok` forges a log line through the missing-key error.

**Fix:** Build the parser `parseJson` uses with `exceptionsWithDebugInfo = false` (experimental; the opt-in is already
project-wide). Truncate keys and values in the library's own messages and strip control characters. Message text only;
no ABI change.

### ktor-server-utils

<a id="sa-006"></a>
#### SA-006 — `Route.servlet` lets servlet exceptions reach Ktor's default 500, which shows the message
**Severity:** Low · **OWASP:** A02:2025 / A10:2025 · **CWE:** CWE-209 · **Verdict:** confirmed (live loopback probes) · **Follows up:** R3-015, R3-052
**Where:** `ktor-server-utils/src/main/kotlin/com/pambrose/common/servlet/ServletRoute.kt:81-87` (and the header loop `:99-104`); reached by `service-utils/src/main/kotlin/com/pambrose/common/service/KtorServletService.kt:53-59`

Exceptions from `servlet.service(...)`, and the `IllegalHeaderValueException` Ktor throws on a bad servlet header,
propagate unhandled. Ktor 3.6.2's fallback (`DefaultEnginePipeline.kt:69-73,106-113`, `BaseApplicationResponse.kt:412-417`)
responds `500 text/plain` with `cause.message` as the body. R3-015/R3-052 hid exception details on the Jetty paths; the
Ktor bridge is the one servlet host that still shows them. `KtorServletService` (the Ktor admin server) installs no
StatusPages, so servlets added through `servletInit` and throwing `LambdaServlet`s leak there.

Reproduced: a servlet throwing `ServletException("Cannot reach jdbc:postgresql://admin:hunter2@db.internal:5432/prod")`
returns that exact body; the same request on the Jetty variant returns the status-only page. A CRLF value passed to
`sendRedirect` comes back inside the 500 body (no header injection).

**Fix:** In the `handle {}` block, wrap the servlet call and response forwarding in try/catch, rethrow
`CancellationException`, log the cause, and respond 500 with no body. No ABI change. Behaviour change: a consumer's
`StatusPages` handlers no longer see servlet exceptions (note in CHANGELOG).

<a id="sa-007"></a>
#### SA-007 — `HerokuHttpsRedirect` without `host` follows `X-Forwarded-Host` / `Forwarded`
**Severity:** Low · **OWASP:** A01:2025 · **CWE:** CWE-601, CWE-644 · **Verdict:** confirmed for library and Ktor behaviour (live probe); *PLAUSIBLE* that Heroku passes a client's `X-Forwarded-Host` through · **Follows up:** R3-011
**Where:** `ktor-server-utils/src/main/kotlin/com/pambrose/common/features/HerokuHttpsRedirect.kt:226` (code), KDoc `:97-98,107-109,144-146`; `ktor-server-utils/README.md:88-90`

The fallback host is `call.request.origin.serverHost`. Ktor's `XForwardedHeaders` (3.6.2, `XForwardedHeaders.kt:169-176`,
default `useFirstProxy()`) and `ForwardedHeaders` plugins rewrite it from client headers. The KDoc and README describe the
fallback as the client's `Host` header and say leaving `host` unset is fine behind "an upstream router (such as
Heroku's)". Heroku routes on `Host` but documents `X-Forwarded-Host` as untrusted, and Heroku apps commonly install
`XForwardedHeaders` for scheme and client IP. `isValidRedirectHost` blocks malformed hosts, not foreign ones.

Reproduced: with `install(XForwardedHeaders)` and no `host`, `Host: myapp.herokuapp.com`, `X-Forwarded-Proto: http`,
`X-Forwarded-Host: evil.example` → `301 Location: https://evil.example/login?next=1`. Without the plugin the redirect
stays on `myapp.herokuapp.com`. Browsers cannot add the header to a navigation, so the realistic vector is shared-cache
poisoning (the 301 carries no `Cache-Control`) or non-browser clients.

**Fix:** Document that the fallback follows the forwarding plugins and recommend always setting `host`. Optionally add an
`allowedHosts` setting (additive). Switching to `call.request.local.serverHost` would break proxies that rewrite `Host`,
so prefer docs plus the allow-list.

<a id="sa-008"></a>
#### SA-008 — README `/whoami` example reflects the client-controlled host into HTML
**Severity:** Info · **OWASP:** A05:2025 · **CWE:** CWE-79 · **Verdict:** confirmed (live probe)
**Where:** `ktor-server-utils/README.md:73-77`; `ResponseUtils.kt:36-39` (`respondWith` defaults to `Text.Html`), `:88` (`uriPrefix`)

With `XForwardedHeaders` installed, `X-Forwarded-Host: <img src=x onerror=alert(1)>` returns `text/html` containing the
tag. CIO's own `Host` check blocks only `/ ? # @`. As with SA-007 this needs a header a browser cannot set.

**Fix:** Use `ContentType.Text.Plain` in the example; note in `uriPrefix`'s KDoc that `serverHost` is client-supplied and
must not build absolute links (for example in emails).

<a id="sa-009"></a>
#### SA-009 — `HerokuHttpsRedirect` logs full request targets at DEBUG/TRACE
**Severity:** Info · **OWASP:** A09:2025 · **CWE:** CWE-532
**Where:** `ktor-server-utils/src/main/kotlin/com/pambrose/common/features/HerokuHttpsRedirect.kt:231-233,242,247`

The redirect URL and request target, including tokens in password-reset or signed links, go to DEBUG/TRACE.

**Fix:** Log the path only.

### service-utils (and prometheus-utils)

<a id="sa-010"></a>
#### SA-010 — `/healthcheck` returns failing checks' exception details to unauthenticated clients
**Severity:** Medium · **OWASP:** A02:2025 / A10:2025 · **CWE:** CWE-209, CWE-497 · **Verdict:** confirmed (live, and Dropwizard sources re-checked during write-up) · **Follows up:** R3-015, RV-031
**Where:** `service-utils/src/main/kotlin/com/pambrose/common/service/GenericService.kt:79`; `GenericKtorService.kt:85`

Both service variants mount Dropwizard's `HealthCheckServlet(healthCheckRegistry)` with no authentication and, by
default, on every interface (SA-011). When a check throws, `HealthCheck.execute()` produces `Result.unhealthy(e)`
(`metrics-healthchecks-4.2.40` `HealthCheck.java:91-92,370-376`), and `HealthCheckModule.serializeThrowable`
(`metrics-json-4.2.40` `HealthCheckModule.java:50-66`) writes `type`, `message`, every stack frame and each `cause`. The
project's own rule (`jetty-utils` `JettyServer.kt:30-33`, `service-utils/README.md:406-408`, R3-015) is that
unauthenticated endpoints show neither exception messages nor stack traces; the frames even name
`org.eclipse.jetty.ee11…`, which R3-015/RV-031 set out to hide.

Reproduced: a check throwing
`SQLException("Access denied for user 'app'@'10.0.0.5' to jdbc:postgresql://db.internal:5432/prod?password=hunter2")`
→ `GET /healthcheck?pretty=true` returns `HTTP/1.1 500` with `"type" : "java.sql.SQLException"`, the message (twice) and
24 frames such as `org.eclipse.jetty.ee11.servlet.ServletHolder.handle(ServletHolder.java:754)`.

**Fix:** Hand the servlet a private `HealthCheckRegistry` subclass that overrides both `runHealthChecks` overloads and
`shutdown()`, delegates to the real registry, and maps each result to healthy/unhealthy plus a message: keep a message
the check set explicitly; give a thrown check a generic text (`"check threw <SimpleName>"` or just `"check failed"`) with
no `error` object; log the original at WARN server-side (rate-limited, see SA-014). No ABI change
(`healthCheckRegistry` keeps its type). The JSON output changes, which could affect monitoring that parses `error`;
full detail could become an opt-in `AdminConfig` property (with hidden overloads) if needed.

<a id="sa-011"></a>
#### SA-011 — Admin and metrics servers bind every interface, unauthenticated, with no auth hook and no warning
**Severity:** Low · **OWASP:** A01:2025 / A02:2025 · **CWE:** CWE-1188, CWE-306 · **Verdict:** confirmed (code and Jetty source) · **Follows up:** CR-053
**Where:** `AdminConfig.kt:42`, `MetricsConfig.kt:51`, `ServletService.kt:43`, `MetricsService.kt:52`, `KtorServletService.kt:53` (`host ?: "0.0.0.0"`); `service-utils/README.md:228,401`

CR-053 added `host`, but `null` (every interface; Jetty `ServerConnector.java:338` binds `new InetSocketAddress(port)`)
is still the default. `/threaddump` (every thread's stack), `/healthcheck` (SA-010) and `/metrics` are served without
authentication, and neither README nor KDoc says so; README:228's standalone `MetricsService` example binds everywhere.
There is no supported way to add auth: `ServletGroup` takes path→servlet pairs only, the Jetty `Server` is private, and
Ktor's route-scoped `authenticate {}` cannot wrap the built-in routes.

**Fix:** Now: document that the endpoints are unauthenticated and what they reveal, add `host` to README:228, log WARN
when binding a wildcard address, and add an additive hook for a servlet `Filter` (or Ktor plugin). 6.0.0: default to
loopback.

<a id="sa-012"></a>
#### SA-012 — Zipkin collector URL, query tokens included, logged at INFO
**Severity:** Low · **OWASP:** A09:2025 · **CWE:** CWE-532 · **Verdict:** confirmed (live log)
**Where:** `service-utils/src/main/kotlin/com/pambrose/common/service/ZipkinReporterService.kt:106` (`toString` includes `url`), logged via `:76` and `AbstractGenericService.kt:287`

`ZipkinReporterService` takes only a URL string (no headers), so a collector that needs a key gets it in the query
string — and `toString` puts the whole URL in `Running …` / `Terminated …` INFO lines.
`ZipkinConfig(path = "trace/v1?Api-Key=SECRET-LICENSE-KEY&…")` logged
`INFO … Running ZipkinReporterService{url=http://127.0.0.1:9/trace/v1?Api-Key=SECRET-LICENSE-KEY&Data-Format=zipkin}`.

**Fix:** `toString` prints scheme, host, port and path only (drop query and userinfo). No ABI change.

<a id="sa-013"></a>
#### SA-013 — `ZipkinConfig` hard-codes `http://`
**Severity:** Low · **OWASP:** A04:2025 · **CWE:** CWE-319 · **Verdict:** confirmed (code)
**Where:** `service-utils/src/main/kotlin/com/pambrose/common/service/AbstractGenericService.kt:173`

The URL is built as `"http://${hostname}:${port}/…"`; spans often carry URLs, SQL and user ids. `zipkinReporterService`
has a private setter, so TLS requires disabling Zipkin in the config and managing a separate
`ZipkinReporterService("https://…")`. An HTTPS-only collector cannot be used through `ZipkinConfig`.

**Fix:** Add a `scheme` (or `useTls`) property last in `ZipkinConfig`, with hidden constructor and `copy` overloads as
`MetricsConfig` does. Additive.

<a id="sa-014"></a>
#### SA-014 — A WARN line per unauthenticated request while unhealthy
**Severity:** Low · **OWASP:** A09:2025 / A10:2025 · **CWE:** CWE-779, CWE-400 · **Verdict:** confirmed (health check, live); *PLAUSIBLE* (sampler, by trace)
**Where:** `service-utils/src/main/kotlin/com/pambrose/common/service/AbstractGenericService.kt:317`; `prometheus-utils/src/main/kotlin/com/pambrose/common/metrics/SamplerGaugeCollector.kt:95`

The `all_services_healthy` check logs WARN once per non-running service on every run, which is every `GET /healthcheck`;
a Guava service in `FAILED` never recovers, so the logging never stops. Five requests produced five
`WARN … Incorrect state - FAILED: FailingSub [FAILED]` lines. A sampler that keeps throwing logs WARN plus a stack trace
on every `/metrics` scrape. An attacker can fill log storage or bury real alerts.

**Fix:** Log when the unhealthy set changes (or at DEBUG; the response already names the services); rate-limit the
sampler warning. No ABI change.

### guava-utils

<a id="sa-015"></a>
#### SA-015 — `unzip(maxBytes)` does not limit non-gzip input
**Severity:** Info · **OWASP:** A10:2025 · **CWE:** CWE-20 · **Verdict:** confirmed (live)
**Where:** `guava-utils/src/main/kotlin/com/pambrose/common/util/ZipExtensions.kt:89-92`

The KDoc says it throws when content exceeds `maxBytes`, but input without the gzip header is decoded and returned at any
size (5 MB with `maxBytes = 1000` returned 5,000,000 characters). Gzip-bomb protection itself is correct (CR-076 holds),
and the caller already holds the bytes, so the extra memory is at most ~2×.

**Fix:** Apply `require(size <= maxBytes)` on that path too (behaviour change, no ABI change), or document it.

### script-utils (common / java / kotlin / python)

<a id="sa-016"></a>
#### SA-016 — Each `JavaScript` evaluation leaks one file descriptor per classpath jar until GC
**Severity:** Low (Medium where the FD limit is low, the classpath is a flat list of many jars, and requests drive evaluations) · **OWASP:** A06:2025 · **CWE:** CWE-775, CWE-400 · **Verdict:** confirmed (reproduced; upstream source re-checked during write-up)
**Where:** `script-utils-java/src/main/kotlin/com/pambrose/common/script/JavaScript.kt:255-256`; root cause java-scriptengine 2.0.0 `JavaScriptEngine.java:152-164`

`JavaScriptEngine.compile` calls `compiler.getStandardFileManager(...)` for every compile and never closes it; javac
opens every jar on `java.class.path`, and the handles stay open until GC/Cleaner. With a 70-jar classpath: 74 FDs before,
3,209 after 50 evals, 75 after GC. Bare javac compiles peaked at 3,505 FDs without `fm.close()` and 75 with it. Under
`ulimit -n 2048`, `JavaScript.eval` failed within 50 evals with `ScriptException: … Too many open files` — at which point
every FD user in the process fails, sockets included.

**Fix:** Use a `JavaScriptEngine` subclass whose `compile` closes the standard file manager once the class is loaded
(safe: `MemoryClassLoader` holds the bytes). Needs an additive `protected AbstractEngine(ScriptEngine)` constructor. Report
upstream; document meanwhile.

<a id="sa-017"></a>
#### SA-017 — Running evaluations cannot be timed out or cancelled
**Severity:** Low · **OWASP:** A06:2025 / A10:2025 · **CWE:** CWE-400, CWE-835 · **Verdict:** confirmed (scratch spec on `PythonExprEvaluatorPool(1)`, same common path as the Kotlin pools)
**Where:** `script-utils-common/…/AbstractEnginePool.kt:87-93`; `AbstractExprEvaluatorPool.kt:71-74,84`; `AbstractScriptPool.kt:45`; `script-utils-common/README.md:168-169`

The pools expose `suspend` APIs, but the JSR-223 call runs synchronously on the caller's thread after `channel.receive()`,
so `withTimeout` and `Job.cancel()` cannot stop it. A looping script keeps its instance forever; `close()` only closes
idle instances. Once `size` instances are stuck, every `blockingEval` caller blocks a thread indefinitely.
`withTimeout(300) { pool.eval("__import__('time').sleep(3) or True") }` returned `Success(true)` after 3.13 s; after
cancelling a 4 s eval at 200 ms, the next borrow timed out because the instance was still held. The README's "a
cancellation cannot shrink the pool" covers only a borrower cancelled before it resumes.

**Fix:** Document that evaluation is not cancellable and `withTimeout` bounds only the wait to borrow. Add
`eval(expr, timeout)` / `blockingEval(expr, timeout)` overloads that run the engine call on a worker thread, interrupt it
on timeout, keep the stuck instance out of the pool and populate a replacement. Additive.

<a id="sa-018"></a>
#### SA-018 — Pool resets don't isolate interpreter or JVM state, yet docs promise "full isolation"
**Severity:** Info · **OWASP:** A01:2025 · **CWE:** CWE-226 · **Verdict:** confirmed (reproduced)
**Where:** `script-utils-common/…/ScriptUtils.kt:61-69`; Jython `PyScriptEngine.java:27`, `PythonInterpreter.java:79-80`; `script-utils-kotlin/README.md:161-162`; `script-utils-python/README.md:121-122`

A reset swaps the `ScriptContext` only. Each Jython engine keeps its `PySystemState` (`sys.modules`, module attributes,
`re._cache`, `__main__`), and JVM statics survive everywhere: a value stored as `string.cached_key` by one borrower was
read by the next. Reading it deliberately needs a hostile borrower who already has JVM access, so the practical risk is
state carry-over between trusted tenants.

**Fix:** Docs: resets isolate variables and declarations, not interpreter or JVM state; drop "full isolation". Optionally
offer close-and-recreate on return.

<a id="sa-019"></a>
#### SA-019 — Evaluators have no data channel; docs model text filtering as a restriction
**Severity:** Info · **OWASP:** A05:2025 / A06:2025 · **CWE:** CWE-94 · **Verdict:** confirmed (by code; consumer misuse the docs invite)
**Where:** `script-utils-common/…/AbstractExprEvaluator.kt:54-72`; `script-utils-common/README.md:47-56`; `script-utils-kotlin/README.md`

Expression evaluators take only a `String`, so a consumer writing `pool.eval("\"$userName\" == \"admin\"")` lets a
`userName` that closes the literal run arbitrary Kotlin. The README's `GuardedEvaluator` rejects `"while"`, trivially
bypassed with `repeat`, recursion or `generateSequence`. The Java and Python READMEs have Security Considerations
sections; the Kotlin one doesn't.

**Fix:** Docs: evaluators run whole programs; pass data via `KotlinScript`/`PythonScript` `add` or their pools; caveat
the guard example as non-security; add the Kotlin Security section.

<a id="sa-020"></a>
#### SA-020 — An instance whose reset threw is returned to the pool
**Severity:** Info · **OWASP:** A10:2025 · **CWE:** CWE-636 · **Verdict:** confirmed (by trace)
**Where:** `script-utils-common/…/AbstractEnginePool.kt:91-92`; `AbstractExprEvaluatorPool.kt:52-58`

Documented so a size-1 pool cannot hang, and the built-in resets cannot realistically throw, but a custom
`resetForReuse` that fails partway hands the next borrower live variables or REPL declarations.

**Fix:** On a failed reset, close the instance and populate a fresh one. No ABI change.

<a id="sa-021"></a>
#### SA-021 — Upstream: Kotlin JSR-223 factory unpacks fat-jar classpaths into a racy temp directory
**Severity:** Info · **OWASP:** A08:2025 · **CWE:** CWE-377, CWE-367 · **Verdict:** *PLAUSIBLE* (traced in sources, not reproduced)
**Where:** kotlin-scripting-jsr223 2.5.0 `KotlinJsr223DefaultScriptEngineFactory.kt:41-44` (`unpackJarCollections = true`); kotlin-scripting-jvm 2.5.0 `jvmClasspathUtil.kt:64-77,159-161` (`createTempFile` → `delete()` → `mkdir()`, results ignored)

A local attacker sharing `java.io.tmpdir` who wins the window owns the directory Spring Boot/WAR jars are unpacked to,
and can read them or swap compile-classpath entries (runtime loading is parent-first).

**Fix:** Report upstream; document the consumer workaround
(`-Dkotlin.jsr223.experimental.resolve.dependencies.from.context.classloader=true`). The library should not set it globally.

**Update (2026-12-05, #261):** that workaround does not work. In 2.5.0 the JSR-223 engine always compiles with
`K2ReplCompiler` (kotlin-scripting-jvm-host `KotlinJsr223ScriptEngineImpl.kt:84`), and the property only swaps the
factory's unpacked classpath for a `JvmDependencyFromClassLoader`, which `K2ReplCompiler.createCompilationState`
expands with `scriptCompilationClasspathFromContext(..., unpackJarCollections = true)` (`K2ReplCompiler.kt:166-170`).
A scratch spec reproduced it: with a fake Spring Boot jar (`BOOT-INF/classes`, `BOOT-INF/lib/inner.jar`) as the
context class loader, evaluating `1 + 1` through the default engine created an `unpackedJarCollections…tmp` directory
holding the unpacked jar, with the property unset and with it set to `true`. The race itself was not reproduced, and
`jvmClasspathUtil.kt` is unchanged on Kotlin's master. script-utils-kotlin's README now recommends a `java.io.tmpdir`
only the application's user can write (or a container, systemd's `PrivateTmp`, or a classpath that is not a fat jar)
and says the property does not help.

**Reported upstream (2026-12-05):** KT-92404 on JetBrains' YouTrack, filed as a security problem, so it stays private
until JetBrains publishes it. When it is fixed (an atomic `Files.createTempDirectory` in `jvmClasspathUtil.kt`), the
README's "Fat jars and the temporary directory" caveat can name the first Kotlin release with the fix.

### email-utils

<a id="sa-022"></a>
#### SA-022 — README webhook examples act on unverified payloads
**Severity:** Low · **OWASP:** A08:2025 · **CWE:** CWE-345 · **Verdict:** confirmed (documentation steer)
**Where:** `email-utils/README.md:138-182` ("Decoding Webhooks"); `email-utils/src/main/kotlin/com/pambrose/common/webhook/ResendWebhookMsg.kt:49-55`

The usage examples decode `call.receiveText()` and act on bounces/clicks with no signature check; verification appears
only under Security Considerations (`:272-304`). The README and the `json` KDoc also recommend
`install(ContentNegotiation) { json(ResendWebhookMsg.json) }` + `call.receive<ResendWebhookMsg>()`, which consumes the
body Resend's `verify` needs byte-for-byte (a second receive throws `RequestAlreadyConsumedException` without
DoubleReceive). A consumer following it skips verification, and anyone who knows the endpoint can forge `email.bounced`
events to suppress real recipients. (The README's verification claims match `resend-java-4.32.0` `Webhooks.java:216-340`:
constant-time compare, ±300 s timestamp tolerance.)

**Fix:** Make verify-then-`decode(rawBody)` the primary example; drop or caveat the ContentNegotiation snippet. Optionally
add `ResendWebhookMsg.verifyAndDecode(rawBody, headers, secret)` (additive).

<a id="sa-023"></a>
#### SA-023 — README omits webhook replay de-duplication and email-parameter validation
**Severity:** Info · **OWASP:** A08:2025 · **CWE:** CWE-294, CWE-20
**Where:** `email-utils/README.md:53-58,272-304`

- Resend's `verify` accepts the same signed delivery repeatedly within ±5 minutes (no `svix-id` record, per the Svix
  scheme). Advise de-duplicating on `svix-id`.
- `Parameters.getEmail` returns unvalidated input and the example uses it without `isValidEmail`. (`isValidEmail` itself
  rejects CRLF, comma lists and display names, and is linear-time.)

**Fix:** Docs only.

### recaptcha-utils

<a id="sa-024"></a>
#### SA-024 — Verification discards `hostname` (and v3 `score`/`action`) with no way to check them
**Severity:** Low · **OWASP:** A07:2025 / A06:2025 · **CWE:** CWE-345 · **Verdict:** confirmed for the code; the attack needs a non-default reCAPTCHA admin setting or undocumented v3 use
**Where:** `recaptcha-utils/src/main/kotlin/com/pambrose/common/recaptcha/RecaptchaService.kt:110-118,158-164,197-225`

`RecaptchaResponse` parses `hostname` but only `success` is checked; the class is `internal` and `validateRecaptcha`
returns a `Boolean`, so consumers cannot apply the checks Google requires when "Domain/Package Name Validation" is off
(Google: "you are required to check the hostname … and reject any solutions that are coming from unexpected sources")
or for v3 keys (verify `action`, choose a `score` threshold). With validation off, an attacker embeds the public site key
on their own page and replays harvested tokens within their 2-minute life; with a v3 key, a bot scoring 0.1 passes. The
README never says which reCAPTCHA version is supported.

**Fix:** Additive: optional `RecaptchaConfig` members with default bodies (`expectedHostnames`, `minScore`,
`expectedAction`), `score`/`action` parsed in `RecaptchaResponse` and checked; README states v2-checkbox support.

<a id="sa-025"></a>
#### SA-025 — README says the fail-open warning appears "at startup"
**Severity:** Info · **OWASP:** A10:2025
**Where:** `recaptcha-utils/README.md:223-225`; `RecaptchaService.kt:201,236,254`

The enabled-but-misconfigured warning (the fail-open state) is logged by `configuredKeys`, which only the first
`validateRecaptcha` / `loadRecaptchaScript` / `recaptchaWidget` call reaches, so an operator checking startup logs sees
nothing.

**Fix:** Correct the README, or check the keys eagerly when the config is first read.

### redis-utils

<a id="sa-026"></a>
#### SA-026 — Unescaped `#` or `?` in a password passes validation and leaks a password prefix
**Severity:** Low · **OWASP:** A09:2025 · **CWE:** CWE-532 · **Verdict:** confirmed (reproduced against `redis-utils-5.5.0.jar` + Jedis 8.1.0) · **Follows up:** R3-051
**Where:** `redis-utils/src/main/kotlin/com/pambrose/common/redis/RedisUtils.kt:138-165` (`urlDetails`), `:98-106` (`logConnectionFailure`); KDoc promise `:52-56`

When the part of a password before an unescaped `#` or `?` is all digits (1–65535), `java.net.URI` ends the authority
there: the user name becomes the host, the password prefix becomes the port, and the real `@host` moves into the
fragment or query, which `urlDetails` never checks. The URL passes validation, the client dials the wrong host, and
Jedis's message is logged at ERROR. R3-051 closed the `/` and `protocol=` routes only.

`redis://localhost:1234#rest-of-password@redis.internal:6379` →
`ERROR RedisUtils - Failed to connect to redis: JedisConnectionException: Failed to connect to localhost:1234.`
(the `?` form behaves the same).

**Fix:** In `urlDetails`, reject a URL whose `rawFragment` or `rawQuery` contains `@`, with a message that quotes nothing
from the URL. No ABI change.

<a id="sa-027"></a>
#### SA-027 — `scanKeys` patterns built from request data allow glob injection
**Severity:** Info · **OWASP:** A05:2025 · **CWE:** CWE-155
**Where:** `redis-utils/src/main/kotlin/com/pambrose/common/redis/RedisUtils.kt:578-592`

A pattern such as `"session:$userId:*"` with `userId = "*"` enumerates every user's keys. There is no escaping helper and
no README note.

**Fix:** README note, and optionally an additive `escapeGlob()` helper.

### exposed-utils

<a id="sa-028"></a>
#### SA-028 — Raw-SQL expression helpers lack an injection warning in KDoc
**Severity:** Info · **OWASP:** A05:2025 · **CWE:** CWE-89
**Where:** `exposed-utils/src/main/kotlin/…/CustomExpr.kt:25-50`

`CustomExpr`, `dateTimeExpr` and `customDateTimeConstant` take raw SQL; the README's Security section warns, but the
KDoc that IDE users see does not. (`upsert(conflictIndex)` and the rest of the module use Exposed's parameterized API.)

**Fix:** Add the warning to the KDoc.

### grpc-utils

<a id="sa-029"></a>
#### SA-029 — `GrpcDsl.channel` and `server` default to plaintext
**Severity:** Low · **OWASP:** A02:2025 / A04:2025 · **CWE:** CWE-319, CWE-1188 · **Verdict:** confirmed (code and grpc-netty source) · **Follows up:** CR-119
**Where:** `grpc-utils/src/main/kotlin/com/pambrose/common/dsl/GrpcDsl.kt:74,133-140` (channel), `:162,201-211` (server); `grpc-utils/README.md:77`

`channel()` defaults `tlsContext` to `PLAINTEXT_CONTEXT` and calls `usePlaintext()` when no `SslContext` is set, whereas
grpc-java's `NettyChannelBuilder` defaults to `NegotiationType.TLS` (`grpc-netty-1.86.0` `NettyChannelBuilder.java:772-773`).
`server()` defaults to plaintext and, without `bindAddress`, every interface. The README has no security section and the
only signal is an INFO "using plaintext" line. Two all-default services carry RPC payloads and `authorization` metadata in
cleartext. (A plaintext client against a TLS server fails rather than leaks.)

**Fix:** 5.x: README security section and WARN when a Netty channel/server is plaintext and non-loopback. 6.0.0: default
the channel to TLS with the JVM trust store (defaults live in the `$default` bridge, so the ABI holds, but behaviour
changes).

### Build, CI & release

<a id="sa-030"></a>
#### SA-030 — `minimatch` yarn pin is inside GHSA-3924-r96c-gp9w
**Severity:** Low (JS/wasm test toolchain only; in no published artifact) · **OWASP:** A03:2025 · **CWE:** CWE-1321, CWE-1395 · **Verdict:** confirmed (advisory range checked with `gh api` during write-up)
**Where:** `build.gradle.kts:200`; `kotlin-js-store/yarn.lock:216-219`; `kotlin-js-store/wasm/yarn.lock:58-60`

`yarnResolutions` pins `minimatch` to 11.0.9. GHSA-3924-r96c-gp9w / CVE-2026-141514 (low, published 2026-12-04 21:52 UTC)
affects `>= 11.0.6, <= 11.0.9`; 11.0.10 is patched. No Dependabot alert exists yet, and when one fires Dependabot cannot
open a fix PR for `kotlin-js-store/` (see `AGENTS.md`). Exploitation needs an attacker-controlled options object with a
`__proto__` key; mocha passes its own options, so practical risk is negligible.

**Fix:** Pin 11.0.10 using the `AGENTS.md` procedure: delete `build/js/package.json` and `build/wasm/package.json`, run
`kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock`, confirm a non-empty lock diff, then
`jsNodeTest --rerun wasmJsNodeTest --rerun`.

<a id="sa-031"></a>
#### SA-031 — Publishing secrets can persist in daemon environments
**Severity:** Low (needs same-user code execution; impact would be a signed malicious Central release) · **OWASP:** A08:2025 / A02:2025 · **CWE:** CWE-214, CWE-526 · **Verdict:** confirmed for the inheritance mechanism; *PLAUSIBLE* that secrets are present at a given time
**Where:** `Makefile:54-73,212-216`; `gradle.properties:7-8,10`; `.gitignore`

The publish recipes export the armored key, passphrase and Central token as `ORG_GRADLE_PROJECT_*` into `./gradlew`'s
environment. A daemon started by that build keeps them in its process environment block for its life (up to 3 h idle),
and passes them to a Kotlin compile daemon it starts; any same-user process can read them (`ps -E`, `KERN_PROCARGS2`). A
running GradleDaemon and KotlinCompileDaemon were observed carrying `MAKELEVEL`, confirming the inheritance path (no
`ORG_GRADLE_PROJECT_*` were present at the time). Not verified: whether the configuration cache serializes signing
state, and whether an OOM during publish (`-XX:+HeapDumpOnOutOfMemoryError`, no `HeapDumpPath`) would write an `.hprof`
into the repo — `*.hprof` is not git-ignored.

**Fix:** Run the publish `./gradlew` with `--no-daemon --no-configuration-cache
-Pkotlin.compiler.execution.strategy=in-process` (or `./gradlew --stop` before and after); consider `signing.useGpgCmd()`
so the key stays in gpg-agent; add `*.hprof` to `.gitignore` or set a `HeapDumpPath` outside the repo.

<a id="sa-032"></a>
#### SA-032 — Known-vulnerable dependencies block neither a merge nor a release
**Severity:** Low · **OWASP:** A03:2025 · **CWE:** CWE-1395 · **Verdict:** confirmed (branch protection queried during write-up)
**Where:** `.github/workflows/dependencies.yml:61-74`; `Makefile:35,259-276`; master branch protection

Master requires only `test` and `GitGuardian Security Checks`; the dependency `review` job is advisory, runs only on pull
requests (so master's HEAD never carries a failed `review` for `release-check` to see), is not in
`RELEASE_REQUIRED_JOBS`, and `release-check` never looks at open Dependabot alerts. An advisory published between the
last PR and `make release` (SA-030 is a live example of the timing) does not stop an irrevocable Central release.

**Fix:** Make `review` a required status check, and have `release-check` fail on open, undismissed Dependabot alerts
(`gh api 'repos/{owner}/{repo}/dependabot/alerts?state=open'`, optionally limited to the maven ecosystem).

<a id="sa-033"></a>
#### SA-033 — `make release` does not re-check the checkout before publishing and tagging
**Severity:** Low · **OWASP:** A08:2025 · **CWE:** CWE-367 · **Verdict:** *PLAUSIBLE*
**Where:** `Makefile:215-216,298-303,318-327`

`release-check` verifies a clean tree with HEAD at `origin/master`, then `make tests` (a long `--rerun-tasks check`)
runs, then `publish-maven-central` and `release-tag` re-read the version and tag whatever HEAD is then. A branch switch,
edit or another tool writing to the checkout during the test window would publish an unverified tree and tag the wrong
commit.

**Fix:** Record `git rev-parse HEAD` in `release-check`; before publishing and before tagging, require the same SHA and
an empty `git status --porcelain`. Or build from `git worktree add --detach <sha>`.

<a id="sa-034"></a>
#### SA-034 — Repository settings
**Severity:** Info · **OWASP:** A02:2025
**Where:** GitHub repository settings (not in the tree)

- The default workflow token permission is still `write`, and Actions can approve pull requests (every workflow sets
  explicit least-privilege permissions, so CR-132 holds in-file).
- `allowed_actions: all`, `sha_pinning_required: false`: pinning is enforced only by convention and zizmor.
- No tag ruleset: release tags are lightweight, unsigned and can be moved or deleted.
- The `CLAUDE_CODE_OAUTH_TOKEN` repository secret is stale (its workflows were deleted in 149c05b, #108).
- Private vulnerability reporting is disabled and there is no `SECURITY.md`.

**Fix:** Read-only default token; disallow Actions PR approval; require SHA pinning; add a tag ruleset restricting update
and delete; delete the stale secret; enable private reporting and add a `SECURITY.md`.

<a id="sa-035"></a>
#### SA-035 — `CODECOV_TOKEN` is present in the job that runs the build
**Severity:** Info · **OWASP:** A08:2025
**Where:** `.github/workflows/test.yml:77-83` (also a Dependabot secret)

The `test` job runs the Gradle build (including Dependabot-proposed plugin and dependency versions) before the Codecov
step, and the Gradle daemon is still alive when the token is in the step's environment. zizmor's auditor persona flags it
(`secrets-outside-env`). Impact is limited to forged coverage uploads.

**Fix:** Upload from a separate job that downloads the Kover XML as an artifact.

<a id="sa-036"></a>
#### SA-036 — Verification and provenance gaps
**Severity:** Info · **OWASP:** A03:2025

- No `gradle/verification-metadata.xml` (Gradle dependency verification).
- `pluginManagement` lists `gradlePluginPortal()` before `mavenCentral()` with no content filter; the `com.pambrose.*`
  plugin ids are not registered on the Portal, which only proxies Central for them.
- Node, Yarn, Binaryen and Kotlin/Native dependencies download over HTTPS without pinned checksums (yarn packages do
  carry sha512 integrity).
- Releases are built on a workstation with no build provenance attestation.

**Fix:** Decide whether dependency verification is worth its upkeep here; add an `exclusiveContent` filter routing
`com.pambrose*` plugins to Central.

---

## Checked and clean

Areas probed with no finding (beyond the notes in the coverage table):

- **core-utils:** `toObjectSecure` (allow-list checked before load, proxy interfaces, arrays of blocklisted classes,
  top-level `String`/`Class`/`ObjectStreamClass`, `TC_NULL`, JEP 290 filter merged with any JVM-wide filter); R3-002
  `maskUrlCredentials` cases; `randomId`/salts use `SecureRandom`; `ContentRoot`/`AbstractRepo.resolve` cannot change the
  host; `UrlSource` timeout validation; classpath-only resource readers; `withChecksum` documented as unkeyed.
- **json-utils:** nesting depth bounded at 400 by kotlinx 1.13.0 (100k-deep input rejected); number regexes linear on
  JVM, JS and Native; no polymorphic or class-discriminator settings; special floats off; lenient mode opt-in.
- **ktor-server-utils / jetty-utils / ktor-client-utils:** R3-011/R3-050 request-target handling and host validation;
  R3-012/013/014 servlet-bridge fixes; no response splitting (Ktor validates bridged header names/values); the bridge
  derives scheme, host and remote address from `request.local`, ignoring forwarded headers; TRACE strips
  `Authorization`/`Cookie`/`Forwarded`; `StatusOnlyErrorHandler` escapes the URI in HTML and JSON; ktor-client-utils
  builds no URLs and Ktor's `HttpRedirect` blocks HTTPS→HTTP and strips `Authorization` cross-host.
- **service-utils / prometheus-utils:** R3-015 status-only error pages hold on Jetty admin and metrics servers; no
  `Server`/`X-Powered-By`; no directory listing or default servlet; malicious `Host` rejected; Prometheus label values
  escaped; collector names/labels come from code, not requests; R3-016 startup rollback holds; gzip-bomb limit holds.
- **script-utils:** variable names fully matched against `[A-Za-z_][A-Za-z0-9_]*` plus reserved words; type and import
  text derived from `Class`/`KType`, never strings (R3-030 checks intact); values never spliced into source; R3-024
  engine-scope clearing in place; Java engine compiles in memory without Metaspace growth; Jython skips its cache dir and
  has no current-directory `sys.path` entry; "not a sandbox" warnings present in common/Java/Python docs.
- **email-utils / recaptcha-utils / redis-utils / exposed-utils / grpc-utils:** kotlinx.html escaping in the email
  builder; Resend API key never logged; reCAPTCHA fails closed and sends its secret only in the POST body; `rediss` uses
  `SslVerifyMode.FULL`; parameterized upserts; gRPC `ClientAuth.REQUIRE` with a trust path, hostname verification on, no
  trust-all fallback, no reflection service, grpc's default size/keepalive limits untouched.
- **Supply chain:** 186 Gradle-resolved and 169 Maven-resolved runtime coordinates, 993 graph packages and Jython's shaded
  libraries: 0 advisories; FreeMarker 2.3.35, Jackson 2.22.4 and OpenTelemetry 1.68.0 raises effective; signing guard
  covers every vanniktech 0.37.0 upload task and the 5.5.0 Central artifacts verify; wrapper jar and distribution
  checksums match the official 9.9.3 release; all 10 action SHAs match their tags; `persist-credentials: false` and
  `timeout-minutes` everywhere; no `pull_request_target`/`workflow_run`; no untrusted `${{ }}` in `run:`; `make zizmor`
  and `make actionlint` clean; yarn `ignoreScripts=true` and lockfile-mismatch `FAIL` intact; only the documented
  self-signed TLS fixtures are committed as keys (full history scanned).
