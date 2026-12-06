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

package com.pambrose.util

import com.pambrose.common.util.ContentSource
import com.pambrose.common.util.FileSource
import com.pambrose.common.util.GitHubFile
import com.pambrose.common.util.GitHubRepo
import com.pambrose.common.util.GitLabFile
import com.pambrose.common.util.GitLabRepo
import com.pambrose.common.util.OwnerType
import com.pambrose.common.util.UrlSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import kotlinx.coroutines.delay

// SA-002: UrlSource followed a redirect to any host, had no deadline for the whole fetch, and read any body whole.
class UrlSourceLimitsTests : StringSpec() {
  init {
    redirectTests()
    otherStatusTests()
    repositoryRedirectTests()
    maxBytesTests()
    fetchTimeoutTests()
    abandonedFetchTests()
    javaCallerTests()
  }

  private fun redirectTests() {
    "a redirect is not followed by default, and fails naming its status" {
      withServers { target, internalHits ->
        val error = shouldThrow<ProtocolException> { UrlSource("$target/redirect").content }
        error.message shouldBe "HTTP 302 redirect from $target/redirect was not followed: followRedirects is false"
        internalHits.load() shouldBe 0
      }
    }

    "a redirect failure names the URL without its user info, query or fragment" {
      withServers { target, _ ->
        val url = target.replace("http://", "http://app:pw-s3cret@") + "/redirect?token=s3cret#frag"
        val message = shouldThrow<ProtocolException> { UrlSource(url).content }.message.orEmpty()
        message shouldContain "$target/redirect "
        message shouldNotContain "s3cret"
        message shouldNotContain "token"
        message shouldNotContain "frag"
      }
    }

    "followRedirects = true follows a redirect to another port" {
      withServers { target, internalHits ->
        UrlSource("$target/redirect", followRedirects = true).content shouldBe INTERNAL_BODY
        internalHits.load() shouldBe 1
      }
    }

    // HttpURLConnection never follows a redirect between http and https; its page used to be returned as content.
    "a redirect that is not followed fails even with followRedirects = true" {
      withServers { target, _ ->
        shouldThrow<ProtocolException> {
          UrlSource("$target/to-https", followRedirects = true).content
        }.message shouldBe
          "HTTP 301 redirect from $target/to-https was not followed: HttpURLConnection does not follow a redirect " +
          "that changes the protocol, such as from http to https"
      }
    }
  }

  // A 3xx response is never content, so each fails, but only a redirect's message may blame followRedirects.
  private fun otherStatusTests() {
    "a 308 redirect, which HttpURLConnection never follows, fails the same way with either setting" {
      withServers { target, internalHits ->
        listOf(false, true).forEach { follow ->
          shouldThrow<ProtocolException> {
            UrlSource("$target/permanent", followRedirects = follow).content
          }.message shouldBe
            "HTTP 308 redirect from $target/permanent was not followed: HttpURLConnection does not follow a 308 " +
            "redirect"
        }
        internalHits.load() shouldBe 0
      }
    }

    "a 3xx response that is not a redirect fails as neither content nor a redirect, with either setting" {
      withServers { target, internalHits ->
        listOf("not-modified" to 304, "no-location" to 300, "unknown-3xx" to 399).forEach { (path, status) ->
          listOf(false, true).forEach { follow ->
            shouldThrow<ProtocolException> {
              UrlSource("$target/$path", followRedirects = follow).content
            }.message shouldBe "HTTP $status response from $target/$path is neither content nor a redirect"
          }
        }
        internalHits.load() shouldBe 0
      }
    }
  }

  private fun repositoryRedirectTests() {
    "repository sources do not follow redirects unless asked to" {
      withServers { target, internalHits ->
        val host = target.removePrefix("http://")
        val gitHub = GitHubRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)
        val gitLab = GitLabRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)

        shouldThrow<ProtocolException> { gitHub.file("main/src/App.kt").content }
        shouldThrow<ProtocolException> { GitHubFile(gitHub, "main", "src", "App.kt").content }
        shouldThrow<ProtocolException> { gitLab.file("main/src/App.kt", 1.seconds, 2.seconds).content }
        shouldThrow<ProtocolException> { GitLabFile(gitLab, "main", "src", "App.kt").content }
        internalHits.load() shouldBe 0

        gitHub.file("main/src/App.kt", followRedirects = true).content shouldBe INTERNAL_BODY
        GitHubFile(gitHub, "main", "src", "App.kt", followRedirects = true).content shouldBe INTERNAL_BODY
        gitLab.file("main/src/App.kt", followRedirects = true).content shouldBe INTERNAL_BODY
        GitLabFile(gitLab, "main", "src", "App.kt", followRedirects = true).content shouldBe INTERNAL_BODY
        internalHits.load() shouldBe 4
      }
    }

    "repository sources take maxBytes and fetchTimeout" {
      withServers { target, _ ->
        val host = target.removePrefix("http://")
        val gitHub = GitHubRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)
        val gitLab = GitLabRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)
        val limit = BIG - 1L

        shouldThrow<IOException> { gitHub.file("main/big", maxBytes = limit, fetchTimeout = 5.seconds).content }
        shouldThrow<IOException> { GitHubFile(gitHub, "main", "", "big", maxBytes = limit).content }
        shouldThrow<IOException> { gitLab.file("main/big", maxBytes = limit).content }
        shouldThrow<IOException> { GitLabFile(gitLab, "main", "", "big", maxBytes = limit).content }
        gitHub.file("main/big", maxBytes = BIG.toLong()).content.length shouldBe BIG
      }
    }
  }

  private fun maxBytesTests() {
    "maxBytes rejects a body larger than the limit, with or without a Content-Length" {
      withServers { target, _ ->
        for (path in ["/big", "/big-chunked"]) {
          UrlSource("$target$path", maxBytes = BIG.toLong()).content.length shouldBe BIG
          val error = shouldThrow<IOException> { UrlSource("$target$path?token=s3cret", maxBytes = BIG - 1L).content }
          error.message shouldBe "Content from $target$path is larger than ${BIG - 1} bytes"
        }
      }
    }

    "maxBytes applies to a file URL too, and an error status keeps its exception" {
      val url = tempFileUrl("12345")
      UrlSource(url, maxBytes = 5).content shouldBe "12345"
      shouldThrow<IOException> { UrlSource(url, maxBytes = 4).content }.message shouldContain "larger than 4 bytes"
      withServers { target, _ ->
        // The 404 page is larger than maxBytes, but the status is what fails the fetch, as it did before.
        shouldThrow<FileNotFoundException> { UrlSource("$target/missing", maxBytes = 1).content }
      }
    }

    "a negative maxBytes or fetchTimeout is rejected when the source is created" {
      shouldThrow<IllegalArgumentException> { UrlSource("file:/tmp/x", maxBytes = -1) }.message shouldBe
        "maxBytes must not be negative but was -1"
      shouldThrow<IllegalArgumentException> { UrlSource("file:/tmp/x", fetchTimeout = (-1).seconds) }.message shouldBe
        "fetchTimeout must not be negative but was -1s"
    }
  }

  private fun fetchTimeoutTests() {
    // 12 bytes 50 ms apart take three times the read timeout, which bounds each read and not the whole fetch.
    "readTimeout does not bound a trickled fetch, but fetchTimeout does" {
      LoopbackHttpServer { it.trickle(bytes = 12) }.use { server ->
        UrlSource(server.url, readTimeout = 200.milliseconds).content shouldBe "x".repeat(12)
      }
      LoopbackHttpServer { it.trickle(bytes = 100) }.use { server ->
        val (error, elapsed) =
          measureTimedValue {
            shouldThrow<SocketTimeoutException> {
              UrlSource("${server.url}/slow?token=s3cret", readTimeout = 1.seconds, fetchTimeout = 300.milliseconds)
                .content
            }
          }
        error.message shouldBe "Fetching ${server.url}/slow did not complete within 300ms"
        elapsed shouldBeLessThan 2.seconds
      }
    }

    "a fetch that ends in time returns its content, and its failures keep their types" {
      withServers { target, _ ->
        UrlSource("$target/content", fetchTimeout = 5.seconds).content shouldBe "content"
        shouldThrow<FileNotFoundException> { UrlSource("$target/missing", fetchTimeout = 5.seconds).content }
        shouldThrow<ProtocolException> { UrlSource("$target/redirect", fetchTimeout = 5.seconds).content }
        shouldThrow<IOException> { UrlSource("$target/big", fetchTimeout = 5.seconds, maxBytes = 1).content }
      }
    }

    "a zero or infinite fetchTimeout means none" {
      val url = tempFileUrl("no deadline")
      UrlSource(url, fetchTimeout = Duration.ZERO).content shouldBe "no deadline"
      UrlSource(url, fetchTimeout = Duration.INFINITE).content shouldBe "no deadline"
    }
  }

  private fun abandonedFetchTests() {
    "a fetch abandoned while reading the body releases its connection" {
      val released = CountDownLatch(1)
      LoopbackHttpServer { it.trickle(bytes = 200, released = released) }.use { server ->
        shouldThrow<SocketTimeoutException> {
          UrlSource(server.url, readTimeout = 2.seconds, fetchTimeout = 200.milliseconds).content
        }
        released.await(5, TimeUnit.SECONDS) shouldBe true
      }
    }

    // A server that never finishes its headers: readTimeout never fires, and only closing the socket ends the read.
    "a fetch abandoned while reading the response headers releases its connection" {
      ServerSocket(0, 0, LOOPBACK).use { listener ->
        val released = CountDownLatch(1)
        thread(isDaemon = true) { listener.trickleHeaders(released) }
        val elapsed =
          measureTime {
            shouldThrow<SocketTimeoutException> {
              UrlSource(listener.url, readTimeout = 2.seconds, fetchTimeout = 200.milliseconds).content
            }
          }
        elapsed shouldBeLessThan 2.seconds
        released.await(5, TimeUnit.SECONDS) shouldBe true
      }
    }

    // disconnect() cannot end a read in progress. With no readTimeout, the fetchTimeout, which caps each read, ends
    // one that would never return, and with it the fetch's thread.
    "the thread of a fetch abandoned in a read that never returns ends, even with no readTimeout" {
      ServerSocket(0, 0, LOOPBACK).use { listener ->
        thread(isDaemon = true) { listener.stallBody() }
        val earlier = fetchThreads()
        shouldThrow<SocketTimeoutException> {
          UrlSource(listener.url, readTimeout = Duration.INFINITE, fetchTimeout = 200.milliseconds).content
        }
        (fetchThreads() - earlier).forEach { worker ->
          worker.join(3_000)
          worker.isAlive shouldBe false
        }
      }
    }

    // An IOException, like every failure of content, so a Java caller catches it; the interrupt status stays set.
    "waiting for a fetch with a fetchTimeout can be interrupted, which fails with an InterruptedIOException" {
      // Nothing accepts the connection, so the request waits in the backlog for a reply that never comes.
      ServerSocket(0, 0, LOOPBACK).use { listener ->
        val failure = AtomicReference<Throwable?>(null)
        val stillInterrupted = AtomicBoolean(false)
        val caller =
          thread {
            val error = runCatching { UrlSource(listener.url, fetchTimeout = 10.seconds).content }.exceptionOrNull()
            stillInterrupted.store(Thread.currentThread().isInterrupted)
            failure.store(error)
          }
        delay(200.milliseconds)
        caller.interrupt()
        caller.join(2_000)
        caller.isAlive shouldBe false
        failure.load().shouldBeInstanceOf<InterruptedIOException>().apply {
          message shouldBe "Fetching ${listener.url} was interrupted"
          cause.shouldBeInstanceOf<InterruptedException>()
        }
        stillInterrupted.load() shouldBe true
      }
    }
  }

  // Java callers, which cannot pass the Kotlin Duration parameters, use the java.time.Duration constructor.
  private fun javaCallerTests() {
    // Without the declaration, javac rejects a catch of IOException around getContent() as unreachable.
    "content declares IOException, so Java callers can catch it" {
      listOf(ContentSource::class, FileSource::class, UrlSource::class).forEach { type ->
        type.java.getMethod("getContent").exceptionTypes.toList() shouldBe [IOException::class.java]
      }
    }

    "Java callers can set every limit" {
      withServers { target, _ ->
        val oneSecond = java.time.Duration.ofSeconds(1)
        UrlSource("$target/redirect", oneSecond, oneSecond, oneSecond, BIG.toLong(), true).content shouldBe
          INTERNAL_BODY
        shouldThrow<IOException> { UrlSource("$target/big", oneSecond, oneSecond, oneSecond, 1L, false).content }
        shouldThrow<ProtocolException> {
          UrlSource("$target/redirect", oneSecond, oneSecond, java.time.Duration.ZERO, 1L, false).content
        }
      }
    }

    "Java callers can set every limit on repository sources" {
      withServers { target, internalHits ->
        val host = target.removePrefix("http://")
        val gitHub = GitHubRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)
        val gitLab = GitLabRepo(OwnerType.User, "owner", "repo", scheme = "http://", domainName = host)
        val oneSecond = java.time.Duration.ofSeconds(1)
        val none = java.time.Duration.ZERO
        val all = BIG.toLong()

        gitHub.file("main/src/App.kt", oneSecond, oneSecond, oneSecond, all, true).content shouldBe INTERNAL_BODY
        GitHubFile(gitHub, "main", "src", "App.kt", oneSecond, oneSecond, none, all, true).content shouldBe
          INTERNAL_BODY
        GitLabFile(gitLab, "main", "src", "App.kt", oneSecond, oneSecond, oneSecond, all, true).content shouldBe
          INTERNAL_BODY
        internalHits.load() shouldBe 3

        shouldThrow<ProtocolException> {
          gitLab.file("main/src/App.kt", oneSecond, oneSecond, none, all, false).content
        }
        shouldThrow<IOException> { gitHub.file("main/big", oneSecond, oneSecond, none, all - 1, false).content }
        shouldThrow<IOException> {
          GitHubFile(gitHub, "main", "", "big", oneSecond, oneSecond, none, 1L, false).content
        }
        shouldThrow<IOException> {
          GitLabFile(gitLab, "main", "", "big", oneSecond, oneSecond, none, 1L, false).content
        }
        internalHits.load() shouldBe 3
      }
    }
  }

  private inline fun withServers(block: (target: String, internalHits: AtomicInt) -> Unit) {
    val internalHits = AtomicInt(0)
    LoopbackHttpServer {
      internalHits.incrementAndFetch()
      it.respond(200, INTERNAL_BODY)
    }.use { internal ->
      LoopbackHttpServer { it.route(internal.url) }.use { target -> block(target.url, internalHits) }
    }
  }

  private fun HttpExchange.route(internalUrl: String) {
    when (requestURI.path) {
      "/content" -> {
        respond(200, "content")
      }

      "/redirect", "/raw/owner/repo/main/src/App.kt", "/owner/repo/-/raw/main/src/App.kt" -> {
        redirect(302, "$internalUrl/admin")
      }

      "/to-https" -> {
        redirect(301, "https://127.0.0.1:1/x")
      }

      "/permanent" -> {
        redirect(308, "$internalUrl/admin")
      }

      "/not-modified" -> {
        responseHeaders.add("Location", "$internalUrl/admin")
        // A 304 carries no body, which -1 asks for.
        sendResponseHeaders(304, -1)
      }

      "/no-location" -> {
        respond(300, "choices")
      }

      "/unknown-3xx" -> {
        redirect(399, "$internalUrl/admin")
      }

      "/big", "/raw/owner/repo/main/big", "/owner/repo/-/raw/main/big" -> {
        respond(200, "x".repeat(BIG))
      }

      "/big-chunked" -> {
        respond(200, "x".repeat(BIG), chunked = true)
      }

      "/missing" -> {
        respond(404, "missing ".repeat(100))
      }

      else -> {
        respond(500, "unexpected path")
      }
    }
  }

  private companion object {
    const val BIG = 1_000
    const val INTERNAL_BODY = "INTERNAL-ONLY-RESPONSE"
    val LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")
  }

  // Serves each exchange on a thread of its own, so a slow handler holds up no other request.
  private class LoopbackHttpServer(
    handler: (HttpExchange) -> Unit,
  ) : AutoCloseable {
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    private val server =
      HttpServer.create(InetSocketAddress(LOOPBACK, 0), 0).apply {
        createContext("/") { exchange ->
          try {
            handler(exchange)
          } finally {
            exchange.close()
          }
        }
        executor = pool
        start()
      }

    val url = "http://127.0.0.1:${server.address.port}"

    override fun close() {
      server.stop(0)
      pool.shutdownNow()
    }
  }
}

private val ServerSocket.url get() = "http://127.0.0.1:$localPort/"

private fun HttpExchange.respond(
  status: Int,
  body: String,
  chunked: Boolean = false,
) {
  val bytes = body.encodeToByteArray()
  // A length of 0 asks for chunked encoding.
  sendResponseHeaders(status, if (chunked) 0 else bytes.size.toLong())
  responseBody.write(bytes)
}

private fun HttpExchange.redirect(
  status: Int,
  location: String,
) {
  responseHeaders.add("Location", location)
  respond(status, "redirect page")
}

// Sends one byte every TRICKLE_INTERVAL, and counts down released once the client has closed the connection.
private fun HttpExchange.trickle(
  bytes: Int,
  released: CountDownLatch? = null,
) {
  sendResponseHeaders(200, 0)
  try {
    repeat(bytes) {
      responseBody.write('x'.code)
      responseBody.flush()
      Thread.sleep(TRICKLE_INTERVAL.inWholeMilliseconds)
    }
  } catch (expected: IOException) {
    released?.countDown()
  }
}

// Answers the first connection with a status line and a header that never ends, one byte every TRICKLE_INTERVAL.
private fun ServerSocket.trickleHeaders(released: CountDownLatch) {
  accept().use { socket ->
    try {
      val output = socket.getOutputStream()
      output.write("HTTP/1.1 200 OK\r\nX-Slow: ".encodeToByteArray())
      repeat(200) {
        output.write('x'.code)
        output.flush()
        Thread.sleep(TRICKLE_INTERVAL.inWholeMilliseconds)
      }
    } catch (expected: IOException) {
      released.countDown()
    }
  }
}

// Answers the first connection with its headers and the first byte of a longer body, then sends nothing more, and
// keeps the connection open until the client closes it.
private fun ServerSocket.stallBody() {
  accept().use { socket ->
    socket.getOutputStream().apply {
      write("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nx".encodeToByteArray())
      flush()
    }
    // The client sends nothing after its request, so the read ends only when it closes the connection.
    val input = socket.getInputStream()
    val _ = runCatching { while (input.read() != -1) Unit }
  }
}

// The threads UrlSource runs bounded fetches on.
private fun fetchThreads(): Set<Thread> =
  Thread.getAllStackTraces().keys.filterTo(HashSet()) { it.name == "UrlSource fetch" }

private fun tempFileUrl(text: String): String {
  val tmp = Files.createTempFile("url-source-limits-test", ".txt").toFile()
  tmp.writeText(text)
  tmp.deleteOnExit()
  return tmp.toURI().toURL().toString()
}

private val TRICKLE_INTERVAL = 50.milliseconds
