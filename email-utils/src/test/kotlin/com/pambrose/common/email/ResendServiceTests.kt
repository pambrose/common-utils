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

package com.pambrose.common.email

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.pambrose.common.email.ResendService.Companion.emailsFor
import com.resend.core.exception.ResendException
import com.resend.services.emails.Emails
import com.resend.services.emails.model.CreateEmailOptions
import com.resend.services.emails.model.CreateEmailResponse
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.slf4j.LoggerFactory
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue

// Runs block with a function that snapshots the log events emitted by the email package in the meantime.
private inline fun <T> capturingEmailLogs(block: (logs: () -> List<ILoggingEvent>) -> T): T {
  val appender = ListAppender<ILoggingEvent>().apply { start() }
  val logger = LoggerFactory.getLogger(ResendService::class.java.packageName) as Logger
  logger.addAppender(appender)
  return try {
    block { synchronized(appender) { appender.list.toList() } }
  } finally {
    logger.detachAppender(appender)
  }
}

/**
 * Pins the request-mapping, logging and exception-propagation contract of [ResendService.sendEmail]. The service gets
 * a mock of the SDK's [Emails], so no real API key or network is involved. The reply tests give it the one it builds
 * itself, pointed at a loopback server.
 */
class ResendServiceTests : StringSpec() {
  // A service whose send() captures its request and returns a response with the given id.
  private fun stubbedService(
    responseId: String = "id-1",
    captured: CapturingSlot<CreateEmailOptions> = slot(),
  ): ResendService {
    val emails = mockk<Emails>()
    every { emails.send(capture(captured)) } returns CreateEmailResponse(responseId)
    return ResendService(emails)
  }

  init {
    sendRequestTests()
    loggingTests()
    acceptedReplyTests()
    rejectedReplyTests()
  }

  private fun sendRequestTests() {
    "sendEmail maps from/to/cc/bcc/subject/html onto the Resend request as .value strings" {
      val captured = slot<CreateEmailOptions>()

      stubbedService(responseId = "id-123", captured = captured).sendEmail(
        from = Email("Sender@Example.com"),
        to = [Email("a@example.com"), Email("b@example.com")],
        cc = [Email("cc@example.com")],
        bcc = [Email("bcc@example.com")],
        subject = "Hello",
        html = "<h1>Hi</h1>",
      )

      val req = captured.captured
      req.from shouldBe "Sender@Example.com"
      req.to shouldBe ["a@example.com", "b@example.com"]
      req.cc shouldBe ["cc@example.com"]
      req.bcc shouldBe ["bcc@example.com"]
      req.subject shouldBe "Hello"
      req.html shouldBe "<h1>Hi</h1>"
    }

    // An app that sends no email may leave its key empty, and must still start.
    "a service can be created with a blank API key" {
      ResendService("")
    }

    "sendEmail builds a valid request with empty (defaulted) cc and bcc" {
      val captured = slot<CreateEmailOptions>()

      // cc and bcc omitted -> exercise the emptyList() defaults
      stubbedService(responseId = "id-456", captured = captured).sendEmail(
        from = Email("from@example.com"),
        to = [Email("only@example.com")],
        subject = "Subj",
        html = "<p>body</p>",
      )

      val req = captured.captured
      req.to shouldBe ["only@example.com"]
      req.cc shouldBe emptyList()
      req.bcc shouldBe emptyList()
    }
  }

  private fun loggingTests() {
    // Recipient addresses are personal data, so routine logs carry counts and the message id instead.
    "a successful send logs counts and the response id, never recipient addresses" {
      val events =
        capturingEmailLogs { logs ->
          stubbedService(responseId = "id-123").sendEmail(
            from = Email("from@example.com"),
            to = [Email("first@example.com"), Email("second@example.com")],
            cc = [Email("cc@example.com")],
            bcc = [Email("bcc@example.com")],
            subject = "Subj",
            html = "<p>x</p>",
          )
          logs()
        }

      val message = events.single { it.level == Level.INFO }.formattedMessage
      message shouldBe "Sent email [id-123] to 2 to, 1 cc, and 1 bcc recipients"
      message shouldNotContain "@example.com"
    }

    // The caller logs the exception it catches; logging it here too would report every failure twice.
    "sendEmail rethrows the exception thrown by send() without logging it" {
      val emails = mockk<Emails>()
      every { emails.send(any()) } throws ResendException("send failed")

      val events =
        capturingEmailLogs { logs ->
          shouldThrow<ResendException> { ResendService(emails).sendTestEmail() }.message shouldBe "send failed"
          logs()
        }

      events.count { it.level == Level.ERROR } shouldBe 0
    }
  }

  // Runs block with a service that sends to a loopback server, which answers /emails with reply and any other path with
  // a 200, and with a function that lists the requests the server got.
  private fun <T> withServer(
    reply: (HttpExchange) -> Unit,
    block: ResendService.(requests: () -> List<String>) -> T,
  ): T {
    val requests = ConcurrentLinkedQueue<String>()
    val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
    server.createContext("/") { exchange ->
      exchange.use {
        requests += "${it.requestMethod} ${it.requestURI}"
        it.requestBody.readAllBytes()
        if (it.requestURI.path == "/emails") reply(it) else it.send(200, "<html>Sign in</html>")
      }
    }
    server.start()
    return try {
      ResendService(emailsFor("test-api-key", "http://127.0.0.1:${server.address.port}")).block { requests.toList() }
    } finally {
      server.stop(0)
    }
  }

  private fun HttpExchange.send(
    status: Int,
    body: String,
  ) {
    val bytes = body.toByteArray()
    // A length of -1 sends no body; 0 would mean a chunked one.
    sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
    responseBody.write(bytes)
  }

  // What sendEmail logs when the server answers its one request with a 200 and body.
  private fun eventsForReply(body: String): List<ILoggingEvent> =
    withServer({ it.send(200, body) }) { requests ->
      capturingEmailLogs { logs ->
        sendTestEmail()
        requests() shouldBe ["POST /emails"]
        logs()
      }
    }

  private fun ResendService.sendTestEmail() =
    sendEmail(
      from = Email("from@example.com"),
      to = [Email("to@example.com")],
      subject = "Subj",
      html = "<p>x</p>",
    )

  // The SDK returns null for all of these but the last. Resend may have taken the email by then, so an exception would
  // lead a caller that retries to send it twice.
  private fun acceptedReplyTests() {
    listOf(
      "" to "no body",
      "null" to "a null body",
      "[]" to "an array",
      "<html></html>" to "HTML",
      "{}" to "an object without an id",
    ).forEach { (body, description) ->
      "sendEmail returns after a 200 with $description, and logs that the email may not have been sent" {
        eventsForReply(body).map { it.level to it.formattedMessage } shouldBe
          [
            Level.WARN to
              "Email to 1 to, 0 cc, and 0 bcc recipients may not have been sent: the reply holds no message id",
          ]
      }
    }

    "sendEmail logs the message id the real SDK reads from the reply" {
      eventsForReply("""{"id":"id-789"}""").single().formattedMessage shouldBe
        "Sent email [id-789] to 1 to, 0 cc, and 0 bcc recipients"
    }
  }

  // Resend redirects no send, but a gateway in front of it can. Its sign-in page answers 200, which is no sign that
  // the email was sent.
  private fun rejectedReplyTests() {
    listOf(302, 307).forEach { status ->
      "sendEmail throws for a $status redirect instead of following it" {
        val redirect = { exchange: HttpExchange ->
          exchange.responseHeaders.add("Location", "/sign-in")
          exchange.send(status, "")
        }
        withServer(redirect) { requests ->
          capturingEmailLogs { logs ->
            shouldThrow<ResendException> { sendTestEmail() }.statusCode shouldBe status
            logs().shouldBeEmpty()
          }
          requests() shouldBe ["POST /emails"]
        }
      }
    }
  }
}
