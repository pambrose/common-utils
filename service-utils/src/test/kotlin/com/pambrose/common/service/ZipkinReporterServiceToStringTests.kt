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
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.slf4j.LoggerFactory
import zipkin2.reporter.BytesMessageSender
import zipkin2.reporter.Encoding
import kotlin.time.Duration.Companion.seconds

private const val PLACEHOLDER = "ZipkinReporterService{url=<unparseable URL>}"

// A reporter over a sender that sends nothing, so that any string can be passed as the URL.
private fun reporterFor(url: String) =
  ZipkinReporterService(
    url,
    "to-string",
    mockk<BytesMessageSender>(relaxed = true) {
      every { encoding() } returns Encoding.JSON
      every { messageMaxBytes() } returns 500_000
    },
  )

/**
 * A collector that needs a key takes it in the URL, usually in the query string, and two things showed the whole URL:
 * the service's toString, which every start and stop logs at INFO, and the name of the thread that sends the spans.
 */
class ZipkinReporterServiceToStringTests : StringSpec() {
  init {
    redactionTests()
    unparseableUrlTests()
    logLineTests()
    threadNameTests()
  }

  private fun redactionTests() {
    "toString leaves out the collector url's user info, query and fragment" {
      reporterFor(
        "http://admin:hunter2@collector.example.com:9411/api/v2/spans?Api-Key=SECRET-KEY&Data-Format=zipkin#f",
      )
        .toString() shouldBe "ZipkinReporterService{url=http://collector.example.com:9411/api/v2/spans}"
      reporterFor("https://collector.example.com/trace/v1?Api-Key=SECRET-KEY").toString() shouldBe
        "ZipkinReporterService{url=https://collector.example.com/trace/v1}"
    }

    "toString shows a url with nothing to leave out as it is" {
      listOf(
        "http://localhost:9411/api/v2/spans",
        "https://collector.example.com/api/v2/spans",
        "http://127.0.0.1:9/trace/v1",
        "http://[::1]:9411/api/v2/spans",
        "http://collector.example.com",
      ).forEach { url -> reporterFor(url).toString() shouldBe "ZipkinReporterService{url=$url}" }
    }

    // java.net.URI does not take an underscore in a host name, which a Docker Compose service name may have.
    "toString still shows a host name that java.net.URI cannot parse as one" {
      reporterFor("http://admin:hunter2@zipkin_collector:9411/api/v2/spans?key=SECRET-KEY").toString() shouldBe
        "ZipkinReporterService{url=http://zipkin_collector:9411/api/v2/spans}"
    }

    "toString escapes a path character that is not ASCII" {
      reporterFor("http://collector.example.com/sp${Char(0x202E)}ans").toString() shouldBe
        "ZipkinReporterService{url=http://collector.example.com/sp%E2%80%AEans}"
    }
  }

  private fun unparseableUrlTests() {
    "toString never throws, and shows a placeholder that quotes nothing for a url it cannot parse" {
      listOf(
        "http://exa mple.com/?key=SECRET-KEY",
        "http://[::1/?key=SECRET-KEY",
        "not a url SECRET-KEY",
        "",
        // No scheme, or no host, so there is no collector to name.
        "collector.example.com/spans?key=SECRET-KEY",
        "//collector.example.com/spans?key=SECRET-KEY",
        "http:SECRET-KEY",
        "http:///spans?key=SECRET-KEY",
        "file:/SECRET-KEY",
      ).forEach { url -> reporterFor(url).toString() shouldBe PLACEHOLDER }
    }
  }

  private fun logLineTests() {
    "the running and terminated log lines leave out the query" {
      val appender = ListAppender<ILoggingEvent>().apply { start() }
      val logger = LoggerFactory.getLogger(ZipkinReporterService::class.java.packageName) as Logger
      val savedLevel = logger.level
      logger.level = Level.INFO
      logger.addAppender(appender)
      try {
        ZipkinReporterService("http://127.0.0.1:9/trace/v1?Api-Key=SECRET-KEY&Data-Format=zipkin").apply {
          startSync()
          stopSync()
        }
        eventually(5.seconds) {
          val messages = synchronized(appender) { appender.list.filter { it.level == Level.INFO } }
            .map { it.formattedMessage }
          messages shouldContain "Running ZipkinReporterService{url=http://127.0.0.1:9/trace/v1}"
          messages shouldContain "Terminated ZipkinReporterService{url=http://127.0.0.1:9/trace/v1}"
          messages.forEach { it shouldNotContain "SECRET-KEY" }
        }
      } finally {
        logger.detachAppender(appender)
        logger.level = savedLevel
      }
    }
  }

  // The admin server's /threaddump, and any log line that has the thread's name, shows it.
  private fun threadNameTests() {
    "the thread that sends the spans is named after the url without its query" {
      ZipkinReporterService("http://127.0.0.1:9/thread-name/v1?Api-Key=SECRET-KEY").apply {
        startSync()
        try {
          newTracing().use { it.tracer().nextSpan().start().finish() }
          val names = Thread.getAllStackTraces().keys.map { it.name }
          names.filter { "/thread-name/v1" in it } shouldBe ["AsyncReporter{http://127.0.0.1:9/thread-name/v1}"]
        } finally {
          stopSync()
        }
      }
    }
  }
}
