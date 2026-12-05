@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction", "SpreadOperator")

package com.pambrose.common.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse

private class NoOpFilter : Filter {
  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) = chain.doFilter(request, response)
}

class MetricsConfigTests : StringSpec() {
  init {
    defaultValueTests()
    customValueTests()
  }

  private fun defaultValueTests() {
    "default-style values are correct" {
      val config = MetricsConfig(
        enabled = false,
        port = 8082,
        path = "metrics",
        standardExportsEnabled = false,
        memoryPoolsExportsEnabled = false,
        garbageCollectorExportsEnabled = false,
        threadExportsEnabled = false,
        classLoadingExportsEnabled = false,
        versionInfoExportsEnabled = false,
      )
      config.enabled shouldBe false
      config.port shouldBe 8082
      config.path shouldBe "metrics"
      config.standardExportsEnabled shouldBe false
      config.memoryPoolsExportsEnabled shouldBe false
      config.garbageCollectorExportsEnabled shouldBe false
      config.threadExportsEnabled shouldBe false
      config.classLoadingExportsEnabled shouldBe false
      config.versionInfoExportsEnabled shouldBe false
      // No host, which the metrics server binds as 127.0.0.1.
      config.host shouldBe null
      // The metric sets added after the first six stay off unless asked for, as before the settings existed.
      config.bufferPoolExportsEnabled shouldBe false
      config.compilationExportsEnabled shouldBe false
      config.nativeMemoryExportsEnabled shouldBe false
      config.filters.shouldBeEmpty()
    }
  }

  private fun customValueTests() {
    "custom values are set correctly" {
      val filter = NoOpFilter()
      val config = MetricsConfig(
        enabled = true,
        port = 9090,
        path = "/custom-metrics",
        standardExportsEnabled = true,
        memoryPoolsExportsEnabled = true,
        garbageCollectorExportsEnabled = true,
        threadExportsEnabled = true,
        classLoadingExportsEnabled = true,
        versionInfoExportsEnabled = true,
        host = "127.0.0.1",
        bufferPoolExportsEnabled = true,
        compilationExportsEnabled = true,
        nativeMemoryExportsEnabled = true,
        filters = [filter],
      )
      config.filters shouldBe [filter]
      config.host shouldBe "127.0.0.1"
      config.enabled shouldBe true
      config.port shouldBe 9090
      config.path shouldBe "/custom-metrics"
      config.standardExportsEnabled shouldBe true
      config.memoryPoolsExportsEnabled shouldBe true
      config.garbageCollectorExportsEnabled shouldBe true
      config.threadExportsEnabled shouldBe true
      config.classLoadingExportsEnabled shouldBe true
      config.versionInfoExportsEnabled shouldBe true
      config.bufferPoolExportsEnabled shouldBe true
      config.compilationExportsEnabled shouldBe true
      config.nativeMemoryExportsEnabled shouldBe true
    }
  }
}
