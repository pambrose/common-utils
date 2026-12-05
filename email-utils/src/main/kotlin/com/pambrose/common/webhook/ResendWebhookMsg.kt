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

package com.pambrose.common.webhook

import com.resend.core.exception.ResendException
import com.resend.services.webhooks.Webhooks
import com.resend.services.webhooks.model.VerifyWebhookOptions
import io.ktor.http.Headers
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Represents a webhook message received from the Resend email service.
 *
 * This is the top-level envelope containing the event type, timestamp, and event-specific [Data].
 * Decode incoming request bodies with [verifyAndDecode], which checks the Svix signature Resend sends
 * (`svix-id`, `svix-timestamp`, `svix-signature`) before decoding. [decode] decodes without that check, so a
 * handler that acts on what it returns, unverified, will accept forged events from anyone who knows the endpoint.
 * Both tolerate fields Resend adds later, and only `email.*` events decode; see [decode].
 *
 * @property createdAt the ISO 8601 timestamp when the webhook event was created.
 * @property data the event-specific payload containing email and event details.
 * @property type the event type (e.g., "email.sent", "email.bounced", "email.clicked").
 */
@Serializable
data class ResendWebhookMsg(
  @SerialName("created_at")
  val createdAt: String,
  @SerialName("data")
  val `data`: Data,
  @SerialName("type")
  val type: String,
) {
  companion object {
    // The three headers Resend's Svix signature scheme sends, under the lowercase names Webhooks.verify reads.
    private val svixHeaderNames = listOf("svix-id", "svix-timestamp", "svix-signature")

    // Webhooks.verify is a local HMAC check: it sends no request and never reads the API key, so none is given.
    private val webhooks by lazy { Webhooks("") }

    /**
     * A [Json] configured for Resend payloads, which ignores fields these models do not declare.
     *
     * [decode] and [verifyAndDecode] use it. Decode a webhook through one of them rather than by registering this
     * [Json] with Ktor's `ContentNegotiation` and calling `call.receive<ResendWebhookMsg>()`: that reads the
     * request body itself, so the raw body the signature check needs, byte for byte, is no longer available.
     */
    val json = Json { ignoreUnknownKeys = true }

    /**
     * Decodes a Resend webhook request [body] with [json], without verifying its signature.
     *
     * A request that has not been verified may be forged, so receive webhooks with [verifyAndDecode], or verify the
     * signature with the Resend SDK's `Webhooks.verify` before calling this.
     *
     * Unknown fields are ignored, so an `email.*` event carrying fields these models do not declare still decodes.
     * Only `email.*` events are supported: [Data] requires `email_id` and `from`, which other event families
     * (such as `contact.*` and `domain.*`) do not send, so their payloads throw
     * [kotlinx.serialization.MissingFieldException]. An endpoint subscribed to other events should read `type`
     * first, for example with `json.parseToJsonElement(body).jsonObject["type"]`, and decode only `email.*` ones.
     *
     * @param body the raw JSON request body
     * @return the decoded message
     * @throws kotlinx.serialization.SerializationException if [body] is not a valid webhook payload
     */
    fun decode(body: String): ResendWebhookMsg = json.decodeFromString(body)

    /**
     * Verifies a Resend webhook request's Svix signature with the Resend SDK's `Webhooks.verify`, then decodes
     * [rawBody] with [decode].
     *
     * The signature is an HMAC-SHA256 over the `svix-id` and `svix-timestamp` headers and [rawBody], keyed by the
     * webhook's signing [secret]. It is compared in constant time, and a timestamp more than five minutes from this
     * host's clock is rejected. Within those five minutes the same signed delivery verifies again, and Resend
     * resends a failed delivery with the same `svix-id`, so record the ids already handled and skip a repeat.
     *
     * Header names are matched case-insensitively. Pass the request body exactly as received, decoded from UTF-8,
     * which is what Ktor's `call.receiveText()` returns for Resend's `application/json` requests: a body that was
     * parsed and re-serialized no longer matches the signature.
     *
     * @param rawBody the request body, exactly as received
     * @param headers the request headers; only `svix-id`, `svix-timestamp` and `svix-signature` are read
     * @param secret the webhook's signing secret (`whsec_...`) from the Resend dashboard
     * @return the decoded message, once its signature has been verified
     * @throws ResendException if the signature does not verify: a header is missing, the timestamp is outside the
     *   tolerance, the signature does not match, [rawBody] is empty, or [secret] is blank or not a signing secret.
     *   Nothing is decoded then.
     * @throws SerializationException if the signature verifies but [rawBody] is not an `email.*` payload; see
     *   [decode]
     */
    @Throws(ResendException::class, SerializationException::class)
    fun verifyAndDecode(
      rawBody: String,
      headers: Map<String, String>,
      secret: String,
    ): ResendWebhookMsg =
      verifyAndDecode(rawBody, secret) { name ->
        headers[name] ?: headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
      }

    /**
     * Verifies a Resend webhook request's Svix signature, then decodes [rawBody]; the overload for Ktor's request
     * [Headers], for example `verifyAndDecode(call.receiveText(), call.request.headers, secret)`.
     *
     * Behaves exactly like the [Map] overload.
     *
     * @param rawBody the request body, exactly as received
     * @param headers the request headers; only `svix-id`, `svix-timestamp` and `svix-signature` are read
     * @param secret the webhook's signing secret (`whsec_...`) from the Resend dashboard
     * @return the decoded message, once its signature has been verified
     * @throws ResendException if the signature does not verify; nothing is decoded then
     * @throws SerializationException if the signature verifies but [rawBody] is not an `email.*` payload
     */
    @Throws(ResendException::class, SerializationException::class)
    fun verifyAndDecode(
      rawBody: String,
      headers: Headers,
      secret: String,
    ): ResendWebhookMsg = verifyAndDecode(rawBody, secret) { name -> headers[name] }

    private fun verifyAndDecode(
      rawBody: String,
      secret: String,
      header: (String) -> String?,
    ): ResendWebhookMsg {
      val options =
        VerifyWebhookOptions.builder()
          .payload(rawBody)
          .secret(secret)
          .addHeaders(svixHeaderNames.mapNotNull { name -> header(name)?.let { name to it } }.toMap())
          .build()
      webhooks.verify(options)
      return decode(rawBody)
    }
  }
}
