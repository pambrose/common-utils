package smoke

import com.codahale.metrics.health.HealthCheck.Result
import com.google.common.util.concurrent.Service
import com.pambrose.common.concurrent.Atomic
import com.pambrose.common.concurrent.BooleanMonitor
import com.pambrose.common.concurrent.ConditionalValue
import com.pambrose.common.dsl.GrpcDsl
import com.pambrose.common.dsl.JettyDsl
import com.pambrose.common.dsl.JettyDsl.servletContextHandler
import com.pambrose.common.dsl.KtorDsl
import com.pambrose.common.dsl.MetricsDsl
import com.pambrose.common.dsl.ZipkinDsl
import com.pambrose.common.dsl.blockingGet
import com.pambrose.common.email.EmailUtils.email
import com.pambrose.common.email.ResendService
import com.pambrose.common.exposed.KotlinSqlLogger
import com.pambrose.common.exposed.dateTimeExpr
import com.pambrose.common.exposed.readonlyTx
import com.pambrose.common.features.HerokuHttpsRedirect
import com.pambrose.common.json.parseJson
import com.pambrose.common.metrics.SystemMetrics
import com.pambrose.common.recaptcha.RecaptchaService
import com.pambrose.common.redis.RedisUtils
import com.pambrose.common.script.AbstractExprEvaluator
import com.pambrose.common.script.JavaScript
import com.pambrose.common.script.KotlinExprEvaluator
import com.pambrose.common.script.PythonExprEvaluator
import com.pambrose.common.service.AdminConfig
import com.pambrose.common.service.GenericKtorService
import com.pambrose.common.service.GenericService
import com.pambrose.common.service.MetricsConfig
import com.pambrose.common.service.ZipkinConfig
import com.pambrose.common.servlet.VersionServlet
import com.pambrose.common.util.MiscFuncs
import com.pambrose.common.util.Version.Companion.versionDesc
import com.pambrose.common.util.toDoubleQuoted
import com.pambrose.common.utils.TlsContext.Companion.PLAINTEXT_CONTEXT
import com.resend.Resend
import com.resend.services.emails.model.CreateEmailOptions
import com.sun.net.httpserver.HttpServer
import io.grpc.ConnectivityState
import io.grpc.ManagedChannel
import io.grpc.Server
import io.ktor.client.statement.bodyAsText
import io.netty.handler.ssl.OpenSsl
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.html.h1
import kotlinx.serialization.SerializationException
import org.eclipse.jetty.ee11.servlet.ServletHolder
import org.eclipse.jetty.server.ServerConnector
import org.jetbrains.exposed.v1.jdbc.Database
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.script.ScriptException
import kotlin.system.exitProcess

private const val LOOPBACK = "127.0.0.1"

/**
 * Calls something in the module named by the argument that needs the libraries the module brings at run time, on the
 * classpath a consumer of that module alone gets (see build.gradle.kts), so a dependency that the module's published
 * metadata leaves out fails here instead of in a user's build. Loading a class would not do: the JVM links a class's
 * dependencies only when the code that uses them runs. Nothing here leaves the loopback interface.
 *
 * Each module has an object of its own, because the other modules' classes are missing while one runs, and the JVM
 * needs the types in the signatures of every method of the main class.
 */
fun main(args: Array<String>) {
  val module = args.single()
  val failure = runCatching { runSmoke(module) }.exceptionOrNull()
  failure?.printStackTrace() ?: println("$module works")
  // Some libraries leave non-daemon threads behind, and so does a server that a failure kept from stopping.
  exitProcess(if (failure == null) 0 else 1)
}

private fun runSmoke(module: String) {
  val smoke =
    when (module) {
      "core-utils" -> CoreUtilsSmoke
      "dropwizard-utils" -> DropwizardUtilsSmoke
      "email-utils" -> EmailUtilsSmoke
      "exposed-utils" -> ExposedUtilsSmoke
      "grpc-utils" -> GrpcUtilsSmoke
      "guava-utils" -> GuavaUtilsSmoke
      "jetty-utils" -> JettyUtilsSmoke
      "json-utils" -> JsonUtilsSmoke
      "ktor-client-utils" -> KtorClientUtilsSmoke
      "ktor-server-utils" -> KtorServerUtilsSmoke
      "prometheus-utils" -> PrometheusUtilsSmoke
      "recaptcha-utils" -> RecaptchaUtilsSmoke
      "redis-utils" -> RedisUtilsSmoke
      "script-utils-common" -> ScriptUtilsCommonSmoke
      "script-utils-java" -> ScriptUtilsJavaSmoke
      "script-utils-kotlin" -> ScriptUtilsKotlinSmoke
      "script-utils-python" -> ScriptUtilsPythonSmoke
      "service-utils" -> ServiceUtilsSmoke
      "zipkin-utils" -> ZipkinUtilsSmoke
      else -> error("No smoke test for $module: add one to ModuleSmoke.kt")
    }
  // SLF4JServiceProvider is new in SLF4J 2. An older one finds no current logging provider and discards every line, the
  // application's own included, whether the module logs or only brings a library that does.
  val logs = isPresent("io.github.oshai.kotlinlogging.KotlinLogging") || isPresent("org.slf4j.LoggerFactory")
  check(!logs || isPresent("org.slf4j.spi.SLF4JServiceProvider")) {
    "$module brings a logging library without SLF4J 2, so its users lose what they log"
  }
  smoke.run()
}

private fun isPresent(className: String) =
  runCatching { Class.forName(className, false, ModuleSmoke::class.java.classLoader) }.isSuccess

private interface ModuleSmoke {
  fun run()
}

private object CoreUtilsSmoke : ModuleSmoke {
  override fun run() {
    check(MiscFuncs.waitForPortAvailable(port = 0, maxAttempts = 1))
    check(Atomic(1).value == 1)
    // Needs kotlin-reflect, kotlinx-datetime and kotlinx-serialization-json.
    check("Unknown" in CoreUtilsSmoke::class.versionDesc(asJson = true))
  }
}

private object DropwizardUtilsSmoke : ModuleSmoke {
  override fun run() = check(MetricsDsl.healthCheck { Result.healthy() }.execute().isHealthy)
}

private object GuavaUtilsSmoke : ModuleSmoke {
  override fun run() {
    check(BooleanMonitor.debug { "logged" }() && BooleanMonitor(true).get())
    check(ConditionalValue(1).get() == 1)
  }
}

private object JsonUtilsSmoke : ModuleSmoke {
  override fun run() = check(runCatching { "{".parseJson(verbose = true) }.exceptionOrNull() is SerializationException)
}

private object KtorServerUtilsSmoke : ModuleSmoke {
  override fun run() {
    val redirect = HerokuHttpsRedirect(HerokuHttpsRedirect.Configuration().apply { host = "example.com" })
    check(redirect.host == "example.com")
  }
}

// Nothing listens on port 1, so the client's connection fails, and is logged.
private object RedisUtilsSmoke : ModuleSmoke {
  override fun run() = RedisUtils.withRedis("redis://$LOOPBACK:1") { check(it == null) }
}

private object ScriptUtilsCommonSmoke : ModuleSmoke {
  override fun run() {
    val failure = runCatching { object : AbstractExprEvaluator("none") {} }.exceptionOrNull()
    check(failure is ScriptException) { "Expected a ScriptException, not $failure" }
    // From core-utils, its one dependency.
    check("none".toDoubleQuoted() == "\"none\"")
  }
}

private object ScriptUtilsJavaSmoke : ModuleSmoke {
  override fun run() =
    JavaScript().use { check(it.eval("1 + 1") == 2) }
}

private object ScriptUtilsKotlinSmoke : ModuleSmoke {
  override fun run() = KotlinExprEvaluator().use { check(it.compute("1 + 1") == 2) }
}

private object ScriptUtilsPythonSmoke : ModuleSmoke {
  override fun run() = PythonExprEvaluator().use { check(it.eval("1 + 1 == 2")) }
}

private object ZipkinUtilsSmoke : ModuleSmoke {
  override fun run() =
    ZipkinDsl.tracing { localServiceName("smoke") }.use { it.tracer().newTrace().start().finish() }
}

private fun httpGet(
  port: Int,
  path: String,
): String = URI("http://$LOOPBACK:$port$path").toURL().readText()

// Runs block with the port of a loopback server that answers every request with body, as JSON.
private fun <T> withJsonServer(
  body: String,
  block: (port: Int) -> T,
): T {
  val server = HttpServer.create(InetSocketAddress(InetAddress.getByName(LOOPBACK), 0), 0)
  server.createContext("/") { exchange ->
    exchange.use {
      it.requestBody.readAllBytes()
      it.responseHeaders.add("Content-Type", "application/json")
      it.sendResponseHeaders(200, body.length.toLong())
      it.responseBody.write(body.toByteArray())
    }
  }
  server.start()
  return try {
    block(server.address.port)
  } finally {
    server.stop(0)
  }
}

// ResendService has no setting for the address it sends to, so the request goes through the SDK it wraps.
private object EmailUtilsSmoke : ModuleSmoke {
  override fun run() {
    ResendService("api-key")
    val request =
      CreateEmailOptions
        .builder()
        .from("from@example.com")
        .to("to@example.com")
        .subject("Smoke")
        .html(email { h1 { +"Smoke" } })
        .build()
    withJsonServer("""{"id":"id-1"}""") { port ->
      val resend = Resend.builder().apiKey("api-key").baseUrl("http://$LOOPBACK:$port").build()
      check(resend.emails().send(request).id == "id-1")
    }
  }
}

private object ExposedUtilsSmoke : ModuleSmoke {
  override fun run() {
    KotlinSqlLogger()
    // Needs exposed-jodatime.
    dateTimeExpr("CURRENT_TIMESTAMP")
    val db = Database.connect("jdbc:h2:mem:smoke", driver = "org.h2.Driver")
    check(readonlyTx(db) { exec("SELECT 2") { rs -> rs.next() && rs.getInt(1) == 2 } } == true)
  }
}

// OpenSSL loads only if the published metadata names tcnative's per-platform jars.
private object GrpcUtilsSmoke : ModuleSmoke {
  override fun run() {
    OpenSsl.ensureAvailability()
    GrpcDsl.streamObserver<String> { onNext { } }.onNext("smoke")
    val nettyServer = GrpcDsl.server(port = 0, bindAddress = LOOPBACK) {}.start()
    checkConnects(
      nettyServer,
      GrpcDsl.channel(hostName = LOOPBACK, port = nettyServer.port, tlsContext = PLAINTEXT_CONTEXT) {},
    )
    checkConnects(
      GrpcDsl.server(inProcessServerName = "smoke") {}.start(),
      GrpcDsl.channel(inProcessServerName = "smoke") {},
    )
  }

  private fun checkConnects(
    server: Server,
    channel: ManagedChannel,
  ) {
    val ready = CountDownLatch(1)

    fun watch() {
      val state = channel.getState(true)
      if (state == ConnectivityState.READY) ready.countDown() else channel.notifyWhenStateChanged(state, ::watch)
    }
    watch()
    check(ready.await(20, TimeUnit.SECONDS)) { "The channel did not connect" }
    channel.shutdownNow()
    server.shutdownNow()
  }
}

private object JettyUtilsSmoke : ModuleSmoke {
  override fun run() {
    val server =
      JettyDsl.server(0, LOOPBACK) {
        handler = servletContextHandler { addServlet(ServletHolder(VersionServlet("1.0")), "/version") }
      }
    server.start()
    check("1.0" in httpGet((server.connectors.single() as ServerConnector).localPort, "/version"))
    server.stop()
  }
}

private object KtorClientUtilsSmoke : ModuleSmoke {
  override fun run() =
    withJsonServer("{}") { port ->
      check(KtorDsl.blockingGet("http://$LOOPBACK:$port/") { it.bodyAsText() } == "{}")
    }
}

private object PrometheusUtilsSmoke : ModuleSmoke {
  override fun run() {
    val registry = PrometheusRegistry()
    SystemMetrics.initialize(
      enableStandardExports = true,
      enableMemoryPoolsExports = true,
      enableGarbageCollectorExports = true,
      enableThreadExports = true,
      enableClassLoadingExports = true,
      enableVersionInfoExports = true,
      registry = registry,
    )
    check(registry.scrape().size() > 0)
  }
}

// Verifying a token calls Google, so this only builds the client that would, through the module's internal factory.
private object RecaptchaUtilsSmoke : ModuleSmoke {
  override fun run() {
    val getter = RecaptchaService::class.java.methods.single { it.name.startsWith("getClientFactory") }
    val factory = getter.invoke(RecaptchaService) as Function0<*>
    (factory() as AutoCloseable).close()
  }
}

private class JettySmokeService(
  zipkin: ZipkinConfig,
) : GenericService<String>("", ServiceUtilsSmoke.admin, ServiceUtilsSmoke.metrics, zipkin) {
  private val stop = CountDownLatch(1)

  override val registersShutDownHook get() = false

  init {
    initServletService()
  }

  override fun run() = stop.await()

  override fun triggerShutdown() = stop.countDown()
}

private class KtorSmokeService(
  zipkin: ZipkinConfig,
) : GenericKtorService<String>("", ServiceUtilsSmoke.admin, ServiceUtilsSmoke.metrics, zipkin) {
  private val stop = CountDownLatch(1)

  override val registersShutDownHook get() = false

  init {
    initKtorServletService()
  }

  override fun run() = stop.await()

  override fun triggerShutdown() = stop.countDown()
}

private object ServiceUtilsSmoke : ModuleSmoke {
  val admin = AdminConfig(true, 0, "ping", "version", "healthcheck", "threaddump", LOOPBACK)
  val metrics = MetricsConfig(true, 0, "metrics", true, true, true, true, true, true, LOOPBACK)

  override fun run() =
    withJsonServer("{}") { port ->
      val zipkin = ZipkinConfig(true, LOOPBACK, port, "api/v2/spans", "smoke")
      JettySmokeService(zipkin).use { service ->
        service.startSync()
        checkHealth(service.servletService)
      }
      KtorSmokeService(zipkin).use { service ->
        service.startSync()
        checkHealth(service.servletService)
      }
    }

  // The port the OS chose is internal to service-utils.
  private fun checkHealth(server: Service) {
    val port = server.javaClass.methods.single { it.name.startsWith("getBoundPort") }.invoke(server) as Int
    check("thread_deadlock" in httpGet(port, "/healthcheck"))
  }
}
