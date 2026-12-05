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

import com.pambrose.common.dsl.JettyDsl
import com.pambrose.common.dsl.JettyDsl.servletContextHandler
import jakarta.servlet.DispatcherType
import jakarta.servlet.Filter
import org.eclipse.jetty.ee11.servlet.FilterHolder
import org.eclipse.jetty.ee11.servlet.ServletContextHandler
import org.eclipse.jetty.server.HttpConnectionFactory
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import java.util.EnumSet

/**
 * Creates a Jetty [Server] with one connector on [port] of [host], whose root context (`/`) holds the servlets that
 * [servlets] adds, behind [filters].
 *
 * Every request the context receives, including one for a path no servlet serves, passes through [filters] in list
 * order before it reaches a servlet. They are mapped to every path for the `REQUEST` dispatch only, so the error page
 * of a request a filter rejects with `sendError` is not filtered again. Jetty initializes each filter when the server
 * starts, which fails if one of them fails to initialize, and destroys it when the server stops.
 *
 * The admin and metrics endpoints it serves are unauthenticated unless [filters] add authentication, so responses do
 * not reveal the Jetty version (no `Server` header, no "Powered by" footer on error pages), and an error page shows
 * only the status code, its reason phrase and the request URI: no stack trace, exception, cause or servlet name. The
 * error pages come from the status-only handler [JettyDsl.servletContextHandler] installs.
 */
internal fun jettyServer(
  host: String,
  port: Int,
  filters: List<Filter>,
  servlets: ServletContextHandler.() -> Unit,
): Server =
  JettyDsl.server(port, host) {
    connectors.single().getConnectionFactory(HttpConnectionFactory::class.java).httpConfiguration.sendServerVersion =
      false
    handler =
      servletContextHandler {
        contextPath = "/"
        filters.forEach { filter -> addFilter(FilterHolder(filter), "/*", EnumSet.of(DispatcherType.REQUEST)) }
        servlets()
      }
  }

/**
 * Starts the server, and stops it again when the start fails, rethrowing the failure.
 *
 * Jetty leaves running whatever did start before the failure, such as the filters initialized before one whose `init`
 * threw, and Guava never calls `shutDown()` after a failed `startUp()`, so without the stop those filters would never
 * be destroyed. Jetty itself closes the connector.
 */
internal fun Server.startOrStop() {
  try {
    start()
  } catch (e: Throwable) {
    runCatching { stop() }.exceptionOrNull()?.let(e::addSuppressed)
    throw e
  }
}

/** The port the connector of a [jettyServer] is listening on, which the OS chooses when it was given port 0. */
internal val Server.localPort: Int
  get() = connectors.filterIsInstance<ServerConnector>().single().localPort
