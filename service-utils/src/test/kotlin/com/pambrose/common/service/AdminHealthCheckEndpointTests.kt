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

import ch.qos.logback.classic.Level
import com.codahale.metrics.health.HealthCheck
import com.codahale.metrics.health.HealthCheck.Result
import com.pambrose.common.dsl.MetricsDsl.healthCheck
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.google.common.util.concurrent.AbstractService
import com.google.common.util.concurrent.Service
import io.dropwizard.metrics.servlets.HealthCheckServlet
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import java.util.Optional
import java.util.SortedMap
import java.util.concurrent.CountDownLatch

private val healthAdmin =
  AdminConfig(
    enabled = true,
    port = 0,
    pingPath = "/ping",
    versionPath = "/version",
    healthCheckPath = "/healthcheck",
    threadDumpPath = "/threaddump",
    host = LOOPBACK,
  )

private val noMetrics = MetricsConfig(false, 0, "metrics", false, false, false, false, false, false)
private val noZipkin = ZipkinConfig(false, "localhost", 9411, "api/v2/spans", "test")

private const val THROWING = "throwing_check"
private const val RETURNED_ERROR = "returned_error_check"
private const val EXPLICIT = "explicit_unhealthy_check"
private const val HEALTHY = "healthy_check"

// A check that throws, one that returns an exception, one that is unhealthy with its own message and details, and one
// that is healthy.
private fun testChecks(): Map<String, HealthCheck> =
  mapOf(
    THROWING to healthCheck { throw secretHealthFailure() },
    RETURNED_ERROR to
      healthCheck { Result.builder().unhealthy(secretHealthFailure()).withDetail("attempts", 3).build() },
    EXPLICIT to
      healthCheck { Result.builder().unhealthy().withMessage("disk 97% full").withDetail("free_gb", 3).build() },
    HEALTHY to healthCheck { Result.healthy("all good") },
  )

// What a /healthcheck response must not contain while a check fails with secretHealthFailure().
private val exceptionDetails =
  listOf(HEALTH_SECRET, HEALTH_SECRET_CAUSE, "SQLException", "IOException", "\"error\"", "\"stack\"", ".java:")

// Lets the specs reach a test service's protected registry.
private interface CheckHost {
  fun registerCheck(
    name: String,
    check: HealthCheck,
  )

  fun runChecks(): SortedMap<String, Result>
}

// With fullHealthOutput, servletInit registers Dropwizard's HealthCheckServlet on the real registry at the health
// check path, which replaces the built-in endpoint, as the README describes.
private class HealthJettyService(
  admin: AdminConfig = healthAdmin,
  fullHealthOutput: Boolean = false,
  extraServices: List<Service> = [],
) : GenericService<String>("jetty", admin, noMetrics, noZipkin),
  CheckHost {
  private val stopRequested = CountDownLatch(1)

  override val registersShutDownHook get() = false

  override fun run() = stopRequested.await()

  override fun triggerShutdown() = stopRequested.countDown()

  override fun registerCheck(
    name: String,
    check: HealthCheck,
  ) = healthCheckRegistry.register(name, check)

  override fun runChecks(): SortedMap<String, Result> = healthCheckRegistry.runHealthChecks()

  init {
    extraServices.forEach { addService(it) }
    initServletService {
      if (fullHealthOutput) addServlet(admin.healthCheckPath, HealthCheckServlet(healthCheckRegistry))
    }
  }
}

private class HealthKtorService(
  fullHealthOutput: Boolean = false,
) : GenericKtorService<String>("ktor", healthAdmin, noMetrics, noZipkin),
  CheckHost {
  private val stopRequested = CountDownLatch(1)

  override val registersShutDownHook get() = false

  override fun run() = stopRequested.await()

  override fun triggerShutdown() = stopRequested.countDown()

  override fun registerCheck(
    name: String,
    check: HealthCheck,
  ) = healthCheckRegistry.register(name, check)

  override fun runChecks(): SortedMap<String, Result> = healthCheckRegistry.runHealthChecks()

  init {
    initKtorServletService(
      servletInit = {
        if (fullHealthOutput) addServlet(healthAdmin.healthCheckPath, HealthCheckServlet(healthCheckRegistry))
      },
    )
  }
}

private enum class HealthVariant {
  Jetty,
  Ktor,
  ;

  fun newService(fullHealthOutput: Boolean = false): AbstractGenericService<String> =
    when (this) {
      Jetty -> HealthJettyService(fullHealthOutput = fullHealthOutput)
      Ktor -> HealthKtorService(fullHealthOutput)
    }
}

private val AbstractGenericService<*>.adminPort: Int
  get() =
    when (this) {
      is GenericService<*> -> servletService.boundPort
      is GenericKtorService<*> -> servletService.boundPort
      else -> error("${this::class.simpleName} has no admin server")
    }

// Registers checks, starts the service, runs block with its admin port, and closes the service.
private inline fun <T> AbstractGenericService<*>.withChecks(
  checks: Map<String, HealthCheck>,
  block: (port: Int) -> T,
): T =
  use { service ->
    checks.forEach { (name, check) -> (service as CheckHost).registerCheck(name, check) }
    service.startSync()
    block(service.adminPort)
  }

private inline fun <T> withTestChecks(
  variant: HealthVariant,
  fullHealthOutput: Boolean = false,
  block: (port: Int) -> T,
): T = variant.newService(fullHealthOutput).withChecks(testChecks(), block)

// GETs /healthcheck, checks its status, and returns the body.
private fun healthCheckBody(
  port: Int,
  status: Int,
): String =
  httpGet(port, "/healthcheck").run {
    withClue(body()) { statusCode() shouldBe status }
    body()
  }

// The body of a /healthcheck that reports a failure, with a 500.
private fun failingHealthCheckBody(port: Int): String = healthCheckBody(port, 500)

// A service whose state changes on the calling thread, so a ServiceManager has seen the change by the time startAsync()
// returns.
private fun syncService(name: String): Service =
  object : AbstractService() {
    override fun doStart() = notifyStarted()

    override fun doStop() = notifyStopped()

    override fun toString() = "$name [${state()}]"
  }

class AdminHealthCheckEndpointTests : StringSpec() {
  init {
    redactionTests()
    failureLoggingTests()
    fullOutputTests()
    optionalDetailTests()
    serviceStateLoggingTests()
  }

  private fun redactionTests() {
    HealthVariant.entries.forEach { variant ->
      "the $variant /healthcheck reports a check that fails with an exception without its details" {
        withTestChecks(variant) { port ->
          val body = failingHealthCheckBody(port)
          exceptionDetails.forEach { withClue(body) { body shouldNotContain it } }

          val json: JsonNode = ObjectMapper().readTree(body)
          listOf(THROWING, RETURNED_ERROR).forEach { name ->
            withClue(name) {
              json[name]["healthy"].asBoolean() shouldBe false
              json[name]["message"].asText() shouldBe "check failed"
              json[name].has("error") shouldBe false
              json[name].has("duration") shouldBe true
              json[name].has("timestamp") shouldBe true
            }
          }
          // The details a check set itself are kept.
          json[RETURNED_ERROR]["attempts"].asInt() shouldBe 3
        }
      }

      "the $variant /healthcheck keeps explicit unhealthy messages and healthy results as they are" {
        withTestChecks(variant) { port ->
          val json = ObjectMapper().readTree(failingHealthCheckBody(port))
          json[EXPLICIT]["healthy"].asBoolean() shouldBe false
          json[EXPLICIT]["message"].asText() shouldBe "disk 97% full"
          json[EXPLICIT]["free_gb"].asInt() shouldBe 3
          json[HEALTHY]["healthy"].asBoolean() shouldBe true
          json[HEALTHY]["message"].asText() shouldBe "all good"
          json["thread_deadlock"]["healthy"].asBoolean() shouldBe true
        }
      }
    }
  }

  private fun failureLoggingTests() {
    HealthVariant.entries.forEach { variant ->
      "the $variant /healthcheck logs a failing check's exception at WARN once, and at DEBUG while it persists" {
        val logged =
          capturingLogsOf(redactingRegistryLogger) { logs ->
            withTestChecks(variant) { port -> repeat(3) { failingHealthCheckBody(port) } }
            logs()
          }

        val warnings = logged.loggedAt(Level.WARN, THROWING)
        warnings shouldHaveSize 1
        warnings.single().throwableProxy.apply {
          className shouldBe "java.sql.SQLException"
          message shouldBe HEALTH_SECRET
          cause.message shouldBe HEALTH_SECRET_CAUSE
          stackTraceElementProxyArray.isNotEmpty() shouldBe true
        }
        logged.loggedAt(Level.DEBUG, THROWING) shouldHaveSize 2
      }
    }
  }

  private fun fullOutputTests() {
    HealthVariant.entries.forEach { variant ->
      "registering HealthCheckServlet on healthCheckRegistry through servletInit restores the $variant full output" {
        withTestChecks(variant, fullHealthOutput = true) { port ->
          val error = ObjectMapper().readTree(failingHealthCheckBody(port))[THROWING]["error"]
          error["type"].asText() shouldBe "java.sql.SQLException"
          error["message"].asText() shouldBe HEALTH_SECRET
          error["stack"].isEmpty shouldBe false
          error["cause"]["message"].asText() shouldBe HEALTH_SECRET_CAUSE
        }
      }
    }
  }

  // Jackson 2.16 and later refuse to write an Optional without the jdk8 module, which cuts the response off (Jetty) or
  // turns it into an empty 500 (Ktor), so a healthy service would look down.
  private fun optionalDetailTests() {
    val optionalDetails =
      healthCheck {
        Result
          .builder()
          .healthy()
          .withDetail("replica", Optional.of("r1"))
          .withDetail("standby", Optional.empty<String>())
          .build()
      }

    HealthVariant.entries.forEach { variant ->
      [false, true].forEach { fullHealthOutput ->
        val output = if (fullHealthOutput) "full" else "built-in"
        "the $variant $output /healthcheck writes the Optional details of a healthy check" {
          variant.newService(fullHealthOutput).withChecks(mapOf("replica_check" to optionalDetails)) { port ->
            val json = ObjectMapper().readTree(healthCheckBody(port, 200))
            json["replica_check"]["replica"].asText() shouldBe "r1"
            json["replica_check"]["standby"].isNull shouldBe true
            // A check that sorts after it, which a response cut off at the Optional would lose.
            json["thread_deadlock"]["healthy"].asBoolean() shouldBe true
          }
        }
      }
    }
  }

  private fun serviceStateLoggingTests() {
    "all_services_healthy logs services that are not running at WARN only when that set changes" {
      val (idleOne, idleTwo) = syncService("idle-one") to syncService("idle-two")
      val noAdmin = healthAdmin.copy(enabled = false)
      val logged =
        capturingLogsOf(AbstractGenericService::class.java.name) { logs ->
          val service = HealthJettyService(admin = noAdmin, extraServices = [idleOne, idleTwo])
          repeat(3) { service.runChecks()["all_services_healthy"]?.isHealthy shouldBe false }

          idleOne.startAsync().awaitRunning()
          repeat(2) {
            service.runChecks()["all_services_healthy"]?.message.orEmpty() shouldNotContain "idle-one"
          }
          logs()
        }

      // idle-one is reported once, before it starts; idle-two once per change of the set, and at DEBUG otherwise.
      logged.loggedAt(Level.WARN, "Incorrect state - NEW: idle-one") shouldHaveSize 1
      logged.loggedAt(Level.WARN, "Incorrect state - NEW: idle-two") shouldHaveSize 2
      logged.loggedAt(Level.DEBUG, "Incorrect state - NEW: idle-two") shouldHaveSize 3
    }
  }
}
