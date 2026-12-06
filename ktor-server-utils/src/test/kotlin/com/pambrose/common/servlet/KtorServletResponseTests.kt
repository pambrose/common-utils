@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction")

package com.pambrose.common.servlet

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import jakarta.servlet.WriteListener
import jakarta.servlet.http.Cookie
import jakarta.servlet.http.HttpServletResponse
import java.util.Locale

class KtorServletResponseTests : StringSpec() {
  init {
    statusTests()
    contentTypeTests()
    headerTests()
    outputTests()
    headerValueTests()
    encodingTests()
    bufferTests()
    redirectTests()
    committedTests()
    specContractTests()
    staleWriterTests()
  }

  private fun statusTests() {
    "setting and getting status code" {
      val response = KtorServletResponse()
      response.status shouldBe HttpServletResponse.SC_OK

      response.status = HttpServletResponse.SC_NOT_FOUND
      response.status shouldBe HttpServletResponse.SC_NOT_FOUND

      response.status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR
      response.status shouldBe HttpServletResponse.SC_INTERNAL_SERVER_ERROR
    }

    "sendError sets the status, discards buffered output, writes the message, and commits" {
      val response = KtorServletResponse()
      response.writer.print("partial output")
      response.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED, "not allowed")
      response.status shouldBe HttpServletResponse.SC_METHOD_NOT_ALLOWED
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "not allowed"
      response.contentType shouldBe "text/plain; charset=UTF-8"
      response.isCommitted shouldBe true
    }

    "sendError without a message leaves an empty body" {
      val response = KtorServletResponse()
      response.writer.print("partial output")
      response.sendError(HttpServletResponse.SC_NOT_FOUND)
      response.status shouldBe HttpServletResponse.SC_NOT_FOUND
      response.getBodyBytes().size shouldBe 0
    }
  }

  private fun contentTypeTests() {
    "setting and getting content type" {
      val response = KtorServletResponse()
      response.contentType shouldBe null

      response.setContentType("text/html")
      response.contentType shouldBe "text/html"

      response.setContentType("application/json")
      response.contentType shouldBe "application/json"
    }

    "a malformed content type is kept verbatim and leaves the character encoding alone" {
      val response = KtorServletResponse()
      response.characterEncoding = "ISO-8859-1"
      response.setContentType("bogus")
      response.characterEncoding shouldBe "ISO-8859-1"
      // The charset cannot be added to a value that does not parse, so the value is reported as given.
      response.contentType shouldBe "bogus"
      response.writer
      response.contentType shouldBe "bogus"
    }

    "a Content-Type header, in any casing, is the content type rather than a separate header" {
      val response = KtorServletResponse()
      response.containsHeader("Content-Type") shouldBe false
      response.getHeader("Content-Type") shouldBe null

      response.setHeader("content-type", "text/html; charset=ISO-8859-1")
      response.contentType shouldBe "text/html; charset=ISO-8859-1"
      response.characterEncoding shouldBe "ISO-8859-1"
      response.containsHeader("Content-Type") shouldBe true
      response.getHeader("CONTENT-TYPE") shouldBe "text/html; charset=ISO-8859-1"
      response.getHeaders("Content-Type").toList() shouldBe ["text/html; charset=ISO-8859-1"]
      response.headerNames.toList() shouldBe emptyList()

      response.addHeader("Content-Type", "application/json")
      response.getHeaders("Content-Type").toList() shouldBe ["application/json; charset=ISO-8859-1"]
      response.headerNames.toList() shouldBe emptyList()
    }
  }

  private fun headerTests() {
    "adding and getting headers" {
      val response = KtorServletResponse()
      response.containsHeader("X-Custom") shouldBe false

      response.setHeader("X-Custom", "value1")
      response.containsHeader("X-Custom") shouldBe true
      response.getHeader("X-Custom") shouldBe "value1"

      response.setHeader("X-Custom", "value2")
      response.getHeader("X-Custom") shouldBe "value2"
      response.getHeaders("X-Custom").toList() shouldBe ["value2"]

      response.addHeader("X-Custom", "value3")
      response.getHeaders("X-Custom").toList() shouldBe ["value2", "value3"]
      response.getHeader("X-Custom") shouldBe "value2"

      response.headerNames.toSet() shouldBe setOf("X-Custom")
    }

    // HTTP header field names are case-insensitive (RFC 9110 §5.1); the HttpServletResponse
    // contract treats them that way.
    "header lookups are case-insensitive" {
      val response = KtorServletResponse()
      response.setHeader("X-Foo", "a")

      response.containsHeader("x-foo") shouldBe true
      response.containsHeader("X-FOO") shouldBe true
      response.getHeader("x-foo") shouldBe "a"
      response.getHeaders("X-fOo").toList() shouldBe ["a"]
    }

    "setHeader with different casing overwrites rather than duplicating" {
      val response = KtorServletResponse()
      response.setHeader("X-Foo", "a")
      response.setHeader("x-foo", "b")

      response.getHeaders("X-Foo").toList() shouldBe ["b"]
      response.getHeader("x-FOO") shouldBe "b"
      // A single logical header, retaining the first-inserted casing.
      response.headerNames.toSet() shouldBe setOf("X-Foo")
    }

    "addHeader with different casing appends to the same header" {
      val response = KtorServletResponse()
      response.addHeader("Set-Cookie", "a")
      response.addHeader("set-cookie", "b")

      response.getHeaders("SET-COOKIE").toList() shouldBe ["a", "b"]
      response.headerNames.toSet() shouldBe setOf("Set-Cookie")
    }
  }

  private fun outputTests() {
    "writer output captures content" {
      val response = KtorServletResponse()
      val writer = response.writer
      writer.print("Hello, ")
      writer.print("World!")
      writer.flush()

      val body = response.getBodyBytes().toString(Charsets.UTF_8)
      body shouldBe "Hello, World!"
    }

    "getWriter returns the same writer on repeated calls" {
      val response = KtorServletResponse()
      val writer = response.writer
      response.writer shouldBeSameInstanceAs writer
    }

    "outputStream captures single-byte and ranged writes" {
      val response = KtorServletResponse()
      val stream = response.outputStream
      response.outputStream shouldBeSameInstanceAs stream

      stream.write('H'.code)
      stream.write("Hello".toByteArray(), 1, 4)
      stream.isReady shouldBe true
      stream.setWriteListener(mockk<WriteListener>())

      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "Hello"
    }

    "getWriter after getOutputStream throws IllegalStateException" {
      val response = KtorServletResponse()
      response.outputStream
      shouldThrow<IllegalStateException> { response.writer }
    }

    "getOutputStream after getWriter throws IllegalStateException" {
      val response = KtorServletResponse()
      response.writer
      shouldThrow<IllegalStateException> { response.outputStream }
    }
  }

  private fun headerValueTests() {
    "missing headers return null and an empty collection" {
      val response = KtorServletResponse()
      response.getHeader("X-Missing") shouldBe null
      response.getHeaders("X-Missing").toList() shouldBe emptyList()
    }

    "null header values remove or skip the header, and a null content type or encoding clears it" {
      val response = KtorServletResponse()
      response.setHeader("X-A", "1")
      response.setHeader("X-A", null)
      response.addHeader("X-B", null)
      response.containsHeader("X-A") shouldBe false
      response.containsHeader("X-B") shouldBe false
      response.contentType = "text/html; charset=ISO-8859-1"
      response.setContentType(null)
      response.contentType shouldBe null
      response.setCharacterEncoding(null as String?)
      response.characterEncoding shouldBe "UTF-8"
    }

    "int and date headers are formatted, and content length is left to the route" {
      val response = KtorServletResponse()
      response.setIntHeader("X-Count", 1)
      response.addIntHeader("X-Count", 2)
      response.setDateHeader("X-When", 1000L)
      response.addDateHeader("X-When", 2000L)
      response.setContentLength(10)
      response.setContentLengthLong(10L)
      response.getHeaders("X-Count") shouldBe listOf("1", "2")
      response.getHeaders("X-When") shouldBe listOf("Thu, 01 Jan 1970 00:00:01 GMT", "Thu, 01 Jan 1970 00:00:02 GMT")
      response.containsHeader("Content-Length") shouldBe false
    }
  }

  private fun encodingTests() {
    "character encoding defaults to UTF-8 and reflects updates" {
      val response = KtorServletResponse()
      response.characterEncoding shouldBe "UTF-8"

      response.characterEncoding = "ISO-8859-1"
      response.characterEncoding shouldBe "ISO-8859-1"
    }

    "setContentType with a charset parameter sets the character encoding the writer uses" {
      val response = KtorServletResponse()
      response.setContentType("text/html; charset=ISO-8859-1")
      response.characterEncoding shouldBe "ISO-8859-1"
      response.writer.print("caf\u00e9")
      response.getBodyBytes() shouldBe "caf\u00e9".toByteArray(Charsets.ISO_8859_1)
    }

    "getContentType includes the character encoding once it is specified or the writer is used" {
      val specified = KtorServletResponse()
      specified.setContentType("application/json")
      specified.contentType shouldBe "application/json"
      specified.characterEncoding = "ISO-8859-1"
      specified.contentType shouldBe "application/json; charset=ISO-8859-1"

      val written = KtorServletResponse()
      written.setContentType("text/plain")
      written.writer
      written.contentType shouldBe "text/plain; charset=UTF-8"
    }

    "the character encoding cannot change after getWriter is called" {
      val response = KtorServletResponse()
      response.setContentType("text/plain; charset=ISO-8859-1")
      response.writer.print("caf\u00e9")
      response.characterEncoding = "UTF-8"
      response.setContentType("text/html; charset=UTF-8")
      response.characterEncoding shouldBe "ISO-8859-1"
      response.contentType shouldBe "text/html; charset=ISO-8859-1"
      response.getBodyBytes() shouldBe "caf\u00e9".toByteArray(Charsets.ISO_8859_1)
    }
  }

  private fun bufferTests() {
    "unsupported response methods throw UnsupportedOperationException" {
      val response = KtorServletResponse()
      shouldThrow<UnsupportedOperationException> { response.addCookie(Cookie("name", "value")) }
      shouldThrow<UnsupportedOperationException> { response.encodeURL("/url") }
      shouldThrow<UnsupportedOperationException> { response.encodeRedirectURL("/url") }
      shouldThrow<UnsupportedOperationException> { response.setBufferSize(1024) }
      shouldThrow<UnsupportedOperationException> { response.bufferSize }
      shouldThrow<UnsupportedOperationException> { response.setLocale(Locale.US) }
      shouldThrow<UnsupportedOperationException> { response.locale }
    }

    "reset clears status, headers and body; flushBuffer commits, after which resetBuffer fails" {
      val response = KtorServletResponse()
      response.status = 404
      response.setHeader("X-A", "1")
      response.contentType = "text/plain"
      response.writer.print("partial")
      response.reset()
      response.status shouldBe HttpServletResponse.SC_OK
      response.containsHeader("X-A") shouldBe false
      response.getBodyBytes().size shouldBe 0
      response.writer.print("kept")
      response.flushBuffer()
      response.isCommitted shouldBe true
      shouldThrow<IllegalStateException> { response.resetBuffer() }
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "kept"
    }

    "reset before the writer is used forgets the character encoding, and flushBuffer commits without a writer" {
      val response = KtorServletResponse()
      val default = response.characterEncoding
      response.characterEncoding = "ISO-8859-1"
      response.reset()
      response.characterEncoding shouldBe default
      response.flushBuffer()
      response.isCommitted shouldBe true
    }
  }

  private fun redirectTests() {
    "sendRedirect sets a redirect status and Location header and commits" {
      val response = KtorServletResponse()
      response.sendRedirect("/elsewhere")
      response.status shouldBe HttpServletResponse.SC_FOUND
      response.getHeader("Location") shouldBe "/elsewhere"
      response.isCommitted shouldBe true

      val permanent = KtorServletResponse()
      permanent.sendRedirect("/moved", HttpServletResponse.SC_MOVED_PERMANENTLY, true)
      permanent.status shouldBe HttpServletResponse.SC_MOVED_PERMANENTLY
      permanent.getHeader("Location") shouldBe "/moved"
    }

    "sendRedirect discards a buffered body by default" {
      val response = KtorServletResponse()
      response.writer.print("partial output")
      response.sendRedirect("/elsewhere")
      response.getBodyBytes().size shouldBe 0
    }

    "sendRedirect with clearBuffer false keeps the buffered body" {
      val response = KtorServletResponse()
      response.writer.print("see other")
      response.sendRedirect("/elsewhere", HttpServletResponse.SC_SEE_OTHER, false)
      response.status shouldBe HttpServletResponse.SC_SEE_OTHER
      response.getHeader("Location") shouldBe "/elsewhere"
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "see other"
    }
  }

  // Servlet 6.1: once the response is committed, sendError and sendRedirect throw IllegalStateException, and the status,
  // header, content type and character encoding setters have no effect.
  private fun committedTests() {
    // listOf rather than a [...] literal: detekt's analyzer crashes on a collection literal holding lambdas.
    val commits =
      listOf<Pair<String, HttpServletResponse.() -> Unit>>(
        "flushBuffer" to { flushBuffer() },
        "sendError" to { sendError(HttpServletResponse.SC_NOT_FOUND) },
        "sendRedirect" to { sendRedirect("/first") },
      )

    commits.forEach { (commitBy, commit) ->
      "sendError and sendRedirect throw IllegalStateException once $commitBy has committed the response" {
        val response = KtorServletResponse()
        response.commit()
        val status = response.status
        val location = response.getHeader("Location")
        shouldThrow<IllegalStateException> { response.sendError(HttpServletResponse.SC_BAD_GATEWAY, "late") }
        shouldThrow<IllegalStateException> { response.sendError(HttpServletResponse.SC_BAD_GATEWAY) }
        shouldThrow<IllegalStateException> { response.sendRedirect("/late") }
        shouldThrow<IllegalStateException> { response.sendRedirect("/late", HttpServletResponse.SC_SEE_OTHER, true) }
        response.status shouldBe status
        response.getHeader("Location") shouldBe location
        response.getBodyBytes().size shouldBe 0
      }
    }

    "status, headers, content type and character encoding do not change once the response is committed" {
      val response = KtorServletResponse()
      response.status = HttpServletResponse.SC_CREATED
      response.setHeader("X-Set", "1")
      response.contentType = "text/plain"
      response.characterEncoding = "ISO-8859-1"
      response.flushBuffer()
      response.status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR
      response.setHeader("X-Set", "2")
      response.addHeader("X-Set", "3")
      response.setHeader("X-Set", null)
      response.setIntHeader("X-Int", 1)
      response.addIntHeader("X-Int", 2)
      response.setDateHeader("X-Date", 0L)
      response.addDateHeader("X-Date", 0L)
      response.setHeader("Content-Type", "text/html")
      response.contentType = "application/json"
      response.setContentType(null)
      response.characterEncoding = "UTF-8"
      response.status shouldBe HttpServletResponse.SC_CREATED
      response.getHeaders("X-Set").toList() shouldBe ["1"]
      response.headerNames.toList() shouldBe ["X-Set"]
      response.contentType shouldBe "text/plain; charset=ISO-8859-1"
      response.characterEncoding shouldBe "ISO-8859-1"
    }
  }

  private fun specContractTests() {
    // The Kotlin overrides took a non-null name, so a Java servlet passing null got a NullPointerException.
    "a null header name is ignored by every header setter, as the servlet spec defines" {
      val response: HttpServletResponse = KtorServletResponse()
      response.setHeader(null, "1")
      response.addHeader(null, "1")
      response.setDateHeader(null, 0L)
      response.addDateHeader(null, 0L)
      response.setIntHeader(null, 1)
      response.addIntHeader(null, 1)
      response.headerNames.shouldBeEmpty()
    }

    "setContentType(null) also clears the character encoding, unless getWriter has been called" {
      // listOf rather than a [...] literal: detekt's analyzer crashes on a collection literal holding lambdas.
      val encodingSetups =
        listOf<Pair<String, HttpServletResponse.() -> Unit>>(
          "setContentType" to { contentType = "text/html; charset=ISO-8859-1" },
          "setCharacterEncoding" to {
            contentType = "text/html"
            characterEncoding = "ISO-8859-1"
          },
        )
      encodingSetups.forEach { (method, setEncoding) ->
        withClue(method) {
          val response = KtorServletResponse()
          response.setEncoding()
          response.setContentType(null)
          response.contentType shouldBe null
          response.characterEncoding shouldBe "UTF-8"
        }
      }

      val writing = KtorServletResponse()
      writing.contentType = "text/plain; charset=ISO-8859-1"
      writing.writer
      writing.setContentType(null)
      writing.contentType shouldBe null
      writing.characterEncoding shouldBe "ISO-8859-1"
    }

    "reset clears the writer, output stream and character encoding, so either can be used next" {
      val response = KtorServletResponse()
      response.contentType = "text/plain; charset=ISO-8859-1"
      response.writer.print("partial")
      response.reset()
      response.characterEncoding shouldBe "UTF-8"
      response.outputStream.write("bytes".toByteArray())
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "bytes"
      response.reset()
      response.characterEncoding = "ISO-8859-1"
      response.characterEncoding shouldBe "ISO-8859-1"
      response.writer.print("text")
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "text"
    }
  }

  // A servlet container lets a servlet keep writing to a writer it obtained before reset().
  private fun staleWriterTests() {
    "a writer obtained before reset still writes to the body" {
      val response = KtorServletResponse()
      val writer = response.writer
      writer.print("discarded")
      response.reset()
      response.status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR
      writer.print("error")
      response.getBodySize() shouldBe 5
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "error"
    }

    "flushBuffer flushes a writer obtained before reset" {
      val response = KtorServletResponse()
      val writer = response.writer
      response.reset()
      writer.print("flushed")
      response.flushBuffer()
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "flushed"
    }

    "getWriter after reset returns the same writer while the character encoding is unchanged" {
      val response = KtorServletResponse()
      val writer = response.writer
      response.reset()
      response.writer shouldBeSameInstanceAs writer
    }

    "a writer obtained before reset keeps its own encoding when the next writer has another" {
      val response = KtorServletResponse()
      val utf8 = response.writer
      response.reset()
      response.characterEncoding = "ISO-8859-1"
      response.writer.print("\u00e9")
      response.getBodyBytes() shouldBe byteArrayOf(0xE9.toByte())
      utf8.print("\u00e9")
      response.getBodyBytes() shouldBe byteArrayOf(0xE9.toByte(), 0xC3.toByte(), 0xA9.toByte())
    }

    "sendError discards what a writer obtained before reset has written" {
      val response = KtorServletResponse()
      val writer = response.writer
      response.reset()
      writer.print("stale")
      response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "failed")
      response.getBodyBytes().toString(Charsets.UTF_8) shouldBe "failed"
    }
  }
}
