@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction", "SpreadOperator")

package com.pambrose.common.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse

private class PassThroughFilter : Filter {
  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) = chain.doFilter(request, response)
}

class AdminConfigTests : StringSpec() {
  init {
    valueTests()
    copyTests()
    legacySignatureTests()
  }

  private fun valueTests() {
    "default-style values are correct" {
      val config = AdminConfig(
        enabled = false,
        port = 8081,
        pingPath = "ping",
        versionPath = "version",
        healthCheckPath = "healthcheck",
        threadDumpPath = "threaddump",
      )
      config.enabled shouldBe false
      config.port shouldBe 8081
      config.pingPath shouldBe "ping"
      config.versionPath shouldBe "version"
      config.healthCheckPath shouldBe "healthcheck"
      config.threadDumpPath shouldBe "threaddump"
      // No host, which the admin server binds as 127.0.0.1, and no filters.
      config.host shouldBe null
      config.filters.shouldBeEmpty()
    }

    "custom values are set correctly" {
      val filter = PassThroughFilter()
      val config = AdminConfig(
        enabled = true,
        port = 9090,
        pingPath = "/custom-ping",
        versionPath = "/custom-version",
        healthCheckPath = "/custom-health",
        threadDumpPath = "/custom-threads",
        host = "127.0.0.1",
        filters = [filter],
      )
      config.host shouldBe "127.0.0.1"
      config.enabled shouldBe true
      config.port shouldBe 9090
      config.pingPath shouldBe "/custom-ping"
      config.versionPath shouldBe "/custom-version"
      config.healthCheckPath shouldBe "/custom-health"
      config.threadDumpPath shouldBe "/custom-threads"
      config.filters shouldBe [filter]
    }
  }

  private fun copyTests() {
    "copy creates independent instance" {
      val original = AdminConfig(
        enabled = true,
        port = 8080,
        pingPath = "ping",
        versionPath = "version",
        healthCheckPath = "healthcheck",
        threadDumpPath = "threaddump",
      )
      val copied = original.copy(enabled = false, port = 9090)

      copied.enabled shouldBe false
      copied.port shouldBe 9090
      copied.pingPath shouldBe "ping"
      copied.versionPath shouldBe "version"
      copied.healthCheckPath shouldBe "healthcheck"
      copied.threadDumpPath shouldBe "threaddump"

      original.enabled shouldBe true
      original.port shouldBe 8080
      copied shouldNotBe original
    }
  }

  private fun legacySignatureTests() {
    // Callers compiled against 5.x link against the constructor and copy that predate filters, and against their
    // $default bridges.
    "the pre-filters constructor and copy signatures still link and keep the filters" {
      val type = AdminConfig::class.java
      val string = String::class.java
      val oldParams =
        arrayOf(Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, string, string, string, string, string)
      val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
      val base = AdminConfig(true, 8080, "ping", "version", "healthcheck", "threaddump", "127.0.0.1")

      type.getConstructor(
        *oldParams,
      ).newInstance(true, 8080, "ping", "version", "healthcheck", "threaddump", "127.0.0.1")
        .shouldBe(base)

      // Mask bit 6 defaults host.
      type.getConstructor(*oldParams, Int::class.javaPrimitiveType, marker)
        .newInstance(true, 8080, "ping", "version", "healthcheck", "threaddump", "ignored", 1 shl 6, null) shouldBe
        base.copy(host = null)

      val filtered = base.copy(filters = [PassThroughFilter()])
      type.getMethod("copy", *oldParams)
        .invoke(filtered, true, 1234, "ping", "version", "healthcheck", "threaddump", "127.0.0.1") shouldBe
        filtered.copy(port = 1234)

      // Every mask bit but port's (bit 1) takes the receiver's value.
      type.getMethod($$"copy$default", type, *oldParams, Int::class.javaPrimitiveType, Any::class.java)
        .invoke(null, filtered, false, 1234, null, null, null, null, null, 0b111_1101, null) shouldBe
        filtered.copy(port = 1234)
    }
  }
}
