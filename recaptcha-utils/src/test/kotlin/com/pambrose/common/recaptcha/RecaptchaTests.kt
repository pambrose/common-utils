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

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.html.body
import kotlinx.html.stream.createHTML
import kotlinx.serialization.json.Json

class RecaptchaTests : StringSpec() {
  private val jsonParser = Json { ignoreUnknownKeys = true }

  init {
    widgetTests()
    responseDecodingTests()
    optionalFieldDecodingTests()
    v3FieldDecodingTests()
    responseEncodingTests()
    responseConstructionTests()
    closeTests()
  }

  private fun widgetTests() {
    fun renderWidget(config: RecaptchaConfig): String =
      with(RecaptchaService) {
        createHTML().body { recaptchaWidget(config) }
      }

    // Bug #7: the widget was rendered when only the site key was present, but validation requires
    // the secret key. A missing secret key therefore rendered a widget whose response was never
    // validated (fail-open). Rendering and validation now share the same "fully configured" gate.

    "widget renders the site key, and never the secret key, when fully configured" {
      val html = renderWidget(recaptchaConfig(enabled = true, siteKey = "site-key-123", secretKey = "secret-key-456"))

      html shouldContain """class="g-recaptcha""""
      html shouldContain """data-sitekey="site-key-123""""
      html shouldNotContain "secret-key-456"
    }

    "widget is not rendered when secret key is missing" {
      renderWidget(recaptchaConfig(enabled = true, siteKey = "site", secretKey = null)) shouldNotContain "g-recaptcha"
      renderWidget(recaptchaConfig(enabled = true, siteKey = "site", secretKey = "")) shouldNotContain "g-recaptcha"
    }

    "widget is not rendered when disabled or site key is missing" {
      renderWidget(recaptchaConfig(enabled = false, siteKey = "site", secretKey = "secret")) shouldNotContain
        "g-recaptcha"
      renderWidget(recaptchaConfig(enabled = true, siteKey = null, secretKey = "secret")) shouldNotContain
        "g-recaptcha"
    }

    // The gate and the widget must use the same read of the site key; a second read could return null.
    "widget reads the site key once" {
      val config =
        mockk<RecaptchaConfig> {
          every { isRecaptchaEnabled } returns true
          every { recaptchaSiteKey } returnsMany ["site", null]
          every { recaptchaSecretKey } returns "secret"
        }

      renderWidget(config) shouldContain """data-sitekey="site""""

      verify(exactly = 1) { config.recaptchaSiteKey }
    }
  }

  private fun responseDecodingTests() {
    "recaptcha response deserialization success" {
      val json = """
      {
        "success": true,
        "hostname": "localhost",
        "challenge_ts": "2024-01-01T00:00:00Z"
      }
    """.trimIndent()

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe true
      response.hostname shouldBe "localhost"
      response.challengeTs shouldBe "2024-01-01T00:00:00Z"
      response.errorCodes.shouldBeEmpty()
    }

    "recaptcha response deserialization failure" {
      val json = """
      {
        "success": false,
        "error-codes": ["invalid-input-response", "timeout-or-duplicate"]
      }
    """.trimIndent()

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe false
      response.errorCodes shouldBe ["invalid-input-response", "timeout-or-duplicate"]
      response.hostname shouldBe null
    }

    "recaptcha response deserialization minimal" {
      val json = """{"success": true}"""

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe true
      response.errorCodes.shouldBeEmpty()
    }
  }

  private fun optionalFieldDecodingTests() {
    // Remaining field-presence combinations, so every optional property is decoded both with the
    // field present and absent (each combination drives different seen-bit branches in the
    // serialization-generated constructor).
    "recaptcha response deserialization with all fields" {
      val json = """
      {
        "success": false,
        "error-codes": ["timeout-or-duplicate"],
        "hostname": "example.com",
        "challenge_ts": "2024-06-01T12:00:00Z"
      }
    """.trimIndent()

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe false
      response.errorCodes shouldBe ["timeout-or-duplicate"]
      response.hostname shouldBe "example.com"
      response.challengeTs shouldBe "2024-06-01T12:00:00Z"
    }

    "recaptcha response deserialization with only error codes" {
      val json = """{"success": false, "error-codes": ["invalid-input-secret", "bad-request"]}"""

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe false
      response.errorCodes shouldBe ["invalid-input-secret", "bad-request"]
      response.hostname shouldBe null
      response.challengeTs shouldBe null
    }

    "recaptcha response deserialization with only challenge timestamp" {
      val json = """{"success": true, "challenge_ts": "2024-06-01T12:00:00Z"}"""

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.success shouldBe true
      response.challengeTs shouldBe "2024-06-01T12:00:00Z"
      response.hostname shouldBe null
    }
  }

  private fun v3FieldDecodingTests() {
    "recaptcha response decodes the v3 score and action" {
      val json = """{"success": true, "score": 0.7, "action": "signup", "hostname": "example.com"}"""

      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(json)

      response.score shouldBe 0.7
      response.action shouldBe "signup"
      response.hostname shouldBe "example.com"
    }

    "recaptcha response decodes an integral v3 score" {
      jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>("""{"success": true, "score": 1}""")
        .score shouldBe 1.0
    }

    "a v2 recaptcha response has no score or action" {
      val response = jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>("""{"success": true}""")

      response.score shouldBe null
      response.action shouldBe null
    }
  }

  private fun responseEncodingTests() {
    // Encoding was previously never exercised; cover the serializer's write path with defaults
    // omitted (encodeDefaults = false is the Json default) and with every field populated.
    "recaptcha response serialization omits defaulted fields and writes populated ones" {
      val defaulted = RecaptchaService.RecaptchaResponse(success = true)
      val defaultedJson = jsonParser.encodeToString(RecaptchaService.RecaptchaResponse.serializer(), defaulted)
      defaultedJson shouldBe """{"success":true}"""

      val populated =
        RecaptchaService.RecaptchaResponse(
          success = false,
          errorCodes = ["invalid-input-response"],
          hostname = "example.com",
          challengeTs = "2024-06-01T12:00:00Z",
          score = 0.3,
          action = "signup",
        )
      val populatedJson = jsonParser.encodeToString(RecaptchaService.RecaptchaResponse.serializer(), populated)
      populatedJson shouldContain """"error-codes":["invalid-input-response"]"""
      populatedJson shouldContain """"hostname":"example.com""""
      populatedJson shouldContain """"challenge_ts":"2024-06-01T12:00:00Z""""
      populatedJson shouldContain """"score":0.3"""
      populatedJson shouldContain """"action":"signup""""

      jsonParser.decodeFromString<RecaptchaService.RecaptchaResponse>(populatedJson) shouldBe populated
    }
  }

  private fun responseConstructionTests() {
    // The JSON tests above exercise only the serialization-generated constructor; these cover the
    // primary constructor directly, both fully specified and with each defaulted property.
    "recaptcha response direct construction with all properties" {
      val response =
        RecaptchaService.RecaptchaResponse(
          success = false,
          errorCodes = ["invalid-input-secret"],
          hostname = "example.com",
          challengeTs = "2024-06-01T12:00:00Z",
          score = 0.9,
          action = "login",
        )

      response.success shouldBe false
      response.errorCodes shouldBe ["invalid-input-secret"]
      response.hostname shouldBe "example.com"
      response.challengeTs shouldBe "2024-06-01T12:00:00Z"
      response.score shouldBe 0.9
      response.action shouldBe "login"
    }

    "recaptcha response direct construction defaults optional properties" {
      val response = RecaptchaService.RecaptchaResponse(success = true)

      response.success shouldBe true
      response.errorCodes.shouldBeEmpty()
      response.hostname shouldBe null
      response.challengeTs shouldBe null
    }

    "recaptcha response value semantics" {
      val original = RecaptchaService.RecaptchaResponse(success = true, hostname = "localhost")
      val changed = original.copy(success = false, errorCodes = ["timeout-or-duplicate"])

      changed shouldBe
        RecaptchaService.RecaptchaResponse(
          success = false,
          errorCodes = ["timeout-or-duplicate"],
          hostname = "localhost",
        )
      changed shouldNotBe original
      changed.hashCode() shouldBe changed.copy().hashCode()
      original.toString() shouldContain "hostname=localhost"
    }
  }

  private fun closeTests() {
    // Bug #9: the singleton's HttpClient was never closed. close() now releases it; verify it runs
    // without throwing and is idempotent. A later verification builds a new client.
    "close releases the http client without throwing and is idempotent" {
      shouldNotThrowAny {
        RecaptchaService.close()
        RecaptchaService.close()
      }
    }
  }
}
