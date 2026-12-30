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

package com.pambrose.common.service

import brave.Tracing
import com.pambrose.common.concurrent.GenericIdleService
import com.pambrose.common.concurrent.genericServiceListener
import com.pambrose.common.dsl.GuavaDsl.toStringElements
import com.pambrose.common.dsl.ZipkinDsl.tracing
import com.google.common.util.concurrent.MoreExecutors
import io.github.oshai.kotlinlogging.KotlinLogging
import zipkin2.Span
import zipkin2.reporter.AsyncReporter
import zipkin2.reporter.BytesMessageSender
import zipkin2.reporter.brave.ZipkinSpanHandler
import zipkin2.reporter.okhttp3.OkHttpSender
import java.net.URI
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.concurrent.atomics.AtomicReference

/**
 * A Guava [GenericIdleService] that manages a Zipkin span reporter lifecycle.
 *
 * Creates an [OkHttpSender] and [AsyncReporter] for sending trace spans to a Zipkin server,
 * and provides a factory method for creating [Tracing] instances bound to this reporter. Stopping the
 * service sends the spans still queued before closing the reporter.
 *
 * [toString], which the service logs at INFO each time it starts and stops, and the name of the thread that sends the
 * spans show only the collector URL's scheme, host, port and path. A collector that needs a key takes it in the URL,
 * usually in the query string, so the user info, query and fragment are left out, and a URL that cannot be parsed is
 * shown as `<unparseable URL>`.
 *
 * @property defaultServiceName The service name [newTracing] uses when none is given.
 */
class ZipkinReporterService internal constructor(
  url: String,
  val defaultServiceName: String,
  private val sender: BytesMessageSender,
  initBlock: ZipkinReporterService.() -> Unit = {},
) : GenericIdleService() {
  /**
   * Creates a reporter that sends spans to the Zipkin collector at [url].
   *
   * @param url The full URL of the Zipkin collector endpoint.
   * @param defaultServiceName The service name [newTracing] uses when none is given. Defaults to Brave's `"unknown"`.
   * @param initBlock An optional initialization block invoked after the service listener is registered.
   */
  constructor(
    url: String,
    defaultServiceName: String = "unknown",
    initBlock: ZipkinReporterService.() -> Unit = {},
  ) : this(url, defaultServiceName, OkHttpSender.create(url), initBlock)

  // Only the redacted form is kept; the sender has the full URL.
  private val shownUrl = redactedUrl(url)

  // The flusher thread holds a batch for up to the message timeout before sending it, and close() waits only its
  // close timeout (1 second by default) for that thread. A shorter message timeout lets the final batch go out
  // before close() gives up, without making shutdown any slower.
  private val reporter =
    AsyncReporter
      .builder(NamedSender(sender, shownUrl))
      .messageTimeout(MESSAGE_TIMEOUT_MILLIS, MILLISECONDS)
      .build()
  private val handler = ZipkinSpanHandler.create(::report)

  // The reporter starts its flusher thread with the first span, but close() waits for that thread to finish whether or
  // not it ever started: a service that reported nothing would spend the whole close timeout there, and log that it
  // timed out waiting for spans. Until a span arrives the reporter holds nothing to close, so shutDown() skips it.
  // Drop this once close() returns at once for a reporter that never started, which zipkin-reporter 3.5.3's doesn't.
  private val reporting = AtomicReference(Reporting.IDLE)

  init {
    addListener(genericServiceListener(logger), MoreExecutors.directExecutor())
    initBlock(this)
  }

  /**
   * Creates a new [Tracing] instance configured with the given service name and this reporter's span handler.
   *
   * @param serviceName The logical name of the service to associate with trace spans. Defaults to
   *   [defaultServiceName].
   * @return A configured [Tracing] instance ready for instrumenting application code.
   */
  fun newTracing(serviceName: String = defaultServiceName): Tracing =
    tracing {
      localServiceName(serviceName)
      addSpanHandler(handler)
    }

  override fun startUp() {
    // Empty
  }

  override fun shutDown() {
    sender.use {
      if (!reporting.compareAndSet(Reporting.IDLE, Reporting.STOPPED)) {
        // close() drops the spans still queued, so send them first. flush() already swallows send failures, and a
        // flush that throws anyway must not stop the reporter and sender from closing.
        val _ = runCatching { reporter.flush() }
        reporter.close()
      }
    }
  }

  // Passes a span to the reporter, unless the service stopped before the first one: the reporter is then still open,
  // and would start its thread for a sender that is closed. One that reported before it stopped drops spans itself.
  private fun report(span: Span) {
    if (reporting.compareAndExchange(Reporting.IDLE, Reporting.ACTIVE) != Reporting.STOPPED)
      reporter.report(span)
  }

  override fun toString() = toStringElements { add("url", shownUrl) }

  private enum class Reporting { IDLE, ACTIVE, STOPPED }

  // AsyncReporter names its thread after the sender, and OkHttpSender's toString() is the full URL, which a thread dump
  // or a log line with the thread's name would then show.
  private class NamedSender(
    sender: BytesMessageSender,
    private val name: String,
  ) : BytesMessageSender by sender {
    override fun toString() = name
  }

  private companion object {
    private val logger = KotlinLogging.logger {}

    private const val MESSAGE_TIMEOUT_MILLIS = 500L

    private const val UNPARSEABLE_URL = "<unparseable URL>"

    // The URL's scheme, host, port and path, without its user info, query or fragment, any of which can hold a
    // credential. It never throws: a URL with no scheme or host, or one java.net.URI rejects, becomes a placeholder
    // that quotes nothing from it. URI reports no host for an authority it cannot read as host[:port], such as a
    // Docker Compose service name with an underscore, which OkHttp accepts, so that authority is shown without its user
    // info instead. toASCIIString percent-encodes the non-ASCII characters URI allows in a path.
    private fun redactedUrl(url: String): String =
      runCatching {
        val uri = URI(url)
        val authority =
          if (uri.host != null)
            uri.host + if (uri.port == -1) "" else ":${uri.port}"
          else
            uri.rawAuthority?.substringAfterLast('@')
        if (uri.scheme == null || authority.isNullOrEmpty())
          UNPARSEABLE_URL
        else
          URI("${uri.scheme}://$authority${uri.rawPath.orEmpty()}").toASCIIString()
      }.getOrDefault(UNPARSEABLE_URL)
  }
}
