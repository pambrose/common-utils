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
import com.pambrose.common.concurrent.GenericIdleService
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.prometheus.metrics.model.registry.PrometheusRegistry
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse

private const val EVERY_INTERFACE = "0.0.0.0"

private class AllowAllFilter : Filter {
  override fun doFilter(
    request: ServletRequest,
    response: ServletResponse,
    chain: FilterChain,
  ) = chain.doFilter(request, response)
}

// Each standalone server, built with the given host and filters. None of them is sent a request.
private val servers: List<Pair<String, (String?, List<Filter>) -> GenericIdleService>> =
  listOf(
    "ServletService" to { host, filters -> ServletService(0, ServletGroup(), host, filters) },
    "MetricsService" to { host, filters -> MetricsService(0, "metrics", host, PrometheusRegistry(), filters) },
    "KtorServletService" to
      { host, filters -> KtorServletService(0, HttpServletGroup(), host = host, filters = filters) },
  )

// Starts and stops a server for each of hosts, and returns the messages logged at WARN in the meantime.
private fun warningsWhileRunning(
  newService: (String?, List<Filter>) -> GenericIdleService,
  filters: List<Filter>,
  vararg hosts: String?,
): List<String> =
  capturingLogsOf(AbstractGenericService::class.java.packageName) { logs ->
    hosts.forEach { host -> newService(host, filters).whileRunning {} }
    logs().filter { it.level == Level.WARN }.map { it.formattedMessage }
  }

class BindAddressTests : StringSpec() {
  init {
    hostTests()
    wildcardWarningTests()
  }

  private fun hostTests() {
    "a server whose host is not set binds loopback, and any other host as given" {
      bindHost(null) shouldBe "127.0.0.1"
      bindHost(EVERY_INTERFACE) shouldBe EVERY_INTERFACE
      bindHost("10.0.0.5") shouldBe "10.0.0.5"
    }

    "the wildcard addresses of both IP versions are recognized in every spelling" {
      listOf(EVERY_INTERFACE, "::", "[::]", "0:0:0:0:0:0:0:0", "::0").forEach { host ->
        isWildcardAddress(host) shouldBe true
      }
    }

    // A host name is never resolved, so the check cannot block on DNS.
    "loopback, interface addresses and host names are not wildcards" {
      listOf("127.0.0.1", "::1", "[::1]", "10.0.0.5", "localhost", "metrics.example.invalid", "").forEach { host ->
        isWildcardAddress(host) shouldBe false
      }
    }
  }

  private fun wildcardWarningTests() {
    servers.forEach { (name, newService) ->
      "a $name logs a WARN when it binds every interface, and none for loopback or an unset host" {
        warningsWhileRunning(newService, [], LOOPBACK, null).shouldBeEmpty()

        val warnings = warningsWhileRunning(newService, [], EVERY_INTERFACE)
        warnings shouldHaveSize 1
        warnings.single().apply {
          this shouldContain "$name listens on every interface ($EVERY_INTERFACE, port "
          this shouldContain "without authenticating"
          this shouldContain "Set host to 127.0.0.1"
        }
      }

      "a $name that binds every interface behind filters says so in its WARN" {
        listOf(1 to "its 1 filter first", 2 to "its 2 filters first").forEach { (count, text) ->
          val warnings = warningsWhileRunning(newService, List(count) { AllowAllFilter() }, EVERY_INTERFACE)
          warnings shouldHaveSize 1
          warnings.single().apply {
            this shouldContain "$name listens on every interface ($EVERY_INTERFACE, port "
            this shouldContain text
            this shouldNotContain "without authenticating"
          }
        }
      }
    }
  }
}
