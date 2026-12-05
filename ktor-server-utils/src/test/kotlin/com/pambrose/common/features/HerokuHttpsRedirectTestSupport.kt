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

package com.pambrose.common.features

import com.pambrose.common.headerValues
import com.pambrose.common.rawHttpExchange
import io.ktor.client.HttpClient
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder

/** The host the HerokuHttpsRedirect specs configure when they pin `host`. */
internal const val PINNED_HOST = "myapp.herokuapp.com"

/**
 * Installs [HerokuHttpsRedirect] and a route answering "Hello" on every path, and returns a client that does not
 * follow redirects, so each test sees the plugin's response directly.
 */
internal fun ApplicationTestBuilder.helloApp(configure: HerokuHttpsRedirect.Configuration.() -> Unit = {}): HttpClient {
  install(HerokuHttpsRedirect, configure)
  routing {
    get("{...}") {
      call.respondText("Hello")
    }
  }
  return createClient { followRedirects = false }
}

/**
 * Sends `GET [target]` with `X-Forwarded-Proto: [forwardedProto]` to a real CIO server over a raw socket and returns
 * the raw response. Ktor's client normalizes the request target, so it cannot send the non-origin-form targets (or
 * the malformed Host headers) these tests need.
 */
internal suspend fun rawRedirect(
  target: String,
  hostHeader: String = "myapp.example.com",
  forwardedProto: String = "http",
  configure: HerokuHttpsRedirect.Configuration.() -> Unit = {},
): String =
  rawHttpExchange(
    "GET $target HTTP/1.1\r\nHost: $hostHeader\r\nX-Forwarded-Proto: $forwardedProto\r\nConnection: close\r\n\r\n",
  ) {
    install(HerokuHttpsRedirect, configure)
    routing { get("{...}") { call.respondText("Hello") } }
  }

/** The first `Location` header of this raw HTTP response, or null when it has none. */
internal val String.location: String?
  get() = headerValues("Location").firstOrNull()
