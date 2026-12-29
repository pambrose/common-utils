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

package com.pambrose.common.email

import com.resend.Resend
import com.resend.services.emails.model.CreateEmailOptions
import com.resend.services.emails.model.CreateEmailResponse
import io.github.oshai.kotlinlogging.KotlinLogging.logger

/**
 * A service that sends emails through the [Resend](https://resend.com) email API.
 *
 * @param envResendApiKey the Resend API key used for authentication.
 */
class ResendService(
  envResendApiKey: String,
) {
  // Resend.emails() allocates a new Emails service on every call, so take one here and reuse it for every send. The
  // HTTP client behind it is not this instance's own: Resend(apiKey) uses the SDK's JVM-wide default client, one
  // OkHttpClient shared by every Resend client.
  private val emails = Resend(envResendApiKey).emails()

  /**
   * Sends an email via the Resend API.
   *
   * A successful send is logged at info level with the recipient counts and the Resend message id, or at warn level
   * when Resend accepted the request but its reply holds no message id. Recipient addresses are not logged, since they
   * are personal data. A failure is thrown rather than logged, so the caller decides how to report it.
   *
   * @param from the sender email address.
   * @param to the list of recipient email addresses.
   * @param cc the list of CC recipient email addresses. Defaults to empty.
   * @param bcc the list of BCC recipient email addresses. Defaults to empty.
   * @param subject the email subject line.
   * @param html the HTML body content of the email.
   * @throws com.resend.core.exception.ResendException if Resend rejects the request (a non-2xx response).
   * @throws RuntimeException if the request cannot be delivered (DNS, connection or read timeout); the Resend SDK
   *   wraps the underlying [java.io.IOException] as its cause.
   */
  fun sendEmail(
    from: Email,
    to: List<Email>,
    cc: List<Email> = emptyList(),
    bcc: List<Email> = emptyList(),
    subject: String,
    html: String,
  ) {
    val request =
      CreateEmailOptions.builder().run {
        from(from.value)
        to(to.map { it.value })
        cc(cc.map { it.value })
        bcc(bcc.map { it.value })
        subject(subject)
        html(html)
        build()
      }
    // The SDK returns null when the body of a 2xx reply is not a JSON object, and Resend (or a proxy in front of it) has
    // taken the email by then. Failing here would lead a caller that retries to send it twice.
    val response: CreateEmailResponse? = emails.send(request)
    val messageId: String? = response?.id
    val recipients = "${to.size} to, ${cc.size} cc, and ${bcc.size} bcc recipients"

    if (messageId != null)
      logger.info { "Sent email [$messageId] to $recipients" }
    else
      logger.warn { "Sent email to $recipients, but Resend's reply holds no message id" }
  }

  private companion object {
    private val logger = logger {}
  }
}
