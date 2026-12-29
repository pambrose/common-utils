# Service Utils

Service lifecycle and management utilities: Guava-based service base classes that bundle admin endpoints,
Prometheus metrics, JMX reporting, Dropwizard health checks, and Zipkin tracing behind one `startSync`/`stopSync` pair.

This is the most dependency-heavy module in the library. Because its public API exposes types from the other
modules, most of them are `api` dependencies — subclassing a service puts core-utils, ktor-server-utils,
guava-utils, jetty-utils, dropwizard-utils, zipkin-utils, Dropwizard's `metrics-jmx` and the Prometheus Java client's
`prometheus-metrics-model` on your compile classpath. See [Dependencies](#dependencies).

> [!IMPORTANT]
> **Since 6.0.0, the admin and metrics servers bind `127.0.0.1` when `host` is not set.** Before 6.0.0, an unset
> `host` bound every interface. A Prometheus server that scrapes from another host or container, a load balancer or
> orchestrator that probes `/ping` or `/healthcheck` from outside, or anything else that reaches these ports over
> the network now needs `host = "0.0.0.0"` (or the address of the interface it uses) set explicitly. The endpoints
> have no authentication of their own: see
> [Securing the Admin and Metrics Servers](#securing-the-admin-and-metrics-servers) before exposing them.

## Features

### Service Base Classes

- **`AbstractGenericService<T>`**: the shared base, extending guava-utils' `GenericExecutionThreadService` and
  implementing `Closeable`; owns the health check registry, metric registry, sub-service list, and lifecycle
- **`GenericService<T>`**: hosts the admin endpoints on an embedded Jetty server
- **`GenericKtorService<T>`**: hosts the admin endpoints on an embedded Ktor CIO server

### Admin Endpoints

- **Ping, version, health check, and thread dump servlets**: registered from `AdminConfig` paths, which may be
  given with or without a leading slash. A blank path turns that endpoint off
- **`ServletGroup` / `HttpServletGroup`**: mutable path-to-servlet maps for the Jetty and Ktor variants

### Servlet Hosting Services

- **`ServletService`**: a `GenericIdleService` running an embedded Jetty server for a `ServletGroup`
- **`KtorServletService`**: a `GenericIdleService` running an embedded Ktor CIO server, mounting each servlet as a route

### Metrics and Tracing

- **`MetricsService`**: a `GenericIdleService` serving a Prometheus 1.x `PrometheusRegistry` from an embedded Jetty
  server through the client's `PrometheusMetricsServlet`, with a Dropwizard `healthCheck` property
- **`ZipkinReporterService`**: a `GenericIdleService` managing an `AsyncReporter` and `OkHttpSender`, with a
  `newTracing` factory for Brave `Tracing` instances

### Configuration

- **`AdminConfig`**, **`MetricsConfig`**, **`ZipkinConfig`**: data classes for the admin, Prometheus, and Zipkin
  settings. `AdminConfig` and `MetricsConfig` each take an optional `host`, the bind address (`127.0.0.1` when
  unset), and `filters`, Jakarta servlet `Filter`s that run in front of every endpoint, such as one that requires
  authentication. `ZipkinConfig`'s required `hostname` names the Zipkin collector to report to, and its optional
  `scheme` (`"http"` by default, or `"https"`) how. `MetricsConfig`'s nine `*ExportsEnabled` flags select the metric
  sets passed to prometheus-utils' `SystemMetrics.initialize`

## Usage Examples

### A Jetty-hosted Service

A subclass supplies the configuration objects, overrides Guava's `run()` and `triggerShutdown()`, and calls
`initServletService()` from its `init` block.

```kotlin
import com.pambrose.common.service.AdminConfig
import com.pambrose.common.service.GenericService
import com.pambrose.common.service.MetricsConfig
import com.pambrose.common.service.ZipkinConfig
import java.util.concurrent.CountDownLatch

class MyService(configVals: MyConfig) :
  GenericService<MyConfig>(
    configVals = configVals,
    adminConfig = AdminConfig(
      enabled = true,
      port = 8080,
      pingPath = "/ping",
      versionPath = "/version",
      healthCheckPath = "/healthcheck",
      threadDumpPath = "/threaddump",
      host = "127.0.0.1",          // also the default; "0.0.0.0" binds every interface
      filters = [BasicAuthFilter("admin", adminPassword)],   // see "Securing the Admin and Metrics Servers"
    ),
    metricsConfig = MetricsConfig(
      enabled = true,
      port = 9090,
      path = "metrics",             // a leading slash is optional
      standardExportsEnabled = true,      // every exporter flag defaults to false
      memoryPoolsExportsEnabled = true,
      garbageCollectorExportsEnabled = true,
      threadExportsEnabled = true,
      classLoadingExportsEnabled = true,
      versionInfoExportsEnabled = true,
      bufferPoolExportsEnabled = true,
      compilationExportsEnabled = true,
      nativeMemoryExportsEnabled = true,  // needs -XX:NativeMemoryTracking=summary (or detail)
      host = "0.0.0.0",                   // a Prometheus server on another host scrapes it...
      filters = [BasicAuthFilter("prometheus", scrapePassword, realm = "metrics")],   // ...with these credentials
    ),
    zipkinConfig = ZipkinConfig(
      enabled = true,
      hostname = "localhost",
      port = 9411,
      path = "api/v2/spans",
      serviceName = "my-service",
      scheme = "http",              // the default; "https" sends spans over TLS
    ),
    versionBlock = { "1.2.3" },
  ) {
  private val stopRequested = CountDownLatch(1)

  override fun run() {
    stopRequested.await()
  }

  override fun triggerShutdown() {
    stopRequested.countDown()
  }

  init {
    // Add any extra Guava services first, then initialize exactly once
    initServletService()
  }
}

MyService(configVals).use { service ->
  service.startSync()   // from GenericExecutionThreadService, default timeout 30 seconds
  // ...
}                       // close() calls stopSync()
```

Registering extra admin servlets is done through the `servletInit` block:

```kotlin
init {
  initServletService {
    addServlet("/custom", MyCustomServlet())
  }
}
```

### A Ktor-hosted Service

`GenericKtorService` takes the same configuration. Its init method accepts both a Ktor `Application` block and a
servlet block:

```kotlin
import com.pambrose.common.service.GenericKtorService
import com.pambrose.common.service.HttpServletGroup
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression // add io.ktor:ktor-server-compression yourself

class MyKtorService(configVals: MyConfig) :
  GenericKtorService<MyConfig>(
    configVals = configVals,
    adminConfig = adminConfig,
    metricsConfig = metricsConfig,
    zipkinConfig = zipkinConfig,
    versionBlock = { "1.2.3" },
  ) {
  override fun run() { /* ... */ }

  init {
    initKtorServletService(
      initKtor = { install(Compression) },
      servletInit = { addServlets("/custom" to MyCustomServlet()) },
    )
  }
}
```

service-utils bundles no Ktor plugins: the only Ktor artifact it adds beyond ktor-server-utils' `ktor-server-core`
is the CIO engine, `ktor-server-cio`, as an `implementation` dependency. To install `Compression` as above, depend on
`io.ktor:ktor-server-compression` yourself.

### Health Checks and Metrics

`healthCheckRegistry` and `metricRegistry` are `protected`, so expose whatever a subclass needs:

```kotlin
class MyService(/* ... */) : GenericService<MyConfig>(/* ... */) {
  val requestCounter = metricRegistry.counter("my_service_requests")

  override fun registerHealthChecks() {
    super.registerHealthChecks()   // keep thread_deadlock, all_services_healthy, metrics_service
    healthCheckRegistry.register("database", myDatabaseHealthCheck)
  }
}
```

Out of the box the registry holds `thread_deadlock` and `all_services_healthy`, plus `metrics_service` when
metrics are enabled. The aggregate check reports unhealthy while any managed service is not `RUNNING`, and names
the offending services in its message. It logs each of them at WARN only when the set of services not running
changes, and at DEBUG on the runs in between, so polling `/healthcheck` while a service stays down (a `FAILED`
service never recovers) does not add a WARN line per request.

What the admin endpoint shows for a check that throws is described in
[The Health Check Endpoint](#the-health-check-endpoint).

### Adding Managed Sub-services

```kotlin
init {
  addService(myBackgroundService)
  addServices(firstService, secondService)
  initServletService()
}
```

Added services are handed to the Guava `ServiceManager` and the `all_services_healthy` check. This module never
starts or stops them — that stays with the caller.

### Zipkin Tracing

```kotlin
import com.pambrose.common.service.ZipkinReporterService

val reporter = ZipkinReporterService("http://localhost:9411/api/v2/spans", "my-service")
reporter.startSync()

val tracing = reporter.newTracing()              // uses defaultServiceName
val scoped = reporter.newTracing("sub-system")   // or an explicit name

tracing.tracer().nextSpan().name("work").start().finish()

reporter.stopSync()   // flushes queued spans, then closes the reporter and sender
```

When a `GenericService` or `GenericKtorService` has Zipkin enabled, it builds this service itself and exposes it
as `zipkinReporterService`, with the URL assembled as `{scheme}://{hostname}:{port}/{path}` (a leading slash on `path`
does not produce a double slash). `ZipkinConfig.scheme` is `"http"` unless set to `"https"`, which sends the spans
over TLS: use it for a collector that accepts only HTTPS, or one reached over a network you don't trust, since spans
often carry URLs, SQL and user IDs. Either value is accepted in any case; any other value makes the init method throw
`IllegalArgumentException`.

### Standalone Metrics Service

`MetricsService` can be used on its own, outside a `GenericService`:

```kotlin
import com.pambrose.common.service.MetricsService
import io.prometheus.metrics.model.registry.PrometheusRegistry

// No host: binds 127.0.0.1, so only a Prometheus server on the same host can scrape it
val metrics = MetricsService(port = 9090, path = "metrics")
metrics.startSync()
metrics.healthCheck.execute().isHealthy   // true while the Jetty server runs
metrics.stopSync()

// Serve a registry other than PrometheusRegistry.defaultRegistry, on every interface, to scrapes that authenticate
val registry = PrometheusRegistry()
val isolated =
  MetricsService(
    port = 9091,
    path = "metrics",
    host = "0.0.0.0",
    registry = registry,
    filters = [BasicAuthFilter("prometheus", scrapePassword, realm = "metrics")],
  )
```

`BasicAuthFilter` is the example in [Requiring Authentication](#requiring-authentication).

A plain scrape gets the Prometheus text format (`Content-Type: text/plain; version=0.0.4`); a scrape sending
`Accept: application/openmetrics-text; version=1.0.0` gets OpenMetrics.

## API Reference

### `AbstractGenericService<T>`

- `abstract class AbstractGenericService<T> protected constructor(configVals: T, adminConfig: AdminConfig, metricsConfig: MetricsConfig, zipkinConfig: ZipkinConfig, isTestMode: Boolean = false) : GenericExecutionThreadService(), Closeable`
- `val configVals: T`, `val isTestMode: Boolean`, `val upTime: Duration`
- `val isAdminEnabled: Boolean`, `val isMetricsEnabled: Boolean`, `val isZipkinEnabled: Boolean`
- `lateinit var jmxReporter: JmxReporter`, `lateinit var metricsService: MetricsService`,
  `lateinit var zipkinReporterService: ZipkinReporterService` — initialized only when the matching feature is enabled
- `protected val healthCheckRegistry: HealthCheckRegistry`, `protected val metricRegistry: MetricRegistry`,
  `protected val services: MutableList<Service>`, `protected val startTime: TimeMark`
- `protected abstract val servletServiceOrNull: GenericIdleService?`
- `protected open val registersShutDownHook: Boolean` — `true` by default; override it to return `false` and
  `startUp()` registers no JVM shutdown hook
- `protected fun initMetricsAndHealthChecks()`, `protected fun addService(service: Service)`,
  `protected fun addServices(service: Service, vararg services: Service)`,
  `protected open fun registerHealthChecks()`
- `override fun startUp()`, `override fun shutDown()`, `override fun close()` — `close()` calls `stopSync()`
- `companion object { fun shutDownHookAction(service: Service): Thread }` — an unstarted thread that calls
  `stopAsync()` then `awaitTerminated()`, logging at INFO before and after

### `GenericService<T>` and `GenericKtorService<T>`

- `abstract class GenericService<T> protected constructor(configVals: T, adminConfig: AdminConfig, metricsConfig: MetricsConfig, zipkinConfig: ZipkinConfig, versionBlock: () -> String = { "No version" }, isTestMode: Boolean = false)`
- `GenericService.servletService: ServletService`, `fun initServletService(servletInit: ServletGroup.() -> Unit = {})`
- `abstract class GenericKtorService<T>` — the same constructor shape
- `GenericKtorService.servletService: KtorServletService`,
  `fun initKtorServletService(initKtor: Application.() -> Unit = {}, servletInit: HttpServletGroup.() -> Unit = {})`
- Both expose `companion object { fun shutDownHookAction(service: Service): Thread }`, delegating to
  `AbstractGenericService.shutDownHookAction`

### Servlet Groups and Hosting Services

- `class ServletGroup` — `addServlet(path: String, servlet: jakarta.servlet.Servlet)`
- `class HttpServletGroup` — `addServlet(path: String, servlet: HttpServlet)`,
  `addServlets(vararg servlets: Pair<String, HttpServlet>)`
- Both silently ignore empty or blank paths, add a missing leading slash, and let a later servlet at the same
  path replace the earlier one — so `"ping"` and `"/ping"` name one endpoint
- `class ServletService(port: Int, servletGroup: ServletGroup, host: String? = null, filters: List<Filter> = [], initBlock: ServletService.() -> Unit = {}) : GenericIdleService`
- `class KtorServletService(port: Int, servletGroup: HttpServletGroup, initKtor: Application.() -> Unit = {}, host: String? = null, filters: List<Filter> = [], initBlock: KtorServletService.() -> Unit = {}) : GenericIdleService`
- A `null` `host` binds `127.0.0.1`; `filters` are `jakarta.servlet.Filter`s run, in order, in front of the servlets

### Metrics and Tracing Services

- `class MetricsService(port: Int, path: String, host: String? = null, registry: PrometheusRegistry = PrometheusRegistry.defaultRegistry, filters: List<Filter> = [], initBlock: MetricsService.() -> Unit = {}) : GenericIdleService` —
  `val healthCheck: HealthCheck`
- `class ZipkinReporterService(url: String, defaultServiceName: String = "unknown", initBlock: ZipkinReporterService.() -> Unit = {}) : GenericIdleService` —
  `val defaultServiceName: String`, `fun newTracing(serviceName: String = defaultServiceName): Tracing`

### Configuration

- `data class AdminConfig(enabled: Boolean, port: Int, pingPath: String, versionPath: String, healthCheckPath: String, threadDumpPath: String, host: String? = null, filters: List<Filter> = [])`
- `data class MetricsConfig(enabled: Boolean, port: Int, path: String, standardExportsEnabled: Boolean = false, memoryPoolsExportsEnabled: Boolean = false, garbageCollectorExportsEnabled: Boolean = false, threadExportsEnabled: Boolean = false, classLoadingExportsEnabled: Boolean = false, versionInfoExportsEnabled: Boolean = false, host: String? = null, bufferPoolExportsEnabled: Boolean = false, compilationExportsEnabled: Boolean = false, nativeMemoryExportsEnabled: Boolean = false, filters: List<Filter> = [])`
- `data class ZipkinConfig(enabled: Boolean, hostname: String, port: Int, path: String, serviceName: String, scheme: String = "http")`

## Dependencies

Types from these modules appear in the public API — as supertypes, public and protected members, and
constructor and function parameters — so they are `api` dependencies and land on a consumer's compile classpath:

- core-utils
- ktor-server-utils
- guava-utils — `GenericExecutionThreadService` and `GenericIdleService` supertypes
- jetty-utils
- dropwizard-utils — `HealthCheckRegistry`, `MetricRegistry`, `HealthCheck`
- zipkin-utils — Brave `Tracing`
- Dropwizard `metrics-jmx` — the `JmxReporter` property
- Prometheus `prometheus-metrics-model` 1.x — `PrometheusRegistry`, a `MetricsService` constructor parameter

Also used, but as `implementation` details that consumers do not inherit:

- prometheus-utils, and the Prometheus 1.x Jakarta servlet exporter (`prometheus-metrics-exporter-servlet-jakarta`)
  and Dropwizard bridge (`prometheus-metrics-instrumentation-dropwizard`)
- Dropwizard Jakarta metrics servlets, and Jackson's `jackson-datatype-jdk8`, for the health check endpoint
- Ktor server CIO (`ktor-server-cio`)
- Zipkin OkHttp sender

Jakarta `HttpServlet` and `Servlet` types appear in the servlet-group API, Jakarta `Filter` in the configs' and
services' `filters`, and Ktor's `Application` in `initKtorServletService`.

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/service-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/service-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:service-utils:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>service-utils</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Initialization

A service must call its init method — `initServletService()` for `GenericService`,
`initKtorServletService()` for `GenericKtorService` — exactly once, before it starts:

- **Never called**: `startUp()` throws `IllegalStateException` with the message
  `Call initServletService() or initKtorServletService() before starting <class name>`.
- **Called twice**: the second call throws `IllegalStateException` ending in `is already initialized`, and fails
  fast rather than replacing the admin servlet service and orphaning the first one.

Call `addService` / `addServices` **before** the init method. The Guava `ServiceManager` is built there from a
copy of the service list, so a service added afterwards is not managed, is absent from the
`all_services_healthy` check, and logs a warning.

## Lifecycle Notes

- **Startup rollback**: Guava does not call `shutDown()` when `startUp()` throws, so a failure stops whatever
  already started, most recent first, and attaches those failures to the original exception as suppressed
  exceptions. Ports and threads are not left behind.
- **Shutdown completeness**: every shutdown step runs even when an earlier one fails, so one sub-service failing
  to stop cannot leave the others running. The first failure is rethrown with the rest suppressed.
- **Prometheus exporter registration**: the Dropwizard-to-Prometheus bridge (`DropwizardExports`) is registered with
  `PrometheusRegistry.defaultRegistry` in `startUp()` and unregistered on shutdown. Repeated start/stop cycles
  therefore do not accumulate collectors, and a stopped instance leaves nothing registered, so starting another one
  afterwards adds no duplicate families. Two instances running at once whose Dropwizard registries share metric
  names now collide at scrape time: `DropwizardExports.describe()` returns no family descriptors in both 0.16 and
  1.10.0, so both instances register. 0.16 tolerated this — a scrape served duplicate families, and Prometheus's
  parser drops the duplicate samples but keeps the scrape. 1.10.0 does not: `TextFormatUtil.mergeDuplicates` throws
  `DuplicateLabelsException` from the `MetricSnapshot` constructor at write time, which `PrometheusScrapeHandler`
  turns into an HTTP 500 — every scrape of the default registry fails and all metrics are lost while both instances
  run. The same happens when a Dropwizard metric's exposed name equals a native 1.x metric of the same type, e.g. a
  Dropwizard `Counter` named `x` alongside a `PrometheusDsl` counter also named `x`. A Dropwizard `Counter` is
  exposed as a Prometheus counter named `<name>_total`; timers and histograms become summaries, meters `_total`
  counters and gauges gauges.
- **Shutdown hook**: registered as the last step of `startUp()` and removed during `shutDown()`. A registration
  that fails, such as the `IllegalStateException` `addShutdownHook` throws once the JVM is shutting down, fails the
  start and rolls it back like any other failed step. Removal failures — an `IllegalStateException` when the JVM
  is already shutting down, for instance — are swallowed rather than failing the shutdown. The hook logs
  `*** <class name> shutting down ***` and `*** <class name> shut down complete ***` at INFO. JVM shutdown hooks
  run concurrently, so a logging framework that stops itself in a hook of its own can drop those lines, and the
  service's own shutdown logging with them: Log4j 2 (unless `shutdownHook="disable"`), `java.util.logging`,
  Logback with `<shutdownHook/>`, and Spring Boot all do. Logback without `<shutdownHook/>` registers no hook, and
  keeps logging until the JVM halts.
- **Embedding a service**: a service that runs inside a host application, which stops it after its own work,
  overrides `registersShutDownHook` to return `false`; otherwise the hook stops the service on `SIGTERM` in parallel
  with the host's own shutdown. The service then stops only when `stopSync()` or `close()` is called.
  The Ktor variant's admin server still registers Ktor's own shutdown hook when admin is enabled, unless the JVM-wide
  `io.ktor.server.engine.ShutdownHook` system property is `false`, which turns it off for every Ktor server.
- **Logging levels**: INFO carries one line per lifecycle milestone, each service running or terminated and all of a
  service's services healthy or stopped, and failures log at WARN or ERROR. Feature setup, such as which features
  are enabled or disabled and each service added, and the starting and stopping transitions log at DEBUG. A failure
  that every `/healthcheck` request would find again, a check that throws or a service not running, logs at WARN
  when it appears or changes and at DEBUG while it persists. An admin or metrics server that binds every interface
  logs a WARN each time it starts (see [Bind Address](#bind-address)).

## Zipkin Delivery on Shutdown

`ZipkinReporterService` builds its `AsyncReporter` with a **500 ms** message timeout, while leaving the
library's **1 second** close timeout in place. The flusher thread holds a batch for up to the message timeout
before sending it, and `close()` waits only the close timeout for that thread. Keeping the message timeout the
shorter of the two lets a span finished just before a graceful stop go out before `close()` gives up, without
making shutdown any slower.

`shutDown()` flushes queued spans before closing, since `close()` drops whatever is still queued. A flush that
throws does not prevent the reporter and the sender from closing, and the sender is closed even when closing the
reporter fails.

## Securing the Admin and Metrics Servers

The admin server (`AdminConfig`, `ServletService`, `KtorServletService`) and the metrics server (`MetricsConfig`,
`MetricsService`) are plain HTTP servers with **no authentication** unless a filter adds it. Anyone who can reach
their ports can read:

| Endpoint | What it reveals |
|----------|-----------------|
| `/threaddump` | The name, state and full stack trace of every JVM thread: the classes and libraries in use, and what each request in flight is doing |
| `/healthcheck` | The name of every health check, whether it passes, and its message and details (a failing check's exception is redacted; see [The Health Check Endpoint](#the-health-check-endpoint)) |
| `/version` | The application version that `versionBlock` returns, which helps match the service to known vulnerabilities |
| `/ping` | That the service is up |
| servlets added in the servlet block | Whatever they serve |
| `/metrics` | Every metric in the registry: memory, threads, garbage collection and class loading, plus application metrics and their labels, which can hold paths, user or tenant IDs |

### Bind Address

Since 6.0.0, a server whose `host` is `null` (the default on `AdminConfig`, `MetricsConfig` and the three services)
binds `127.0.0.1`, so only clients on the same host can connect. Before 6.0.0 it bound every interface. To accept
connections from other hosts, set `host` to `"0.0.0.0"` (every IPv4 interface, and on most systems IPv6 too) or `"::"`,
or to the address of one interface. In a container, a Prometheus server or load balancer outside the container needs one
of these. A server that binds a wildcard address, including IPv4 shorthand the JDK reads as `0.0.0.0`, such as `"0"`,
logs a WARN each time it starts, naming the address and port and whether it has filters; raise that logger's level (the
service's class, such as `com.pambrose.common.service.MetricsService`) to silence it.

### Requiring Authentication

`AdminConfig.filters` and `MetricsConfig.filters` take `jakarta.servlet.Filter`s, and the three services a `filters`
constructor parameter. Every request passes through them, in list order, before it reaches an endpoint: the built-in
ones, the servlets the servlet block adds, and on Jetty a path no servlet serves. A filter answers a request itself by
not calling `chain.doFilter`, for example with a `401`. The admin and metrics servers' filters are set independently,
so they can take different credentials. Each server initializes its filters once when it starts, and destroys them
once when it stops; a filter that fails to initialize fails the start. A filter that throws gets a `500` that reveals
nothing about the exception.

On the Ktor admin server, the filters wrap each servlet in the group, so they see only requests for a servlet's
path: a request for any other path gets Ktor's `404` without passing through them, and a route that `initKtor` adds
is not guarded by them.

A Basic-authentication filter (the tests run this example against every server):

```kotlin
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.security.MessageDigest
import java.util.Base64

class BasicAuthFilter(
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
    // Comparing fixed-length digests with MessageDigest.isEqual takes the same time whatever the header holds, so
    // response times reveal nothing about the expected value, not even its length.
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
```

Install it through the configs, as in [A Jetty-hosted Service](#a-jetty-hosted-service), or a service's `filters`
parameter, as in [Standalone Metrics Service](#standalone-metrics-service), and give Prometheus the credentials:

```yaml
scrape_configs:
  - job_name: my-service
    basic_auth:
      username: prometheus
      password_file: /etc/prometheus/my-service-password
    static_configs:
      - targets: ["my-service:9090"]
```

These servers speak only HTTP, and Basic authentication sends the credentials with every request, merely
Base64-encoded. Across a network you don't trust, put a TLS-terminating proxy in front of the ports, or keep them on
a private network, rather than relying on the filter alone.

`Filter` comes from the Jakarta Servlet API, which reaches your compile classpath through jetty-utils' Jetty servlet
dependency.

## Bind Addresses and Paths

- A `null` `host` (the default on `AdminConfig`, `MetricsConfig`, and the services) binds `127.0.0.1`; set it to
  `"0.0.0.0"` to accept connections on every interface. See [Bind Address](#bind-address).
- Admin and metrics paths may be written with or without a leading slash — `"ping"` and `"/ping"` reach the same
  endpoint.
- A blank admin path disables that endpoint on both variants; it is never served at `/`.
- The Jetty admin and metrics servers send no `Server` header and no version on error pages. Their error pages
  (HTML, plain text or JSON, as the `Accept` header asks) show only the status code, its reason phrase and the
  request URI: no stack trace, exception class or message, cause, or servlet name.

## The Health Check Endpoint

The admin health check endpoint (`AdminConfig.healthCheckPath`) is served without authentication unless a filter
adds it, so on both variants
it reports a check that fails with an exception — one that throws, or returns a result built with
`Result.unhealthy(e)` or `ResultBuilder.unhealthy(e)` — as unhealthy with the message `check failed` and no `error`
object. Dropwizard's `HealthCheckServlet` would otherwise send the exception's class, message, every stack frame and
each cause. The check's own `details`, and its `duration` and `timestamp`, are kept. A healthy result, and one a
check reported unhealthy with its own message (`Result.unhealthy("disk 97% full")`), are sent as they are, and the
response is still a 500 while any check is unhealthy. The details can hold any value Jackson writes, and an `Optional`,
which is written as its value, or as `null` when empty. For a check that throws an `SQLException`, the entry changes
from

```json
"database": {
  "healthy": false,
  "message": "Access denied for user 'app'@'10.0.0.5' to jdbc:postgresql://db.internal:5432/prod",
  "error": {
    "type": "java.sql.SQLException",
    "message": "Access denied for user 'app'@'10.0.0.5' to jdbc:postgresql://db.internal:5432/prod",
    "stack": ["...", "org.eclipse.jetty.ee11.servlet.ServletHolder.handle(ServletHolder.java:754)", "..."],
    "cause": { "type": "java.io.IOException", "message": "...", "stack": ["..."] }
  },
  "duration": 3,
  "timestamp": "2026-12-05T00:22:25.504-08:00"
}
```

to

```json
"database": {
  "healthy": false,
  "message": "check failed",
  "duration": 3,
  "timestamp": "2026-12-05T00:22:25.504-08:00"
}
```

The exception goes to the server log instead, from the `com.pambrose.common.service.RedactingHealthCheckRegistry`
logger: at WARN with its stack trace when a check's failure first appears or changes (by the class and message of the
exception and its causes), at DEBUG while the same failure persists, and at INFO when the check is healthy again. So
polling the endpoint while a check keeps failing does not add a WARN line per request.

To serve Dropwizard's full output instead, for instance where only trusted clients can reach the admin port, register
`HealthCheckServlet` on `healthCheckRegistry` at the same path in the servlet block. That block runs after the
built-in servlets are added, and a servlet added at a path replaces the one already there, whether or not either path
has a leading slash:

```kotlin
import io.dropwizard.metrics.servlets.HealthCheckServlet

// GenericService (Jetty)
init {
  initServletService {
    addServlet("/healthcheck", HealthCheckServlet(healthCheckRegistry))   // your AdminConfig.healthCheckPath
  }
}

// GenericKtorService (Ktor)
init {
  initKtorServletService(
    servletInit = { addServlet("/healthcheck", HealthCheckServlet(healthCheckRegistry)) },
  )
}
```

`HealthCheckServlet` comes from Dropwizard's Jakarta servlets, which service-utils uses only as an `implementation`
dependency, so add `io.dropwizard.metrics:metrics-jakarta-servlets`, at the Dropwizard Metrics version service-utils
brings, to your own dependencies to compile this. Being Dropwizard's own servlet, it logs nothing about a failing
check; `all_services_healthy` still logs the services not running, as described above.

## License

Licensed under the Apache License, Version 2.0.
