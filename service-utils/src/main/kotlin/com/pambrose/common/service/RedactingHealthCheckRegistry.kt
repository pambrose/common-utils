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

package com.pambrose.common.service

import com.codahale.metrics.Clock
import com.codahale.metrics.health.HealthCheck
import com.codahale.metrics.health.HealthCheck.Result
import com.codahale.metrics.health.HealthCheckFilter
import com.codahale.metrics.health.HealthCheckRegistry
import com.codahale.metrics.health.HealthCheckRegistryListener
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.Collections
import java.util.SortedMap
import java.util.SortedSet
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor

/**
 * The registry the built-in admin health check servlet reads: a view of [delegate] that keeps exception details out
 * of the unauthenticated `/healthcheck` response.
 *
 * Dropwizard's `HealthCheckServlet` serializes a result's error as its class, message, every stack frame and each
 * cause. Here a result that carries an error is replaced by one with the same health, details, duration and timestamp,
 * the message [FAILED_CHECK_MESSAGE] and no error. Results without an error, healthy ones and ones a check reported
 * unhealthy with its own message, pass through unchanged.
 *
 * The original exception is logged with its stack trace at WARN when a check's failure first appears or changes (by
 * class and message, causes included), at DEBUG while the same failure persists, and a check's recovery at INFO, so a
 * client polling the endpoint cannot fill the log.
 *
 * Every public method delegates to [delegate], so the superclass's own checks, listeners and executor stay unused.
 * The servlet calls `runHealthChecks(filter)`, or `runHealthChecks(executor, filter)` when a `HealthCheckServlet`
 * executor is set as a servlet context attribute, and `shutdown()` when it is destroyed.
 */
internal class RedactingHealthCheckRegistry(
  private val delegate: HealthCheckRegistry,
) : HealthCheckRegistry(UNUSED_EXECUTOR) {
  // The signature of the exception each check last failed with, for the checks failing with one now.
  private val lastFailures = ConcurrentHashMap<String, String>()

  override fun runHealthChecks(): SortedMap<String, Result> = runHealthChecks(HealthCheckFilter.ALL)

  override fun runHealthChecks(filter: HealthCheckFilter): SortedMap<String, Result> =
    redact(delegate.runHealthChecks(filter))

  override fun runHealthChecks(executor: ExecutorService): SortedMap<String, Result> =
    runHealthChecks(executor, HealthCheckFilter.ALL)

  override fun runHealthChecks(
    executor: ExecutorService,
    filter: HealthCheckFilter,
  ): SortedMap<String, Result> = redact(delegate.runHealthChecks(executor, filter))

  override fun runHealthCheck(name: String): Result = redact(name, delegate.runHealthCheck(name))

  override fun register(
    name: String,
    healthCheck: HealthCheck,
  ) = delegate.register(name, healthCheck)

  override fun unregister(name: String) = delegate.unregister(name)

  override fun getNames(): SortedSet<String> = delegate.names

  override fun getHealthCheck(name: String): HealthCheck? = delegate.getHealthCheck(name)

  override fun addListener(listener: HealthCheckRegistryListener) = delegate.addListener(listener)

  override fun removeListener(listener: HealthCheckRegistryListener) = delegate.removeListener(listener)

  // HealthCheckServlet.destroy() calls this, which stops the real registry's async executor, as it did before.
  override fun shutdown() = delegate.shutdown()

  private fun redact(results: SortedMap<String, Result>): SortedMap<String, Result> =
    Collections.unmodifiableSortedMap(results.mapValuesTo(TreeMap()) { (name, result) -> redact(name, result) })

  private fun redact(
    name: String,
    result: Result,
  ): Result {
    val error = result.error
    return if (error == null) {
      noteNoError(name, result)
      result
    } else {
      noteFailure(name, result, error)
      Result
        .builder()
        .apply { if (result.isHealthy) healthy() else unhealthy() }
        .withMessage(FAILED_CHECK_MESSAGE)
        .apply { result.details?.forEach { (key, value) -> withDetail(key, value) } }
        .usingClock(FixedTimeClock(result.time))
        .build()
        .apply { duration = result.duration }
    }
  }

  // put() is atomic, so of several requests that meet the same new failure at once, only one logs it at WARN.
  private fun noteFailure(
    name: String,
    result: Result,
    error: Throwable,
  ) {
    val signature = error.signature()
    if (lastFailures.put(name, signature) != signature) {
      // The stack trace shows the exception's message; add the result's own when the check set a different one.
      val ownMessage = result.message?.takeIf { it != error.message }?.let { ": $it" }.orEmpty()
      logger.warn(error) { "Health check \"$name\" failed$ownMessage" }
    } else {
      logger.debug { "Health check \"$name\" still failing: $signature" }
    }
  }

  private fun noteNoError(
    name: String,
    result: Result,
  ) {
    if (lastFailures.remove(name) != null && result.isHealthy)
      logger.info { "Health check \"$name\" recovered" }
  }

  // Dates a result at the original result's time, so its timestamp survives the copy.
  private class FixedTimeClock(
    private val time: Long,
  ) : Clock() {
    override fun getTick() = 0L

    override fun getTime() = time
  }

  companion object {
    private val logger = KotlinLogging.logger {}

    /** The message a check that fails with an exception reports in place of the exception's own. */
    const val FAILED_CHECK_MESSAGE = "check failed"

    // How many exceptions of a cause chain a failure's signature covers, which also ends a cyclic chain.
    private const val MAX_SIGNATURE_CAUSES = 8

    // The superclass uses its executor only for @Async checks registered with it and in shutdown(), both of which
    // are delegated, so it gets this one: already shut down, it never starts a thread.
    private val UNUSED_EXECUTOR: ScheduledExecutorService = ScheduledThreadPoolExecutor(0).apply { shutdown() }

    // The class and message of the exception and its causes, which tell one failure from another.
    private fun Throwable.signature() =
      generateSequence(this) { it.cause }.take(MAX_SIGNATURE_CAUSES).joinToString(" <- ") { it.toString() }
  }
}
