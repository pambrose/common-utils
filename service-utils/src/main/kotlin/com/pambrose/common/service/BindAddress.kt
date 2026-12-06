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

import com.pambrose.common.util.pluralize
import com.pambrose.common.util.simpleClassName
import com.google.common.net.InetAddresses
import io.github.oshai.kotlinlogging.KLogger
import jakarta.servlet.Filter

/** The address an admin or metrics server binds when its host is not set: IPv4 loopback, so only local clients. */
internal const val DEFAULT_HOST = "127.0.0.1"

/** The address a server configured with [host] binds: [host] itself, or [DEFAULT_HOST] when it is `null`. */
internal fun bindHost(host: String?): String = host ?: DEFAULT_HOST

/**
 * Whether [host] is a wildcard address, such as `0.0.0.0` or `::` (bracketed or not), which binds every interface. The
 * IPv4 shorthand that the JDK reads as `0.0.0.0`, such as `0`, `0.0` or `000.000.000.000`, counts too.
 *
 * Only IP literals are recognized: a host name is never resolved, so the check cannot block on DNS.
 */
internal fun isWildcardAddress(host: String): Boolean {
  val literal = host.removeSurrounding("[", "]")
  return isZeroIpv4Shorthand(literal) ||
    (InetAddresses.isInetAddress(literal) && InetAddresses.forString(literal).isAnyLocalAddress)
}

// The servers resolve their host with InetAddress, which reads an IPv4 literal of one to four decimal parts (as
// inet_aton does) and a part with leading zeros as decimal, so it reads "0", "0.0" and "000.000.000.000" as 0.0.0.0.
// Guava accepts only four parts, none with a leading zero.
private fun isZeroIpv4Shorthand(literal: String): Boolean {
  val parts = literal.split('.')
  return parts.size <= IPV4_PARTS && parts.all { part -> part.isNotEmpty() && part.all { it == '0' } }
}

private const val IPV4_PARTS = 4

/**
 * Logs a WARN when [service], listening on [port] of [host] behind [filters], binds every interface, since its
 * endpoints are then reachable from any host that can reach the port.
 */
internal fun KLogger.warnIfEveryInterface(
  service: Any,
  host: String,
  port: Int,
  filters: List<Filter>,
) {
  if (isWildcardAddress(host))
    warn {
      val listening = "${service.simpleClassName} listens on every interface ($host, port $port)"
      if (filters.isEmpty())
        "$listening and has no filters: any host that can reach the port can read its endpoints without " +
          "authenticating. Set host to $DEFAULT_HOST to accept only local connections, or add a Filter that " +
          "authenticates requests."
      else
        "$listening: any host that can reach the port can send it requests, which pass through its " +
          "${filters.size} ${"filter".pluralize(filters.size)} first."
    }
}
