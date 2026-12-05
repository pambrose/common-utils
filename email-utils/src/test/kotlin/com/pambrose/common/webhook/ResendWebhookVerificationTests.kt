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

package com.pambrose.common.webhook

import com.resend.core.exception.ResendException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.ktor.http.headersOf
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.MissingFieldException

/**
 * Covers [ResendWebhookMsg.verifyAndDecode] against deliveries signed here with the Svix scheme Resend uses
 * (`v1,` + Base64 HMAC-SHA256 of `{svix-id}.{svix-timestamp}.{body}`, keyed by the Base64 part of a `whsec_`
 * secret), so no request to Resend is needed.
 */
class ResendWebhookVerificationTests : StringSpec() {
  private val secret = newSecret()

  private val body =
    """
    {"type": "email.bounced", "created_at": "2026-11-22T23:41:12.126Z",
     "data": {"created_at": "2026-11-22T23:41:11.894Z", "email_id": "56761188-7520-42d8-8898-ff6fc54ce618",
              "from": "Acme <onboarding@resend.dev>", "subject": "Grüße",
              "bounce": {"message": "Mailbox does not exist", "type": "Permanent"}}}
    """.trimIndent()

  init {
    signedDeliveryTests()
    headerLookupTests()
    rejectedDeliveryTests()
    rejectedConfigurationTests()
  }

  private fun signedDeliveryTests() {
    "a correctly signed delivery verifies and decodes" {
      val msg = ResendWebhookMsg.verifyAndDecode(body, signedHeaders(body), secret)

      msg.type shouldBe "email.bounced"
      msg.data.bounce?.message shouldBe "Mailbox does not exist"
      // The signature covers the UTF-8 bytes of the body, so a non-ASCII body must verify as well.
      msg.data.subject shouldBe "Grüße"
    }

    // Svix sends several space-separated signatures while a signing secret is being rotated.
    "a delivery verifies when any of several signatures matches" {
      val headers = signedHeaders(body)
      val rotated = headers + ("svix-signature" to "v1,${sign(newSecret(), "msg_1", now(), body)} ${headers.sig}")

      ResendWebhookMsg.verifyAndDecode(body, rotated, secret).type shouldBe "email.bounced"
    }

    // A genuine delivery of an event family the models do not cover fails to decode, but only after it verified,
    // so a handler can tell a forged request (ResendException) from an unsupported event (SerializationException).
    "a correctly signed delivery of another event family throws MissingFieldException" {
      val contact =
        """{"type": "contact.created", "created_at": "2026-11-22T23:41:12.126Z", "data": {"id": "c1"}}"""

      shouldThrow<MissingFieldException> {
        ResendWebhookMsg.verifyAndDecode(contact, signedHeaders(contact), secret)
      }
    }
  }

  private fun headerLookupTests() {
    // HTTP header names are case-insensitive, and servlet containers and proxies do not preserve their case.
    "a map with differently cased header names verifies" {
      val headers = signedHeaders(body).mapKeys { (name, _) -> name.uppercase() }

      ResendWebhookMsg.verifyAndDecode(body, headers, secret).type shouldBe "email.bounced"
    }

    "Ktor Headers verify, whatever the case of their names" {
      val signed = signedHeaders(body)
      val headers =
        headersOf(
          "Svix-Id" to [signed.getValue("svix-id")],
          "SVIX-TIMESTAMP" to [signed.getValue("svix-timestamp")],
          "svix-signature" to [signed.sig],
          "Content-Type" to ["application/json"],
        )

      ResendWebhookMsg.verifyAndDecode(body, headers, secret).type shouldBe "email.bounced"
    }
  }

  private fun rejectedDeliveryTests() {
    "a tampered body is rejected" {
      val headers = signedHeaders(body)
      val forged = body.replace("Permanent", "Transient")

      shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode(forged, headers, secret) }
    }

    "a delivery signed with another secret is rejected" {
      shouldThrow<ResendException> {
        ResendWebhookMsg.verifyAndDecode(body, signedHeaders(body, signingSecret = newSecret()), secret)
      }
    }

    "a delivery whose timestamp is outside the five-minute tolerance is rejected" {
      val stale = signedHeaders(body, timestamp = now() - 301)

      shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode(body, stale, secret) }
    }

    "a delivery missing any of the three Svix headers is rejected" {
      val headers = signedHeaders(body)
      headers.keys.forEach { name ->
        shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode(body, headers - name, secret) }
      }
    }

    "an unsigned delivery is rejected" {
      shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode(body, emptyMap(), secret) }
    }
  }

  private fun rejectedConfigurationTests() {
    // A missing signing secret must fail closed rather than skip verification.
    "a blank secret rejects every delivery" {
      ["", "   "].forEach { blank ->
        shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode(body, signedHeaders(body), blank) }
      }
    }

    "an empty body is rejected" {
      shouldThrow<ResendException> { ResendWebhookMsg.verifyAndDecode("", signedHeaders(""), secret) }
    }
  }

  private val Map<String, String>.sig get() = getValue("svix-signature")

  private fun signedHeaders(
    payload: String,
    signingSecret: String = secret,
    timestamp: Long = now(),
  ): Map<String, String> =
    mapOf(
      "svix-id" to "msg_1",
      "svix-timestamp" to timestamp.toString(),
      "svix-signature" to "v1,${sign(signingSecret, "msg_1", timestamp, payload)}",
    )

  private companion object {
    fun newSecret(): String =
      "whsec_" + Base64.getEncoder().encodeToString(ByteArray(24).also(SecureRandom()::nextBytes))

    fun now(): Long = System.currentTimeMillis() / 1000

    fun sign(
      secret: String,
      id: String,
      timestamp: Long,
      payload: String,
    ): String {
      val key = Base64.getDecoder().decode(secret.removePrefix("whsec_"))
      val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
      return Base64.getEncoder().encodeToString(mac.doFinal("$id.$timestamp.$payload".toByteArray(Charsets.UTF_8)))
    }
  }
}
