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

import com.pambrose.common.util.ensureLeadingSlash

/**
 * Configuration data for connecting to a Zipkin distributed tracing server.
 *
 * Used by [ZipkinReporterService] to construct the reporter URL and identify the service in traces. The URL is
 * `{scheme}://{hostname}:{port}/{path}`.
 *
 * @property enabled Whether Zipkin tracing is enabled.
 * @property hostname The hostname of the Zipkin server.
 * @property port The port of the Zipkin server.
 * @property path The URL path for the Zipkin API endpoint, with or without a leading slash.
 * @property serviceName The name used to identify this service in Zipkin traces.
 * @property scheme The URL scheme spans are sent with: `"http"`, the default, or `"https"` to send them over TLS, as
 *   a collector that accepts only HTTPS, or one reached over an untrusted network, needs: spans often hold URLs, SQL
 *   and user IDs. Either is accepted in any case; any other value fails the service's init method.
 */
data class ZipkinConfig(
  val enabled: Boolean,
  val hostname: String,
  val port: Int,
  val path: String,
  val serviceName: String,
  val scheme: String = "http",
) {
  @Deprecated("Binary compatibility with the constructor that predates scheme", level = DeprecationLevel.HIDDEN)
  constructor(
    enabled: Boolean,
    hostname: String,
    port: Int,
    path: String,
    serviceName: String,
  ) : this(enabled, hostname, port, path, serviceName, "http")

  @Deprecated("Binary compatibility with the copy that predates scheme", level = DeprecationLevel.HIDDEN)
  fun copy(
    enabled: Boolean = this.enabled,
    hostname: String = this.hostname,
    port: Int = this.port,
    path: String = this.path,
    serviceName: String = this.serviceName,
  ): ZipkinConfig =
    copy(enabled = enabled, hostname = hostname, port = port, path = path, serviceName = serviceName, scheme = scheme)
}

private val zipkinSchemes = setOf("http", "https")

/**
 * The collector URL, `{scheme}://{hostname}:{port}/{path}`, with the scheme in lower case and a single slash before
 * the path whether or not [ZipkinConfig.path] starts with one.
 *
 * @throws IllegalArgumentException if [ZipkinConfig.scheme] is neither `http` nor `https`.
 */
internal val ZipkinConfig.collectorUrl: String
  get() {
    val normalizedScheme = scheme.lowercase()
    require(normalizedScheme in zipkinSchemes) { "ZipkinConfig.scheme must be http or https, not '$scheme'" }
    return "$normalizedScheme://$hostname:$port${path.ensureLeadingSlash()}"
  }
