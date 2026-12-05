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
 * Configuration data for the Prometheus metrics service.
 *
 * Controls whether metrics collection is enabled and defines the port, bind address, filters, and path for the
 * Prometheus scrape endpoint, as well as which JVM system metric exporters are active.
 *
 * The endpoint is served without authentication unless [filters] add it, so the metrics server binds only loopback
 * unless [host] says otherwise, and binding every interface logs a WARN. A Prometheus server that scrapes from
 * another host or container needs [host] set to `"0.0.0.0"` (or to the interface it reaches).
 *
 * Every JVM system metric exporter is off unless its flag turns it on.
 *
 * @property enabled Whether the metrics service is enabled.
 * @property port The HTTP port on which the Prometheus metrics endpoint is served.
 * @property path The URL path for the Prometheus metrics endpoint, with or without a leading slash.
 * @property standardExportsEnabled Whether standard JVM exports are enabled.
 * @property memoryPoolsExportsEnabled Whether memory pool exports are enabled.
 * @property garbageCollectorExportsEnabled Whether garbage collector exports are enabled.
 * @property threadExportsEnabled Whether thread exports are enabled.
 * @property classLoadingExportsEnabled Whether class loading exports are enabled.
 * @property versionInfoExportsEnabled Whether version info exports are enabled.
 * @property host The interface the metrics server binds to. The default, `null`, binds `127.0.0.1`, so only local
 *   clients can connect; use `"0.0.0.0"` to accept connections on every interface. Before 6.0.0, `null` bound every
 *   interface.
 * @property bufferPoolExportsEnabled Whether buffer pool exports are enabled.
 * @property compilationExportsEnabled Whether JIT compilation exports are enabled.
 * @property nativeMemoryExportsEnabled Whether native memory exports are enabled. They are only present when the JVM
 *   runs with `-XX:NativeMemoryTracking=summary` (or `detail`).
 * @property filters Servlet filters that every request to the metrics server passes through, in list order, before it
 *   reaches the endpoint. A filter can answer a request itself, for example with a `401`, to require authentication.
 *   Empty by default.
 */
data class MetricsConfig(
  val enabled: Boolean,
  val port: Int,
  val path: String,
  val standardExportsEnabled: Boolean = false,
  val memoryPoolsExportsEnabled: Boolean = false,
  val garbageCollectorExportsEnabled: Boolean = false,
  val threadExportsEnabled: Boolean = false,
  val classLoadingExportsEnabled: Boolean = false,
  val versionInfoExportsEnabled: Boolean = false,
  val host: String? = null,
  val bufferPoolExportsEnabled: Boolean = false,
  val compilationExportsEnabled: Boolean = false,
  val nativeMemoryExportsEnabled: Boolean = false,
  val filters: List<Filter> = [],
)
