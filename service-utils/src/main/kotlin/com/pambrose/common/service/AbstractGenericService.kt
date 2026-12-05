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

import com.codahale.metrics.MetricRegistry
import com.codahale.metrics.health.HealthCheck.Result
import com.codahale.metrics.health.HealthCheckRegistry
import com.codahale.metrics.health.jvm.ThreadDeadlockHealthCheck
import com.codahale.metrics.jmx.JmxReporter
import com.pambrose.common.concurrent.GenericExecutionThreadService
import com.pambrose.common.concurrent.GenericIdleService
import com.pambrose.common.concurrent.genericServiceListener
import com.pambrose.common.dsl.GuavaDsl.serviceManager
import com.pambrose.common.dsl.GuavaDsl.serviceManagerListener
import com.pambrose.common.dsl.MetricsDsl.healthCheck
import com.pambrose.common.metrics.SystemMetrics
import com.pambrose.common.util.simpleClassName
import com.google.common.base.Joiner
import com.google.common.util.concurrent.MoreExecutors.directExecutor
import com.google.common.util.concurrent.Service
import com.google.common.util.concurrent.ServiceManager
import io.github.oshai.kotlinlogging.KotlinLogging
import io.prometheus.metrics.instrumentation.dropwizard.DropwizardExports
import io.prometheus.metrics.model.registry.MultiCollector
import io.prometheus.metrics.model.registry.PrometheusRegistry
import java.io.Closeable
import kotlin.concurrent.atomics.AtomicReference
import kotlin.time.TimeSource.Monotonic

/**
 * Shared base class for [GenericService] and [GenericKtorService].
 *
 * Holds the parts that are identical between the Jetty- and Ktor-hosted variants:
 * - **Prometheus metrics**: JVM and application metrics exported via [MetricsService]
 * - **Zipkin tracing**: distributed trace reporting via [ZipkinReporterService]
 * - **Health checks**: Dropwizard health check registry with thread deadlock and service state monitoring
 * - **Service lifecycle**: coordinated startup/shutdown of all sub-services via a Guava [ServiceManager]
 *
 * Subclasses supply only the embedded server used to host the admin servlets — exposing it through
 * [servletServiceOrNull] — and call [initMetricsAndHealthChecks] from their own init method once that
 * servlet service has been constructed. The init method must run exactly once, before the service starts.
 *
 * @param T The type of the configuration values object.
 * @param configVals The application-specific configuration values.
 * @param adminConfig Configuration for admin endpoints.
 * @param metricsConfig Configuration for Prometheus metrics.
 * @param zipkinConfig Configuration for Zipkin tracing.
 * @param isTestMode Whether the service is running in test mode.
 */
abstract class AbstractGenericService<T> protected constructor(
  val configVals: T,
  adminConfig: AdminConfig,
  private val metricsConfig: MetricsConfig,
  private val zipkinConfig: ZipkinConfig,
  val isTestMode: Boolean = false,
) : GenericExecutionThreadService(),
  Closeable {
  protected val startTime = Monotonic.markNow()
  protected val healthCheckRegistry = HealthCheckRegistry()
  protected val metricRegistry = MetricRegistry()

  /**
   * The services added through [addService] and [addServices].
   *
   * The Guava [ServiceManager] built by the init method takes a copy of this list, so only the services added
   * before then reach it, its failure listener, and the `all_services_healthy` health check. This class never
   * starts or stops the services added here; that stays with the caller.
   */
  protected val services: MutableList<Service> = []

  /** Whether admin endpoints are enabled, based on [AdminConfig.enabled]. */
  val isAdminEnabled = adminConfig.enabled

  /** Whether Prometheus metrics collection is enabled, based on [MetricsConfig.enabled]. */
  val isMetricsEnabled = metricsConfig.enabled

  /** Whether Zipkin distributed tracing is enabled, based on [ZipkinConfig.enabled]. */
  val isZipkinEnabled = zipkinConfig.enabled

  private lateinit var serviceManager: ServiceManager

  // Registered with Prometheus only while the service runs, so a stopped service stops exporting and a second
  // instance in the same JVM does not add duplicate metric families. Held by its interface, from the api dependency
  // prometheus-metrics-model: DropwizardExports' module is runtime-only, so a consumer's tools that read the class with
  // its compile classpath, such as Dokka, can't resolve that type.
  private var dropwizardExports: MultiCollector? = null

  @Volatile
  private var shutDownHook: Thread? = null

  // The services, each with its state, that the all_services_healthy check last found not running, or null while
  // every one runs.
  private val lastNotRunning = AtomicReference<Set<Pair<Service.State, Service>>?>(null)

  /** Visible for testing: the JVM shutdown hook currently registered for this service, or `null`. */
  internal val registeredShutDownHook: Thread? get() = shutDownHook

  /**
   * Whether a successful [startUp] registers a JVM shutdown hook that stops this service, built by
   * [shutDownHookAction]. `true` by default.
   *
   * Override it to return `false` when something else owns the service's lifecycle, such as a host application that
   * embeds the service and stops it after its own work: the hook would stop the service in parallel with the host's
   * own shutdown. Without the hook, the service stops only when [stopAsync], [stopSync], or [close] is called.
   *
   * It is read in [startUp], never during construction, so an override may return a value the subclass's constructor
   * sets.
   */
  protected open val registersShutDownHook: Boolean get() = true

  /** The JMX reporter for Dropwizard metrics. Initialized when metrics are enabled. */
  lateinit var jmxReporter: JmxReporter
    private set

  /** The Prometheus metrics service. Initialized when metrics are enabled. */
  lateinit var metricsService: MetricsService
    private set

  /** The Zipkin span reporter service. Initialized when Zipkin tracing is enabled. */
  lateinit var zipkinReporterService: ZipkinReporterService
    private set

  /** The elapsed time since the service was created. */
  val upTime get() = startTime.elapsedNow()

  /**
   * The admin servlet-hosting service, or `null` when admin is disabled or not yet initialized.
   *
   * Implemented by each subclass to expose its variant-specific servlet service (Jetty or Ktor) so the
   * shared lifecycle can start and stop it without depending on the concrete type.
   */
  protected abstract val servletServiceOrNull: GenericIdleService?

  /**
   * Wires up Prometheus metrics, Zipkin tracing, the Guava [ServiceManager], and health checks.
   *
   * Subclasses call this from their own init method after constructing the admin servlet service, so
   * that the servlet service is registered ahead of the metrics and Zipkin services.
   */
  protected fun initMetricsAndHealthChecks() {
    checkNotInitialized()
    if (isMetricsEnabled) {
      logger.debug { "Enabling Dropwizard metrics" }

      logger.debug { "Enabling JMX metrics" }
      metricsService =
        MetricsService(metricsConfig.port, metricsConfig.path, metricsConfig.host, filters = metricsConfig.filters) {
          addService(this)
        }
      SystemMetrics.initialize(
        enableStandardExports = metricsConfig.standardExportsEnabled,
        enableMemoryPoolsExports = metricsConfig.memoryPoolsExportsEnabled,
        enableGarbageCollectorExports = metricsConfig.garbageCollectorExportsEnabled,
        enableThreadExports = metricsConfig.threadExportsEnabled,
        enableClassLoadingExports = metricsConfig.classLoadingExportsEnabled,
        enableVersionInfoExports = metricsConfig.versionInfoExportsEnabled,
        enableBufferPoolExports = metricsConfig.bufferPoolExportsEnabled,
        enableCompilationExports = metricsConfig.compilationExportsEnabled,
        enableNativeMemoryExports = metricsConfig.nativeMemoryExportsEnabled,
      )
      jmxReporter = JmxReporter.forRegistry(metricRegistry).build()
    } else {
      logger.debug { "Metrics service disabled" }
    }

    if (isZipkinEnabled) {
      zipkinReporterService =
        ZipkinReporterService(zipkinConfig.collectorUrl, zipkinConfig.serviceName) { addService(this) }
    } else {
      logger.debug { "Zipkin reporter service disabled" }
    }

    addListener(genericServiceListener(logger), directExecutor())

    addService(this)

    serviceManager =
      serviceManager(services) {
        val clazzname = this@AbstractGenericService.simpleClassName
        addListener(
          serviceManagerListener {
            healthy { logger.info { "All $clazzname services healthy" } }
            stopped { logger.info { "All $clazzname services stopped" } }
            failure { logger.error(it.failureCause()) { "$clazzname service failed: $it" } }
          },
          directExecutor(),
        )
      }

    registerHealthChecks()
  }

  // Called first by each init method, and again by initMetricsAndHealthChecks for subclasses that call it directly:
  // a second run would replace the admin servlet service and the metrics and Zipkin services, orphaning the first
  // ones, and then fail part-way through when registering the health checks again.
  internal fun checkNotInitialized() =
    check(!::serviceManager.isInitialized) {
    "$simpleClassName is already initialized"
  }

  override fun startUp() {
    check(::serviceManager.isInitialized) {
      "Call initServletService() or initKtorServletService() before starting $simpleClassName"
    }
    super.startUp()

    // Guava does not call shutDown() when startUp() throws, so on a failure stop whatever already started, most
    // recent first, instead of leaving its ports and threads behind.
    val stopActions = ArrayDeque<() -> Unit>()
    runCatching {
      if (isZipkinEnabled) {
        zipkinReporterService.startSync()
        stopActions.addFirst { zipkinReporterService.stopSync() }
      }

      if (isMetricsEnabled) {
        registerDropwizardExports()
        stopActions.addFirst(::unregisterDropwizardExports)
        metricsService.startSync()
        stopActions.addFirst { metricsService.stopSync() }
        jmxReporter.start()
        stopActions.addFirst { jmxReporter.stop() }
      }

      servletServiceOrNull?.also { servletService ->
        servletService.startSync()
        stopActions.addFirst { servletService.stopSync() }
      }

      // Last, so a hook is never left registered by a failed start. addShutdownHook throws IllegalStateException
      // once the JVM is shutting down, which must stop what started above like any other failed step.
      if (registersShutDownHook)
        shutDownHook = shutDownHookAction(this).also { Runtime.getRuntime().addShutdownHook(it) }
    }.exceptionOrNull()?.let { e ->
      stopActions.runEach().forEach(e::addSuppressed)
      throw e
    }
  }

  override fun shutDown() {
    // Every step runs even when an earlier one fails, so one sub-service failing to stop cannot leave the others
    // running. The first failure is rethrown with the rest attached as suppressed exceptions.
    val failures =
      listOf<() -> Unit>(
        { servletServiceOrNull?.stopSync() },
        { if (isMetricsEnabled) metricsService.stopSync() },
        { if (isMetricsEnabled) jmxReporter.stop() },
        ::unregisterDropwizardExports,
        { if (isZipkinEnabled) zipkinReporterService.stopSync() },
        ::removeShutDownHook,
      ).runEach()

    super.shutDown()

    failures.throwFirst()
  }

  override fun close() {
    stopSync()
  }

  /**
   * Adds [service] to [services].
   *
   * Call it before the init method ([GenericService.initServletService] or
   * [GenericKtorService.initKtorServletService]). The [ServiceManager] is built there from a copy of [services], so a
   * service added afterwards is not managed, and a warning is logged. This class never starts or stops added
   * services.
   */
  protected fun addService(service: Service) {
    if (::serviceManager.isInitialized)
      logger.warn {
        "$service was added after $simpleClassName was initialized, so its ServiceManager and the " +
          "all_services_healthy check do not include it"
      }
    else
      logger.debug { "Adding service $service" }
    services += service
  }

  /** Adds each of the given services with [addService], which must be called before the init method. */
  protected fun addServices(
    service: Service,
    vararg services: Service,
  ) {
    addService(service)
    services.forEach { addService(it) }
  }

  protected open fun registerHealthChecks() {
    healthCheckRegistry
      .apply {
        register("thread_deadlock", ThreadDeadlockHealthCheck())
        if (isMetricsEnabled)
          register("metrics_service", metricsService.healthCheck)
        register(
          "all_services_healthy",
          healthCheck {
            if (serviceManager.isHealthy) {
              lastNotRunning.store(null)
              Result.healthy()
            } else {
              val notRunning =
                serviceManager
                  .servicesByState()
                  .entries()
                  .filter { it.key !== Service.State.RUNNING }
                  .map { it.key to it.value }
              logNotRunning(notRunning)
              val vals = notRunning.map { (state, service) -> "$state: $service" }
              Result.unhealthy("Incorrect state: ${Joiner.on(", ").join(vals)}")
            }
          },
        )
      }
  }

  // Each request to the unauthenticated /healthcheck runs all_services_healthy, and a service that never recovers,
  // such as one that FAILED, would otherwise log a WARN line per request. So the services not running are logged at
  // WARN only when that set changes, and at DEBUG otherwise; the check's message names them either way. exchange() is
  // atomic, so of several runs that find the same new set at once, only one logs it at WARN.
  private fun logNotRunning(notRunning: List<Pair<Service.State, Service>>) {
    val current = notRunning.toSet()
    val changed = lastNotRunning.exchange(current) != current
    notRunning.forEach { (state, service) ->
      if (changed)
        logger.warn { "Incorrect state - $state: $service" }
      else
        logger.debug { "Incorrect state - $state: $service" }
    }
  }

  private fun registerDropwizardExports() {
    dropwizardExports = DropwizardExports(metricRegistry).also { PrometheusRegistry.defaultRegistry.register(it) }
  }

  private fun unregisterDropwizardExports() {
    dropwizardExports?.let { PrometheusRegistry.defaultRegistry.unregister(it) }
    dropwizardExports = null
  }

  private fun removeShutDownHook() {
    shutDownHook?.let { hook ->
      // removeShutdownHook throws IllegalStateException if the JVM is already shutting down (e.g. when
      // shutDown was triggered by the hook itself) and SecurityException under a SecurityManager; in both
      // cases the hook simply remains registered until JVM exit, so swallow rather than fail the shutdown.
      val _ = runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
      shutDownHook = null
    }
  }

  companion object {
    private val logger = KotlinLogging.logger {}

    /**
     * Creates a JVM shutdown hook [Thread] that gracefully stops the given [Service].
     *
     * The thread logs at INFO when it begins stopping the service and when the service has stopped. JVM shutdown hooks
     * run concurrently, so a logging framework that stops itself in a hook of its own can drop these lines.
     *
     * @param service The Guava [Service] to stop when the JVM shuts down.
     * @return A [Thread] suitable for use with [Runtime.addShutdownHook].
     */
    fun shutDownHookAction(service: Service) =
      Thread {
        logger.info { "*** ${service.simpleClassName} shutting down ***" }
        service.stopAsync()
        service.awaitTerminated()
        logger.info { "*** ${service.simpleClassName} shut down complete ***" }
      }
  }
}

// Runs every step, including those after one that throws, and returns what they threw.
internal fun Iterable<() -> Unit>.runEach(): List<Throwable> =
  mapNotNull { step ->
  runCatching(step).exceptionOrNull()
}

// Throws the first failure, with the others attached to it as suppressed, when there is one.
internal fun List<Throwable>.throwFirst() {
  firstOrNull()?.let { first ->
    drop(1).forEach(first::addSuppressed)
    throw first
  }
}
