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

package com.pambrose.common.features

import com.pambrose.common.statusCode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.forwardedheaders.ForwardedHeaders
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.testing.testApplication

private const val EVIL_HOST = "evil.example"

// SA-007: with host unset, the redirect goes to call.request.origin.serverHost, which Ktor's XForwardedHeaders and
// ForwardedHeaders plugins take from the client's X-Forwarded-Host and Forwarded headers. allowedHosts limits it.
class HerokuHttpsRedirectAllowedHostsTests : StringSpec() {
  // GET /login?next=1 as Heroku's router forwards a plain-HTTP request for [hostHeader], plus [headers].
  private suspend fun HttpClient.forwardedGet(
    hostHeader: String = PINNED_HOST,
    headers: HttpRequestBuilder.() -> Unit = {},
  ): HttpResponse =
    get("/login?next=1") {
      header(HttpHeaders.Host, hostHeader)
      header(HttpHeaders.XForwardedProto, "http")
      headers()
    }

  private fun HttpResponse.shouldRedirectTo(location: String) {
    status shouldBe HttpStatusCode.MovedPermanently
    headers[HttpHeaders.Location] shouldBe location
  }

  private fun HttpResponse.shouldBeRefused() {
    status shouldBe HttpStatusCode.BadRequest
    headers[HttpHeaders.Location] shouldBe null
  }

  init {
    forwardedHostTests()
    allowedHostsTests()
    allowedHostsMatchingTests()
    allowedHostsConfigurationTests()
  }

  private fun forwardedHostTests() {
    // The audit's reproduction, which stays the default: allowedHosts is empty unless set.
    "without host or allowedHosts, the redirect follows X-Forwarded-Host when XForwardedHeaders is installed" {
      testApplication {
        install(XForwardedHeaders)
        helloApp().forwardedGet { header(HttpHeaders.XForwardedHost, EVIL_HOST) }
          .shouldRedirectTo("https://$EVIL_HOST/login?next=1")
      }
    }

    "without host or allowedHosts, the redirect follows Forwarded host= when ForwardedHeaders is installed" {
      testApplication {
        install(ForwardedHeaders)
        helloApp().forwardedGet { header(HttpHeaders.Forwarded, "host=$EVIL_HOST") }
          .shouldRedirectTo("https://$EVIL_HOST/login?next=1")
      }
    }

    "without the forwarded-header plugins, X-Forwarded-Host and Forwarded do not change the redirect host" {
      testApplication {
        helloApp().forwardedGet {
          header(HttpHeaders.XForwardedHost, EVIL_HOST)
          header(HttpHeaders.Forwarded, "host=$EVIL_HOST")
        }.shouldRedirectTo("https://$PINNED_HOST/login?next=1")
      }
    }

    "a configured host is not changed by X-Forwarded-Host" {
      testApplication {
        install(XForwardedHeaders)
        helloApp { host = PINNED_HOST }.forwardedGet(hostHeader = "other.example") {
          header(HttpHeaders.XForwardedHost, EVIL_HOST)
        }.shouldRedirectTo("https://$PINNED_HOST/login?next=1")
      }
    }
  }

  private fun allowedHostsTests() {
    "with allowedHosts, a host from X-Forwarded-Host that is not listed gets 400" {
      testApplication {
        install(XForwardedHeaders)
        helloApp { allowedHosts = [PINNED_HOST] }
          .forwardedGet { header(HttpHeaders.XForwardedHost, EVIL_HOST) }
          .shouldBeRefused()
      }
    }

    "with allowedHosts, a host from Forwarded that is not listed gets 400" {
      testApplication {
        install(ForwardedHeaders)
        helloApp { allowedHosts = [PINNED_HOST] }
          .forwardedGet { header(HttpHeaders.Forwarded, "host=$EVIL_HOST") }
          .shouldBeRefused()
      }
    }

    "with allowedHosts, a Host header that is not listed gets 400" {
      testApplication {
        helloApp { allowedHosts = [PINNED_HOST, "www.myapp.example"] }.apply {
          forwardedGet(hostHeader = EVIL_HOST).shouldBeRefused()
          forwardedGet(hostHeader = "sub.$PINNED_HOST").shouldBeRefused()
          forwardedGet(hostHeader = "myapp.example").shouldBeRefused()
        }
      }
    }

    "with allowedHosts, each listed host is redirected to, whether from Host or X-Forwarded-Host" {
      testApplication {
        install(XForwardedHeaders)
        helloApp { allowedHosts = [PINNED_HOST, "www.myapp.example"] }.apply {
          forwardedGet().shouldRedirectTo("https://$PINNED_HOST/login?next=1")
          forwardedGet(hostHeader = "www.myapp.example").shouldRedirectTo("https://www.myapp.example/login?next=1")
          forwardedGet(hostHeader = EVIL_HOST) { header(HttpHeaders.XForwardedHost, "www.myapp.example") }
            .shouldRedirectTo("https://www.myapp.example/login?next=1")
        }
      }
    }
  }

  private fun allowedHostsMatchingTests() {
    "allowedHosts compares hosts case-insensitively, ignoring a trailing dot, and keeps the request's host" {
      testApplication {
        helloApp { allowedHosts = ["MyApp.HerokuApp.com.", "www.myapp.example"] }.apply {
          forwardedGet().shouldRedirectTo("https://$PINNED_HOST/login?next=1")
          forwardedGet(hostHeader = "$PINNED_HOST.").shouldRedirectTo("https://$PINNED_HOST./login?next=1")
          forwardedGet(hostHeader = "WWW.MyApp.Example.").shouldRedirectTo("https://WWW.MyApp.Example./login?next=1")
        }
      }
    }

    "allowedHosts may list IP literals, which match the request's host without its port" {
      rawRedirect("/hello", hostHeader = "[::1]:8080") { allowedHosts = ["[::1]"] }.location shouldBe
        "https://[::1]/hello"
      rawRedirect("/hello", hostHeader = "127.0.0.1:8080") { allowedHosts = ["127.0.0.1"] }.location shouldBe
        "https://127.0.0.1/hello"
      rawRedirect("/hello", hostHeader = "127.0.0.1:8080") { allowedHosts = ["localhost"] }.apply {
        statusCode shouldBe HttpStatusCode.BadRequest.value
        location shouldBe null
      }
    }

    "a request host that is not a host name or IP literal still gets 400 with allowedHosts set" {
      rawRedirect("/hello", hostHeader = "evil com") { allowedHosts = [PINNED_HOST] }.statusCode shouldBe
        HttpStatusCode.BadRequest.value
    }
  }

  private fun allowedHostsConfigurationTests() {
    "allowedHosts is ignored when host is set" {
      testApplication {
        helloApp {
          host = PINNED_HOST
          allowedHosts = ["www.myapp.example"]
        }.apply {
          forwardedGet(hostHeader = "www.myapp.example").shouldRedirectTo("https://$PINNED_HOST/login?next=1")
          forwardedGet(hostHeader = EVIL_HOST).shouldRedirectTo("https://$PINNED_HOST/login?next=1")
        }
      }
    }

    "allowedHosts defaults to empty and is kept as configured" {
      HerokuHttpsRedirect(HerokuHttpsRedirect.Configuration()).allowedHosts.shouldBeEmpty()
      val configured = ["MyApp.HerokuApp.com.", "www.myapp.example", "[2001:db8::1]", "127.0.0.1"]
      HerokuHttpsRedirect(HerokuHttpsRedirect.Configuration().apply { allowedHosts = configured })
        .allowedHosts shouldBe configured
    }

    // A port, scheme or path could never equal a request's host, so the entry would refuse every redirect.
    "an allowedHosts entry that is not a host name or IP literal fails when the plugin is created" {
      listOf("myapp.example.com:8443", "https://myapp.example.com", "evil.com/x", "*.example.com", "::1", "", " ")
        .forEach { entry ->
          withClue("allowedHosts = [<$entry>]") {
            shouldThrow<IllegalArgumentException> {
              HerokuHttpsRedirect(HerokuHttpsRedirect.Configuration().apply { allowedHosts = [PINNED_HOST, entry] })
            }
          }
        }
    }
  }
}
