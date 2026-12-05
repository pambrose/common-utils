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

import com.pambrose.common.concurrent.GenericIdleService
import com.pambrose.common.concurrent.genericServiceListener
import com.pambrose.common.dsl.GuavaDsl.toStringElements
import com.google.common.util.concurrent.MoreExecutors
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.servlet.Filter
import org.eclipse.jetty.ee11.servlet.ServletHolder

/**
 * A Guava [GenericIdleService] that runs an embedded Jetty server to host servlets from a [ServletGroup].
 *
 * Each servlet in the group is registered under the root context path (`/`) at its path, given with or without
 * a leading slash. The service manages the Jetty server lifecycle, starting it on [startUp] and stopping it on
 * [shutDown].
 *
 * The servlets are served without authentication unless [filters] add it: every request, including one for a path no
 * servlet serves, passes through the filters in list order first, and a filter can answer it itself, for example with
 * a `401`. Jetty initializes the filters when the server starts, and a filter that fails to initialize fails the
 * start; it destroys them when the server stops. Starting a server that binds every interface (a [host] such as
 * `"0.0.0.0"` or `"::"`) logs a WARN.
 *
 * Used by [GenericService] for serving administrative endpoints (ping, version, health check, thread dump).
 *
 * @param port The HTTP port for the Jetty server.
 * @param servletGroup The [ServletGroup] containing servlets to register.
 * @param host The interface to bind to. The default, `null`, binds `127.0.0.1`, so only local clients can connect; use
 *   `"0.0.0.0"` to accept connections on every interface.
 * @param filters The servlet filters every request passes through, in order, before it reaches a servlet.
 * @param initBlock An optional initialization block invoked after the service listener is registered.
 */
class ServletService(
  private val port: Int,
  private val servletGroup: ServletGroup,
  host: String? = null,
  private val filters: List<Filter> = [],
  initBlock: ServletService.() -> Unit = {},
) : GenericIdleService() {
  private val bindAddress = bindHost(host)

  private val server =
    jettyServer(bindAddress, port, filters) {
      servletGroup.servletMap.forEach { (path, servlet) ->
        addServlet(ServletHolder(servlet), path)
      }
    }

  /**
   * Visible for testing: the port the server listens on, which the OS chooses when [port] is 0. It is updated when
   * the service starts and keeps that value after it stops.
   */
  @Volatile
  internal var boundPort = port
    private set

  init {
    addListener(genericServiceListener(logger), MoreExecutors.directExecutor())
    initBlock(this)
  }

  @Deprecated("Binary compatibility with the constructor that predates host", level = DeprecationLevel.HIDDEN)
  constructor(
    port: Int,
    servletGroup: ServletGroup,
    initBlock: ServletService.() -> Unit,
  ) : this(port, servletGroup, null, [], initBlock)

  @Deprecated("Binary compatibility with the constructor that predates filters", level = DeprecationLevel.HIDDEN)
  constructor(
    port: Int,
    servletGroup: ServletGroup,
    host: String? = null,
    initBlock: ServletService.() -> Unit = {},
  ) : this(port, servletGroup, host, [], initBlock)

  override fun startUp() {
    server.startOrStop()
    boundPort = server.localPort
    logger.warnIfEveryInterface(this, bindAddress, boundPort, filters)
  }

  override fun shutDown() = server.stop()

  override fun toString() =
    toStringElements {
      add("port", port)
      add("paths", servletGroup.servletMap.keys.toList())
    }

  @Deprecated(
    "This companion object has no public members. It becomes private in 6.0.0.",
    level = DeprecationLevel.WARNING,
  )
  companion object {
    private val logger = KotlinLogging.logger {}
  }
}
