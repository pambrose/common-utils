/*
 *   Copyright © 2026 Paul Ambrose (pambrose@mac.com)
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */
@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction")

package com.pambrose.common.servlet

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import io.ktor.server.routing.route
import jakarta.servlet.http.HttpServlet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val logger = KotlinLogging.logger {}

/**
 * Mounts a Jakarta [HttpServlet] at the given [path] within a Ktor [Route].
 *
 * The servlet is initialized once via `init(ServletConfig)`, as a servlet container would. The config
 * is named after the servlet's class and has no init parameters. Its `ServletContext` supports
 * attributes and logging, and throws [UnsupportedOperationException] for container features such as
 * dynamic registration. Each incoming request is translated into a
 * [KtorServletRequest]/[KtorServletResponse] pair. The servlet's response headers, status code, and
 * body are then forwarded back through the Ktor response pipeline, with the character encoding the servlet
 * used included in the `Content-Type`. A body sent without a content type, or with one that does not parse (which
 * is logged as a warning naming the servlet, without the value), is labeled `application/octet-stream`; an empty body
 * without a content type gets no `Content-Type`.
 * `Content-Length` comes from the body actually sent, and the servlet's `Content-Length`, `Transfer-Encoding` and
 * `Upgrade` headers are dropped. A `1xx`, `204`, `205` or `304` response, which carries no content, is sent without
 * a body (whatever the servlet wrote is dropped), without a `Content-Length` (Ktor gives a `205` a
 * `Content-Length: 0`), and with a `Content-Type` only when the servlet set a valid one. Servlet processing runs on
 * [kotlinx.coroutines.Dispatchers.IO]. The servlet's `destroy()` is called when the application stops.
 *
 * Log lines name the servlet by the name in the config it keeps once initialized, or by its class when it keeps none.
 *
 * When the servlet throws (a [kotlinx.coroutines.CancellationException] included), or sets a header name or value that
 * HTTP does not allow (one holding CR or LF, for example, in any header or in the content type), the client gets a
 * `500` with an empty body and none of the servlet's headers, and the failure is logged at ERROR. A thrown exception
 * is logged with its stack trace; an invalid header is logged by name, without its value. Ktor's default handler would
 * have sent the exception's message, or the invalid value, as the body. Since the route answers these failures
 * itself, `StatusPages` exception handlers do not see them, though a status handler for `500` still applies. When the
 * call itself has been cancelled, its cancellation is rethrown instead, and so is a failure after the response has
 * been committed, which Ktor logs without sending anything more.
 *
 * @param path the URL path at which the servlet should be mounted
 * @param servlet the Jakarta servlet instance to handle requests
 */
fun Route.servlet(
  path: String,
  servlet: HttpServlet,
) = servlet(path, servlet, emptyMap())

/**
 * Mounts a Jakarta [HttpServlet] at the given [path] within a Ktor [Route], as [servlet] without attributes does, with
 * [contextAttributes] set in its `ServletContext` before it is initialized.
 *
 * Some servlets take their configuration that way. Dropwizard's `HealthCheckServlet` and `MetricsServlet`, for example,
 * read their registry from an attribute when they are constructed without one. Each mounted servlet has a context of
 * its own, so an attribute given to one is not seen by another.
 *
 * @param path the URL path at which the servlet should be mounted
 * @param servlet the Jakarta servlet instance to handle requests
 * @param contextAttributes the attributes of the servlet's context, by name
 */
fun Route.servlet(
  path: String,
  servlet: HttpServlet,
  contextAttributes: Map<String, Any>,
) {
  // init(ServletConfig) stores the config and then calls the no-arg init(); servlets such as
  // Dropwizard's HealthCheckServlet do their setup only in the former.
  val context = KtorServletContext()
  contextAttributes.forEach { (name, value) -> context.setAttribute(name, value) }
  servlet.init(KtorServletConfig(servlet.javaClass.name, context))
  val name = servlet.servletConfig?.servletName ?: servlet.javaClass.name
  // Mirror a container's lifecycle: destroy the servlet when this application stops. The event bus can outlive
  // the application (development-mode reloads), so ignore other applications and unsubscribe once done.
  val app = application
  lateinit var subscription: DisposableHandle
  subscription =
    app.monitor.subscribe(ApplicationStopped) { stopped ->
      if (stopped === app) {
        subscription.dispose()
        servlet.destroy()
      }
    }
  route(path) {
    handle {
      val request = KtorServletRequest(call.request, context)
      val response = KtorServletResponse()
      try {
        @Suppress("InjectDispatcher")
        withContext(Dispatchers.IO) { servlet.service(request, response) }
        call.respondServletResponse(response, name)
      } catch (e: CancellationException) {
        // withContext hands back a CancellationException the servlet threw without cancelling this call, so it is a
        // servlet failure like any other. ensureActive rethrows only when this call itself has been cancelled.
        currentCoroutineContext().ensureActive()
        call.respondServletFailure(name, e)
      } catch (e: Throwable) {
        call.respondServletFailure(name, e)
      }
    }
  }
}

// Answers a call whose servlet threw, or whose response could not be forwarded, with a 500 and no body. Left to Ktor,
// the failure would get a text/plain 500 holding the exception's message (handleFailure in DefaultEnginePipeline).
private suspend fun ApplicationCall.respondServletFailure(
  servletName: String,
  cause: Throwable,
) {
  // Once the response is committed, nothing more can be sent: Ktor's own handler then only logs the failure (at DEBUG
  // for a client that went away) and sends nothing (tryRespondError in DefaultEnginePipeline), so leave it to Ktor.
  if (response.isCommitted)
    throw cause
  logger.error(cause) { "Servlet $servletName failed on ${request.httpMethod.value} ${request.path()}" }
  respond(HttpStatusCode.InternalServerError)
}

// Sends the headers, status and body that the servlet named [servletName] left in [servletResponse].
private suspend fun ApplicationCall.respondServletResponse(
  servletResponse: KtorServletResponse,
  servletName: String,
) {
  val headers =
    servletResponse.getHeaderNames()
      // Ktor sets Content-Length from the body it sends and rejects the unsafe headers (Transfer-Encoding,
      // Upgrade), so the servlet's values would be sent twice or fail the call.
      .filterNot { it.equals(HttpHeaders.ContentLength, ignoreCase = true) || HttpHeaders.isUnsafe(it) }
      .flatMap { name -> servletResponse.getHeaders(name).map { value -> name to value } }
  // The servlet's own content type, or null when it set none or set one that does not parse. As in checkHeader, the
  // warning leaves out the value, which can hold request input, CR LF included.
  val declaredType =
    servletResponse.getContentType()?.let { type ->
      runCatching { ContentType.parse(type) }
        .onFailure { logger.warn { "Servlet $servletName set a content type that does not parse" } }
        .getOrNull()
    }
  // Every header is checked before any is set, so a failure leaves none of them on the 500 sent instead. Ktor would
  // reject the content type only once the response is committed, when it can no longer send anything at all.
  headers.forEach { (name, value) -> checkHeader(name, value) }
  if (declaredType != null)
    checkHeader(HttpHeaders.ContentType, declaredType.toString())
  headers.forEach { (name, value) -> response.headers.append(name, value) }
  val status = HttpStatusCode.fromValue(servletResponse.status)
  when {
    // RFC 9110 forbids content in these responses, and a Content-Length of 0 on a 304 would misstate the length of
    // the cached representation. Ktor sends no Content-Length for a NoContent with no length (but gives a 205
    // Content-Length: 0), so the body is dropped and the only Content-Type sent is one the servlet set.
    status.forbidsContent -> {
      respond(headersOnly(status, declaredType, contentLength = null))
    }

    // HttpServlet.doHead runs doGet, leaving the container to drop the body. Ktor sends whatever it is given, and
    // a body after a HEAD response corrupts the connection, so send only the headers GET would have sent.
    request.httpMethod == HttpMethod.Head -> {
      val bodySize = servletResponse.getBodySize()
      respond(headersOnly(status, servletResponse.bodyContentType(declaredType, bodySize), bodySize.toLong()))
    }

    else -> {
      val body = servletResponse.getBodyBytes()
      response.status(status)
      respondBytes(body, servletResponse.bodyContentType(declaredType, body.size))
    }
  }
}

// Fails when Ktor would reject the header [name] or its [value], as it does one holding a control character such as CR
// or LF. Ktor's own exception quotes the value, which can hold request input (a location passed to sendRedirect, for
// example), so the message names the header but leaves out the value. The failure is logged under the servlet's name.
private fun checkHeader(
  name: String,
  value: String,
) {
  check(runCatching { HttpHeaders.checkHeaderName(name) }.isSuccess) {
    "The servlet set a header name that HTTP does not allow"
  }
  check(runCatching { HttpHeaders.checkHeaderValue(value) }.isSuccess) {
    "The servlet set a value that HTTP does not allow for the $name header"
  }
}

// The statuses whose responses carry no content (RFC 9110 sections 15.2, 15.3.5, 15.3.6 and 15.4.5).
private val HttpStatusCode.forbidsContent: Boolean
  get() =
    value in 100..199 ||
      value == HttpStatusCode.NoContent.value ||
      value == HttpStatusCode.ResetContent.value ||
      value == HttpStatusCode.NotModified.value

// The content type of a body of [bodySize] bytes: the servlet's [declared] one, or application/octet-stream when the
// body is not empty or the servlet set a content type that does not parse. As from a servlet container, an empty body
// with no content type is sent without one, rather than with a fabricated application/octet-stream.
private fun KtorServletResponse.bodyContentType(
  declared: ContentType?,
  bodySize: Int,
): ContentType? = declared ?: ContentType.Application.OctetStream.takeIf { bodySize > 0 || getContentType() != null }

// A response of headers only, with Ktor adding no Content-Length when [contentLength] is null (except on a 205).
private fun headersOnly(
  status: HttpStatusCode,
  contentType: ContentType?,
  contentLength: Long?,
): OutgoingContent =
  object : OutgoingContent.NoContent() {
    override val status = status
    override val contentType = contentType
    override val contentLength = contentLength
  }
