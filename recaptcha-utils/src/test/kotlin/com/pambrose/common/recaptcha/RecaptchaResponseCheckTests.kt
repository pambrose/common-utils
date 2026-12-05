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
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.http.HttpStatusCode
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

private val passed = HttpStatusCode.OK to "passed"
private val failed = HttpStatusCode.BadRequest to "reCAPTCHA verification failed"

/**
 * Covers the optional checks a successful siteverify reply must also pass: the hostname the token was solved on
 * (required by Google when the key's domain validation is off) and the v3 score and action. Each is off by
 * default, which keeps the earlier behavior of trusting `success` alone, and each fails closed once configured.
 */
class RecaptchaResponseCheckTests : StringSpec() {
  init {
    defaultTests()
    hostnameTests()
    scoreTests()
    actionTests()
  }

  private fun defaultTests() {
    "a config that does not override the checks configures none" {
      val config = recaptchaConfig(enabled = true, siteKey = "site", secretKey = "secret")

      config.recaptchaExpectedHostnames.shouldBeEmpty()
      config.recaptchaMinScore.shouldBeNull()
      config.recaptchaExpectedAction.shouldBeNull()
    }

    // A class compiled without JVM default methods (-jvm-default=disable) reaches the defaults through DefaultImpls.
    "the DefaultImpls copies of the defaults configure no check either" {
      val config = recaptchaConfig(enabled = true, siteKey = "site", secretKey = "secret")
      val defaultImpls = Class.forName("${RecaptchaConfig::class.java.name}\$DefaultImpls")

      fun default(getter: String) = defaultImpls.getMethod(getter, RecaptchaConfig::class.java).invoke(null, config)

      default("getRecaptchaExpectedHostnames") shouldBe emptySet<String>()
      default("getRecaptchaMinScore").shouldBeNull()
      default("getRecaptchaExpectedAction").shouldBeNull()
    }

    "with no checks configured, success alone passes, whatever the hostname, score and action" {
      val reply = """{"success": true, "hostname": "attacker.example", "score": 0.1, "action": "anything"}"""

      postToken(respondingEngine(reply)) shouldBe passed
    }

    "the checks never pass a reply that reports failure" {
      val reply = """{"success": false, "hostname": "example.com", "score": 0.9, "action": "signup"}"""
      val config = checkingConfig(setOf("example.com"), minScore = 0.5, expectedAction = "signup")

      postToken(respondingEngine(reply), config = config) shouldBe failed
    }

    // Like the keys, each check is read once per verification, so a getter cannot change between check and use.
    "each check is read once per verification" {
      val config =
        mockk<RecaptchaConfig> {
          every { isRecaptchaEnabled } returns true
          every { recaptchaSiteKey } returns "site"
          every { recaptchaSecretKey } returns "secret"
          every { recaptchaExpectedHostnames } returns setOf("example.com")
          every { recaptchaMinScore } returns 0.5
          every { recaptchaExpectedAction } returns "signup"
        }
      val reply = """{"success": true, "hostname": "example.com", "score": 0.9, "action": "signup"}"""

      postToken(respondingEngine(reply), config = config) shouldBe passed

      verify(exactly = 1) { config.recaptchaExpectedHostnames }
      verify(exactly = 1) { config.recaptchaMinScore }
      verify(exactly = 1) { config.recaptchaExpectedAction }
    }
  }

  private fun hostnameTests() {
    val hosts = checkingConfig(expectedHostnames = setOf("example.com", "www.Example.com"))

    "a token solved on an expected hostname passes, compared case-insensitively" {
      ["example.com", "www.example.com", "WWW.EXAMPLE.COM"].forEach { hostname ->
        postToken(respondingEngine("""{"success": true, "hostname": "$hostname"}"""), config = hosts) shouldBe passed
      }
    }

    // With domain validation off, a site key embedded on an attacker's page yields tokens that verify.
    "a token solved on another hostname is rejected and the rejection is logged" {
      val reply = """{"success": true, "hostname": "attacker.example"}"""

      val (result, events) = capturingRecaptchaLogs { logs ->
        postToken(respondingEngine(reply), config = hosts) to
        logs()
      }

      result shouldBe failed
      events.single { it.level == Level.WARN }.formattedMessage shouldContain "attacker.example"
    }

    // An Android token reports apk_package_name instead, and a subdomain is not its parent domain.
    "a token with no hostname, or a hostname that only ends with an expected one, is rejected" {
      [
        """{"success": true}""",
        """{"success": true, "apk_package_name": "com.example.app"}""",
        """{"success": true, "hostname": "evil.example.com"}""",
        """{"success": true, "hostname": "example.com.attacker.example"}""",
      ].forEach { reply ->
        postToken(respondingEngine(reply), config = hosts) shouldBe failed
      }
    }
  }

  private fun scoreTests() {
    val threshold = checkingConfig(minScore = 0.5)

    "a v3 score at or above the minimum passes" {
      ["0.5", "0.9", "1.0"].forEach { score ->
        postToken(respondingEngine("""{"success": true, "score": $score}"""), config = threshold) shouldBe passed
      }
    }

    "a v3 score below the minimum is rejected" {
      ["0.1", "0.49", "0.0"].forEach { score ->
        postToken(respondingEngine("""{"success": true, "score": $score}"""), config = threshold) shouldBe failed
      }
    }

    // A v2 token carries no score; with a minimum configured, a missing score must not count as passing.
    "a reply without a score is rejected when a minimum is configured" {
      postToken(respondingEngine("""{"success": true, "hostname": "example.com"}"""), config = threshold) shouldBe
        failed
    }

    "a minimum score that is not a number rejects every token instead of passing it" {
      val reply = """{"success": true, "score": 0.9}"""

      postToken(respondingEngine(reply), config = checkingConfig(minScore = Double.NaN)) shouldBe failed
    }
  }

  private fun actionTests() {
    val signup = checkingConfig(expectedAction = "signup")

    "a v3 token for the expected action passes" {
      postToken(respondingEngine("""{"success": true, "action": "signup"}"""), config = signup) shouldBe passed
    }

    // A token minted for a cheap action (say, a page view) must not be accepted for a sensitive one.
    "a v3 token for another action, or for none, is rejected" {
      [
        """{"success": true, "action": "homepage"}""",
        """{"success": true, "action": "SIGNUP"}""",
        """{"success": true}""",
      ].forEach { reply ->
        postToken(respondingEngine(reply), config = signup) shouldBe failed
      }
    }

    "every configured check must pass" {
      val config = checkingConfig(setOf("example.com"), minScore = 0.5, expectedAction = "signup")
      val good = """{"success": true, "hostname": "example.com", "score": 0.9, "action": "signup"}"""

      postToken(respondingEngine(good), config = config) shouldBe passed
      postToken(respondingEngine(good.replace("0.9", "0.3")), config = config) shouldBe failed
      postToken(respondingEngine(good.replace("signup", "login")), config = config) shouldBe failed
      postToken(respondingEngine(good.replace("example.com", "other.example")), config = config) shouldBe failed
    }
  }
}
