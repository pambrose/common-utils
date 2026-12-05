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

package com.pambrose.common.dsl

import com.pambrose.common.utils.TlsContext
import com.pambrose.common.utils.TlsContext.Companion.PLAINTEXT_CONTEXT
import com.pambrose.common.utils.TlsUtils
import com.pambrose.common.utils.tlsResourcePath
import io.grpc.ManagedChannel
import io.grpc.Server
import io.grpc.Status
import io.grpc.inprocess.InProcessServerBuilder
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.SSLException

private const val TRUST_STORE_PASSWORD = "changeit"
private val trustStoreProperties =
  listOf("javax.net.ssl.trustStore", "javax.net.ssl.trustStoreType", "javax.net.ssl.trustStorePassword")

private val serverTls by lazy {
  TlsUtils.buildServerTlsContext(
    certChainFilePath = tlsResourcePath("server-cert.pem"),
    privateKeyFilePath = tlsResourcePath("server-key.pem"),
  )
}

// A PKCS12 trust store holding only server-cert.pem, the self-signed certificate the TLS test server presents.
private val fixtureTrustStore: File by lazy {
  val certificate =
    File(tlsResourcePath("server-cert.pem")).inputStream().use {
      CertificateFactory.getInstance("X.509").generateCertificate(it)
    }
  val keyStore = KeyStore.getInstance("PKCS12").apply {
    load(null, null)
    setCertificateEntry("grpc-utils-test", certificate)
  }
  Files.createTempFile("grpc-utils-trust", ".p12").toFile().apply {
    deleteOnExit()
    outputStream().use { keyStore.store(it, TRUST_STORE_PASSWORD.toCharArray()) }
  }
}

private fun restoreProperty(
  name: String,
  value: String?,
) {
  if (value == null)
    System.clearProperty(name)
  else
    System.setProperty(name, value)
}

// Makes the fixture trust store the JVM default for the duration of block. The JDK rereads these properties each
// time a TrustManagerFactory is initialized with no KeyStore, which is how both Netty providers find the default.
private inline fun <T> withFixtureAsJvmTrustStore(block: () -> T): T {
  val saved = trustStoreProperties.associateWith { System.getProperty(it) }
  System.setProperty("javax.net.ssl.trustStore", fixtureTrustStore.absolutePath)
  System.setProperty("javax.net.ssl.trustStoreType", "PKCS12")
  System.setProperty("javax.net.ssl.trustStorePassword", TRUST_STORE_PASSWORD)
  return try {
    block()
  } finally {
    saved.forEach { (name, value) -> restoreProperty(name, value) }
  }
}

// A channel with every security setting left at its default. The certificate names localhost, so overrideAuthority
// supplies that name while the channel dials 127.0.0.1.
private fun Server.defaultChannel(): ManagedChannel =
  GrpcDsl.channel(hostName = LOOPBACK, port = port, overrideAuthority = "localhost") {}

private fun Server.plaintextChannel(): ManagedChannel =
  GrpcDsl.channel(hostName = LOOPBACK, port = port, tlsContext = PLAINTEXT_CONTEXT) {}

private fun Throwable.causeChain(): List<Throwable> = generateSequence(this) { it.cause }.toList()

private fun echoServer(tlsContext: TlsContext) = loopbackServer(tlsContext) { addService(echoService()) }

// Builds a channel or server only to see what it logs, then shuts it down.
private fun warningsFrom(build: () -> Any): List<String> =
  capturingGrpcWarnings { warnings ->
    when (val built = build()) {
      is ManagedChannel -> built.shutdownNow()
      is Server -> built.shutdownNow()
    }
    warnings()
  }

// SA-029: GrpcDsl defaulted channels to plaintext, the reverse of grpc-java, and said so only at INFO.
class GrpcTransportSecurityTests : StringSpec() {
  init {
    defaultChannelTlsTests()
    explicitPlaintextTests()
    channelWarningTests()
    serverWarningTests()
  }

  private fun defaultChannelTlsTests() {
    "a channel built without a tlsContext completes a TLS handshake with a server the JVM trust store trusts" {
      echoServer(serverTls).use { server ->
        withFixtureAsJvmTrustStore { server.defaultChannel() }.use { it.echo("hello") } shouldBe "echo: hello"
      }
    }

    "a channel built without a tlsContext verifies the server against the JVM trust store" {
      echoServer(serverTls).use { server ->
        // The self-signed test certificate is in no JVM trust store, so the handshake fails verification.
        val failure = server.defaultChannel().use { it.echoFailure("hello") }
        Status.fromThrowable(failure).code shouldBe Status.Code.UNAVAILABLE
        withClue({ "cause chain: ${failure.causeChain()}" }) {
          failure.causeChain().filterIsInstance<SSLException>().shouldNotBeEmpty()
        }
      }
    }

    // Before 6.0.0 this call succeeded, in plaintext.
    "a channel built without a tlsContext cannot call a plaintext server" {
      echoServer(PLAINTEXT_CONTEXT).use { server ->
        Status.fromThrowable(server.defaultChannel().use { it.echoFailure("hello") }).code shouldBe
          Status.Code.UNAVAILABLE
      }
    }
  }

  private fun explicitPlaintextTests() {
    "PLAINTEXT_CONTEXT asks for a plaintext channel, which calls a plaintext server" {
      echoServer(PLAINTEXT_CONTEXT).use { server ->
        server.plaintextChannel().use { it.echo("hello") } shouldBe "echo: hello"
      }
    }

    "PLAINTEXT_CONTEXT gives a channel that cannot call a TLS server" {
      echoServer(serverTls).use { server ->
        Status.fromThrowable(server.plaintextChannel().use { it.echoFailure("hello") }).code shouldBe
          Status.Code.UNAVAILABLE
      }
    }
  }

  private fun channelWarningTests() {
    // Building a channel neither resolves its host nor connects, so these names need no DNS or server.
    "a plaintext channel to a host that is not loopback logs a WARN naming the host" {
      listOf("203.0.113.7", "grpc.example.com", "2001:db8::1").forEach { host ->
        val warnings =
          warningsFrom { GrpcDsl.channel(hostName = host, port = 50051, tlsContext = PLAINTEXT_CONTEXT) {} }
        withClue(host) {
          warnings shouldHaveSize 1
          warnings.single() shouldContain "$host:50051"
          warnings.single() shouldContain "plaintext"
        }
      }
    }

    "a plaintext channel to a loopback host logs no WARN" {
      listOf("localhost", "LOCALHOST", "127.0.0.1", "127.1.2.3", "::1", "[::1]").forEach { host ->
        withClue(host) {
          warningsFrom { GrpcDsl.channel(hostName = host, port = 50051, tlsContext = PLAINTEXT_CONTEXT) {} }
            .shouldBeEmpty()
        }
      }
    }

    "a TLS channel, by default or with a TlsUtils context, logs no WARN" {
      val clientTls = TlsUtils.buildClientTlsContext(trustCertCollectionFilePath = tlsResourcePath("server-cert.pem"))
      warningsFrom { GrpcDsl.channel(hostName = "grpc.example.com", port = 443) {} }.shouldBeEmpty()
      warningsFrom { GrpcDsl.channel(hostName = "grpc.example.com", port = 443, tlsContext = clientTls) {} }
        .shouldBeEmpty()
    }

    "an in-process channel logs no WARN" {
      warningsFrom {
        GrpcDsl.channel(inProcessServerName = InProcessServerBuilder.generateName(), tlsContext = PLAINTEXT_CONTEXT) {}
      }.shouldBeEmpty()
    }
  }

  private fun serverWarningTests() {
    // The servers are built but never started, so nothing binds; a literal bindAddress needs no DNS.
    "a plaintext server on every interface, or on an address that is not loopback, logs a WARN" {
      listOf(null, "0.0.0.0", "203.0.113.7").forEach { bindAddress ->
        val warnings = warningsFrom { GrpcDsl.server(port = 50051, bindAddress = bindAddress) {} }
        withClue("bindAddress = $bindAddress") {
          warnings shouldHaveSize 1
          warnings.single() shouldContain "50051"
          warnings.single() shouldContain "plaintext"
        }
      }
    }

    "a plaintext server bound to a loopback address logs no WARN" {
      listOf(LOOPBACK, "127.1.2.3", "::1").forEach { bindAddress ->
        withClue(bindAddress) {
          warningsFrom { GrpcDsl.server(port = 50051, bindAddress = bindAddress) {} }.shouldBeEmpty()
        }
      }
    }

    "a TLS server on every interface logs no WARN" {
      warningsFrom { GrpcDsl.server(port = 50051, tlsContext = serverTls) {} }.shouldBeEmpty()
    }

    "an in-process server logs no WARN" {
      warningsFrom { GrpcDsl.server(inProcessServerName = InProcessServerBuilder.generateName()) {} }.shouldBeEmpty()
    }
  }
}
