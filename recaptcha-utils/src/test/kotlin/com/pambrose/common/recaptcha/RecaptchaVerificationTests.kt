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

package com.pambrose.common.recaptcha

import ch.qos.logback.classic.Level
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.testing.testApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.html.body
import kotlinx.html.stream.createHTML

/**
 * Covers verification behavior that the routing tests do not: coroutine cancellation, what is sent as
 * `remoteip`, how often the config is read, use after `close()`, and the enabled-but-misconfigured case, both on
 * the request path and through the startup check.
 */
class RecaptchaVerificationTests : StringSpec() {
  init {
    verificationRequestTests()
    serviceStateTests()
    unconfiguredTests()
    startupCheckTests()
  }

  private fun verificationRequestTests() {
    // Cancellation (a disconnected client, or shutdown) must not be swallowed and turned into "not a human".
    "a cancelled verification propagates instead of returning false" {
      val engine = MockEngine { throw CancellationException("client disconnected") }

      val (status, body) = postToken(engine)

      status shouldBe HttpStatusCode.OK
      body shouldContain "Cancellation"
    }

    // Google expects an IP for remoteip; origin.remoteHost can be a reverse-DNS hostname.
    "the verification request sends the remote IP address" {
      val engine = successEngine()

      val (status, body) = postToken(engine)

      status shouldBe HttpStatusCode.OK
      body shouldBe "passed"
      val form = (engine.requestHistory.single().body as FormDataContent).formData
      form["remoteip"] shouldBe "203.0.113.7"
    }

    // Google treats remoteip as optional, so an unknown address is left out rather than sent empty.
    "the verification request omits remoteip when the remote address is blank" {
      ["", "  "].forEach { remoteAddress ->
        val engine = successEngine()

        val (status, body) = postToken(engine, remoteAddress = remoteAddress)

        status shouldBe HttpStatusCode.OK
        body shouldBe "passed"
        val form = (engine.requestHistory.single().body as FormDataContent).formData
        form.names() shouldBe setOf("secret", "response")
      }
    }

    // The gate and the verification must use the same read of the secret key; a second read could return null.
    "validation reads the secret key once and verifies with that value" {
      val config =
        mockk<RecaptchaConfig> {
          every { isRecaptchaEnabled } returns true
          every { recaptchaSiteKey } returns "site"
          every { recaptchaSecretKey } returnsMany ["secret", null]
          every { recaptchaExpectedHostnames } returns emptySet()
          every { recaptchaMinScore } returns null
          every { recaptchaExpectedAction } returns null
        }
      val engine = successEngine()

      val (status, body) = postToken(engine, config = config)

      status shouldBe HttpStatusCode.OK
      body shouldBe "passed"
      (engine.requestHistory.single().body as FormDataContent).formData["secret"] shouldBe "secret"
      verify(exactly = 1) { config.recaptchaSecretKey }
    }
  }

  private fun serviceStateTests() {
    // close() is documented for ApplicationStopped, which also fires on Ktor auto-reload and between
    // testApplications. A closed client used to fail every later verification; now a new one is built.
    "after close, the next verification builds a new client and still contacts Google" {
      val engine = successEngine()

      val (result, events) =
        capturingRecaptchaLogs { logs ->
          postToken(
            engine,
            beforePost = {
              RecaptchaService.close()
              RecaptchaService.close()
            },
          ) to logs()
        }

      result shouldBe (HttpStatusCode.OK to "passed")
      engine.requestHistory shouldHaveSize 1
      events.single { "new reCAPTCHA HttpClient" in it.formattedMessage }.level shouldBe Level.INFO
    }

    // Enabled but missing a key means no bot protection at all, so it must not pass silently.
    "an enabled but misconfigured reCAPTCHA warns once and keeps passing requests" {
      val misconfigured = recaptchaConfig(enabled = true, siteKey = "site", secretKey = null)
      RecaptchaService.misconfiguredWarningLogged.store(false)

      val events =
        capturingRecaptchaLogs { logs ->
          testApplication {
            routing {
              post("/v") {
                val ok = with(RecaptchaService) { validateRecaptcha(misconfigured, call.receiveParameters()) }
                if (ok) call.respondText("passed")
              }
            }
            // Two requests, one warning: the gate runs per call, not per application.
            repeat(2) {
              client.post("/v") {
                contentType(ContentType.Application.FormUrlEncoded)
                setBody("")
              }.apply {
                status shouldBe HttpStatusCode.OK
                bodyAsText() shouldBe "passed"
              }
            }
          }
          logs()
        }

      val warnings = events.filter { it.level == Level.WARN }
      warnings.size shouldBe 1
      warnings.single().formattedMessage shouldContain "reCAPTCHA"
    }
  }

  private fun unconfiguredTests() {
    "a fully unconfigured reCAPTCHA passes without warning" {
      val events =
        capturingRecaptchaLogs { logs ->
          testApplication {
            routing {
              post("/v") {
                val ok =
                  with(RecaptchaService) {
                    validateRecaptcha(
                      recaptchaConfig(enabled = false, siteKey = null, secretKey = null),
                      call.receiveParameters(),
                    )
                  }
                if (ok) call.respondText("passed")
              }
            }
            client.post("/v") {
              contentType(ContentType.Application.FormUrlEncoded)
              setBody("")
            }.apply {
              bodyAsText() shouldBe "passed"
            }
          }
          logs()
        }

      events.count { it.level == Level.WARN } shouldBe 0
    }
  }

  private fun startupCheckTests() {
    // The request-path warning appears only once a helper first sees the config, which can be long after startup.
    // checkRecaptchaConfig lets an application surface the fail-open state while it starts.
    "checkRecaptchaConfig warns on every call about an enabled but misconfigured reCAPTCHA" {
      val misconfigured = recaptchaConfig(enabled = true, siteKey = null, secretKey = "secret")
      RecaptchaService.misconfiguredWarningLogged.store(false)

      val (results, events) =
        capturingRecaptchaLogs { logs ->
          List(2) { RecaptchaService.checkRecaptchaConfig(misconfigured) } to logs()
        }

      results shouldBe [false, false]
      events.filter { it.level == Level.WARN }.map { it.formattedMessage }.forEach { it shouldContain "reCAPTCHA" }
      events.count { it.level == Level.WARN } shouldBe 2
    }

    // The startup check counts as the first sighting, so requests do not repeat the warning.
    "after checkRecaptchaConfig has warned, the helpers do not warn again" {
      val misconfigured = recaptchaConfig(enabled = true, siteKey = "site", secretKey = " ")
      RecaptchaService.misconfiguredWarningLogged.store(false)

      val events =
        capturingRecaptchaLogs { logs ->
          RecaptchaService.checkRecaptchaConfig(misconfigured) shouldBe false
          with(RecaptchaService) { createHTML().body { recaptchaWidget(misconfigured) } }
          logs()
        }

      events.count { it.level == Level.WARN } shouldBe 1
    }

    "checkRecaptchaConfig returns whether reCAPTCHA is fully configured, warning about neither case" {
      val events =
        capturingRecaptchaLogs { logs ->
          RecaptchaService.checkRecaptchaConfig(recaptchaConfig(true, "site", "secret")) shouldBe true
          RecaptchaService.checkRecaptchaConfig(recaptchaConfig(false, "site", "secret")) shouldBe false
          RecaptchaService.checkRecaptchaConfig(recaptchaConfig(false, null, null)) shouldBe false
          logs()
        }

      events.count { it.level == Level.WARN } shouldBe 0
    }
  }
}
