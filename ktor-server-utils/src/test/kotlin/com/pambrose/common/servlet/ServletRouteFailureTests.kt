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

package com.pambrose.common.servlet

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.pambrose.common.body
import com.pambrose.common.headerValues
import com.pambrose.common.rawHttpExchange
import com.pambrose.common.statusCode
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.CallFailed
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import jakarta.servlet.ServletConfig
import jakarta.servlet.ServletException
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import org.slf4j.LoggerFactory
import kotlin.concurrent.atomics.AtomicReference

// Stands in for the internal detail a failing servlet's exception, or a value echoed into a header, can carry.
private const val SECRET = "jdbc:postgresql://admin:hunter2@db.internal:5432/prod"

// Ktor's default handler answers an unhandled exception with a 500 whose body is the exception's message, and an
// invalid header value set by the servlet fails the call the same way, with the value in the message. Route.servlet
// answers these itself with a bare 500. These tests read the raw response from a real CIO server, the engine the
// service-utils admin server uses.
class ServletRouteFailureTests : StringSpec() {
  init {
    servletExceptionTests()
    invalidHeaderTests()
    logTests()
    cancellationTests()
    committedResponseTests()
  }

  // Sends `GET /s` to a CIO server with [servlet] mounted at /s, and returns the raw response.
  private suspend fun exchange(servlet: HttpServlet): String =
    rawHttpExchange("GET /s HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n") {
      routing { servlet("/s", servlet) }
    }

  // A 500 with an empty body, no Content-Type and nothing of SECRET anywhere in it.
  private fun String.shouldBeBare500() {
    this shouldNotContain SECRET
    statusCode shouldBe HttpServletResponse.SC_INTERNAL_SERVER_ERROR
    headerValues("Content-Type").shouldBeEmpty()
    headerValues("Content-Length") shouldBe ["0"]
    body shouldBe ""
  }

  private fun servletExceptionTests() {
    "a servlet exception gets a 500 with an empty body rather than the exception's message" {
      exchange(FailingServlet { ServletException("Cannot reach $SECRET") }).shouldBeBare500()
    }

    "an Error thrown by the servlet gets the same bare 500" {
      exchange(FailingServlet { AssertionError(SECRET) }).shouldBeBare500()
    }

    "the servlet's exception is logged at error with its stack trace, naming the servlet and the request" {
      val events =
        capturingServletLogs { logs ->
          exchange(FailingServlet { ServletException(SECRET) }).shouldBeBare500()
          logs()
        }
      events.single { it.level == Level.ERROR }.apply {
        formattedMessage shouldContain FailingServlet::class.java.name
        formattedMessage shouldContain "GET /s"
        throwableProxy.shouldNotBeNull().apply {
          className shouldBe ServletException::class.java.name
          message shouldBe SECRET
          stackTraceElementProxyArray.shouldNotBeEmpty()
        }
      }
    }
  }

  private fun invalidHeaderTests() {
    // As in the audit's probe: a location built from request input, with CR LF and a header after it.
    "a CR LF in a sendRedirect location gets a bare 500, with neither the value nor an injected header" {
      exchange(HeaderServlet { sendRedirect("/next\r\nSet-Cookie: $SECRET") }).apply {
        shouldBeBare500()
        headerValues("Location").shouldBeEmpty()
        headerValues("Set-Cookie").shouldBeEmpty()
      }
    }

    // Ktor checks each header as it is set, so without checking them all first, the headers set before the invalid
    // one would go out on the 500.
    "an invalid header name or value gets a bare 500 carrying none of the servlet's headers" {
      val invalidHeaders =
        listOf<Pair<String, HttpServletResponse.() -> Unit>>(
          "a value holding LF" to { setHeader("X-Echo", "a\n$SECRET") },
          "a name holding a space" to { setHeader("X Echo", SECRET) },
          "a value added with addHeader" to { addHeader("X-Echo", "a\r$SECRET") },
        )
      invalidHeaders.forEach { (case, setInvalidHeader) ->
        withClue(case) {
          val servlet =
            HeaderServlet {
              setHeader("Cache-Control", "no-store")
              setInvalidHeader()
              setHeader("X-Valid", "yes")
            }
          exchange(servlet).apply {
            shouldBeBare500()
            headerValues("Cache-Control").shouldBeEmpty()
            headerValues("X-Valid").shouldBeEmpty()
          }
        }
      }
    }

    // Ktor parses such a content type (one with no space, comma or second slash), and then fails only once the
    // response is committed, so nothing at all is sent.
    "a content type holding CR LF gets a bare 500" {
      exchange(HeaderServlet { contentType = "text/plain\r\nX-Injected:yes" }).apply {
        shouldBeBare500()
        headerValues("X-Injected").shouldBeEmpty()
      }
    }
  }

  // A value the servlet set can hold request input, so the log leaves it out rather than let CR LF forge log lines.
  private fun logTests() {
    "the log names the servlet and the invalid header, but not its value" {
      val events =
        capturingServletLogs { logs ->
          exchange(HeaderServlet { sendRedirect("/next\r\n$SECRET") }).shouldBeBare500()
          logs()
        }
      events.single { it.level == Level.ERROR }.apply {
        val logged = formattedMessage + throwableProxy?.message
        logged shouldContain HeaderServlet::class.java.name
        logged shouldContain "Location"
        logged shouldNotContain SECRET
      }
    }

    "a content type that does not parse is logged with the servlet's name, but not the value" {
      val events =
        capturingServletLogs { logs ->
          val servlet =
            HeaderServlet {
              contentType = "bogus\r\nINFO forged $SECRET"
              writer.print("x")
            }
          exchange(servlet).apply {
            statusCode shouldBe HttpServletResponse.SC_OK
            headerValues("Content-Type") shouldBe ["application/octet-stream"]
            body shouldBe "x"
          }
          logs()
        }
      events.single { it.level == Level.WARN }.formattedMessage.apply {
        this shouldContain HeaderServlet::class.java.name
        this shouldNotContain SECRET
        this shouldNotContain "\n"
      }
    }

    // A wrapper, such as service-utils' filter chain, keeps the name of the servlet it wraps, which a container would
    // log rather than the wrapper's class.
    "the log names the servlet by the name in the config it keeps, or by its class when it keeps none" {
      val renamed = NamedServlet(keepConfig = true)
      val unnamed = NamedServlet(keepConfig = false)
      listOf(renamed to "the-wrapped-servlet", unnamed to NamedServlet::class.java.name).forEach { (servlet, name) ->
        val message =
          capturingServletLogs { logs ->
            exchange(servlet).shouldBeBare500()
            logs().single { it.level == Level.ERROR }.formattedMessage
          }
        message shouldContain "Servlet $name failed on GET /s"
      }
    }
  }

  private fun cancellationTests() {
    // withContext runs the servlet in a scoped coroutine, which hands the exception back without cancelling the call.
    "a CancellationException the servlet throws while its call is active gets the same bare 500, and is logged" {
      val events =
        capturingServletLogs { logs ->
          exchange(FailingServlet { CancellationException(SECRET) }).shouldBeBare500()
          logs()
        }
      events.single { it.level == Level.ERROR }.throwableProxy.shouldNotBeNull().apply {
        className shouldBe CancellationException::class.java.name
        message shouldBe SECRET
      }
    }

    // The rest of the call runs in a scope whose Job the servlet cancels. Its cancellation must reach the interceptor
    // that opened the scope, which answers 503, rather than become the route's 500.
    "a call cancelled while its servlet runs gets no 500 from the route, and its cancellation propagates" {
      val endings = listOf<Pair<String, () -> Unit>>("returns" to {}, "throws" to { throw CancellationException() })
      endings.forEach { (ending, finish) ->
        withClue("a servlet that cancels its call and $ending") {
          val callJob = AtomicReference<Job?>(null)
          val propagated = AtomicReference<Throwable?>(null)
          val events =
            capturingServletLogs { logs ->
              testApplication {
                application {
                  intercept(ApplicationCallPipeline.Plugins) {
                    try {
                      coroutineScope {
                        callJob.store(coroutineContext.job)
                        proceed()
                      }
                    } catch (e: CancellationException) {
                      propagated.store(e)
                      call.respond(HttpStatusCode.ServiceUnavailable)
                    }
                  }
                }
                val servlet =
                  HeaderServlet {
                    callJob.load().shouldNotBeNull().cancel()
                    finish()
                  }
                routing { servlet("/s", servlet) }
                client.get("/s").status shouldBe HttpStatusCode.ServiceUnavailable
              }
              logs()
            }
          propagated.load().shouldBeInstanceOf<CancellationException>()
          events.filter { it.level == Level.ERROR }.shouldBeEmpty()
        }
      }
    }
  }

  private fun committedResponseTests() {
    // Nothing more can be sent once the response is committed, so the failure is left to Ktor, which logs it and
    // sends nothing (DefaultEnginePipeline's tryRespondError).
    "a failure after the servlet's response is sent reaches Ktor, and the response stands" {
      val failure = AtomicReference<Throwable?>(null)
      testApplication {
        application {
          install(
            createApplicationPlugin("FailAfterSend") {
              on(ResponseSent) { throw IllegalStateException(SECRET) }
              on(CallFailed) { _, cause -> failure.store(cause) }
            },
          )
        }
        routing { servlet("/s", HeaderServlet { writer.print("ok") }) }
        client.get("/s").apply {
          status shouldBe HttpStatusCode.OK
          bodyAsText() shouldBe "ok"
        }
      }
      failure.load().shouldBeInstanceOf<IllegalStateException>().message shouldBe SECRET
    }
  }

  // Runs block with a function that snapshots the events logged under this package in the meantime.
  private inline fun <T> capturingServletLogs(block: (logs: () -> List<ILoggingEvent>) -> T): T {
    val appender = ListAppender<ILoggingEvent>().apply { start() }
    val logger = LoggerFactory.getLogger(KtorServletResponse::class.java.packageName) as Logger
    logger.addAppender(appender)
    return try {
      block { synchronized(appender) { appender.list.toList() } }
    } finally {
      logger.detachAppender(appender)
    }
  }

  // Throws what [failure] returns from doGet, after writing output and a header that must not reach the client.
  private class FailingServlet(
    private val failure: () -> Throwable,
  ) : HttpServlet() {
    override fun doGet(
      req: HttpServletRequest,
      resp: HttpServletResponse,
    ) {
      resp.setHeader("X-Partial", "true")
      resp.contentType = "text/plain"
      resp.writer.print("partial output")
      throw failure()
    }
  }

  // Throws from doGet. With [keepConfig], it keeps its config under another name, as a wrapper does; without it, it
  // keeps none, as a servlet whose init(ServletConfig) skips super.init does.
  private class NamedServlet(
    private val keepConfig: Boolean,
  ) : HttpServlet() {
    override fun init(config: ServletConfig) {
      if (keepConfig)
        super.init(
          object : ServletConfig by config {
            override fun getServletName() = "the-wrapped-servlet"
          },
        )
    }

    override fun doGet(
      req: HttpServletRequest,
      resp: HttpServletResponse,
    ): Unit = throw ServletException(SECRET)
  }

  // Applies [configure] to the response. HttpServlet.doHead runs doGet, so it answers HEAD as well.
  private class HeaderServlet(
    private val configure: HttpServletResponse.() -> Unit,
  ) : HttpServlet() {
    override fun doGet(
      req: HttpServletRequest,
      resp: HttpServletResponse,
    ) {
      resp.configure()
    }
  }
}
