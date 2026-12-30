# reCAPTCHA Utils

Google reCAPTCHA support for Ktor servers: a configuration interface, server-side token verification against
Google's siteverify endpoint, and kotlinx.html helpers that load the reCAPTCHA script and render the widget.

The verification and HTML helpers are members of the `RecaptchaService` object, so bring it into scope with
`with(RecaptchaService) { ... }` at the call site.

## Supported reCAPTCHA Versions

- **reCAPTCHA v2 "I'm not a robot" checkbox**: fully supported. `loadRecaptchaScript` and `recaptchaWidget` render
  it, and `validateRecaptcha` verifies the token it submits. An invisible v2 widget's token verifies the same way,
  but the helpers do not render one
- **reCAPTCHA v3**: verification only. The widget helpers do not render v3; your page runs `grecaptcha.execute`
  itself and submits the token in a `g-recaptcha-response` form field. Google reports a valid v3 token as a
  success whatever its score, so configure `recaptchaMinScore` and `recaptchaExpectedAction`
  (see [Response Checks](#response-checks))
- **reCAPTCHA Enterprise**: not supported. Its assessments use a different API

## Features

### Configuration

- **`RecaptchaConfig`**: supplies `isRecaptchaEnabled`, `recaptchaSiteKey` and `recaptchaSecretKey`, plus the
  optional response checks `recaptchaExpectedHostnames`, `recaptchaMinScore` and `recaptchaExpectedAction`
- **`checkRecaptchaConfig(config)`**: reports, and logs, an enabled but misconfigured reCAPTCHA, for a startup check

### Verification

- **`validateRecaptcha(config, params)`**: verifies the submitted token and the configured response checks,
  responding `400` itself when either fails

### HTML Helpers

- **`loadRecaptchaScript(config)`**: adds Google's `api.js` to the `<head>`
- **`recaptchaWidget(config)`**: renders the `g-recaptcha` widget `<div>`

### Lifecycle

- **`close()`**: releases the long-lived `HttpClient` that the first verification builds

## Usage Examples

### Configuration

```kotlin
import com.pambrose.common.recaptcha.RecaptchaConfig

object AppConfig : RecaptchaConfig {
  override val isRecaptchaEnabled = System.getenv("RECAPTCHA_ENABLED").toBoolean()
  override val recaptchaSiteKey: String? = System.getenv("RECAPTCHA_SITE_KEY")
  override val recaptchaSecretKey: String? = System.getenv("RECAPTCHA_SECRET_KEY")
}
```

All three helpers share one "fully configured" gate: reCAPTCHA must be enabled **and** both keys must be
present and non-blank. Requiring both keys keeps rendering and validation in lockstep, so a widget is never
shown whose response cannot actually be verified server-side.

| `isRecaptchaEnabled` | Site key         | Secret key       | Script and widget | Verification                                |
|----------------------|------------------|------------------|-------------------|---------------------------------------------|
| `false`              | any              | any              | not rendered      | skipped; the request passes                 |
| `true`               | missing or blank | any              | not rendered      | skipped; the request passes, warning logged |
| `true`               | present          | missing or blank | not rendered      | skipped; the request passes, warning logged |
| `true`               | present          | present          | rendered          | performed                                   |

Enabled with a key missing is a configuration mistake that leaves no bot protection at all, so it does not pass
silently: a warning is logged the first time the gate sees it. The flag behind that warning is process-wide, so
the message appears once no matter how many requests pass through.

The gate first sees the config when one of the helpers is called, that is when a page first renders the widget or
a form is first submitted, which can be long after the application started. To see the warning in the startup
log, or to refuse to start, check the config when the application starts:

```kotlin
import com.pambrose.common.recaptcha.RecaptchaService
import io.ktor.server.application.Application

fun Application.module() {
  // Logs the enabled-but-misconfigured warning now, rather than on the first request
  val recaptchaReady = RecaptchaService.checkRecaptchaConfig(AppConfig)
  check(recaptchaReady || !AppConfig.isRecaptchaEnabled) { "reCAPTCHA is enabled without both keys" }
}
```

`checkRecaptchaConfig` returns `true` only when reCAPTCHA is enabled with both keys. It logs the warning on every
call that finds a key missing, and the helpers then do not log it again.

### Response Checks

Google reports a token as valid whenever it was issued for your site key, so `success` alone does not say where
the token was solved or, for v3, how likely the user is to be a bot. Three optional `RecaptchaConfig` members
add those checks; each defaults to off.

```kotlin
object AppConfig : RecaptchaConfig {
  // ...the three members above, then:
  override val recaptchaExpectedHostnames = setOf("example.com", "www.example.com")
  override val recaptchaMinScore = 0.5                // v3 only
  override val recaptchaExpectedAction = "signup"    // v3 only
}
```

| Member                       | Default      | Rejects a token when                                                                 |
|------------------------------|--------------|--------------------------------------------------------------------------------------|
| `recaptchaExpectedHostnames` | `emptySet()` | its `hostname` is missing or not in the set (compared case-insensitively)            |
| `recaptchaMinScore`          | `null`       | its v3 `score` is missing or below the minimum (0.0 is likely a bot, 1.0 a human)    |
| `recaptchaExpectedAction`    | `null`       | its v3 `action` is missing or not exactly the expected one                           |

- **Hostname**: list every hostname the form is served from; a subdomain does not match its parent. Google requires
  this check when the key's "Domain/Package Name Validation" setting is turned off, because anyone can then use
  your public site key on their own page and submit the tokens solved there to your form. With that setting on,
  Google checks the domain itself
- **Score**: Google suggests starting at 0.5 and adjusting from the scores your traffic receives
- **Action**: use the action name your page passes to `grecaptcha.execute`, so a token minted for a harmless
  action cannot be spent on a sensitive one. A route that accepts several actions needs a config per action
- A configured check fails closed: a reply missing the field it checks is rejected, so a v2 token fails a score
  or action check

### Rendering the Widget

```kotlin
import com.pambrose.common.recaptcha.RecaptchaService
import io.ktor.server.html.respondHtml
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.postForm
import kotlinx.html.submitInput

get("/signup") {
  call.respondHtml {
    with(RecaptchaService) {
      head {
        loadRecaptchaScript(AppConfig)
      }
      body {
        postForm(action = "/signup") {
          recaptchaWidget(AppConfig)
          submitInput { value = "Sign up" }
        }
      }
    }
  }
}
```

`loadRecaptchaScript` emits `<script src="https://www.google.com/recaptcha/api.js" async defer>`, and
`recaptchaWidget` emits `<div class="g-recaptcha" data-sitekey="...">`. Neither emits anything at all when the
configuration is not fully configured, so the same templates work with reCAPTCHA switched off.

The example renders with `call.respondHtml`, which comes from `ktor-server-html-builder`. This module brings in
only `ktor-server-core` and kotlinx.html, so add that artifact yourself if you build pages that way; the two
helpers themselves are plain kotlinx.html extensions and work with `createHTML()` just as well.

### Validating a Submission

```kotlin
import com.pambrose.common.recaptcha.RecaptchaService
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText

post("/signup") {
  val params = call.receiveParameters()

  val passed = with(RecaptchaService) { validateRecaptcha(AppConfig, params) }
  if (!passed)
    return@post  // validateRecaptcha has already written the 400 response

  call.respondText("Signed up")
}
```

`validateRecaptcha` reads the `g-recaptcha-response` form parameter that the widget adds to the submission,
and returns `true` when verification succeeds or when reCAPTCHA is not fully configured. **When it returns
`false` it has already responded**, so the handler must not write a second response.

| Situation                                               | Response                                | Returns |
|---------------------------------------------------------|-----------------------------------------|---------|
| Not fully configured                                    | none                                    | `true`  |
| Token missing or blank                                  | `400` `reCAPTCHA verification required` | `false` |
| Google reports `success: false`                         | `400` `reCAPTCHA verification failed`   | `false` |
| Google reports success, but a configured check fails    | `400` `reCAPTCHA verification failed`   | `false` |
| Verification could not be completed                     | `400` `reCAPTCHA verification failed`   | `false` |
| Reply is not a 2xx, or its body is not a valid response | `400` `reCAPTCHA verification failed`   | `false` |
| `success: true` in a 2xx reply, every check passing     | none                                    | `true`  |

A call after `RecaptchaService.close()` is verified like any other: it builds a new client (see [Shutdown](#shutdown)).

The verification request is a form POST to `https://www.google.com/recaptcha/api/siteverify` carrying `secret`
and `response`, plus `remoteip` when one is available. That address comes from `call.request.origin.remoteAddress`
rather than `remoteHost`, because Google expects an IP and `remoteHost` can be a reverse-DNS hostname.

Each key and each response check is read from the config once per call, and the value that passed the gate is
the one used. A rejected check is logged at warn level with its reason.

Errors reaching or decoding Google's response are logged and treated as a failed verification. So is a reply
with a non-2xx status, even when its body would parse. There is one deliberate exception: a
`CancellationException` propagates instead. A client that disconnects mid-verification is a cancelled call, not
a bot, and swallowing it would break coroutine cancellation semantics.

A `RecaptchaService.close()` made elsewhere in the JVM (a second application, Ktor auto-reload) can land just as a
verification starts. Ktor then fails the request with a `CancellationException` of its own, although the caller
was not cancelled, so that one does not propagate. The verification is retried once with a new client instead,
and if `close()` interrupts the retry too, it is logged and treated as a failed verification. The caller's own
cancellation still propagates, even when the client was closed at the same moment.

### Shutdown

```kotlin
import com.pambrose.common.recaptcha.RecaptchaService
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped

fun Application.module() {
  monitor.subscribe(ApplicationStopped) {
    RecaptchaService.close()
  }
}
```

`close()` releases the underlying `HttpClient` and its connection and thread pools. The first verification builds
that client, not loading `RecaptchaService`: an application that never verifies a token, because reCAPTCHA is
disabled or it only renders forms, never starts one, and `close()` then has nothing to release. `ApplicationStopped`
also fires on Ktor auto-reload, for a second embedded application in the same JVM, and between `testApplication`s,
so a verification after `close()` builds a new client (and logs that at info level) rather than failing.

## API Reference

### `RecaptchaConfig`

- `val isRecaptchaEnabled: Boolean`
- `val recaptchaSiteKey: String?`
- `val recaptchaSecretKey: String?`
- `val recaptchaExpectedHostnames: Set<String>` — default `emptySet()`, no hostname check
- `val recaptchaMinScore: Double?` — default `null`, no score check
- `val recaptchaExpectedAction: String?` — default `null`, no action check

### `RecaptchaService`

- `object RecaptchaService : Closeable`
- `suspend fun RoutingContext.validateRecaptcha(config: RecaptchaConfig, params: Parameters): Boolean`
  — throws `CancellationException` if the surrounding coroutine is cancelled
- `fun HEAD.loadRecaptchaScript(config: RecaptchaConfig)`
- `fun FlowContent.recaptchaWidget(config: RecaptchaConfig)`
- `fun checkRecaptchaConfig(config: RecaptchaConfig): Boolean` — `true` when enabled with both keys; logs the
  enabled-but-misconfigured warning
- `override fun close()`

## Dependencies

This module depends on:

- Kotlin Standard Library
- core-utils
- Ktor Server Core
- Ktor Client (CIO engine, ContentNegotiation and kotlinx JSON serialization)
- `kotlinx-serialization-json-io` at runtime, at the version of the kotlinx JSON library
- kotlinx.html

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/recaptcha-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/recaptcha-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:recaptcha-utils:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>recaptcha-utils</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Notes

- No server engine is pulled in — add the Ktor engine you want (CIO, Netty, …) yourself
- The widget and the validator agree on the `g-recaptcha-response` parameter name; a hand-written form must
  submit the field the reCAPTCHA script populates
- Verification is an outbound HTTPS call to Google on every validated submission, so it is unsuitable for
  hermetic tests unless the endpoint is faked

## Security Considerations

⚠️ **A disabled or partly configured reCAPTCHA lets every request through.**

- `validateRecaptcha` returns `true` when reCAPTCHA is not fully configured. That is what makes local and test
  environments usable, but it means production must be verified as enabled *with both keys set*. The helpers log
  the enabled-but-misconfigured warning only when they first see the config, on the first rendered form or
  submission, so call `checkRecaptchaConfig` at startup to log it then, or to refuse to start
- If the key's "Domain/Package Name Validation" is off, set `recaptchaExpectedHostnames`: otherwise a token solved
  on any site that embeds your public site key passes
- A v3 token passes on `success` alone unless `recaptchaMinScore` and `recaptchaExpectedAction` are set
- Keep the secret key server-side only. The site key is public and appears in rendered HTML; the secret key is
  sent only in the server-to-server siteverify request
- reCAPTCHA is one signal, not an authorization check — keep your own rate limiting and validation in place

## Thread Safety

- `RecaptchaService` is a singleton `object` holding one `HttpClient`, built by the first verification and shared
  by all concurrent verifications
- The enabled-but-misconfigured warning is guarded by an `AtomicBoolean`, so concurrent requests log it once
- `close()` may be called more than once without throwing, and a verification it interrupts as it starts is retried
  once with a new client rather than cancelled

## License

Licensed under the Apache License, Version 2.0.
