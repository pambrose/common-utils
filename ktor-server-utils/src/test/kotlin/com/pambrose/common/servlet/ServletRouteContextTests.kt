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

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import jakarta.servlet.ServletConfig
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

private const val GREETING = "greeting"

class ServletRouteContextTests : StringSpec() {
  // Writes the greeting its context held at init and the one it holds now, and then replaces it.
  private class GreetingServlet : HttpServlet() {
    private var atInit: Any? = null

    override fun init(config: ServletConfig) {
      super.init(config)
      atInit = config.servletContext.getAttribute(GREETING)
    }

    override fun doGet(
      req: HttpServletRequest,
      resp: HttpServletResponse,
    ) {
      resp.writer.print("init=$atInit;request=${req.servletContext.getAttribute(GREETING)}")
      req.servletContext.setAttribute(GREETING, "replaced")
    }
  }

  init {
    "the given context attributes are there when the servlet is initialized and when it serves a request" {
      testApplication {
        routing { servlet("/greeting", GreetingServlet(), mapOf(GREETING to "hello")) }
        client.get("/greeting").bodyAsText() shouldBe "init=hello;request=hello"
      }
    }

    "a servlet that replaces an attribute changes neither another servlet's context nor the caller's map" {
      val attributes = mapOf(GREETING to "hello")
      testApplication {
        routing {
          servlet("/first", GreetingServlet(), attributes)
          servlet("/second", GreetingServlet(), attributes)
        }
        client.get("/first").bodyAsText() shouldBe "init=hello;request=hello"
        client.get("/first").bodyAsText() shouldBe "init=hello;request=replaced"
        client.get("/second").bodyAsText() shouldBe "init=hello;request=hello"
      }
      attributes shouldBe mapOf(GREETING to "hello")
    }
  }
}
