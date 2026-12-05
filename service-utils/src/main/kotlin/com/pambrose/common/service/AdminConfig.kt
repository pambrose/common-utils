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

import jakarta.servlet.Filter

/**
 * Configuration data for administrative HTTP endpoints exposed by [GenericService] and [GenericKtorService].
 *
 * Controls whether the admin servlet group is enabled and defines the port, bind address, filters, and URL paths
 * for standard operational endpoints (ping, version, health check, thread dump). Paths may be given with or
 * without a leading slash.
 *
 * The endpoints are served without authentication unless [filters] add it, and they reveal a good deal: the thread
 * dump shows every thread's stack, and the health check names each check and whether it passes. So the admin server
 * binds only loopback unless [host] says otherwise, and binding every interface logs a WARN.
 *
 * @property enabled Whether the admin endpoints are enabled.
 * @property port The HTTP port on which admin servlets are served.
 * @property pingPath The URL path for the ping (liveness) endpoint.
 * @property versionPath The URL path for the version information endpoint.
 * @property healthCheckPath The URL path for the health check endpoint.
 * @property threadDumpPath The URL path for the thread dump endpoint.
 * @property host The interface the admin server binds to. The default, `null`, binds `127.0.0.1`, so only local
 *   clients can connect; use `"0.0.0.0"` to accept connections on every interface. Before 6.0.0, `null` bound every
 *   interface.
 * @property filters Servlet filters that every request to the admin server passes through, in list order, before it
 *   reaches an endpoint: the built-in ones and those the init method's servlet block adds. A filter can answer a
 *   request itself, for example with a `401`, to require authentication. Empty by default. On [GenericKtorService]'s
 *   server they wrap each servlet, so a request for a path no servlet serves, or for a route the `initKtor` block
 *   adds, does not pass through them. A filter instance given to both this and [MetricsConfig.filters] is initialized
 *   and destroyed by each server.
 */
data class AdminConfig(
  val enabled: Boolean,
  val port: Int,
  val pingPath: String,
  val versionPath: String,
  val healthCheckPath: String,
  val threadDumpPath: String,
  val host: String? = null,
  val filters: List<Filter> = [],
) {
  @Deprecated("Binary compatibility with the constructor that predates host", level = DeprecationLevel.HIDDEN)
  constructor(
    enabled: Boolean,
    port: Int,
    pingPath: String,
    versionPath: String,
    healthCheckPath: String,
    threadDumpPath: String,
  ) : this(enabled, port, pingPath, versionPath, healthCheckPath, threadDumpPath, null, [])

  @Deprecated("Binary compatibility with the constructor that predates filters", level = DeprecationLevel.HIDDEN)
  constructor(
    enabled: Boolean,
    port: Int,
    pingPath: String,
    versionPath: String,
    healthCheckPath: String,
    threadDumpPath: String,
    host: String? = null,
  ) : this(enabled, port, pingPath, versionPath, healthCheckPath, threadDumpPath, host, [])

  @Deprecated("Binary compatibility with the copy that predates filters", level = DeprecationLevel.HIDDEN)
  fun copy(
    enabled: Boolean = this.enabled,
    port: Int = this.port,
    pingPath: String = this.pingPath,
    versionPath: String = this.versionPath,
    healthCheckPath: String = this.healthCheckPath,
    threadDumpPath: String = this.threadDumpPath,
    host: String? = this.host,
  ): AdminConfig =
    copy(
      enabled = enabled,
      port = port,
      pingPath = pingPath,
      versionPath = versionPath,
      healthCheckPath = healthCheckPath,
      threadDumpPath = threadDumpPath,
      host = host,
    )
}
