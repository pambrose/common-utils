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
import com.codahale.metrics.Clock
import com.codahale.metrics.health.HealthCheck
import com.codahale.metrics.health.HealthCheck.Result
import com.codahale.metrics.health.HealthCheckFilter
import com.codahale.metrics.health.HealthCheckRegistry
import com.codahale.metrics.health.HealthCheckRegistryListener
import com.pambrose.common.dsl.MetricsDsl.healthCheck
import io.dropwizard.metrics.servlets.HealthCheckServlet
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// A clock that dates every result at time.
private fun fixedClock(time: Long) =
  object : Clock() {
    override fun getTick() = 0L

    override fun getTime() = time
  }

// A real registry holding one check, named name, that runs block.
private fun registryWith(
  name: String,
  block: HealthCheck.() -> Result,
) = HealthCheckRegistry().apply { register(name, healthCheck(block)) }

class RedactingHealthCheckRegistryTests : StringSpec() {
  init {
    mappingTests()
    overloadTests()
    delegationTests()
    failureLoggingTests()
  }

  private fun mappingTests() {
    "a result with an error becomes unhealthy with a generic message, keeping its details, duration and timestamp" {
      val original =
        Result
          .builder()
          .unhealthy(secretHealthFailure())
          .withMessage("explicit message")
          .withDetail("attempts", 3)
          .usingClock(fixedClock(1_234_567L))
          .build()
          .apply { duration = 42 }
      val real = mockk<HealthCheckRegistry>()
      every { real.runHealthChecks(any<HealthCheckFilter>()) } returns sortedMapOf("db" to original)

      RedactingHealthCheckRegistry(real).runHealthChecks(HealthCheckFilter.ALL).getValue("db").apply {
        isHealthy shouldBe false
        message shouldBe "check failed"
        error shouldBe null
        details shouldBe mapOf("attempts" to 3)
        duration shouldBe 42
        time shouldBe 1_234_567L
        timestamp shouldBe original.timestamp
      }
    }

    "results without an error pass through unchanged, in a sorted map that cannot be modified" {
      val healthy = Result.healthy("fine")
      val unhealthy = Result.unhealthy("explicit")
      val real = mockk<HealthCheckRegistry>()
      every { real.runHealthChecks(any<HealthCheckFilter>()) } returns sortedMapOf("b" to unhealthy, "a" to healthy)

      val results = RedactingHealthCheckRegistry(real).runHealthChecks(HealthCheckFilter.ALL)
      results.keys.toList() shouldBe ["a", "b"]
      results.getValue("a") shouldBeSameInstanceAs healthy
      results.getValue("b") shouldBeSameInstanceAs unhealthy
      shouldThrow<UnsupportedOperationException> { results.clear() }
    }
  }

  private fun overloadTests() {
    "every runHealthChecks overload and runHealthCheck redact a check that throws" {
      val registry = RedactingHealthCheckRegistry(registryWith("db") { throw secretHealthFailure() })
      val executor = Executors.newFixedThreadPool(2)
      try {
        listOf(
          registry.runHealthChecks().getValue("db"),
          registry.runHealthChecks(HealthCheckFilter.ALL).getValue("db"),
          registry.runHealthChecks(executor).getValue("db"),
          registry.runHealthChecks(executor, HealthCheckFilter.ALL).getValue("db"),
          registry.runHealthCheck("db"),
        ).forEach { result ->
          result.isHealthy shouldBe false
          result.error shouldBe null
          result.message shouldBe "check failed"
        }
      } finally {
        executor.shutdownNow()
      }
    }

    "a filter reaches the real registry" {
      val real = registryWith("kept") { Result.healthy() }
      real.register("skipped", healthCheck { Result.healthy() })
      val onlyKept = HealthCheckFilter { name, _ -> name == "kept" }
      val executor = Executors.newSingleThreadExecutor()
      try {
        RedactingHealthCheckRegistry(real).apply {
          runHealthChecks(onlyKept).keys shouldBe setOf("kept")
          runHealthChecks(executor, onlyKept).keys shouldBe setOf("kept")
        }
      } finally {
        executor.shutdownNow()
      }
    }
  }

  private fun delegationTests() {
    "every other registry method delegates to the real registry" {
      val real = mockk<HealthCheckRegistry>(relaxed = true)
      val check = mockk<HealthCheck>()
      val listener = mockk<HealthCheckRegistryListener>()
      every { real.names } returns sortedSetOf("db")
      every { real.getHealthCheck("db") } returns check

      RedactingHealthCheckRegistry(real).apply {
        register("db", check)
        unregister("db")
        addListener(listener)
        removeListener(listener)
        names shouldBe sortedSetOf("db")
        getHealthCheck("db") shouldBeSameInstanceAs check
        shutdown()
      }

      verify(exactly = 1) {
        real.register("db", check)
        real.unregister("db")
        real.addListener(listener)
        real.removeListener(listener)
        real.shutdown()
      }
    }

    "destroying the health check servlet shuts down the real registry, as it did before" {
      val real = mockk<HealthCheckRegistry>(relaxed = true)
      HealthCheckServlet(RedactingHealthCheckRegistry(real)).destroy()
      verify(exactly = 1) { real.shutdown() }
    }
  }

  private fun failureLoggingTests() {
    "a failure logs WARN when it first appears or changes, DEBUG while it persists, and INFO on recovery" {
      var failure: Exception? = IllegalStateException("first")
      val registry =
        RedactingHealthCheckRegistry(
          registryWith("flaky") {
            failure?.let { throw it }
            Result.healthy()
          },
        )
      val logged =
        capturingLogsOf(redactingRegistryLogger) { logs ->
          repeat(2) { registry.runHealthChecks() }
          failure = IllegalStateException("second")
          repeat(2) { registry.runHealthChecks() }
          failure = null
          repeat(2) { registry.runHealthChecks() }
          failure = IllegalStateException("second")
          registry.runHealthChecks()
          logs()
        }

      logged.loggedAt(Level.WARN, "flaky").map { it.throwableProxy.message } shouldBe ["first", "second", "second"]
      logged.loggedAt(Level.DEBUG, "flaky") shouldHaveSize 2
      logged.loggedAt(Level.INFO, "flaky").map { it.formattedMessage } shouldBe ["Health check \"flaky\" recovered"]
    }

    "concurrent runs that meet the same new failure log it at WARN once" {
      val runs = 16
      val registry = RedactingHealthCheckRegistry(registryWith("shared") { throw secretHealthFailure() })
      val logged =
        capturingLogsOf(redactingRegistryLogger) { logs ->
          val go = CountDownLatch(1)
          val pool = Executors.newFixedThreadPool(runs)
          try {
            val futures = List(runs) { pool.submit(Callable { go.await().let { registry.runHealthChecks() } }) }
            go.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
          } finally {
            pool.shutdownNow()
          }
          logs()
        }

      logged.loggedAt(Level.WARN, "shared") shouldHaveSize 1
      logged.loggedAt(Level.DEBUG, "shared") shouldHaveSize runs - 1
    }
  }
}
