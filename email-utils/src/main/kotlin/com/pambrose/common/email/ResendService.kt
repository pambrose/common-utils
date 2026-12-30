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

import com.resend.core.net.impl.HttpClient
import com.resend.services.emails.Emails
import com.resend.services.emails.model.CreateEmailOptions
import io.github.oshai.kotlinlogging.KotlinLogging.logger

/**
 * A service that sends emails through the [Resend](https://resend.com) email API.
 */
class ResendService internal constructor(
  private val emails: Emails,
) {
  /**
   * Creates a service that sends with the given Resend account.
   *
   * @param envResendApiKey the Resend API key used for authentication.
   */
  constructor(envResendApiKey: String) : this(emailsFor(envResendApiKey))

  /**
   * Sends an email via the Resend API.
   *
   * A successful send is logged at info level with the recipient counts and the Resend message id. When a 2xx reply
   * holds no message id, the email may or may not have been sent: this returns normally, since sending it again could
   * deliver it twice, and logs a warning. Recipient addresses are not logged, since they are personal data. A failure is
   * thrown rather than logged, so the caller decides how to report it.
   *
   * @param from the sender email address.
   * @param to the list of recipient email addresses.
   * @param cc the list of CC recipient email addresses. Defaults to empty.
   * @param bcc the list of BCC recipient email addresses. Defaults to empty.
   * @param subject the email subject line.
   * @param html the HTML body content of the email.
   * @throws com.resend.core.exception.ResendException if Resend rejects the request (a non-2xx response), or a gateway
   *   in front of it answers with a redirect, which is not followed.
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
    // The SDK returns null when the body of a 2xx reply is not a JSON object. Either Resend took the email and something
    // replaced its reply, or a gateway answered and Resend never saw it. Failing here would lead a caller that retries to
    // send it twice in the first case, so say only that it may not have been sent.
    val messageId: String? = emails.send(request)?.id
    val recipients = "${to.size} to, ${cc.size} cc, and ${bcc.size} bcc recipients"

    if (messageId != null)
      logger.info { "Sent email [$messageId] to $recipients" }
    else
      logger.warn { "Email to $recipients may not have been sent: the reply holds no message id" }
  }

  internal companion object {
    private val logger = logger {}

    // Resend redirects no send, but a gateway in front of it can, to a sign-in page, for one, whose 200 would pass for
    // Resend's own reply. Without redirects a 3xx fails, as every other status outside 2xx does. Every service shares this
    // client, which shares the connection pool and threads of the SDK's default one.
    private val httpClient by lazy { HttpClient.getDefault().okHttpClient.newBuilder().followRedirects(false).build() }

    // The SDK's emails service, sending with that client. Resend.builder() would build one too, but it refuses a blank
    // API key, which an application that sends no email may have.
    internal fun emailsFor(
      apiKey: String,
      baseUrl: String = HttpClient.BASE_API,
    ) = Emails(apiKey, HttpClient(httpClient, baseUrl))
  }
}
