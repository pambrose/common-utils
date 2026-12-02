package smoke

import com.pambrose.common.concurrent.BooleanMonitor
import com.pambrose.common.dsl.GrpcDsl
import com.pambrose.common.dsl.JettyDsl
import com.pambrose.common.dsl.MetricsDsl
import com.pambrose.common.dsl.PrometheusDsl
import com.pambrose.common.dsl.ZipkinDsl
import com.pambrose.common.email.Email
import com.pambrose.common.exposed.CustomExpr
import com.pambrose.common.features.HerokuHttpsRedirect
import com.pambrose.common.recaptcha.RecaptchaService
import com.pambrose.common.redis.RedisUtils
import com.pambrose.common.script.AbstractEngine
import com.pambrose.common.script.JavaScript
import com.pambrose.common.script.KotlinExprEvaluator
import com.pambrose.common.script.PythonScript
import com.pambrose.common.service.AbstractGenericService

// A public class from each JVM module. Loading one also loads its supertypes, so a dependency that a module's
// published runtime scope leaves out fails here instead of in a user's build.
private val jvmModuleClasses: List<Class<*>> =
  listOf(
    MetricsDsl::class.java, // dropwizard-utils
    Email::class.java, // email-utils
    CustomExpr::class.java, // exposed-utils
    GrpcDsl::class.java, // grpc-utils
    BooleanMonitor::class.java, // guava-utils
    JettyDsl::class.java, // jetty-utils
    HerokuHttpsRedirect::class.java, // ktor-server-utils
    PrometheusDsl::class.java, // prometheus-utils
    RecaptchaService::class.java, // recaptcha-utils
    RedisUtils::class.java, // redis-utils
    AbstractEngine::class.java, // script-utils-common
    JavaScript::class.java, // script-utils-java
    KotlinExprEvaluator::class.java, // script-utils-kotlin
    PythonScript::class.java, // script-utils-python
    AbstractGenericService::class.java, // service-utils
    ZipkinDsl::class.java, // zipkin-utils
  )

fun main() {
  println("common: ${commonSmoke()}")
  jvmModuleClasses.forEach { println("loaded ${it.name}") }
}
