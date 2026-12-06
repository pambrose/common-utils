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

package com.pambrose.common.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.toKotlinDuration

/**
 * Root abstraction for a content location, either a local directory or a remote repository.
 */
interface ContentRoot {
  /** The prefix path or URL used to resolve files within this root. */
  val sourcePrefix: String

  /** Whether this root points to a remote location. */
  val remote: Boolean

  /**
   * Creates a [ContentSource] for [path] within this root.
   *
   * A relative [path] is resolved against the root: against [FileSystemSource.pathPrefix] on the local file
   * system, and against [AbstractRepo.rawSourcePrefix] for repositories, where the path begins with the
   * branch name (e.g. `"main/src/App.kt"`). An absolute file path, or for repositories a full URL (one that starts with
   * a scheme such as `https://`), is used unchanged.
   *
   * No containment is applied: `..` segments and absolute paths escape a [FileSystemSource]'s directory, and a
   * repository reads any full URL, including `file:` URLs and internal hosts. Validate a path that comes from user
   * input before passing it here. A repository's [UrlSource] follows no redirect by default, so a redirect cannot take
   * a validated URL to another host, but nothing bounds the size of what it reads or how long it takes unless
   * [AbstractRepo.file] is given `maxBytes` and `fetchTimeout`.
   *
   * @param path the path to the file, relative to this root
   * @return a [ContentSource] that can be used to read the file's content
   */
  fun file(path: String): ContentSource
}

/**
 * A [ContentRoot] backed by the local file system.
 *
 * @param pathPrefix the base directory path used to resolve files
 */
class FileSystemSource(
  val pathPrefix: String,
) : ContentRoot {
  override val sourcePrefix = pathPrefix
  override val remote = false

  override fun file(path: String) = FileSource(File(pathPrefix).resolve(path).path)

  override fun toString() = "FileSystemSource(pathPrefix='$pathPrefix', sourcePrefix='$sourcePrefix')"
}

/**
 * Represents the type of owner for a Git repository.
 */
enum class OwnerType {
  User,
  Organization,
  ;

  /** Returns `true` if the owner is a [User]. */
  fun isUser() = this == User

  /** Returns `true` if the owner is an [Organization]. */
  fun isOrganization() = this == Organization
}

/**
 * Base class for Git repository content roots, providing URL construction for hosted repos.
 *
 * @param scheme the URL scheme (e.g., `"https://"`)
 * @param domainName the host domain (e.g., `"github.com"`)
 * @param ownerType whether the owner is a user or organization
 * @param ownerName the repository owner's name
 * @param repoName the repository name
 */
abstract class AbstractRepo(
  val scheme: String,
  val domainName: String,
  val ownerType: OwnerType,
  val ownerName: String,
  val repoName: String,
) : ContentRoot {
  override val sourcePrefix: String get() = scheme + [domainName, ownerName, repoName].join()
  override val remote = true

  /** The URL prefix used to access raw file content from this repository. */
  abstract val rawSourcePrefix: String

  override fun file(path: String) = UrlSource(resolve(path))

  /**
   * Creates a [UrlSource] for [path], as [file] does, with the given timeouts and limits; see [UrlSource] for each.
   *
   * @param path the path to the file, relative to this root, or a full URL
   * @param connectTimeout the maximum time to wait for a connection (default 10 seconds)
   * @param readTimeout the maximum time to wait for data once connected (default 30 seconds)
   * @param fetchTimeout the maximum time for the whole fetch (default none)
   * @param maxBytes the largest body accepted, in bytes (default no limit)
   * @param followRedirects whether to follow HTTP redirects (default `false`)
   */
  fun file(
    path: String,
    connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    readTimeout: Duration = DEFAULT_READ_TIMEOUT,
    fetchTimeout: Duration = Duration.INFINITE,
    maxBytes: Long = Long.MAX_VALUE,
    followRedirects: Boolean = false,
  ) = UrlSource(resolve(path), connectTimeout, readTimeout, fetchTimeout, maxBytes, followRedirects)

  /**
   * Creates a [UrlSource] for [path] with timeouts given as [java.time.Duration] and every limit, for Java callers: the
   * overload taking Kotlin durations cannot be called from Java.
   *
   * @param path the path to the file, relative to this root, or a full URL
   * @param connectTimeout the maximum time to wait for a connection
   * @param readTimeout the maximum time to wait for data once connected
   * @param fetchTimeout the maximum time for the whole fetch; [java.time.Duration.ZERO] means none
   * @param maxBytes the largest body accepted, in bytes; [Long.MAX_VALUE] means no limit
   * @param followRedirects whether to follow HTTP redirects
   */
  fun file(
    path: String,
    connectTimeout: java.time.Duration,
    readTimeout: java.time.Duration,
    fetchTimeout: java.time.Duration,
    maxBytes: Long,
    followRedirects: Boolean,
  ) = file(
    path,
    connectTimeout.toKotlinDuration(),
    readTimeout.toKotlinDuration(),
    fetchTimeout.toKotlinDuration(),
    maxBytes,
    followRedirects,
  )

  // Only a leading scheme makes path a full URL: a "://" further in, as in a query string, is part of a relative path.
  private fun resolve(path: String) = if (URL_SCHEME.containsMatchIn(path)) path else [rawSourcePrefix, path].join()

  private companion object {
    val URL_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
  }
}

private const val GITHUB = "github.com"
private val DEFAULT_CONNECT_TIMEOUT = 10.seconds
private val DEFAULT_READ_TIMEOUT = 30.seconds
private const val GITHUB_USER_CONTENT = "raw.githubusercontent.com"

/**
 * A [ContentRoot] representing a GitHub repository.
 *
 * Raw content for `github.com` is fetched from `raw.githubusercontent.com`. For any other domain (GitHub
 * Enterprise Server) it is fetched from the `HOSTNAME/raw/` path, the form used when subdomain isolation is
 * disabled; a server with subdomain isolation enabled serves raw content from `raw.HOSTNAME` instead, which this
 * class does not detect.
 *
 * @param ownerType whether the owner is a user or organization
 * @param ownerName the GitHub username or organization name
 * @param repoName the repository name
 * @param scheme the URL scheme, defaults to `"https://"`
 * @param domainName the GitHub domain, defaults to `"github.com"`
 */
class GitHubRepo(
  ownerType: OwnerType,
  ownerName: String,
  repoName: String,
  scheme: String = "https://",
  domainName: String = GITHUB,
) : AbstractRepo(scheme, domainName, ownerType, ownerName, repoName) {
  override val rawSourcePrefix =
    if (domainName == GITHUB)
      scheme + [GITHUB_USER_CONTENT, ownerName, repoName].join()
    else
      scheme + [domainName, "raw", ownerName, repoName].join()

  override fun toString() =
    "GitHubRepo(scheme='$scheme', domainName='$domainName', ownerName='$ownerName', repoName='$repoName', " +
      "rawSourcePrefix='$rawSourcePrefix')"
}

/**
 * A [ContentRoot] representing a GitLab repository.
 *
 * Raw content is fetched from the repository's `/-/raw/` path; `/-/blob/` is GitLab's HTML viewer page.
 *
 * @param ownerType whether the owner is a user or organization
 * @param ownerName the GitLab username or group name
 * @param repoName the repository name
 * @param scheme the URL scheme, defaults to `"https://"`
 * @param domainName the GitLab domain, defaults to `"gitlab.com"`
 */
class GitLabRepo(
  ownerType: OwnerType,
  ownerName: String,
  repoName: String,
  scheme: String = "https://",
  domainName: String = "gitlab.com",
) : AbstractRepo(scheme, domainName, ownerType, ownerName, repoName) {
  override val rawSourcePrefix = [sourcePrefix, "-/raw"].join()

  override fun toString() =
    "GitLabRepo(scheme='$scheme', domainName='$domainName', ownerName='$ownerName', repoName='$repoName', " +
      "rawSourcePrefix='$rawSourcePrefix')"
}

/**
 * Represents a readable content source, either local or remote.
 */
interface ContentSource {
  /** The path or URL identifying this content source. */
  val source: String

  /**
   * The textual content read from this source.
   *
   * @throws IOException if the content cannot be read
   */
  @get:Throws(IOException::class)
  val content: String

  /** Whether this source is remote (URL-based). */
  val remote: Boolean
}

/**
 * A [ContentSource] pointing to a specific file in a GitHub repository.
 *
 * Resolves [branchName], [srcPath], and [fileName] against the repository's [GitHubRepo.rawSourcePrefix].
 *
 * @param repo the GitHub repository
 * @param branchName the branch or tag name
 * @param srcPath the directory path within the repository
 * @param fileName the file name
 * @param connectTimeout the maximum time to wait for a connection (default 10 seconds)
 * @param readTimeout the maximum time to wait for data once connected (default 30 seconds)
 * @param fetchTimeout the maximum time for the whole fetch (default none); see [UrlSource]
 * @param maxBytes the largest body accepted, in bytes (default no limit); see [UrlSource]
 * @param followRedirects whether to follow HTTP redirects (default `false`); see [UrlSource]
 */
open class GitHubFile(
  val repo: GitHubRepo,
  val branchName: String,
  val srcPath: String,
  val fileName: String,
  connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
  readTimeout: Duration = DEFAULT_READ_TIMEOUT,
  fetchTimeout: Duration = Duration.INFINITE,
  maxBytes: Long = Long.MAX_VALUE,
  followRedirects: Boolean = false,
) : UrlSource(
    [repo.rawSourcePrefix, branchName, srcPath, fileName].join(),
    connectTimeout,
    readTimeout,
    fetchTimeout,
    maxBytes,
    followRedirects,
  ) {
  /** Creates a [GitHubFile] with the default timeouts and limits. */
  constructor(
    repo: GitHubRepo,
    branchName: String,
    srcPath: String,
    fileName: String,
  ) : this(repo, branchName, srcPath, fileName, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT)

  /**
   * Creates a [GitHubFile] with timeouts given as [java.time.Duration] and every limit, for Java callers: the
   * constructor taking Kotlin durations cannot be called from Java.
   *
   * @param repo the GitHub repository
   * @param branchName the branch or tag name
   * @param srcPath the directory path within the repository
   * @param fileName the file name
   * @param connectTimeout the maximum time to wait for a connection
   * @param readTimeout the maximum time to wait for data once connected
   * @param fetchTimeout the maximum time for the whole fetch; [java.time.Duration.ZERO] means none
   * @param maxBytes the largest body accepted, in bytes; [Long.MAX_VALUE] means no limit
   * @param followRedirects whether to follow HTTP redirects
   */
  constructor(
    repo: GitHubRepo,
    branchName: String,
    srcPath: String,
    fileName: String,
    connectTimeout: java.time.Duration,
    readTimeout: java.time.Duration,
    fetchTimeout: java.time.Duration,
    maxBytes: Long,
    followRedirects: Boolean,
  ) : this(
    repo,
    branchName,
    srcPath,
    fileName,
    connectTimeout.toKotlinDuration(),
    readTimeout.toKotlinDuration(),
    fetchTimeout.toKotlinDuration(),
    maxBytes,
    followRedirects,
  )

  override fun toString() = "GitHubFile(repo=$repo, branchName='$branchName', srcPath='$srcPath', fileName='$fileName')"
}

/**
 * A [ContentSource] pointing to a specific file in a GitLab repository.
 *
 * Resolves [branchName], [srcPath], and [fileName] against the repository's [GitLabRepo.rawSourcePrefix].
 *
 * @param repo the GitLab repository
 * @param branchName the branch or tag name
 * @param srcPath the directory path within the repository
 * @param fileName the file name
 * @param connectTimeout the maximum time to wait for a connection (default 10 seconds)
 * @param readTimeout the maximum time to wait for data once connected (default 30 seconds)
 * @param fetchTimeout the maximum time for the whole fetch (default none); see [UrlSource]
 * @param maxBytes the largest body accepted, in bytes (default no limit); see [UrlSource]
 * @param followRedirects whether to follow HTTP redirects (default `false`); see [UrlSource]
 */
open class GitLabFile(
  val repo: GitLabRepo,
  val branchName: String,
  val srcPath: String,
  val fileName: String,
  connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
  readTimeout: Duration = DEFAULT_READ_TIMEOUT,
  fetchTimeout: Duration = Duration.INFINITE,
  maxBytes: Long = Long.MAX_VALUE,
  followRedirects: Boolean = false,
) : UrlSource(
    [repo.rawSourcePrefix, branchName, srcPath, fileName].join(),
    connectTimeout,
    readTimeout,
    fetchTimeout,
    maxBytes,
    followRedirects,
  ) {
  /** Creates a [GitLabFile] with the default timeouts and limits. */
  constructor(
    repo: GitLabRepo,
    branchName: String,
    srcPath: String,
    fileName: String,
  ) : this(repo, branchName, srcPath, fileName, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT)

  /**
   * Creates a [GitLabFile] with timeouts given as [java.time.Duration] and every limit, for Java callers: the
   * constructor taking Kotlin durations cannot be called from Java.
   *
   * @param repo the GitLab repository
   * @param branchName the branch or tag name
   * @param srcPath the directory path within the repository
   * @param fileName the file name
   * @param connectTimeout the maximum time to wait for a connection
   * @param readTimeout the maximum time to wait for data once connected
   * @param fetchTimeout the maximum time for the whole fetch; [java.time.Duration.ZERO] means none
   * @param maxBytes the largest body accepted, in bytes; [Long.MAX_VALUE] means no limit
   * @param followRedirects whether to follow HTTP redirects
   */
  constructor(
    repo: GitLabRepo,
    branchName: String,
    srcPath: String,
    fileName: String,
    connectTimeout: java.time.Duration,
    readTimeout: java.time.Duration,
    fetchTimeout: java.time.Duration,
    maxBytes: Long,
    followRedirects: Boolean,
  ) : this(
    repo,
    branchName,
    srcPath,
    fileName,
    connectTimeout.toKotlinDuration(),
    readTimeout.toKotlinDuration(),
    fetchTimeout.toKotlinDuration(),
    maxBytes,
    followRedirects,
  )

  override fun toString() = "GitLabFile(repo=$repo, branchName='$branchName', srcPath='$srcPath', fileName='$fileName')"
}

/**
 * A [ContentSource] that reads content from a URL.
 *
 * [content] is fetched from [source] on every access; it is not cached.
 *
 * **Redirects.** An HTTP redirect is not followed unless [followRedirects] is `true` (since 6.0.0; earlier releases
 * followed them): [content] throws a [java.net.ProtocolException] naming the 3xx status instead of returning the
 * redirect's own page, so a redirect cannot take a URL you validated to another host or port. With [followRedirects]
 * `true`, [java.net.HttpURLConnection] follows a redirect to any host that keeps the protocol, and one it does not
 * follow, between `http` and `https` or with the status 308, which it never follows, fails the same way. So does any
 * other 3xx response, such as a `304` or one without a `Location`, which is not content.
 *
 * **Limits.** [connectTimeout] and [readTimeout] bound each connection attempt and each read, not the whole fetch: a
 * server that sends a byte now and then can keep a fetch going for as long as it likes, and the whole body is read
 * into memory. [fetchTimeout] bounds the whole fetch and [maxBytes] the body. Both are unbounded by default, so set
 * them when the URL or the server is not trusted.
 *
 * The timeouts are applied in whole milliseconds, as [java.net.URLConnection] requires. A positive timeout is
 * rounded up and capped at [Int.MAX_VALUE] milliseconds; [Duration.INFINITE] or [Duration.ZERO] means no
 * timeout.
 *
 * With a [fetchTimeout], the fetch runs on a daemon thread of its own while the caller waits. Interrupting the caller
 * abandons the fetch, and [content] throws a [java.io.InterruptedIOException] with the caller's interrupt status still
 * set, so that, like every failure of [content], it is an [IOException]. When the deadline passes, [content] throws a
 * [java.net.SocketTimeoutException] and the fetch is abandoned: its connection is closed, or, if the fetch is in the
 * middle of a read, the fetch stops when that read returns. So that such a read always ends, a [fetchTimeout] also
 * caps [connectTimeout] and [readTimeout], an infinite one included: no connection attempt or read waits longer than
 * the whole fetch may take.
 *
 * The exceptions [UrlSource] throws itself name the URL without its user info, query or fragment, which can hold
 * credentials or tokens; those [java.net.HttpURLConnection] throws, such as the `IOException` for a 5xx status, can
 * name the whole URL.
 *
 * @param source the URL to read content from
 * @param connectTimeout the maximum time to wait for a connection (default 10 seconds)
 * @param readTimeout the maximum time to wait for data once connected (default 30 seconds)
 * @param fetchTimeout the maximum time for the whole fetch, from connecting to reading the last byte (default none);
 *   when it passes, [content] throws a [java.net.SocketTimeoutException]
 * @param maxBytes the largest body accepted, in bytes (default no limit); a larger one, or a `Content-Length` that
 *   announces one, makes [content] throw an [java.io.IOException]
 * @param followRedirects whether to follow HTTP redirects (default `false`); a 3xx response that is not followed,
 *   every one when `false`, makes [content] throw a [java.net.ProtocolException]
 * @throws IllegalArgumentException if a timeout or [maxBytes] is negative.
 */
open class UrlSource(
  override val source: String,
  connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
  readTimeout: Duration = DEFAULT_READ_TIMEOUT,
  fetchTimeout: Duration = Duration.INFINITE,
  private val maxBytes: Long = Long.MAX_VALUE,
  private val followRedirects: Boolean = false,
) : ContentSource {
  /** Creates a [UrlSource] with the default timeouts and limits. */
  constructor(source: String) : this(source, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT)

  /**
   * Creates a [UrlSource] with timeouts given as [java.time.Duration], for Java callers: the constructor taking
   * Kotlin durations cannot be called from Java.
   *
   * @param source the URL to read content from
   * @param connectTimeout the maximum time to wait for a connection
   * @param readTimeout the maximum time to wait for data once connected
   */
  constructor(
    source: String,
    connectTimeout: java.time.Duration,
    readTimeout: java.time.Duration,
  ) : this(source, connectTimeout.toKotlinDuration(), readTimeout.toKotlinDuration())

  /**
   * Creates a [UrlSource] with timeouts given as [java.time.Duration] and every limit, for Java callers: the
   * constructor taking Kotlin durations cannot be called from Java.
   *
   * @param source the URL to read content from
   * @param connectTimeout the maximum time to wait for a connection
   * @param readTimeout the maximum time to wait for data once connected
   * @param fetchTimeout the maximum time for the whole fetch; [java.time.Duration.ZERO] means none
   * @param maxBytes the largest body accepted, in bytes; [Long.MAX_VALUE] means no limit
   * @param followRedirects whether to follow HTTP redirects
   */
  constructor(
    source: String,
    connectTimeout: java.time.Duration,
    readTimeout: java.time.Duration,
    fetchTimeout: java.time.Duration,
    maxBytes: Long,
    followRedirects: Boolean,
  ) : this(
    source,
    connectTimeout.toKotlinDuration(),
    readTimeout.toKotlinDuration(),
    fetchTimeout.toKotlinDuration(),
    maxBytes,
    followRedirects,
  )

  private val fetchTimeoutMillis = fetchTimeout.toTimeoutMillis("fetchTimeout")

  // A fetchTimeout caps each connection attempt and each read: one that waits longer than the whole fetch may has
  // already failed it, and disconnect() cannot end a read in progress, so the cap is what ends an abandoned fetch.
  private val connectTimeoutMillis = connectTimeout.toTimeoutMillis("connectTimeout").withinFetchTimeout()
  private val readTimeoutMillis = readTimeout.toTimeoutMillis("readTimeout").withinFetchTimeout()

  init {
    require(maxBytes >= 0) { "maxBytes must not be negative but was $maxBytes" }
  }

  // This timeout in milliseconds, no longer than the fetchTimeout. In both, 0 means no timeout.
  private fun Int.withinFetchTimeout(): Int =
    if (fetchTimeoutMillis == 0 || this in 1..fetchTimeoutMillis) this else fetchTimeoutMillis

  @get:Throws(IOException::class)
  override val content: String
    get() {
      val connection = URI(source).toURL().openConnection()
      connection.connectTimeout = connectTimeoutMillis
      connection.readTimeout = readTimeoutMillis
      if (connection is HttpURLConnection) connection.instanceFollowRedirects = followRedirects
      return if (fetchTimeoutMillis == 0) connection.readContent() else connection.readWithin()
    }

  override val remote = true

  // Waits for a fetch on a thread of its own, so that a server that trickles its response cannot hold the caller
  // past the deadline. Socket reads ignore interrupts, so the caller cannot simply be interrupted when it passes.
  private fun URLConnection.readWithin(): String {
    val task = FutureTask { readContent() }
    val worker = Thread(task, "UrlSource fetch").apply { isDaemon = true }
    worker.start()
    return try {
      task.get(fetchTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)
    } catch (e: ExecutionException) {
      throw e.cause ?: e
    } catch (e: TimeoutException) {
      abandon(task, worker)
      throw SocketTimeoutException(
        "Fetching ${url.withoutSecrets()} did not complete within ${fetchTimeoutMillis.milliseconds}",
      ).apply { initCause(e) }
    } catch (e: InterruptedException) {
      abandon(task, worker)
      // Throwing InterruptedException cleared the status, which the caller's code may still check.
      Thread.currentThread().interrupt()
      throw InterruptedIOException("Fetching ${url.withoutSecrets()} was interrupted").apply { initCause(e) }
    }
  }

  // Interrupting the worker stops it before its next read. disconnect() closes the socket while the worker waits for
  // a response, but does nothing before the worker has connected and blocks until a read in progress returns, so it
  // runs on a thread of its own and is repeated until the worker ends.
  private fun URLConnection.abandon(
    task: FutureTask<String>,
    worker: Thread,
  ) {
    val _ = task.cancel(true)
    if (this is HttpURLConnection) {
      val _ =
        thread(isDaemon = true, name = "UrlSource disconnect") {
          while (worker.isAlive) {
            disconnect()
            worker.join(DISCONNECT_RETRY_MILLIS)
          }
        }
    }
  }

  private fun URLConnection.readContent(): String {
    if (this is HttpURLConnection) checkNotRedirected()
    return getInputStream().use { input ->
      if (contentLengthLong > maxBytes) throw tooLarge()
      readAtMost(input)
    }.decodeToString()
  }

  // Asking for the status first leaves an error status to getInputStream, which throws for it as it always has. A 3xx
  // response is not content, so it throws whether or not it is a redirect.
  private fun HttpURLConnection.checkNotRedirected() {
    if (responseCode in 300..399) {
      val message = notFollowedMessage()
      disconnect()
      throw ProtocolException(message)
    }
  }

  // Why this 3xx response was not followed, or that it is not a redirect at all. With followRedirects true,
  // HttpURLConnection hands back a status it follows only when the Location changes the protocol.
  private fun HttpURLConnection.notFollowedMessage(): String {
    val status = responseCode
    val target = url.withoutSecrets()
    if (getHeaderField("Location") == null || status !in REDIRECT_STATUSES)
      return "HTTP $status response from $target is neither content nor a redirect"
    val reason =
      when {
        status == PERMANENT_REDIRECT -> {
          "HttpURLConnection does not follow a 308 redirect"
        }

        followRedirects -> {
          "HttpURLConnection does not follow a redirect that changes the protocol, such as from http " +
          "to https"
        }

        else -> {
          "followRedirects is false"
        }
      }
    return "HTTP $status redirect from $target was not followed: $reason"
  }

  // A fetch with a fetchTimeout runs on a worker of its own, which is interrupted when the fetch is abandoned, so it
  // stops before its next read. Without one the fetch runs on the caller's thread, whose interrupt status is left alone.
  private fun URLConnection.readAtMost(input: InputStream): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
      if (fetchTimeoutMillis != 0 && Thread.currentThread().isInterrupted) {
        throw InterruptedIOException("Fetching ${url.withoutSecrets()} was abandoned")
      }
      val count = input.read(buffer)
      if (count == -1) return output.toByteArray()
      total += count
      if (total > maxBytes) throw tooLarge()
      output.write(buffer, 0, count)
    }
  }

  private fun URLConnection.tooLarge() =
    IOException("Content from ${url.withoutSecrets()} is larger than $maxBytes bytes")
}

// The redirect statuses. HttpURLConnection follows all but 308 Permanent Redirect when the response names a Location
// that keeps the protocol (305 Use Proxy by sending the request again through the proxy it names).
private const val PERMANENT_REDIRECT = 308
private val REDIRECT_STATUSES = setOf(300, 301, 302, 303, 305, 307, PERMANENT_REDIRECT)
private const val DISCONNECT_RETRY_MILLIS = 100L

// The URL without its user info, query or fragment, any of which can hold a credential or a token.
private fun URL.withoutSecrets() =
  buildString {
    append(protocol).append(':')
    if (host.isNotEmpty()) {
      append("//").append(host)
      if (port != -1) append(':').append(port)
    }
    append(path)
  }

// URLConnection takes an Int of milliseconds and treats 0 as no timeout. Rounding up keeps a sub-millisecond
// timeout from becoming 0, and the cap keeps a long one from wrapping around to a negative Int.
private fun Duration.toTimeoutMillis(name: String): Int {
  require(!isNegative()) { "$name must not be negative but was $this" }
  return when {
    isInfinite() -> 0
    else -> ceil(toDouble(DurationUnit.MILLISECONDS)).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
  }
}

/**
 * A [ContentSource] that reads content from a local file.
 *
 * @param fileName the path to the local file
 */
open class FileSource(
  val fileName: String,
) : ContentSource {
  override val source: String
    get() = fileName

  @get:Throws(IOException::class)
  override val content: String
    get() = File(fileName).readText()

  override val remote = false
}
