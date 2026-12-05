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

package com.pambrose.common.features

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.pambrose.common.statusCode
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.http.HttpStatusCode
import org.slf4j.LoggerFactory

// Stands in for a password-reset token or a signed link's signature in a request's query string or userinfo.
private const val SECRET = "s3cr3t-reset-token"

// SA-009: the plugin logged the full request target, query string included, at DEBUG and TRACE.
class HerokuHttpsRedirectLoggingTests : StringSpec() {
  init {
    redirectLogTests()
    refusedLogTests()
    notRedirectedLogTests()
  }

  private fun redirectLogTests() {
    "the redirect's log names the path and the redirect origin, not the query string" {
      val (response, message) = loggedExchange { rawRedirect("/reset/42?token=$SECRET") { host = PINNED_HOST } }
      response.location shouldBe "https://$PINNED_HOST/reset/42?token=$SECRET"
      message.apply {
        shouldContain("/reset/42")
        shouldContain("https://$PINNED_HOST")
      }
    }

    "the redirect's log leaves out an absolute-form target's authority and query string" {
      val (response, message) =
        loggedExchange { rawRedirect("http://user:$SECRET@myapp.example.com/reset/42?token=$SECRET") }
      response.location shouldBe "https://myapp.example.com/reset/42?token=$SECRET"
      message shouldContain "/reset/42"
    }
  }

  private fun refusedLogTests() {
    "the log of a 400 for a request target names its path, not its query string" {
      val (response, message) = loggedExchange { rawRedirect("@evil.com/phish?token=$SECRET") { host = PINNED_HOST } }
      response.statusCode shouldBe HttpStatusCode.BadRequest.value
      message shouldContain "@evil.com/phish"
    }

    "the log of a 400 for a request host names the host and path, not the query string or userinfo" {
      listOf("/reset/42?token=$SECRET", "http://user:$SECRET@evil.example/reset/42?token=$SECRET").forEach { target ->
        withClue(target) {
          val (response, message) =
            loggedExchange { rawRedirect(target, hostHeader = "evil.example") { allowedHosts = [PINNED_HOST] } }
          response.statusCode shouldBe HttpStatusCode.BadRequest.value
          message.apply {
            shouldContain("evil.example")
            shouldContain("/reset/42")
          }
        }
      }
    }
  }

  private fun notRedirectedLogTests() {
    "the trace log of a request that is not redirected names its path, not its query string or userinfo" {
      listOf("/reset/42?token=$SECRET", "http://user:$SECRET@myapp.example.com/reset/42?token=$SECRET").forEach {
        withClue(it) {
          val (response, message) = loggedExchange { rawRedirect(it, forwardedProto = "https") }
          response.statusCode shouldBe HttpStatusCode.OK.value
          message shouldContain "/reset/42"
        }
      }
    }

    "the trace log of an excluded request names its path, not its query string" {
      val (response, message) = loggedExchange { rawRedirect("/health/42?token=$SECRET") { excludePrefix("/health") } }
      response.statusCode shouldBe HttpStatusCode.OK.value
      message shouldContain "/health/42"
    }
  }

  // Runs [exchange] with every level of the plugin's logging enabled, checks that the plugin logged one message
  // meanwhile and that it does not hold SECRET, and returns the exchange's result with that message.
  private suspend fun <T> loggedExchange(exchange: suspend () -> T): Pair<T, String> {
    val appender = ListAppender<ILoggingEvent>().apply { start() }
    val logger = LoggerFactory.getLogger(HerokuHttpsRedirect::class.java.packageName) as Logger
    val savedLevel = logger.level
    logger.level = Level.TRACE
    logger.addAppender(appender)
    val result =
      try {
        exchange()
      } finally {
        logger.detachAppender(appender)
        logger.level = savedLevel
      }
    val message = synchronized(appender) { appender.list.map { it.formattedMessage } }.shouldHaveSize(1).single()
    message shouldNotContain SECRET
    return result to message
  }
}
