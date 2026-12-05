@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction", "SpreadOperator")

package com.pambrose.common.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class ZipkinConfigTests : StringSpec() {
  init {
    valueTests()
    collectorUrlTests()
    legacySignatureTests()
  }

  private fun valueTests() {
    "default-style values are correct" {
      val config = ZipkinConfig(
        enabled = false,
        hostname = "localhost",
        port = 9411,
        path = "api/v2/spans",
        serviceName = "",
      )
      config.enabled shouldBe false
      config.hostname shouldBe "localhost"
      config.port shouldBe 9411
      config.path shouldBe "api/v2/spans"
      config.serviceName shouldBe ""
      // Plain HTTP, as before the setting existed.
      config.scheme shouldBe "http"
    }

    "custom values are set correctly" {
      val config = ZipkinConfig(
        enabled = true,
        hostname = "zipkin.example.com",
        port = 8080,
        path = "custom/path",
        serviceName = "my-service",
        scheme = "https",
      )
      config.enabled shouldBe true
      config.hostname shouldBe "zipkin.example.com"
      config.port shouldBe 8080
      config.path shouldBe "custom/path"
      config.serviceName shouldBe "my-service"
      config.scheme shouldBe "https"
    }
  }

  private fun collectorUrlTests() {
    "the collector URL starts with the configured scheme" {
      val config = ZipkinConfig(true, "zipkin.example.com", 443, "/api/v2/spans", "svc")
      config.collectorUrl shouldBe "http://zipkin.example.com:443/api/v2/spans"
      config.copy(scheme = "https").collectorUrl shouldBe "https://zipkin.example.com:443/api/v2/spans"
      // Schemes are case-insensitive (RFC 3986), so any spelling of the two is accepted.
      config.copy(scheme = "HTTPS").collectorUrl shouldBe "https://zipkin.example.com:443/api/v2/spans"
    }

    "a scheme other than http or https is rejected with a message naming the setting" {
      listOf("ftp", "https://", "").forEach { scheme ->
        shouldThrow<IllegalArgumentException> {
          ZipkinConfig(true, "zipkin.example.com", 443, "api/v2/spans", "svc", scheme).collectorUrl
        }.message.orEmpty() shouldContain "ZipkinConfig.scheme"
      }
    }
  }

  private fun legacySignatureTests() {
    // Callers compiled against 5.x link against the constructor and copy that predate scheme, and against copy's
    // $default bridge.
    "the pre-scheme constructor and copy signatures still link and keep the scheme" {
      val type = ZipkinConfig::class.java
      val string = String::class.java
      val oldParams = arrayOf(Boolean::class.javaPrimitiveType, string, Int::class.javaPrimitiveType, string, string)
      val base = ZipkinConfig(true, "zipkin", 9411, "api/v2/spans", "svc")

      type.getConstructor(*oldParams).newInstance(true, "zipkin", 9411, "api/v2/spans", "svc") shouldBe base

      val secure = base.copy(scheme = "https")
      type.getMethod("copy", *oldParams).invoke(secure, true, "other", 9411, "api/v2/spans", "svc") shouldBe
        secure.copy(hostname = "other")

      // Every mask bit but hostname's (bit 1) takes the receiver's value.
      type.getMethod($$"copy$default", type, *oldParams, Int::class.javaPrimitiveType, Any::class.java)
        .invoke(null, secure, false, "other", 0, null, null, 0b1_1101, null) shouldBe secure.copy(hostname = "other")
    }
  }
}
