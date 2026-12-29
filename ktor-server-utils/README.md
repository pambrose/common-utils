# Ktor Server Utils

Utilities for Ktor servers: response and redirect helpers, a Heroku HTTPS-redirect plugin, and a bridge
for mounting Jakarta servlets inside Ktor routes.

## Features

### Response Utilities

- **`respondWith`**: respond with text produced by a (possibly suspending) lambda
- **`redirectTo`**: redirect to a URL produced by a lambda
- **`uriPrefix`**: the `scheme://host:port` prefix of a request connection point

Each helper exists on both `ApplicationCall` and `RoutingContext`, so it works with or without `call.`.

### Heroku Integration

- **`HerokuHttpsRedirect`**: redirects plain-HTTP requests to HTTPS based on the `x-forwarded-proto`
  header that Heroku's router sets

### Servlet Bridge

- **`Route.servlet(path, servlet)`**: mounts a Jakarta `HttpServlet` inside a Ktor route, with an overload that takes
  the attributes of its `ServletContext`

## Usage Examples

### Response Utilities

`respondWith` defaults to `ContentType.Text.Html`, so escape any request data the block returns, or pass
`ContentType.Text.Plain`. The block may be suspending.

```kotlin
import com.pambrose.common.response.redirectTo
import com.pambrose.common.response.respondWith
import io.ktor.http.ContentType
import io.ktor.server.routing.get
import io.ktor.server.routing.routing

routing {
  get("/page") {
    call.respondWith { "<h1>Hello</h1>" }
  }

  get("/plain") {
    call.respondWith(ContentType.Text.Plain) { "hello" }
  }

  get("/data") {
    // The block can suspend
    call.respondWith(ContentType.Application.Json) { fetchJsonFromDatabase() }
  }

  get("/old-path") {
    call.redirectTo { "/new-path" }                      // 302
  }

  get("/moved") {
    call.redirectTo(permanent = true) { "/new-home" }    // 301
  }
}
```

The `RoutingContext` overloads let you drop the `call.` prefix inside a route handler:

```kotlin
get("/page") {
  respondWith { "<h1>Hello</h1>" }
}
```

### Request URI Prefix

```kotlin
import com.pambrose.common.response.respondWith
import com.pambrose.common.response.uriPrefix
import io.ktor.http.ContentType
import io.ktor.server.plugins.origin

get("/whoami") {
  // e.g. "https://example.com:443", as plain text, since the client chooses the host
  call.respondWith(ContentType.Text.Plain) { call.request.origin.uriPrefix }
}
```

The prefix of `call.request.origin` is client-supplied. Its host and port come from the `Host` header and, when Ktor's
`XForwardedHeaders` or `ForwardedHeaders` plugin is installed, its scheme, host and port come from the
`X-Forwarded-*` or `Forwarded` headers the client sends. Don't use it to build absolute links that leave the request,
such as those in emails: take the application's public URL from configuration instead.

### Heroku HTTPS Redirect

The plugin inspects the `x-forwarded-proto` header. When it is `http`, the request is redirected to HTTPS
unless an exclusion predicate matches. The redirect goes to the configured `host`, or to the request's own
host when `host` is not set, and keeps the path and query string exactly as the client sent them (order, case and
encoding), so signed URLs survive the redirect.

Always set `host`. Without it, the redirect goes to the request's host, `call.request.origin.serverHost`, which the
client chooses: the `Host` header or, when Ktor's `XForwardedHeaders` or `ForwardedHeaders` plugin is installed (as
apps behind a proxy often do, for the scheme and the client's address), the `X-Forwarded-Host` (or
`X-Forwarded-Server`) or `Forwarded: host=` value. A router that routes on `Host`, such as Heroku's, does not check
those headers, so with `XForwardedHeaders` installed, `GET /login` with `X-Forwarded-Host: evil.example` is
redirected to `https://evil.example/login`, a 301 that a shared cache can then serve to other clients. Without the
plugins, a client that reaches the application directly can send `Host: evil.example` instead.

An application that serves several domains, and so cannot set `host`, should list them in `allowedHosts`. A request
whose host (compared case-insensitively, ignoring a trailing dot) is not listed then gets `400 Bad Request`, and one
that is listed is redirected to its own host. `allowedHosts` is ignored when `host` is set.

`host` must be an ASCII host name (punycode for an internationalized one), an IPv4 address or a bracketed IPv6
literal, with no scheme, userinfo or path, and so must each `allowedHosts` entry, which takes no port either; anything
else makes `install` throw `IllegalArgumentException`. Set the port with `sslPort`. A `:port` (1 to 65535) appended
to `host`, such as `myapp.example.com:8443`, is still accepted for compatibility and is used as given, so leave
`sslPort` at its default in that case. Instead of a redirect, a request gets `400 Bad Request` when:

- its request target is neither origin-form (`/path?query`) nor an absolute-form `http://` or `https://` URI. Only
  the path and query of an absolute-form target are kept, so `GET http://anyhost/hello?b=2&a=1` redirects to
  `https://<host>/hello?b=2&a=1`, while targets such as `@evil.example/phish` or `.evil.example/phish`, which would
  otherwise become part of the redirect's host, are refused.
- `host` is not set and the request's host is not a valid host name or IP literal, or is not in `allowedHosts`
  when that is not empty.

```kotlin
import com.pambrose.common.features.HerokuHttpsRedirect
import io.ktor.server.application.install

install(HerokuHttpsRedirect) {
  host = "myapp.herokuapp.com" // recommended: without it, the client chooses the redirect host
  // or, for an app that serves several domains, in place of host:
  // allowedHosts = listOf("myapp.herokuapp.com", "www.myapp.example")
  sslPort = 443              // defaults to the HTTPS default port
  permanentRedirect = true   // the default: 301; set false for a 302

  // Exclusions match the request path, not the query string
  excludePrefix("/health")
  excludePrefix("/.well-known")
  excludeSuffix(".txt")
  exclude { call -> call.request.headers.contains("X-Skip-Redirect") }
}
```

Configuration properties are `host`, `allowedHosts`, `sslPort`, `permanentRedirect` and `excludePredicates`; the
three `exclude*` helpers append to that predicate list.

`excludePrefix` and `excludeSuffix` match the path the redirect would keep, so an absolute-form request is excluded
exactly when its origin-form equivalent is: `GET http://myapp.example.com/health` matches `excludePrefix("/health")`.
A predicate passed to `exclude` gets the call as the engine built it, and on Ktor CIO `call.request.path()` of an
absolute-form request still holds the scheme and authority (`http://myapp.example.com/health`).

### Mounting a Servlet

`Route.servlet` initializes the servlet once through `init(ServletConfig)`, the way a container does, then
translates each Ktor request into an internal `HttpServletRequest`/`HttpServletResponse` pair. Servlet processing runs
on `Dispatchers.IO`, and the servlet's status, headers and body are forwarded back through the Ktor pipeline.
The servlet's `destroy()` is called when the application stops.

- **Initialization:** the `ServletConfig` is named after the servlet's class and has no init parameters, so
  servlets that do their setup in `init(ServletConfig)` rather than the no-arg `init()` work. Its
  `ServletContext` supports attributes and logging and reports no init parameters, resources or dispatchers;
  container features such as dynamic registration and sessions throw `UnsupportedOperationException`.
- **Context attributes:** each mounted servlet has a `ServletContext` of its own. The overload with
  `contextAttributes` sets attributes in it before the servlet is initialized, for servlets that take their
  configuration that way, as Dropwizard's `MetricsServlet()` does.
- **Supported:** `sendError` and `sendRedirect`, so an unsupported HTTP method gets `405` from `HttpServlet`'s
  defaults. Also request attributes, and `getPathInfo()`, which is always `null`.
- **Committed responses:** as Servlet 6.1 defines, `flushBuffer`, `sendError` and `sendRedirect` commit the
  response. After that, `sendError`, `sendRedirect`, `resetBuffer` and `reset` throw `IllegalStateException`, and
  the status, header, content type and character encoding setters have no effect. The body written after
  `flushBuffer` is still sent.
- **HEAD, TRACE and `getLastModified`:** HEAD runs `doGet` (Servlet 6.1's default) and is answered with the
  headers and `Content-Length` GET would send, but no body. TRACE and servlets that override `getLastModified`
  (`If-Modified-Since`, `Last-Modified`) work through `HttpServlet`'s defaults.
- **Spec-defined helpers:** on the response, `set`/`addDateHeader`, `set`/`addIntHeader`, `flushBuffer`,
  `resetBuffer`, `reset` (which also clears the character encoding and whether `getWriter()` or `getOutputStream()`
  was called, so either may be used next; a writer obtained before it still writes to the body, in its own charset),
  a `null` header name (ignored by every header setter), and `null` values
  for `setHeader`, `addHeader`, `setContentType` (which clears the character encoding too, unless `getWriter()` has
  been called) and `setCharacterEncoding`. `setContentLength` is accepted and ignored, like a `Content-Length` header.
  On the request, `getCookies`, `getDateHeader`, `getIntHeader`, `getRequestURL`, `isSecure`, `getCharacterEncoding`,
  `getContentLength`, `getDispatcherType` (`REQUEST`) and `getServletContext`. `getCookies` skips a cookie whose
  name the servlet API's `Cookie` rejects (one holding a separator such as `/`, `@` or `,`).
- **Request bodies are not available:** `getInputStream`, `getReader` and `getParts` throw
  `UnsupportedOperationException`, and `getParameter` sees only the query string, not form bodies.
- **Content type and character encoding:** a charset set through `setContentType` or `setCharacterEncoding` is
  used for the body and included in the `Content-Type`, as a servlet container reports it. It can't change after
  `getWriter()`. A `Content-Type` header set with `setHeader` or `addHeader` is the content type, as in a
  container: it sets the charset, `getHeader` returns `getContentType()`, and `getHeaderNames()` does not list it.
  A body sent without a content type, or with one that does not parse, is labeled `application/octet-stream`; a
  warning naming the servlet is logged, without the value, which can hold request input. An empty body without a
  content type, such as a redirect's, gets no `Content-Type`.
- **Headers:** every value of a multi-valued header is forwarded. The servlet's `Content-Length`,
  `Transfer-Encoding` and `Upgrade` headers are dropped: Ktor sets `Content-Length` from the body it sends and
  rejects the other two.
- **Responses without content:** a `1xx`, `204`, `205` or `304` response is sent without a body (anything the
  servlet wrote is dropped) and without a `Content-Length` (Ktor gives a `205` `Content-Length: 0`), and it carries a
  `Content-Type` only when the servlet set a valid one. A `304` from `HttpServlet`'s `If-Modified-Since` handling
  therefore leaves a cached response's `Content-Type` alone.
- **Parameters:** parameter names are case-insensitive, which is Ktor's behavior, unlike a servlet container.

```kotlin
import com.pambrose.common.servlet.servlet
import io.ktor.server.routing.routing

routing {
  servlet("/metrics", MetricsServlet(registry))
  // Or through the servlet's context:
  servlet("/more-metrics", MetricsServlet(), mapOf(MetricsServlet.METRICS_REGISTRY to registry))
}
```

The Jakarta Servlet API is a `compileOnlyApi` dependency, so add it yourself when you use this bridge:

```kotlin
dependencies {
  implementation("jakarta.servlet:jakarta.servlet-api:6.1.0")
}
```

## API Reference

### Response Utilities

- `suspend fun ApplicationCall.respondWith(contentType: ContentType = ContentType.Text.Html, block: suspend () -> String)`
- `suspend fun ApplicationCall.redirectTo(permanent: Boolean = false, block: suspend () -> String)`
- `suspend fun RoutingContext.respondWith(contentType: ContentType = ContentType.Text.Html, block: suspend () -> String)`
- `suspend fun RoutingContext.redirectTo(permanent: Boolean = false, block: suspend () -> String)`
- `val RequestConnectionPoint.uriPrefix: String`

### Heroku

- `class HerokuHttpsRedirect` — properties `host` (nullable), `allowedHosts`, `redirectPort`, `permanent`,
  `excludePredicates`
- `HerokuHttpsRedirect.Configuration` — `host` (default `null`), `allowedHosts` (default empty), `sslPort`
  (default 443), `permanentRedirect` (default `true`), `excludePredicates`, `excludePrefix(pathPrefix)`,
  `excludeSuffix(pathSuffix)`, `exclude(predicate)`
- `typealias CallPredicate = (ApplicationCall) -> Boolean`

### Servlet Bridge

- `fun Route.servlet(path: String, servlet: HttpServlet)`
- `fun Route.servlet(path: String, servlet: HttpServlet, contextAttributes: Map<String, Any>)`

## Dependencies

This module depends on:

- Kotlin Standard Library
- kotlin-logging (`implementation`), and `slf4j-api`, which it needs, at runtime
- Ktor Server Core
- Jakarta Servlet API (`compileOnlyApi` — supply it yourself if you use `Route.servlet`)

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/ktor-server-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/ktor-server-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:ktor-server-utils:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>ktor-server-utils</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Notes

- `HerokuHttpsRedirect` relies on `x-forwarded-proto`; behind a proxy that does not set it, no redirect
  occurs
- Exclude health and metrics endpoints from the redirect so probes are not bounced
- `HerokuHttpsRedirect` logs each redirect and each `400` at DEBUG, and each request it lets through at TRACE. The
  logs name the request's path, never its query string, which can carry tokens such as those in password-reset or
  signed links
- No server engine is pulled in — add the Ktor engine you want (CIO, Netty, …) yourself

## License

Licensed under the Apache License, Version 2.0.
