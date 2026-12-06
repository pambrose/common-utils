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

package com.pambrose.common.servlet

import io.ktor.http.ContentType
import io.ktor.http.HeaderValueParam
import io.ktor.http.HttpHeaders
import io.ktor.http.toHttpDate
import io.ktor.util.date.GMTDate
import jakarta.servlet.ServletOutputStream
import jakarta.servlet.WriteListener
import jakarta.servlet.http.Cookie
import jakarta.servlet.http.HttpServletResponse
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.nio.charset.Charset
import java.util.*

/**
 * A lightweight, in-memory [HttpServletResponse] implementation that captures response headers,
 * status code, and body content written through either [getWriter] or [getOutputStream].
 *
 * This class is intended for use with [servlet] to execute a Jakarta [HttpServlet][jakarta.servlet.http.HttpServlet]
 * within a Ktor route handler. Only the subset of methods needed for typical servlet output is
 * implemented; all other methods throw [UnsupportedOperationException].
 *
 * @see servlet
 */
internal class KtorServletResponse : HttpServletResponse {
  // HTTP header field names are case-insensitive (RFC 9110 §5.1). A TreeMap with the
  // case-insensitive comparator matches header names regardless of casing while retaining
  // the first-inserted casing for getHeaderNames().
  private val headers = TreeMap<String, MutableList<String>>(String.CASE_INSENSITIVE_ORDER)
  private val buffer = ByteArrayOutputStream()
  private var statusCode: Int = HttpServletResponse.SC_OK
  private var contentTypeValue: String? = null

  // null until a character encoding is specified; getCharacterEncoding() reports UTF-8 until then.
  private var charEncodingValue: String? = null
  private var writerUsed = false
  private var streamUsed = false

  // The writer getWriter() last created, which it returns again while the charset is the same.
  private var writer: BodyWriter? = null
  private var committed = false

  private val servletOutputStream =
    object : ServletOutputStream() {
      override fun write(b: Int) {
        buffer.write(b)
      }

      override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
      ) {
        buffer.write(b, off, len)
      }

      override fun isReady(): Boolean = true

      override fun setWriteListener(writeListener: WriteListener) = Unit
    }

  internal fun getBodyBytes(): ByteArray = buffer.toByteArray()

  // The size of the body getBodyBytes() returns, without copying it.
  internal fun getBodySize(): Int = buffer.size()

  override fun getStatus(): Int = statusCode

  // As the servlet spec defines, the status, header, content type and character encoding setters have no effect once
  // the response is committed (by flushBuffer, sendError or sendRedirect).

  override fun setStatus(sc: Int) {
    if (!committed)
      statusCode = sc
  }

  // As in a servlet container, a Content-Type header is the content type: setting it sets the character encoding
  // too, reading it returns getContentType(), and it is not listed in getHeaderNames().

  // As the servlet spec defines, every header setter ignores a null name, and a null value removes the header in
  // setHeader and is ignored by addHeader. The names are nullable so that a Java caller passing null gets that
  // rather than a NullPointerException.

  override fun setHeader(
    name: String?,
    value: String?,
  ) {
    when {
      name == null || committed -> Unit
      name.isContentType() -> setContentType(value)
      value == null -> headers.remove(name)
      else -> headers[name] = [value]
    }
  }

  override fun addHeader(
    name: String?,
    value: String?,
  ) {
    when {
      name == null || value == null || committed -> Unit
      name.isContentType() -> setContentType(value)
      else -> headers.getOrPut(name) { [] }.add(value)
    }
  }

  override fun setDateHeader(
    name: String?,
    date: Long,
  ) = setHeader(name, GMTDate(date).toHttpDate())

  override fun addDateHeader(
    name: String?,
    date: Long,
  ) = addHeader(name, GMTDate(date).toHttpDate())

  override fun setIntHeader(
    name: String?,
    value: Int,
  ) = setHeader(name, value.toString())

  override fun addIntHeader(
    name: String?,
    value: Int,
  ) = addHeader(name, value.toString())

  override fun containsHeader(name: String): Boolean = getHeaders(name).isNotEmpty()

  override fun getHeader(name: String): String? = getHeaders(name).firstOrNull()

  override fun getHeaders(name: String): Collection<String> =
    if (name.isContentType()) listOfNotNull(contentType) else headers[name].orEmpty()

  override fun getHeaderNames(): Collection<String> = headers.keys

  // A null type clears the content type and the character encoding (unless getWriter() has been called, which fixes
  // the encoding), as the servlet spec defines.
  override fun setContentType(type: String?) {
    if (committed)
      return
    contentTypeValue = type
    // As in a servlet container, a charset parameter in the content type sets the character encoding.
    if (type == null)
      setCharacterEncoding(null as String?)
    else
      type.charsetParameter()?.let(::setCharacterEncoding)
  }

  // As the servlet spec requires, the content type includes the character encoding once one has been specified
  // or getWriter() has been called.
  override fun getContentType(): String? =
    contentTypeValue?.let { type ->
      if (charEncodingValue == null && !writerUsed) type else type.withCharset(characterEncoding)
    }

  // A null charset clears the encoding, as the servlet spec defines.
  override fun setCharacterEncoding(charset: String?) {
    // As in a servlet container, the encoding cannot change once getWriter() has been called.
    if (!writerUsed && !committed)
      charEncodingValue = charset
  }

  override fun getCharacterEncoding(): String = charEncodingValue ?: Charsets.UTF_8.name()

  override fun getWriter(): PrintWriter {
    check(!streamUsed) { "getOutputStream() has already been called on this response" }
    writerUsed = true
    val charset = Charset.forName(characterEncoding)
    return writer?.takeIf { it.charset == charset } ?: BodyWriter(buffer, charset).also { writer = it }
  }

  override fun getOutputStream(): ServletOutputStream {
    check(!writerUsed) { "getWriter() has already been called on this response" }
    streamUsed = true
    return servletOutputStream
  }

  // sendError and sendRedirect behave as in a servlet container: they set the status, discard any buffered
  // output (for sendRedirect, only when clearBuffer is true), and commit the response. As the servlet spec defines,
  // they throw IllegalStateException once the response is committed.

  override fun sendError(
    sc: Int,
    msg: String?,
  ) {
    checkNotCommitted()
    discardBufferedOutput()
    statusCode = sc
    committed = true
    if (!msg.isNullOrEmpty()) {
      contentTypeValue = ContentType.Text.Plain.toString()
      // Pin the encoding so the content type names the charset the message is written in.
      charEncodingValue = characterEncoding
      buffer.write(msg.toByteArray(Charset.forName(characterEncoding)))
    }
  }

  override fun sendError(sc: Int) = sendError(sc, null)

  override fun sendRedirect(location: String) = sendRedirect(location, HttpServletResponse.SC_FOUND, true)

  override fun sendRedirect(
    location: String,
    sc: Int,
    clearBuffer: Boolean,
  ) {
    checkNotCommitted()
    if (clearBuffer)
      discardBufferedOutput()
    statusCode = sc
    setHeader(HttpHeaders.Location, location)
    committed = true
  }

  override fun isCommitted(): Boolean = committed

  // The route sets Content-Length from the body it actually sends, as it does for a Content-Length header.
  override fun setContentLength(len: Int) = Unit

  override fun setContentLengthLong(len: Long) = Unit

  // The whole response is buffered until the servlet returns, so flushing only commits it.
  override fun flushBuffer() {
    committed = true
  }

  override fun resetBuffer() {
    checkNotCommitted()
    discardBufferedOutput()
  }

  // As the servlet spec defines, reset also clears the character encoding and whether getWriter() or
  // getOutputStream() has been called, so either may be called next. A writer or stream obtained before still writes
  // to the body, as in a servlet container; a writer keeps its charset.
  override fun reset() {
    resetBuffer()
    headers.clear()
    statusCode = HttpServletResponse.SC_OK
    contentTypeValue = null
    charEncodingValue = null
    writerUsed = false
    streamUsed = false
  }

  private fun checkNotCommitted() = check(!committed) { "The response has already been committed" }

  private fun discardBufferedOutput() = buffer.reset()

  // Unsupported methods below

  override fun addCookie(cookie: Cookie): Unit = throw UnsupportedOperationException()

  override fun encodeURL(url: String): String = throw UnsupportedOperationException()

  override fun encodeRedirectURL(url: String): String = throw UnsupportedOperationException()

  override fun setBufferSize(size: Int): Unit = throw UnsupportedOperationException()

  override fun getBufferSize(): Int = throw UnsupportedOperationException()

  override fun setLocale(loc: Locale): Unit = throw UnsupportedOperationException()

  override fun getLocale(): Locale = throw UnsupportedOperationException()
}

private fun String.isContentType() = equals(HttpHeaders.ContentType, ignoreCase = true)

// The charset parameter of a Content-Type value, or null when it has none or does not parse.
internal fun String.charsetParameter(): String? =
  runCatching { ContentType.parse(this).parameter("charset") }.getOrNull()

// ContentType.withCharset would add a second charset parameter, so any existing one is replaced instead.
private fun String.withCharset(charset: String): String =
  runCatching { ContentType.parse(this) }
    .map { type ->
      val params = type.parameters.filterNot { it.name.equals("charset", ignoreCase = true) }
      ContentType(type.contentType, type.contentSubtype, params + HeaderValueParam("charset", charset)).toString()
    }.getOrDefault(this)

// A writer that passes what it writes straight on to the body, so text reaches the body in the order it is written,
// whichever writer writes it, and nothing has to be flushed before the body is read. A writer obtained before reset()
// keeps writing to the body, as in a servlet container. A surrogate pair split across two writes is still encoded
// whole, since the encoder keeps a lone high surrogate until the next write.
private class BodyWriter(
  body: ByteArrayOutputStream,
  val charset: Charset,
) : PrintWriter(OutputStreamWriter(body, charset), true) {
  override fun write(c: Int) {
    super.write(c)
    flush()
  }

  override fun write(
    buf: CharArray,
    off: Int,
    len: Int,
  ) {
    super.write(buf, off, len)
    flush()
  }

  override fun write(
    s: String,
    off: Int,
    len: Int,
  ) {
    super.write(s, off, len)
    flush()
  }
}
