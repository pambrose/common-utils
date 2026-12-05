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

import com.pambrose.common.concurrent.GenericIdleService
import com.pambrose.common.servlet.VersionServlet
import com.google.common.util.concurrent.Service
import io.dropwizard.metrics.servlets.HealthCheckServlet
import io.dropwizard.metrics.servlets.PingServlet
import io.dropwizard.metrics.servlets.ThreadDumpServlet
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.Application

/**
 * Abstract base class for services that use an embedded Ktor CIO server for admin servlet hosting.
 *
 * Hosts the admin endpoints (ping, version, health check, and thread dump servlets) via
 * [KtorServletService], delegating metrics, Zipkin tracing, health checks, and lifecycle coordination
 * to [AbstractGenericService].
 *
 * Subclasses should call [initKtorServletService] during initialization to set up the service infrastructure.
 *
 * The admin endpoints are served without authentication unless [AdminConfig.filters] add it, and the admin server
 * binds only loopback unless [AdminConfig.host] names another interface. [MetricsConfig.filters] and
 * [MetricsConfig.host] do the same for the metrics server.
 *
 * The health check endpoint reports a check that fails with an exception as unhealthy with the message
 * `check failed` and no `error` object: the exception's class, message and stack trace are logged instead of being
 * sent to unauthenticated clients. A subclass that wants Dropwizard's full output registers
 * `HealthCheckServlet(healthCheckRegistry)` at [AdminConfig.healthCheckPath] in the `servletInit` block.
 *
 * @param T The type of the configuration values object.
 * @param configVals The application-specific configuration values.
 * @param adminConfig Configuration for admin endpoints.
 * @param metricsConfig Configuration for Prometheus metrics.
 * @param zipkinConfig Configuration for Zipkin tracing.
 * @param versionBlock A lambda returning the application version string for the version endpoint.
 * @param isTestMode Whether the service is running in test mode.
 * @see GenericService For a Jetty-based variant of this service.
 */
abstract class GenericKtorService<T> protected constructor(
  configVals: T,
  private val adminConfig: AdminConfig,
  metricsConfig: MetricsConfig,
  zipkinConfig: ZipkinConfig,
  private val versionBlock: () -> String = { "No version" },
  isTestMode: Boolean = false,
) : AbstractGenericService<T>(configVals, adminConfig, metricsConfig, zipkinConfig, isTestMode) {
  /** The Ktor-based servlet service hosting admin endpoints. Initialized when admin is enabled. */
  lateinit var servletService: KtorServletService
    private set

  override val servletServiceOrNull: GenericIdleService?
    get() = if (::servletService.isInitialized) servletService else null

  /**
   * Initializes the Ktor servlet service, metrics, Zipkin tracing, and health checks.
   *
   * This method should be called once during subclass initialization, after adding any extra services with
   * [addService]. It conditionally sets up admin servlets via an embedded Ktor server, then delegates to
   * [initMetricsAndHealthChecks] to wire up Prometheus metrics, JMX reporting, Zipkin tracing, health checks,
   * and the Guava `ServiceManager`.
   *
   * @param initKtor An optional Ktor [Application] configuration block for custom Ktor setup.
   * @param servletInit An optional block to register additional servlets in the [HttpServletGroup]. It runs after
   *   the built-in servlets are added, so a servlet added at one of their paths replaces that endpoint.
   * @throws IllegalStateException if the service has already been initialized.
   */
  fun initKtorServletService(
    initKtor: Application.() -> Unit = {},
    servletInit: HttpServletGroup.() -> Unit = {},
  ) {
    checkNotInitialized()
    if (isAdminEnabled) {
      val servletGroup =
        adminConfig.run {
          HttpServletGroup().apply {
            addServlets(
              pingPath to PingServlet(),
              versionPath to VersionServlet(versionBlock()),
              healthCheckPath to HealthCheckServlet(RedactingHealthCheckRegistry(healthCheckRegistry)),
              threadDumpPath to ThreadDumpServlet(),
            )
            servletInit(this)
          }
        }

      servletService =
        adminConfig.run {
          KtorServletService(port, servletGroup, initKtor, host, filters) { addService(this) }
        }
    } else {
      logger.debug { "Admin service disabled" }
    }

    initMetricsAndHealthChecks()
  }

  companion object {
    private val logger = KotlinLogging.logger {}

    /**
     * Creates a JVM shutdown hook [Thread] that gracefully stops the given [Service].
     *
     * @param service The Guava [Service] to stop when the JVM shuts down.
     * @return A [Thread] suitable for use with [Runtime.addShutdownHook].
     */
    fun shutDownHookAction(service: Service) = AbstractGenericService.shutDownHookAction(service)
  }
}
