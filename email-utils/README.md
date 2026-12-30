# Email Utils

Helpers for sending email through the [Resend](https://resend.com) API: a value-class address type with a
pragmatic validator, an HTML body builder with an embedded stylesheet, and models for Resend's webhook payloads.

## Features

### Email Addresses

- **`Email`**: a `@Serializable` `@JvmInline value class` wrapping an address string
- **`String.toResendEmail()`**: normalizes a string into an `Email` by lowercasing and trimming it
- **`Parameters.getEmail(name)`**: reads a normalized, but not validated, `Email` out of Ktor form parameters
- **`EMPTY_EMAIL` / `UNKNOWN_EMAIL`**: sentinels for an unset and an unknown address

### Validation

- **`String.isValidEmail()` / `String.isNotValidEmail()`**: a pragmatic, permissive address check
- **`Email.isBlank()` / `isNotBlank()`**: whether the wrapped string is blank
- **`Email.isBlankOrEmpty()` / `isNotBlankOrEmpty()`**: aliases of the two above, since blankness already
  covers the empty case
- **`Email.isNotValidEmail()`**: applies the same validator to the wrapped string

### HTML Email Bodies

- **`EmailUtils.email(cssFilename) { }`**: builds a complete HTML document with an embedded stylesheet

### Sending

- **`ResendService(envResendApiKey)`**: a service bound to one Resend API key
- **`sendEmail(from, to, cc, bcc, subject, html)`**: sends an email through the Resend API

### Webhook Payloads

- **`ResendWebhookMsg.verifyAndDecode(rawBody, headers, secret)`**: checks Resend's webhook signature, then decodes
- **`ResendWebhookMsg`**: the webhook envelope, with a preconfigured `json` and an unverified `decode(body)`
- **`Data`**: the event payload — ids, sender, recipients, headers, tags, and optional bounce/click details
- **`Bounce` / `Click` / `Header`**: the nested event models

## Usage Examples

### Email Addresses

`Email` wraps a single string, so it costs nothing at runtime while keeping addresses from being confused with
other strings. `toString()` returns the wrapped value.

```kotlin
import com.pambrose.common.email.Email.Companion.EMPTY_EMAIL
import com.pambrose.common.email.Email.Companion.getEmail
import com.pambrose.common.email.Email.Companion.toResendEmail

// Normalization lowercases and trims, so the same address from two sources compares equal
val typed = "  User@Example.COM ".toResendEmail()   // Email("user@example.com")

// Reading from a Ktor form submission, normalized the same way
val params = call.receiveParameters()
val sender = params.getEmail("email")

// An absent parameter — or one whose value is blank — yields EMPTY_EMAIL
if (sender == EMPTY_EMAIL) error("no address supplied")

// Otherwise the value is whatever the client sent, so validate it before mailing or storing it
if (sender.isNotValidEmail()) error("not a valid address")
```

`getEmail` lowercases and trims the value but does not validate it. `Email.isNotValidEmail()` applies the
`isValidEmail` check below, which accepts only a single bare address: it rejects line breaks, comma-separated
lists and display names (`Name <user@example.com>`), and blank values, so `EMPTY_EMAIL` fails it too.

### Validation

`isValidEmail` is a deliberately pragmatic check rather than a full RFC 5322 implementation.

| Accepted                                                | Rejected                                          |
|---------------------------------------------------------|---------------------------------------------------|
| letters, digits and `._%+-` in the local part           | quoted local parts                                |
| plus-addressing (`user+tag@example.com`)                | internationalized (Unicode) domains               |
| single-character domain labels (`user@x.io`)            | bracketed or IPv6 address literals                |
| long TLDs, 2–63 characters (`user@example.photography`) | whitespace anywhere in the address                |
| bare IPv4-literal domains (`user@192.168.1.1`)          | a missing local part or domain, and blank strings |

```kotlin
import com.pambrose.common.email.EmailUtils.isNotValidEmail
import com.pambrose.common.email.EmailUtils.isValidEmail

"first.last+filter@example.co.uk".isValidEmail()  // true
"spaces in@email.com".isNotValidEmail()           // true
```

### Building an HTML Body

`email` returns a complete HTML document: a `<head>` holding the stylesheet inlined in a `<style>` element and
`color-scheme` / `supported-color-schemes` meta tags pinned to `light`, followed by a `<body>` built from the
block. Inlining the CSS matters because mail clients do not fetch external stylesheets.

```kotlin
import com.pambrose.common.email.EmailUtils.email
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.p

val html =
  email {
    h1 { +"Welcome" }
    p { +"Thanks for signing up." }
    div(classes = "footer") {
      a(href = "https://example.com/unsubscribe") { +"Unsubscribe" }
    }
  }

// Or supply your own stylesheet from the classpath
val branded = email(cssFilename = "css/branded-email.css") { h1 { +"Welcome" } }
```

`cssFilename` is a classpath resource path, resolved through the thread context classloader. It defaults to
`css/email.css`, a small default stylesheet that ships in this module's own main resources — so the default
resolves for consumers of the published jar, not just within this project. A filename that resolves to nothing
throws `IllegalArgumentException` rather than producing a document with no styles.

### Sending Email

```kotlin
import com.pambrose.common.email.Email
import com.pambrose.common.email.EmailUtils.email
import com.pambrose.common.email.ResendService
import kotlinx.html.h1

val service = ResendService(System.getenv("RESEND_API_KEY"))

service.sendEmail(
  from = Email("noreply@example.com"),
  to = listOf(Email("first@example.com"), Email("second@example.com")),
  cc = listOf(Email("manager@example.com")),   // defaults to empty
  bcc = listOf(Email("audit@example.com")),    // defaults to empty
  subject = "Welcome",
  html = email { h1 { +"Welcome" } },
)
```

A successful send is logged at info level with the recipient counts and the Resend message id. When a 2xx reply holds no
id, the email may or may not have been sent: a proxy can replace Resend's reply, or answer without passing the request
on. `sendEmail` then returns normally, since sending it again could deliver it twice, and logs a warning that the email
may not have been sent. The addresses themselves are never logged, since they are personal data. A failure is thrown
and deliberately not logged here, so it is reported once — by the caller that catches it — instead of twice. Resend
rejecting the request (a non-2xx response) throws `ResendException`, and so does a redirect, which only a gateway in
front of Resend sends and which is not followed; a transport failure (DNS, connect or read timeout) throws a plain `RuntimeException` wrapping the `IOException`, so
catch both.

### Receiving Webhooks

Verify a webhook's signature before acting on it: anyone who knows the endpoint URL can post a forged
`email.bounced` to it. `verifyAndDecode` checks the Svix signature Resend sends (the `svix-id`, `svix-timestamp`
and `svix-signature` headers) against the webhook's signing secret, and decodes the body only once it verifies.

```kotlin
import com.pambrose.common.webhook.ResendWebhookMsg
import com.resend.core.exception.ResendException
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import kotlinx.serialization.SerializationException

// The signing secret (whsec_...) from the webhook's page in the Resend dashboard, not the API key
val signingSecret: String = System.getenv("RESEND_WEBHOOK_SECRET")

post("/webhooks/resend") {
  val msg =
    try {
      ResendWebhookMsg.verifyAndDecode(call.receiveText(), call.request.headers, signingSecret)
    } catch (e: ResendException) {
      // Not from Resend, altered, or older than five minutes: act on nothing
      call.respond(HttpStatusCode.Unauthorized)
      return@post
    } catch (e: SerializationException) {
      // A genuine delivery of an event these models do not cover (not email.*)
      call.respond(HttpStatusCode.NoContent)
      return@post
    }

  // A delivery already handled: a replay, or Resend resending it
  val deliveryId = call.request.headers["svix-id"]!!
  if (!firstDelivery(deliveryId)) {
    call.respond(HttpStatusCode.NoContent)
    return@post
  }

  when (msg.type) {
    "email.bounced" -> msg.data.bounce?.let { logger.warn { "Bounced (${it.type}): ${it.message}" } }
    "email.clicked" -> msg.data.click?.let { logger.info { "Clicked ${it.link}" } }
    else -> logger.info { "${msg.type} for email ${msg.data.emailId}" }
  }
  call.respond(HttpStatusCode.NoContent)
}
```

`verifyAndDecode` hands the check to the Resend SDK's `Webhooks.verify`, which compares the HMAC-SHA256
signature in constant time and rejects a timestamp more than five minutes from this host's clock. Any failure,
including a missing header or a blank secret, throws `ResendException` and nothing is decoded. Header names are
matched case-insensitively; besides Ktor's `Headers` it takes a `Map<String, String>`, for other servers.

Pass the body exactly as received. The signature covers its bytes, so a body that was parsed and re-serialized
no longer verifies. `call.receiveText()` reads it as UTF-8 text when the request names no charset, as Resend's
`application/json` requests do.

**De-duplicate on `svix-id`.** The signature check alone does not stop a replay: a captured delivery verifies
again for as long as its timestamp is within the five-minute tolerance. Each delivery carries a unique `svix-id`,
which Resend keeps when it resends a delivery that failed, so record the ids you have handled and skip one already
recorded. `firstDelivery` above stands for that record, for example a Redis `SET <id> 1 NX EX 600` or a unique key
in your database. Keep each id for at least ten minutes, which covers a replay; to also skip a resend of a
delivery you handled but failed to acknowledge, keep it for as long as Resend retries, which is over a day.

Only `email.*` events decode. `Data.emailId` and `Data.from` are required, and other event families (such as
`contact.*` and `domain.*`) do not send them, so a verified delivery of one of those throws `SerializationException`
(a `MissingFieldException`), which the example acknowledges and ignores. A `ResendException` is thrown only by the
signature check, so the two failures stay distinct.

`decode(body)` decodes without verifying, for a body whose signature has already been checked, for example with
the Resend SDK as shown under [Security Considerations](#security-considerations). Both use the companion's
`json`, which ignores unknown keys, so an event carrying fields these models do not declare still decodes instead
of failing outright.

Don't let Ktor decode webhooks for you with `install(ContentNegotiation) { json(ResendWebhookMsg.json) }` and
`call.receive<ResendWebhookMsg>()`. That consumes the request body, so the raw text the signature check needs is
gone: a second receive throws `RequestAlreadyConsumedException` unless the `DoubleReceive` plugin is installed,
and the decoded object cannot be turned back into the exact bytes Resend signed.

The example uses Ktor's server routing. This module brings in only `ktor-http` (for `Parameters` and `Headers`), so
add the Ktor server artifacts yourself.

Every field that Resend documents as optional, or that only some event types carry, is nullable. Note the
mixed naming: the envelope and `Data` use snake_case on the wire (`created_at`, `email_id`, `broadcast_id`),
while `Bounce` and `Click` really do arrive in camelCase (`subType`, `ipAddress`, `userAgent`). The models
declare each `@SerialName` accordingly, so Kotlin-side property names stay uniformly camelCase.

## API Reference

### `Email`

- `@Serializable @JvmInline value class Email(val value: String)`
- `isBlank(): Boolean`, `isNotBlank(): Boolean`
- `isBlankOrEmpty(): Boolean`, `isNotBlankOrEmpty(): Boolean`
- `isNotValidEmail(): Boolean`
- `toString(): String` — the wrapped value

### `Email.Companion`

- `EMPTY_EMAIL: Email` — `Email("")`
- `UNKNOWN_EMAIL: Email` — `Email("Unknown")`
- `fun String.toResendEmail(): Email`
- `fun Parameters.getEmail(name: String): Email` — `EMPTY_EMAIL` when the parameter is absent

### `EmailUtils`

- `fun String.isValidEmail(): Boolean` — rejects addresses over 254 characters or with a local part over 64
- `fun String.isNotValidEmail(): Boolean`
- `fun email(cssFilename: String = "css/email.css", block: BODY.() -> Unit): String`

### `ResendService`

- `class ResendService(envResendApiKey: String)`
- `fun sendEmail(from: Email, to: List<Email>, cc: List<Email> = emptyList(), bcc: List<Email> = emptyList(), subject: String, html: String)`
  — throws `com.resend.core.exception.ResendException` if Resend rejects the request, or a `RuntimeException`
  wrapping an `IOException` if it cannot be delivered

### Webhook Models

- `data class ResendWebhookMsg(createdAt: String, data: Data, type: String)`
- `ResendWebhookMsg.json: Json` — configured with `ignoreUnknownKeys = true`
- `ResendWebhookMsg.verifyAndDecode(rawBody: String, headers: Headers, secret: String): ResendWebhookMsg` — throws
  `ResendException` if the signature does not verify, and `SerializationException` if a verified body is not an
  `email.*` payload
- `ResendWebhookMsg.verifyAndDecode(rawBody: String, headers: Map<String, String>, secret: String): ResendWebhookMsg`
  — the same, for headers in a map
- `ResendWebhookMsg.decode(body: String): ResendWebhookMsg` — does not verify the signature; throws
  `SerializationException` on an invalid payload
- `data class Data(createdAt, emailId, from, subject?, to?, headers?, bounce?, click?, tags?, broadcastId?, messageId?, templateId?)`
- `data class Bounce(message: String, subType: String? = null, type: String? = null)`
- `data class Click(ipAddress: String, link: String, linkTags: String? = null, timestamp: String, userAgent: String)`
- `data class Header(name: String, value: String)`

## Dependencies

This module depends on:

- Kotlin Standard Library
- core-utils
- Resend Java SDK (`com.resend:resend-java`), and the OkHttp client it uses
- kotlinx.html
- Ktor Http (for `Parameters` and `Headers`)
- kotlinx.serialization JSON

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/email-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/email-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:email-utils:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>email-utils</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Notes

- `isValidEmail` is a syntax check only — it says nothing about whether the mailbox exists or accepts mail
- Normalize addresses with `toResendEmail` before comparing or storing them; `Email` equality is exact string
  equality, so an untrimmed or mixed-case address will not match its normalized form
- `sendEmail` returns `Unit`; the Resend message id appears only in the info-level log line, or a warning in its place
  when Resend's reply holds none

## Security Considerations

⚠️ **Only `verifyAndDecode` checks Resend's signature; `decode` and the models do not.**

- A handler that acts on a webhook without verifying the Svix headers Resend sends (`svix-id`, `svix-timestamp`,
  `svix-signature`) will accept forged events from anyone who knows the endpoint URL. Receive webhooks with
  `verifyAndDecode`, or verify the signature yourself before calling `decode`
- A verified delivery can be replayed within the five-minute timestamp tolerance, and Resend resends a delivery
  that failed. Both carry an `svix-id` already seen, so record the ids handled and skip a repeat
- `Parameters.getEmail` returns the submitted value normalized but not validated. Check it with `isValidEmail`
  (or `Email.isNotValidEmail()`) before sending mail to it or storing it
- Recipient addresses are personal data: `sendEmail` logs counts and the message id instead. Keep that
  property in your own handlers, and avoid logging the contents of `Data.to` or `Click.ipAddress`

`verifyAndDecode` uses the Resend SDK's verification, which can also be called directly, for example to read
`type` before decoding. `Resend(apiKey).webhooks().verify(options)` checks the signature against your webhook's
signing secret (`whsec_...`) in constant time, rejects a timestamp more than five minutes off, and throws
`ResendException` on any failure. Pass it the raw request body, not a re-serialized one, and the three headers
under their lowercase names, which are the only ones it looks up:

```kotlin
import com.pambrose.common.webhook.ResendWebhookMsg
import com.resend.Resend
import com.resend.services.webhooks.model.VerifyWebhookOptions

val options =
  VerifyWebhookOptions.builder()
    .payload(rawBody)
    .addHeader("svix-id", svixId)
    .addHeader("svix-timestamp", svixTimestamp)
    .addHeader("svix-signature", svixSignature)
    .secret(signingSecret)
    .build()

Resend(apiKey).webhooks().verify(options) // throws ResendException unless the signature is valid
val msg = ResendWebhookMsg.decode(rawBody)
```

## Thread Safety

- `Email` is an immutable value class, and `EmailUtils` holds only a lazily compiled, immutable `Pattern`
- `ResendWebhookMsg.json` is a single immutable `Json` instance shared by every call to `decode`
- `verifyAndDecode` shares one Resend SDK `Webhooks` instance, whose `verify` keeps no state between calls and
  sends no request
- Each `ResendService` takes one Resend `Emails` service in its constructor and reuses it for every send. The
  HTTP client behind it is the Resend SDK's JVM-wide default, a single `OkHttpClient` that every `ResendService`
  (and any other `Resend` client created with just an API key) shares

## License

Licensed under the Apache License, Version 2.0.
