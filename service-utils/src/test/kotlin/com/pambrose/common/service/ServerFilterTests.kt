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

package com.pambrose.common.service

import com.pambrose.common.concurrent.GenericIdleService
import com.pambrose.common.servlet.VersionServlet
import com.google.common.util.concurrent.Service
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.prometheus.metrics.model.registry.PrometheusRegistry
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.FilterConfig
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

private const val ADMIN_USER = "admin"
private const val ADMIN_PASSWORD = "admin-secret"
private const val METRICS_USER = "prometheus"
private const val METRICS_PASSWORD = "metrics-secret"
private const val FILTER_SECRET = "secret-filter-failure-detail"

private fun basicAuth(
  user: String,
  password: String,
) = mapOf("Authorization" to "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray()))

private val adminAuth = basicAuth(ADMIN_USER, ADMIN_PASSWORD)
private val metricsAuth = basicAuth(METRICS_USER, METRICS_PASSWORD)

// The Basic-auth filter from the README, so these tests show that the example works on every server.
private class BasicAuthFilter(
  username: String,
  password: String,
  private val realm: String = "admin",
) : Filter {
  private val expected = sha256("Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray()))

  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) {
    val credentials = (request as HttpServletRequest).getHeader("Authorization").orEmpty()
    if (MessageDigest.isEqual(sha256(credentials), expected)) {
      chain.doFilter(request, response)
    } else {
      (response as HttpServletResponse).run {
        setHeader("WWW-Authenticate", """Basic realm="$realm", charset="UTF-8"""")
        sendError(HttpServletResponse.SC_UNAUTHORIZED)
      }
    }
  }

  private fun sha256(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
}

// Adds "<name> init", "<name> request" and "<name> destroy" to trail as each happens.
private class RecordingFilter(
  private val name: String,
  private val trail: MutableList<String>,
) : Filter {
  override fun init(config: FilterConfig) {
    checkNotNull(config.servletContext)
    trail += "$name init"
  }

  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) {
    trail += "$name request"
    chain.doFilter(request, response)
  }

  override fun destroy() {
    trail += "$name destroy"
  }
}

// Adds "<name> init as <servlet name>", "<name> request" and "<name> destroy" to trail as each happens.
private class RecordingServlet(
  private val name: String,
  private val trail: MutableList<String>,
) : HttpServlet() {
  override fun init() {
    trail += "$name init as $servletName"
  }

  override fun doGet(
    req: HttpServletRequest,
    resp: HttpServletResponse,
  ) {
    trail += "$name request"
    resp.writer.print(name)
  }

  override fun destroy() {
    trail += "$name destroy"
  }
}

private class FailingInitFilter : Filter {
  override fun init(config: FilterConfig): Unit = error(FILTER_SECRET)

  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) = chain.doFilter(request, response)
}

private class ThrowingFilter : Filter {
  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ): Unit = error(FILTER_SECRET)
}

// One of the standalone servers, built with the given filters, and the path its servlet is served at.
private enum class FilteredServer(
  val path: String,
) {
  Jetty("/version"),
  Metrics("/metrics"),
  Ktor("/version"),
  ;

  fun newService(filters: List<Filter>): GenericIdleService =
    when (this) {
      Jetty -> {
        ServletService(0, ServletGroup().apply { addServlet(path, VersionServlet("jetty")) }, LOOPBACK, filters)
      }

      Metrics -> {
        MetricsService(0, "metrics", LOOPBACK, PrometheusRegistry(), filters)
      }

      Ktor -> {
        val group = HttpServletGroup().apply { addServlet(path, VersionServlet("ktor")) }
        KtorServletService(0, group, host = LOOPBACK, filters = filters)
      }
    }
}

private val GenericIdleService.port: Int
  get() =
    when (this) {
      is MetricsService -> boundPort
      is ServletService -> boundPort
      is KtorServletService -> boundPort
      else -> error("${this::class.simpleName} has no server")
    }

private val adminWithFilters =
  AdminConfig(
    enabled = true,
    port = 0,
    pingPath = "/ping",
    versionPath = "/version",
    healthCheckPath = "/healthcheck",
    threadDumpPath = "/threaddump",
    host = LOOPBACK,
    filters = [BasicAuthFilter(ADMIN_USER, ADMIN_PASSWORD)],
  )

private val metricsWithFilters =
  MetricsConfig(
    enabled = true,
    port = 0,
    path = "metrics",
    standardExportsEnabled = false,
    memoryPoolsExportsEnabled = false,
    garbageCollectorExportsEnabled = false,
    threadExportsEnabled = false,
    classLoadingExportsEnabled = false,
    versionInfoExportsEnabled = false,
    host = LOOPBACK,
    filters = [BasicAuthFilter(METRICS_USER, METRICS_PASSWORD, "metrics")],
  )

private val zipkinOff = ZipkinConfig(false, "localhost", 9411, "api/v2/spans", "test")

private class FilteredJettyService(
  admin: AdminConfig,
  metrics: MetricsConfig,
) : GenericService<String>("jetty", admin, metrics, zipkinOff) {
  private val stopRequested = CountDownLatch(1)

  override val registersShutDownHook get() = false

  override fun run() = stopRequested.await()

  override fun triggerShutdown() = stopRequested.countDown()

  init {
    initServletService { addServlet("/custom", VersionServlet("custom")) }
  }
}

private class FilteredKtorService(
  admin: AdminConfig,
  metrics: MetricsConfig,
) : GenericKtorService<String>("ktor", admin, metrics, zipkinOff) {
  private val stopRequested = CountDownLatch(1)

  override val registersShutDownHook get() = false

  override fun run() = stopRequested.await()

  override fun triggerShutdown() = stopRequested.countDown()

  init {
    initKtorServletService(servletInit = { addServlet("/custom", VersionServlet("custom")) })
  }
}

private val AbstractGenericService<*>.adminServerPort: Int
  get() =
    when (this) {
      is GenericService<*> -> servletService.boundPort
      is GenericKtorService<*> -> servletService.boundPort
      else -> error("${this::class.simpleName} has no admin server")
    }

// Fails unless a request to path on port without credentials, or with wrongAuth, gets a Basic challenge for realm,
// while one with rightAuth gets a 200.
private fun checkGuarded(
  port: Int,
  path: String,
  rightAuth: Map<String, String>,
  wrongAuth: Map<String, String>,
  realm: String,
) {
  withClue(path) {
    listOf(emptyMap(), wrongAuth).forEach { headers ->
      httpGet(port, path, headers).apply {
        statusCode() shouldBe 401
        headers().firstValue("WWW-Authenticate").orElse("") shouldContain "realm=\"$realm\""
      }
    }
    httpGet(port, path, rightAuth).statusCode() shouldBe 200
  }
}

class ServerFilterTests : StringSpec() {
  init {
    standaloneFilterTests()
    filterLifecycleTests()
    ktorServletLifecycleTests()
    configFilterTests()
    filterFailureTests()
  }

  private fun standaloneFilterTests() {
    FilteredServer.entries.forEach { server ->
      "a $server server's filters answer requests without credentials, and pass the others to its servlet" {
        val service = server.newService([BasicAuthFilter(ADMIN_USER, ADMIN_PASSWORD)])
        service.whileRunning {
          checkGuarded(service.port, server.path, adminAuth, metricsAuth, "admin")
          httpGet(service.port, server.path, adminAuth).body() shouldNotContain "Unauthorized"
        }
      }
    }

    "a Jetty server's filters also guard a path no servlet serves" {
      listOf(FilteredServer.Jetty, FilteredServer.Metrics).forEach { server ->
        val service = server.newService([BasicAuthFilter(ADMIN_USER, ADMIN_PASSWORD)])
        service.whileRunning {
          httpGet(service.port, "/missing").statusCode() shouldBe 401
          httpGet(service.port, "/missing", adminAuth).statusCode() shouldBe 404
        }
      }
    }

    "a server without filters serves its servlet to anyone, as before" {
      FilteredServer.entries.forEach { server ->
        val service = server.newService([])
        service.whileRunning { httpGet(service.port, server.path).statusCode() shouldBe 200 }
      }
    }
  }

  private fun filterLifecycleTests() {
    FilteredServer.entries.forEach { server ->
      "a $server server runs its filters in list order, and initializes and destroys each once" {
        val trail = CopyOnWriteArrayList<String>()
        val service = server.newService([RecordingFilter("first", trail), RecordingFilter("second", trail)])
        service.whileRunning {
          trail shouldContainExactly ["first init", "second init"]
          trail.clear()
          httpGet(service.port, server.path).statusCode() shouldBe 200
          trail shouldContainExactly ["first request", "second request"]
          trail.clear()
        }
        trail.toSet() shouldBe setOf("first destroy", "second destroy")
        trail.size shouldBe 2
      }
    }
  }

  private fun ktorServletLifecycleTests() {
    // The Ktor server applies the filters by wrapping each servlet, so each wrapped servlet must still be initialized
    // under its own name and destroyed, and filters shared by several servlets initialized and destroyed only once.
    "the Ktor server's filters wrap each servlet without changing the servlet's own lifecycle" {
      val trail = CopyOnWriteArrayList<String>()
      val group =
        HttpServletGroup().apply {
          addServlet("/one", RecordingServlet("one", trail))
          addServlet("/two", RecordingServlet("two", trail))
        }
      val service = KtorServletService(0, group, host = LOOPBACK, filters = [RecordingFilter("filter", trail)])
      service.whileRunning {
        trail.first() shouldBe "filter init"
        trail.drop(1).toSet() shouldBe
          setOf("one init as ${RecordingServlet::class.java.name}", "two init as ${RecordingServlet::class.java.name}")
        trail.clear()
        httpGet(service.port, "/one").body() shouldBe "one"
        httpGet(service.port, "/two").body() shouldBe "two"
        trail shouldContainExactly ["filter request", "one request", "filter request", "two request"]
        trail.clear()
      }
      trail.toSet() shouldBe setOf("one destroy", "two destroy", "filter destroy")
      // The filter outlives every servlet it guards.
      trail.last() shouldBe "filter destroy"
    }
  }

  private fun configFilterTests() {
    listOf<Pair<String, (AdminConfig, MetricsConfig) -> AbstractGenericService<String>>>(
      "GenericService" to ::FilteredJettyService,
      "GenericKtorService" to ::FilteredKtorService,
    ).forEach { (variant, newService) ->
      "$variant: AdminConfig.filters guard every admin endpoint, and MetricsConfig.filters the metrics endpoint" {
        val service = newService(adminWithFilters, metricsWithFilters)
        service.use {
          service.startSync()
          listOf("/ping", "/version", "/healthcheck", "/threaddump", "/custom").forEach { path ->
            checkGuarded(service.adminServerPort, path, adminAuth, metricsAuth, "admin")
          }
          checkGuarded(service.metricsService.boundPort, "/metrics", metricsAuth, adminAuth, "metrics")
        }
      }
    }

    "admin and metrics filters are configured independently" {
      FilteredJettyService(adminWithFilters, metricsWithFilters.copy(filters = [])).use { service ->
        service.startSync()
        httpGet(service.adminServerPort, "/ping").statusCode() shouldBe 401
        httpGet(service.metricsService.boundPort, "/metrics").statusCode() shouldBe 200
      }
      FilteredKtorService(adminWithFilters.copy(filters = []), metricsWithFilters).use { service ->
        service.startSync()
        httpGet(service.adminServerPort, "/ping").statusCode() shouldBe 200
        httpGet(service.metricsService.boundPort, "/metrics").statusCode() shouldBe 401
      }
    }
  }

  private fun filterFailureTests() {
    FilteredServer.entries.forEach { server ->
      "a $server server whose filter fails to initialize fails to start, and destroys the filters it initialized" {
        val trail = CopyOnWriteArrayList<String>()
        val service = server.newService([RecordingFilter("first", trail), FailingInitFilter()])
        shouldThrow<IllegalStateException> { service.startSync() }
        service.state() shouldBe Service.State.FAILED
        trail shouldContainExactly ["first init", "first destroy"]
      }

      "a $server server answers a request whose filter throws with a 500 that does not reveal the exception" {
        val service = server.newService([ThrowingFilter()])
        service.whileRunning {
          httpGet(service.port, server.path).apply {
            statusCode() shouldBe 500
            body() shouldNotContain FILTER_SECRET
            body() shouldNotContain "IllegalStateException"
          }
        }
      }
    }
  }
}
