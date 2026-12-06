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

import ch.qos.logback.classic.Level
import com.pambrose.common.servlet.LambdaServlet
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

// Stands in for the internal detail a failing admin servlet's exception can carry.
private const val SECRET = "jdbc:postgresql://admin:hunter2@db.internal:5432/prod"

// The Ktor admin server installs no StatusPages, so a servlet failure reaches Route.servlet's own handling, which must
// not show the exception to the unauthenticated client, as the Jetty admin server's status-only error pages don't.
class KtorServletServiceFailureTests : StringSpec() {
  init {
    servletFailureTests()
  }

  private fun servletFailureTests() {
    "a throwing servlet in a KtorServletService's group gets a 500 without the exception's message" {
      val group =
        HttpServletGroup().apply {
          addServlet("/fail", LambdaServlet { throw IllegalStateException("Cannot reach $SECRET") })
        }
      val service = KtorServletService(0, group, host = LOOPBACK)

      service.whileRunning {
        httpGet(service.boundPort, "/fail").apply {
          statusCode() shouldBe 500
          body() shouldBe ""
          headers().map().toString() shouldNotContain SECRET
        }
      }
    }

    // The filters wrap each servlet, and the servlet bridge logs the name the wrapper keeps, which is the servlet's.
    "a throwing servlet behind filters is logged under its own name, not its wrapper's" {
      val group =
        HttpServletGroup().apply {
          addServlet("/fail", LambdaServlet { throw IllegalStateException("Cannot reach $SECRET") })
        }
      val service = KtorServletService(0, group, host = LOOPBACK, filters = [PassThroughFilter()])

      val logged =
        capturingLogsOf(LambdaServlet::class.java.packageName) { logs ->
          service.whileRunning { httpGet(service.boundPort, "/fail").statusCode() shouldBe 500 }
          logs().single { it.level == Level.ERROR }.formattedMessage
        }
      logged shouldContain "Servlet ${LambdaServlet::class.java.name} failed on GET /fail"
      logged shouldNotContain "FilteredServlet"
    }
  }
}
