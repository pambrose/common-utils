# Core Utils

Foundational Kotlin extensions and utilities used by every other module in this repository: string,
number, collection and date helpers, atomics and delegates, plus JVM-only I/O, hashing, reflection and
content-source support.

**Multiplatform** — portable APIs live in `commonMain` and are published for JVM and JS (wasmJs and Native
artifacts only up to 6.0.0). JVM-bound APIs (hashing, URL codecs, serialization, classpath resources, reflection)
live in `jvmMain` and remain available to JVM consumers unchanged.

## Features

### commonMain

- **Strings**: quoting, bracketing, padding, path building, line search, URL credential masking for logs, and
  display obfuscation
- **Numbers**: `random()`, `length`
- **Collections**: `toCsv()`, `listPrint`, `ArrayUtils`
- **Dates**: parsing, formatting and age helpers built on `kotlinx-datetime`
- **Atomics**: `Atomic<T>`, `AtomicDelegates`, `AtomicBoolean.criticalSection`
- **Exceptions**: cancellation-aware `runCatching` variants

### jvmMain

- **Hashing**: MD5 and SHA-256 with salts, plus secure salt generation
- **I/O**: `Serializable` ↔ `ByteArray` with a hardened, allow-listed variant and checksums
- **Content sources**: read files from the local filesystem, GitHub, GitLab or a URL
- **Reflection**: `typeParameterCount`
- **Version metadata**: the `@Version` annotation and accessors
- **Misc**: host info, banners, properties loading, stdout capture, port waiting

## Usage Examples

### String Extensions

```kotlin
import com.pambrose.common.util.*

"hello".toDoubleQuoted()          // "\"hello\""
"\"hello\"".isDoubleQuoted()      // true
"[a]".isBracketed()               // true, defaults are '[' and ']'
"a".asBracketed('(', ')')         // "(a)"

"item".pluralize(3)               // "items"
"  ".nullIfBlank()                // null
"path".ensurePrefix("/")          // "/path"
"hello world".capitalizeFirstChar()

"42".isInt()                      // true
"3.14".isDouble()                 // true

pathOf("a", "b", "c")             // "a/b/c"
listOf("a", "b").toPath()

// Masks URL-authority credentials and password parameters before logging
"https://user:secret@host/db".maskUrlCredentials()                      // "https://*****:*****@host/db"
"jdbc:postgresql://db/app?user=app&password=secret".maskUrlCredentials() // "...?user=app&password=*****"

"a very long string".maxLength(10)
" [x] ".trimEnds()                // "x"
"order-1234".obfuscate()          // "*r*e*-*2*4": a display hint, not redaction
```

`obfuscate()` counts positions in code points, and `maxLength` drops a surrogate pair it would otherwise cut in half,
so neither splits an emoji; `maxLength` can therefore return one character fewer than asked. `maxLength` and
`trimEnds` throw `IllegalArgumentException` for a negative length, and `trimEnds` also throws when the trimmed string
is shorter than twice the length it removes.

`obfuscate()` keeps the string's length and, by default, every other character, so it is not a way to hide a
secret: a short password or token can be recovered or guessed from what it leaves. Keep secrets out of logs whole.

`maskUrlCredentials()` masks two forms of credentials, wherever they appear in the string, and scans it once, so it
takes time linear in its length:

- **Credentials in a URL authority** (`scheme://user:pass@host`), which become `*****:*****`. Only an `@` between
  `://` and the first `/`, `?`, `#`, whitespace, or the next `://` counts, so an `@` in a path, query or fragment is
  left alone, and every URL in the string is masked, even when only a comma or a quote separates them. Credentials
  must be percent-encoded as RFC 3986 requires; an unencoded `/`, `?` or `#` in a password ends the authority early.
- **A `password` query parameter or property** (since 6.0.0), the key in any case, directly after `?`, `&` or `;` and
  directly followed by `=`, as JDBC URLs carry it: `?password=s3cret`, `&password=s3cret` and SQL Server's
  `;password=s3cret` or `;password={s3;cret}` all become `password=*****`. A value after `?` or `&` ends at the next
  `&` or whitespace, and one after `;` at the next `;` or whitespace, or after the closing `}` of a braced value.
  A quote does not end a value, since lenient drivers accept one in a password, so in a quoted or JSON URL the mask
  runs on past the closing quote.

It is not a general secret scrubber. These are left unmasked, so mask them yourself before logging:

- Oracle's `jdbc:oracle:thin:scott/tiger@//db:1521/svc` and `…@db:1521:orcl` forms, which have no `://` before the
  credentials
- JSON-escaped (`https:\/\/user:pass@host`) and percent-encoded URLs or keys (`pass%77ord=`)
- other keys, such as `pwd`, `sslpassword`, `keyStorePassword`, access tokens and API keys
- a `password=` at the start of the string or after anything but `?`, `&` or `;` (such as libpq's
  `host=db password=s3cret`), and a key with spaces around its `=`
- the rest of a password after an unencoded space, an `&` in a query value or a `;` in an unbraced property value,
  any of which ends the value early
- secrets elsewhere, such as in headers or exception messages

`pathOf(...)` and `List<String>.toPath()` skip empty elements and strip a leading separator from every element
after the first, so they never produce doubled separators.

`toPattern` and `asRegex()` treat their receiver as a **glob**, not a regex: `*` matches any run of characters
other than line terminators (as `.*` does), `?` matches any one of them (as `.` does), and every regex metacharacter
(`\ ^ $ . | + ( ) [ ] { }`) is escaped so it matches itself. The result is anchored with `^` and `$`.

Matching takes `O(n * m)` steps for an n-character subject and an m-character glob, so a glob from user input cannot
cause catastrophic backtracking; writing `.*` for every `*` made `"********b"` take 14 s to fail against 60 `a`s.
A run of `*`s is written once, and each segment between two `*`s is matched where it first occurs, without coming
back to try a later one. On the JVM, Native and Wasm that is an atomic group. JavaScript's `RegExp` has none, so on
Kotlin/JS it is a lookahead and a back reference, and each such segment is also a capturing group there:
`"*a*b*c".asRegex().find("xaybzc")?.groupValues` is `[xaybzc, xa, yb]` on JS and `[xaybzc]` elsewhere. The cost still
grows with both lengths, so limit the length of an untrusted glob and of the text matched against it; on Kotlin/JS,
V8 also rejects a glob with around a thousand segments between `*`s.

```kotlin
"*.kt".toPattern                  // "^.*\.kt$"
"*test*".toPattern                // "^(?>.*?test).*$", and "^(?=(.*?test))\1.*$" on JS
"a+b".asRegex().matches("a+b")    // true — the '+' is literal
```

Line helpers work on both `String` and `List<String>`:

```kotlin
val text = "alpha\nbeta\ngamma"
text.firstLineNumberOf("beta".asRegex())
text.linesBetween("alpha".asRegex(), "gamma".asRegex())
text.withLineNumbers()
```

### Number Extensions

```kotlin
import com.pambrose.common.util.length
import com.pambrose.common.util.random

100.random()      // random Int in 0 until 100
1000L.random()
12345.length      // 5 — digit count
```

`Int.random()` and `Long.random()` (and the JVM's `MiscJavaFuncs.random()`) use `kotlin.random.Random` and
`java.util.Random`, which are **not cryptographically secure**. For tokens, IDs, salts or anything else that must not
be guessable, use `randomId()` or `newByteArraySalt()` on the JVM, which draw from `SecureRandom`.

### Collections

```kotlin
import com.pambrose.common.util.ListUtils.listPrint
import com.pambrose.common.util.toCsv

listOf("a", "b", "c").toCsv()   // "a, b, c"
listPrint(listOf(1, 2, 3))
```

`toCsv()` is a display helper, not a CSV encoder: elements are neither quoted nor escaped, so one containing a
comma, quote or newline will not round-trip through a CSV parser.

### Date Utilities

Built on `kotlinx-datetime`. Note that core-utils bundles **no IANA time-zone database**: only
`TimeZone.currentSystemDefault()` and UTC resolve everywhere. Named zones need the `@js-joda/timezone`
package on JS/wasm, so they are left to consumers.

```kotlin
// DateUtils is an object, so its members are imported one by one (a star import from an object does not compile)
import com.pambrose.common.util.DateUtils.age
import com.pambrose.common.util.DateUtils.instantNow
import com.pambrose.common.util.DateUtils.localDateNow
import com.pambrose.common.util.DateUtils.localDateTimeNow
import com.pambrose.common.util.DateUtils.parseToLocalDate
import com.pambrose.common.util.DateUtils.parseToLocalDateTime
import com.pambrose.common.util.DateUtils.toDashedYYYYMMDD
import com.pambrose.common.util.DateUtils.toFullDateString
import com.pambrose.common.util.DateUtils.toISO8601
import com.pambrose.common.util.DateUtils.toLogString
import com.pambrose.common.util.DateUtils.toMMDDYY
import kotlinx.datetime.TimeZone

// In UTC, so toISO8601()'s trailing Z and age(TimeZone.UTC) below describe it correctly
val now = localDateTimeNow(TimeZone.UTC)
val today = localDateNow()
val instant = instantNow()

"2026-09-07".parseToLocalDate()
"2026-09-07T14:30:00".parseToLocalDateTime()

now.toFullDateString()      // "Mon 09/07/26 14:30:00"
now.toISO8601()
now.toLogString()
today.toMMDDYY()
today.toDashedYYYYMMDD()

instant.age                 // Duration since that instant
now.age(TimeZone.UTC)
```

`toISO8601()` always emits seconds and drops any fractional-seconds component, so `2024-03-15T08:30` formats as
`"2024-03-15T08:30:00Z"`. The trailing `Z` labels the value as UTC; no zone conversion is performed.

### Atomics and Delegates

Atomics come from `kotlin.concurrent.atomics`, so use `load()` / `store()` rather than the Java
`get()` / `set()` names.

```kotlin
import com.pambrose.common.concurrent.Atomic
import com.pambrose.common.delegate.AtomicDelegates
import com.pambrose.common.util.AtomicUtils.criticalSection
import kotlin.concurrent.atomics.AtomicBoolean

// Property delegates
var counter: Int by AtomicDelegates.atomicInteger(0)
var flag: Boolean by AtomicDelegates.atomicBoolean(false)
var name: String by AtomicDelegates.nonNullableReference("initial")
var once: String? by AtomicDelegates.singleSetReference()

// Mutex-guarded value (setWithLock and withLock suspend, so call them from a coroutine)
val shared = Atomic("initial")
val current = shared.value
shared.setWithLock { "updated" }
val result = shared.withLock { length }   // the current value is the receiver

// Sets the flag to true while the block runs and restores its previous value afterward, so nested sections keep it
// set; it does not exclude other callers, and overlapping threads can clear it while another is still inside
val started = AtomicBoolean(false)
started.criticalSection { println("started is true while this runs") }
```

`atomicInteger` and `atomicLong` default to `0` and `0L`. `singleSetReference` allows exactly one assignment —
including an assignment of `null`, which still counts as set — and throws `IllegalStateException` on any later
one. Its `compareValue` parameter defaults to `initValue` and must equal it; a differing value could never match
and would leave the property permanently unsettable, so it is rejected with `IllegalArgumentException`.

The JVM-only `SingleAssignVar.singleAssign()` is deprecated since 5.0.0. It returns the same delegate as
`singleSetReference`, which works on every platform, so use `AtomicDelegates.singleSetReference()` instead.

### Exception Utilities

These preserve coroutine cancellation, which plain `runCatching` swallows.

```kotlin
import com.pambrose.common.util.onFailureOrRethrow
import com.pambrose.common.util.onFailureRethrowCancellation
import com.pambrose.common.util.runCatchingCancellable

runCatchingCancellable { riskyCall() }
  .onFailureRethrowCancellation { e -> logger.warn { "failed: ${e.message}" } }

// Handle one exception type, rethrow everything else
runCatchingCancellable { parse() }
  .onFailureOrRethrow<NumberFormatException, _> { e -> logger.warn { "bad number" } }
```

On the JVM, `runCatchingInterruptible` also rethrows `InterruptedException`. Use it around blocking calls: the JVM
clears a thread's interrupt flag when it throws that exception, so a `Result` that caught it would lose the
interruption.

```kotlin
import com.pambrose.common.util.runCatchingInterruptible

runCatchingInterruptible { latch.await(5, TimeUnit.SECONDS) }
  .onFailure { e -> logger.warn { "failed: ${e.message}" } }
```

### Hashing (JVM)

MD5 and SHA-256 with optional salts, for checksums, cache keys and other uses where no attacker chooses the input.
These are **not** password-hashing functions: a single fast digest, salted or not, is cheap to brute-force, so store
passwords with a dedicated password hash such as Argon2id, scrypt, bcrypt or PBKDF2. MD5 is also broken for
collision resistance.

```kotlin
import com.pambrose.common.util.md5
import com.pambrose.common.util.md5Of
import com.pambrose.common.util.newByteArraySalt
import com.pambrose.common.util.newStringSalt
import com.pambrose.common.util.sha256

val salt = newStringSalt()            // 16 chars by default
val byteSalt = newByteArraySalt(32)   // SecureRandom bytes

"report contents".sha256(salt)
"cache-key".md5(byteSalt)
md5Of("user-42", "page-7")            // the MD5 of "user-42|page-7"
```

`md5Of` joins its keys with `separator` (`|` by default) before hashing, so the join is ambiguous:
`md5Of("a|b", "c")` equals `md5Of("a", "b|c")`. Use it only for keys that cannot contain the separator.

### URL Encoding (JVM)

```kotlin
import com.pambrose.common.util.decode
import com.pambrose.common.util.encode

"hello world".encode()   // "hello+world"
"hello+world".decode()   // "hello world"
```

### Serialization and Checksums (JVM)

Writing is the same either way: `toByteArraySecure()` delegates to `toByteArray()` and exists only for source
compatibility. All of the hardening is on the read side. `toObjectSecure` deserializes only classes you
allow-list, which avoids the deserialization gadget risk that the deprecated `toObject()` carries.

The allow-list is required and must be non-empty, and it has to name every class in the stream, including
superclasses (an `Integer` also needs `Number`). Class names are checked before any class is loaded. A blocklist is
checked first and rejects `java.lang.Runtime`, `java.lang.Process` and `java.lang.ProcessBuilder`, plus anything under
`java.rmi.`, `javax.management.` or the Commons Collections `functors` packages, and arrays of any of them, even when
allow-listed. A dynamic proxy is read only when `java.lang.reflect.Proxy`, its invocation handler's class and every
interface it implements are allow-listed and none is blocklisted. Strings nested in an allow-listed object need no
entry, but a top-level `String` (or `Class` or `ObjectStreamClass`) result does: reading back a serialized `String`
takes `setOf(String::class.java)`. A JEP 290 `ObjectInputFilter` bounds the stream
as well — at most 20 levels of nesting, and no array length or object-reference count larger than the payload's
size in bytes — and is merged with any JVM-wide `jdk.serialFilter` rather than replacing it. The serialized input
itself is capped at 10 MB. Allow-list hash-based collections (`HashSet`, `HashMap`, `Hashtable`) sparingly for
untrusted input: nested sets cost hashing time that grows exponentially with depth, which the depth limit only
bounds.

```kotlin
import com.pambrose.common.util.*

val bytes = myValue.toByteArray()

// Hardened read; the allow-list argument is required
val restored = bytes.toObjectSecure(MyType::class.java, setOf(MyType::class.java))

// Corruption check: an unkeyed SHA-256 detects accidental damage, not tampering
val withSum = bytes.withChecksum()
val verified = withSum.verifyChecksum()
```

`toObjectSecure` throws `IllegalArgumentException` for an empty allow-list, `SecurityException` for an oversized
payload or a blocklisted or non-allow-listed class, `InvalidClassException` when the depth or array-length
limits are exceeded, and `ClassCastException` when the result is not an `expectedClass`, a serialized `null`
included.

### Content Sources (JVM)

A `ContentRoot` resolves a relative path against its location and returns a `ContentSource`, which exposes
`content`. Absolute file paths and full URLs (paths that start with a scheme such as `https://`) are used unchanged.
No containment is applied: `..` and absolute paths escape a `FileSystemSource`'s directory, and a repository reads any
full URL, `file:` URLs and internal hosts included, so validate paths that come from user input. Repository files take
the same optional timeouts and limits as `UrlSource` (`repo.file(path, readTimeout = ..., maxBytes = ...)`,
`GitHubFile(..., followRedirects = true)`). Java callers, who cannot call the forms taking Kotlin durations, pass
`java.time.Duration` timeouts and every limit to `UrlSource`, `GitHubFile`, `GitLabFile` and `repo.file(...)`:

```kotlin
import com.pambrose.common.util.FileSource
import com.pambrose.common.util.FileSystemSource
import com.pambrose.common.util.GitHubFile
import com.pambrose.common.util.GitHubRepo
import com.pambrose.common.util.OwnerType
import com.pambrose.common.util.UrlSource
import kotlin.time.Duration.Companion.seconds

// Local filesystem
val local = FileSystemSource("/var/data")
val text = local.file("config.json").content

// Direct sources
FileSource("/etc/hosts").content
UrlSource("https://example.com/data.json").content                     // fetched on every access
UrlSource("https://example.com/data.json", readTimeout = 5.seconds).content   // 10s connect, 30s read by default

// Bound what an untrusted server can make it read, and for how long
UrlSource(url, fetchTimeout = 15.seconds, maxBytes = 1_000_000).content
UrlSource("https://example.com/moved", followRedirects = true).content  // redirects are not followed by default

// GitHub
val repo = GitHubRepo(OwnerType.Organization, "pambrose", "common-utils")
val readme = GitHubFile(repo, branchName = "master", srcPath = "", fileName = "README.md")
println(readme.content)

// Repository paths are relative to the raw-content prefix and start with the branch name
val sameReadme = repo.file("master/README.md")
```

`UrlSource` applies its timeouts in whole milliseconds, as `URLConnection` requires: a positive timeout is rounded
up and capped at `Int.MAX_VALUE` milliseconds, and `Duration.INFINITE` or `Duration.ZERO` means no timeout. A
negative timeout or `maxBytes` throws `IllegalArgumentException` when the source is constructed.

- **Redirects** are not followed unless `followRedirects = true` (since 6.0.0; earlier releases followed them to any
  host). `content` throws a `java.net.ProtocolException` naming the 3xx status instead, rather than returning the
  redirect's own page, so a redirect cannot take a URL you validated to an internal host. With
  `followRedirects = true`, `HttpURLConnection` follows redirects that keep the protocol, except a `308`, and one it
  does not follow, between `http` and `https` or with the status 308, fails the same way. So does any other 3xx
  response, such as a `304` or one without a `Location`, which is not content.
- **`connectTimeout` and `readTimeout`** bound each connection attempt and each read, not the whole fetch: a server
  that sends a byte now and then keeps a fetch going indefinitely.
- **`fetchTimeout`** bounds the whole fetch (none by default). The fetch then runs on a daemon thread of its own: when
  the deadline passes, `content` throws `java.net.SocketTimeoutException` and the fetch is abandoned, its connection
  closed. Interrupting the caller abandons the fetch too, and `content` throws `java.io.InterruptedIOException`, with
  the caller's interrupt status still set. A fetch abandoned in the middle of a read stops when that read returns, so
  a `fetchTimeout` also caps `connectTimeout` and `readTimeout`, an infinite one included: no connection attempt or
  read waits longer than the whole fetch may take.
- **`maxBytes`** bounds the body (no limit by default): a larger body, or a `Content-Length` announcing one, makes
  `content` throw an `IOException` instead of reading it all into memory. An error status still throws what
  `HttpURLConnection` throws for it, such as `FileNotFoundException` for a 404.

The exceptions `UrlSource` throws itself name the URL without its user info, query or fragment; those
`HttpURLConnection` throws, such as the `IOException` for a 5xx status, can name the whole URL.

`GitLabRepo` / `GitLabFile` mirror the GitHub pair and read raw content from GitLab's `/-/raw/` path.
Every `ContentSource` reports `remote`, and repository sources resolve paths against the raw-content prefix
(`rawSourcePrefix`).

`GitHubRepo` uses `raw.githubusercontent.com` for `github.com`. For any other `domainName` (GitHub Enterprise
Server) it uses that host's `/raw/` path, the form served when subdomain isolation is disabled; a server with
subdomain isolation enabled serves raw content from `raw.HOSTNAME`, which this class does not detect. Where a host
answers a raw-content path with a redirect, pass `followRedirects = true` to its files.

### Version Metadata (JVM)

The annotation is named `Version`:

```kotlin
import com.pambrose.common.util.Version
import com.pambrose.common.util.Version.Companion.buildString
import com.pambrose.common.util.Version.Companion.version
import com.pambrose.common.util.Version.Companion.versionDesc

@Version(version = "2.2.6", releaseDate = "2026-09-07", buildTime = 1788739200000L)  // 2026-09-07T00:00:00Z
object MyApp

MyApp::class.version()          // "2.2.6", or "Unknown" if unannotated
MyApp::class.buildString()      // formatted build timestamp
MyApp::class.versionDesc()      // plain-text summary
MyApp::class.versionDesc(true)  // JSON summary
```

### Misc JVM Helpers

```kotlin
import com.pambrose.common.util.*
import kotlin.time.Duration.Companion.seconds

hostInfo.hostName
hostInfo.ipAddress

sleep(2.seconds)
randomId()
captureStdout { println("captured") }
MiscFuncs.waitForPortAvailable(port = 8080)   // true once the port is free

readProperties("app.properties", "override.properties")
ReadResources.readResourceFile("banner.txt")
println(getBanner("banner.txt"))              // found through the thread context classloader

throwable.stackTraceAsString
myList.typeParameterCount
```

`waitForPortAvailable` polls up to `maxAttempts` times (default 50), `delayMs` apart (default 200), and returns
`false` if the port is still in use. A port outside `0..65535` throws `IllegalArgumentException` rather than being
retried like a busy one.

`getBanner` and `ReadResources.readResourceFile` both take an optional `ClassLoader` that defaults to the thread
context classloader, falling back to core-utils' own; the `getBanner(filename, logger)` overload falls back to the
logger's classloader instead.

`readProperties` accepts a simple `key=value` subset of `.properties`: one pair per line, split on the first `=`,
with key and value trimmed. Blank lines, `#` and `!` comment lines, lines without `=` and lines with an empty key
are skipped; escapes, line continuations and `:` separators are not supported. Every file is read and parsed
before any property is set, so a missing file throws `IllegalStateException` and leaves the system properties
untouched. Later files override earlier ones.

`captureStdout` is not thread-safe: it replaces the process-wide `System.out` while the block runs, so output from
other threads is captured too and concurrent calls interfere with each other. Output is encoded and decoded as
UTF-8.

`typeParameterCount` counts the type parameters the runtime class itself declares. `Array<T>` reports 1, while
primitive arrays such as `IntArray` and non-generic classes report 0 — as does a non-generic subclass of a generic
class, such as `java.util.Properties`, which extends `Hashtable<Object, Object>`.

## API Reference

Grouped by file; see the KDoc for full signatures.

### commonMain

| Area        | Entry points                                                                        |
|-------------|-------------------------------------------------------------------------------------|
| Strings     | `StringExtensions.kt` — quoting, bracketing, paths, line search, masking            |
| Numbers     | `NumberExtensions.kt` — `random()`, `length`                                        |
| Collections | `ListUtils`, `ArrayUtils`, `Iterable.toCsv()`                                       |
| Dates       | `DateUtils`                                                                         |
| Atomics     | `Atomic<T>`, `AtomicDelegates`, `AtomicUtils.criticalSection`                       |
| Exceptions  | `runCatchingCancellable`, `onFailureRethrowCancellation`, `onFailureOrRethrow`      |
| Misc        | `simpleClassName`, `isNull()`, `isNotNull()`, `lpad`, `rpad`, `capitalizeFirstChar` |

### jvmMain

| Area       | Entry points                                                                                                                                                                                                               |
|------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Hashing    | `md5`, `sha256`, `newStringSalt`, `newByteArraySalt`, `md5Of`                                                                                                                                                              |
| Encoding   | `encode()`, `decode()`                                                                                                                                                                                                     |
| I/O        | `toByteArray`, `toByteArraySecure` (an alias for it), `toObjectSecure`, `withChecksum`, `verifyChecksum`, and the deprecated `toObject`                                                                                    |
| Content    | `ContentRoot`, `ContentSource`, `FileSystemSource`, `GitHubRepo`, `GitLabRepo`, `GitHubFile`, `GitLabFile`, `UrlSource`, `FileSource`, `OwnerType`                                                                         |
| Version    | `@Version`, `version()`, `buildString()`, `buildDateTime()`, `versionDesc()`                                                                                                                                               |
| Durations  | `timeUnitToDuration`, `Duration.format`                                                                                                                                                                                    |
| Exceptions | `runCatchingInterruptible`                                                                                                                                                                                                 |
| Misc       | `hostInfo`, `sleep`, `randomId`, `repeatWithSleep`, `captureStdout`, `waitForPortAvailable`, `readProperties`, `ReadResources`, `getBanner`, `stackTraceAsString`, `typeParameterCount`, and the deprecated `singleAssign` |

## Dependencies

This module depends on:

- Kotlin Standard Library
- Kotlinx Coroutines
- Kotlinx DateTime
- On the JVM only: kotlin-reflect and kotlin-logging (both `api`), Kotlinx Serialization JSON (internally), and
  `slf4j-api` (at runtime), which kotlin-logging needs. To see what the module logs, add an SLF4J provider such as
  Logback to your application

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/core-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/core-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:core-utils:LATEST_VERSION")
}
```

### Maven

Maven consumers must depend on the `-jvm` artifact, since this is a multiplatform module:

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>core-utils-jvm</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Security Notes

- `md5`, `sha256` and `md5Of` are general-purpose digests, not password hashes, and MD5 is broken for collision
  resistance. `md5Of`'s join is ambiguous (`md5Of("a|b", "c") == md5Of("a", "b|c")`).
- `Int.random()`, `Long.random()` and `MiscJavaFuncs.random()` are not cryptographically secure; use `randomId()` or
  `newByteArraySalt()`, which use `SecureRandom`, for tokens, IDs and salts.
- `toObject` is deprecated; use `toObjectSecure` and keep its allow-list to exactly the classes you
  expect. Java deserialization of untrusted bytes is a known remote-code-execution vector.
- `maskUrlCredentials()` masks credentials in a URL authority (`scheme://user:pass@host`) and `password` query
  parameters and `;`-separated properties. It is not a general secret scrubber: the Oracle `user/pass@host` form,
  JSON-escaped and percent-encoded URLs, and other keys such as `pwd`, tokens and API keys pass through unmasked (see
  [String Extensions](#string-extensions)).
- `obfuscate()` is a display hint, not redaction: by default it keeps half of a string's characters.
- `UrlSource` (and the repository sources built on it) reads whatever URL it is given, `file:` and internal hosts
  included, so validate a URL that comes from user input. Since 6.0.0 it does not follow redirects unless asked to,
  so a redirect cannot take a validated URL somewhere else; `maxBytes` and `fetchTimeout` bound what a hostile server
  can make it read and how long it can hold the caller (see [Content Sources](#content-sources-jvm)).

## License

Licensed under the Apache License, Version 2.0.
