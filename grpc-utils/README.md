# gRPC Utils

Utilities for gRPC applications: builder functions for channels and servers (Netty or in-process), TLS
context construction from certificate files, a `StreamObserver` DSL, and graceful shutdown extensions.

`GrpcDsl.channel` and `GrpcDsl.server` take their settings as **named arguments**. The trailing lambda is
applied to the underlying gRPC builder (`ManagedChannelBuilder` / `ServerBuilder`), so inside it you call
real gRPC builder methods such as `addService(...)` or `directExecutor()`.

## Features

### gRPC DSL

- **`GrpcDsl.channel`**: builds a `ManagedChannel` over Netty or the in-process transport
- **`GrpcDsl.server`**: builds a `Server` over Netty or the in-process transport
- **`GrpcDsl.streamObserver`**: builds a `StreamObserver<T>` from `onNext` / `onError` / `onCompleted` blocks
- **`GrpcDsl.attributes`**: builds a gRPC `Attributes` instance

### TLS Configuration

- **`TlsUtils`**: builds client and server `TlsContext`s from certificate files
- **Mutual authentication**: on a server, supplying a trust collection requires client certificates; on a client,
  supplying a certificate chain and private key presents one
- **`TlsContext.PLAINTEXT_CONTEXT`**: the non-TLS context; `server` defaults to it, and `channel` uses it only when
  you pass it (see [Security](#security))

### Server Management

- **`shutdownWithJvm`**: registers a JVM shutdown hook for graceful shutdown
- **`shutdownGracefully`**: shuts down, awaits termination, then forces shutdown

## Usage Examples

### Creating gRPC Servers

```kotlin
import com.pambrose.common.dsl.GrpcDsl
import com.pambrose.common.utils.TlsContext.Companion.PLAINTEXT_CONTEXT
import com.pambrose.common.utils.TlsUtils

// Plaintext server (tlsContext defaults to PLAINTEXT_CONTEXT). It listens on every interface, so it logs a WARN:
// see Security below
val plaintextServer =
  GrpcDsl.server(port = 8080) {
    addService(MyServiceImpl())
  }

// TLS server
val tlsServer =
  GrpcDsl.server(
    port = 8443,
    tlsContext = TlsUtils.buildServerTlsContext(
      certChainFilePath = "server.crt",
      privateKeyFilePath = "server.key",
      trustCertCollectionFilePath = "ca.crt",  // supplying this enables mutual auth
    ),
  ) {
    addService(MyServiceImpl())
  }

// Plaintext server listening on the loopback address only, which logs no WARN; without bindAddress it listens on
// every interface
val localServer =
  GrpcDsl.server(port = 8080, bindAddress = "127.0.0.1") {
    addService(MyServiceImpl())
  }

// In-process server, ignoring port and TLS
val inProcessServer =
  GrpcDsl.server(inProcessServerName = "test-server") {
    addService(MyServiceImpl())
    directExecutor()
  }

plaintextServer.start()
```

### Creating gRPC Channels

A Netty channel uses TLS unless you say otherwise: without a `tlsContext` it verifies the server against the JVM
default trust store, as grpc-java's own `NettyChannelBuilder` does. Pass a context from `TlsUtils` to trust a
private CA or to present a client certificate, and `PLAINTEXT_CONTEXT` for a plaintext channel. Before 6.0.0 the
default was `PLAINTEXT_CONTEXT`; see [Upgrading to 6.0.0](#upgrading-to-600). The Netty transport needs
`hostName` and a `port` in `0..65535`, and `channel` throws `IllegalArgumentException` without them.

```kotlin
import com.pambrose.common.dsl.GrpcDsl
import com.pambrose.common.utils.TlsContext.Companion.PLAINTEXT_CONTEXT
import com.pambrose.common.utils.TlsUtils

// TLS channel to a server whose certificate a public CA in the JVM trust store issued
val publicTlsChannel =
  GrpcDsl.channel(hostName = "api.example.com", port = 443) {
    // configure the ManagedChannelBuilder here
  }

// Plaintext channel, asked for explicitly. Dialing localhost or a loopback IP address, it logs no WARN
val plaintextChannel =
  GrpcDsl.channel(
    hostName = "localhost",
    port = 8080,
    tlsContext = PLAINTEXT_CONTEXT,
  ) {
    // configure the ManagedChannelBuilder here
  }

// Mutual-TLS channel, trusting a private CA, that retries UNAVAILABLE calls. Retry is on by default (as in
// grpc-java), but only transparent retries happen until a retry policy is supplied through the service config.
val tlsChannel =
  GrpcDsl.channel(
    hostName = "api.example.com",
    port = 443,
    maxRetryAttempts = 5,
    tlsContext = TlsUtils.buildClientTlsContext(
      certChainFilePath = "client.crt",
      privateKeyFilePath = "client.key",
      trustCertCollectionFilePath = "ca.crt",
    ),
  ) {
    defaultServiceConfig(
      mapOf(
        "methodConfig" to listOf(
          mapOf(
            "name" to listOf(mapOf<String, Any>()),
            "retryPolicy" to mapOf(
              "maxAttempts" to 5.0,
              "initialBackoff" to "0.1s",
              "maxBackoff" to "1s",
              "backoffMultiplier" to 2.0,
              "retryableStatusCodes" to listOf("UNAVAILABLE"),
            ),
          ),
        ),
      ),
    )
  }

// In-process channel, ignoring host, port and TLS
val inProcessChannel =
  GrpcDsl.channel(inProcessServerName = "test-server") {
    directExecutor()
  }
```

`overrideAuthority` overrides the authority used for TLS hostname verification, which is useful when the
certificate's name does not match the host you are dialing.

### StreamObserver DSL

Every block is optional; omitted callbacks do nothing.

```kotlin
import com.pambrose.common.dsl.GrpcDsl

val observer =
  GrpcDsl.streamObserver<String> {
    onNext { value -> println("Received: $value") }
    onError { error -> println("Failed: ${error.message}") }
    onCompleted { println("Done") }
  }
```

### TLS Contexts

```kotlin
import com.pambrose.common.utils.TlsUtils

// Client context; every path is optional. With no trust path, the JVM's default trust store is used,
// which is what a server holding a public-CA certificate needs.
val clientContext =
  TlsUtils.buildClientTlsContext(
    certChainFilePath = "client.crt",
    privateKeyFilePath = "client.key",
    trustCertCollectionFilePath = "ca.crt",
  )

// Server context; cert chain and private key are required
val serverContext =
  TlsUtils.buildServerTlsContext(
    certChainFilePath = "server.crt",
    privateKeyFilePath = "server.key",
  )

// "plaintext", "TLS with mutual auth", or "TLS (no mutual auth)"
println(serverContext.desc())
```

`buildClientTlsContext` and `buildServerTlsContext` return a `TlsContext` ready to hand to `channel` or
`server`. The `clientTlsContextBuilder` and `serverTlsContext` variants return a `TlsContextBuilder` whose
`builder` you can customize before calling `build()` yourself. Both carry gRPC's ALPN configuration, which
`NettyServerBuilder.sslContext` rejects a context without, so a hand-built context works as well as the
ready-made one.

Supplying `trustCertCollectionFilePath` pins the servers you trust to that CA; supplying a client
`certChainFilePath` and `privateKeyFilePath` together enables mutual auth. On the server side, a
`trustCertCollectionFilePath` requires a client certificate.

### Graceful Shutdown

```kotlin
import com.pambrose.common.utils.shutdownGracefully
import com.pambrose.common.utils.shutdownWithJvm
import kotlin.time.Duration.Companion.seconds

// Register a JVM shutdown hook
server.shutdownWithJvm(maxWaitTime = 30.seconds)

// Or shut down explicitly
server.shutdownGracefully(maxWaitTime = 10.seconds)
```

`shutdownGracefully` calls `shutdown()`, waits up to the timeout via `awaitTermination`, and then calls
`shutdownNow()` in a `finally` block so the server always stops, however those calls end. Calling it on a
server that has already terminated is harmless: `shutdown()` then returns at once. It throws
`InterruptedException` if the waiting thread is interrupted.

`shutdownWithJvm` runs the same sequence from a JVM shutdown hook, swallowing any failure since nothing can
observe it at that point. It rejects a timeout under a millisecond when the hook is registered, rather than
failing at JVM exit where it would skip the shutdown entirely.

## Security

gRPC carries each RPC's payload and its metadata, including `authorization` headers and other credentials, in the
clear unless the connection uses TLS. A plaintext client against a TLS server fails rather than leaks, but two
plaintext ends exchange everything unencrypted.

- **Channels use TLS by default.** `channel` without a `tlsContext` uses TLS, verifies the server certificate
  against the JVM default trust store (`cacerts`, or the store `javax.net.ssl.trustStore` names), and checks that
  it names the host you dial. That is grpc-java's own default, which this module reversed before 6.0.0. Pass
  `TlsUtils.buildClientTlsContext(trustCertCollectionFilePath = ...)` to trust only a private CA;
  `TlsUtils.buildClientTlsContext()` with no arguments builds a context like the default, for code that has to
  pass one along.
- **Plaintext is opt-in on a channel.** Pass `tlsContext = PLAINTEXT_CONTEXT`; any `TlsContext` whose
  `sslContext` is `null` means the same.
- **Servers are plaintext by default**, since there is no certificate to default to, and listen on every
  interface unless `bindAddress` is set. Serve TLS with `TlsUtils.buildServerTlsContext(...)`, or keep a
  plaintext server on `bindAddress = "127.0.0.1"` when only local processes should reach it.
- **TLS alone does not authenticate clients.** Supplying a server's `trustCertCollectionFilePath` requires a
  client certificate issued by that CA (mutual TLS); otherwise authenticate callers yourself, for example in a
  `ServerInterceptor`.
- **`overrideAuthority` changes the name the certificate is checked against.** Set it only to a name the server's
  certificate is meant to carry, such as when dialing an IP address.

A plaintext Netty channel to another host, or a plaintext Netty server that other hosts can reach, logs a WARN when
it is built:

| Built with                                     | WARN when                                                                            |
|------------------------------------------------|--------------------------------------------------------------------------------------|
| `channel(..., tlsContext = PLAINTEXT_CONTEXT)` | `hostName` is not `localhost` or a loopback IP literal, such as `127.0.0.1` or `::1` |
| `server(...)` without a TLS `tlsContext`       | it has no `bindAddress`, or one that does not resolve to a loopback address          |

The channel check does no DNS lookup, so a name other than `localhost` that resolves to a loopback address still
warns. The in-process transport never warns. The check sees only `tlsContext`: a `usePlaintext()` or
`negotiationType(...)` call in the trailing lambda overrides it, and logs nothing.

### Upgrading to 6.0.0

`channel` now defaults to TLS with the JVM default trust store instead of `PLAINTEXT_CONTEXT`. A call that omitted
`tlsContext` and dialed a plaintext server now fails with `UNAVAILABLE` on its first RPC. Either serve TLS from
that server (the better fix), or keep plaintext by passing it explicitly:

```kotlin
// 5.x: plaintext by default
GrpcDsl.channel(hostName = "metrics.internal", port = 50051) {}

// 6.0.0: the same plaintext channel. A host that is not loopback also logs a WARN
GrpcDsl.channel(hostName = "metrics.internal", port = 50051, tlsContext = PLAINTEXT_CONTEXT) {}
```

Calls that already passed a `tlsContext`, and in-process channels, behave as before. `server` still defaults to
plaintext, but now logs a WARN when it listens beyond loopback.

## API Reference

### `GrpcDsl`

- `channel(hostName: String = "", port: Int = -1, enableRetry: Boolean = true, maxRetryAttempts: Int = 5, tlsContext: TlsContext = <TLS with the JVM default trust store>, overrideAuthority: String = "", inProcessServerName: String = "", block: ManagedChannelBuilder<*>.() -> Unit): ManagedChannel`
  — pass `tlsContext = PLAINTEXT_CONTEXT` for a plaintext channel. A plaintext channel to a host that is not
  loopback logs a WARN
- `server(port: Int = -1, tlsContext: TlsContext = PLAINTEXT_CONTEXT, inProcessServerName: String = "", bindAddress: String? = null, block: ServerBuilder<*>.() -> Unit): Server`
  — without `inProcessServerName`, `port` must be in `0..65535` (`0` lets the OS choose), or it throws
  `IllegalArgumentException`. `bindAddress` is trimmed and resolved when the server is built; a blank one, or
  one that does not resolve to an IP address, throws `IllegalArgumentException` (pass `null` to listen on every
  interface). The in-process transport ignores it. A plaintext server listening beyond loopback logs a WARN
- `attributes(block: Attributes.Builder.() -> Unit): Attributes`
- `streamObserver(init: StreamObserverHelper<T>.() -> Unit): StreamObserver<T>` — each callback may be
  registered at most once; a second registration throws `IllegalStateException`

### `TlsUtils`

- `buildClientTlsContext(certChainFilePath: String = "", privateKeyFilePath: String = "", trustCertCollectionFilePath: String = ""): TlsContext`
- `buildServerTlsContext(certChainFilePath: String, privateKeyFilePath: String, trustCertCollectionFilePath: String = ""): TlsContext`
- `clientTlsContextBuilder(certChainFilePath: String = "", privateKeyFilePath: String = "", trustCertCollectionFilePath: String = ""): TlsContextBuilder`
- `serverTlsContext(certChainFilePath: String, privateKeyFilePath: String, trustCertCollectionFilePath: String = ""): TlsContextBuilder`

All four throw `IllegalArgumentException` for a missing file, a missing required path (the server's certificate
chain and key, or one half of a client's pair), or a file that holds no valid PEM certificates or unencrypted PEM
private key. `buildClientTlsContext` and `buildServerTlsContext` also throw `SSLException`, from
`SslContextBuilder.build()`, when material that parsed cannot form a context, such as a certificate chain that does
not link up. `clientTlsContextBuilder` and `serverTlsContext` never call `build()`, so they declare no checked
exception; that `SSLException` comes from your own `builder.build()` call instead.

### `TlsContextBuilder`

- `data class TlsContextBuilder(builder: SslContextBuilder, mutualAuth: Boolean)` — a Netty `SslContextBuilder`
  that already carries gRPC's ALPN configuration, plus whether mutual auth is configured. Wrap the result of
  `builder.build()` as `TlsContext(sslContext, mutualAuth)` to hand it to `channel` or `server`

### `TlsContext`

- `data class TlsContext(sslContext: SslContext?, mutualAuth: Boolean)`
- `desc(): String`
- `TlsContext.PLAINTEXT_CONTEXT`

### Server Extensions

- `Server.shutdownWithJvm(maxWaitTime: Duration)`
- `Server.shutdownGracefully(maxWaitTime: Duration)`
- `Server.shutdownGracefully(timeout: Long, unit: TimeUnit)`

## Dependencies

This module depends on:

- Kotlin Standard Library
- core-utils and kotlin-logging, internally. core-utils is an `implementation` dependency since 5.4.0: no
  core-utils type is in this module's API, so it is no longer on a consumer's compile classpath. Depend on
  core-utils yourself to call it.
- gRPC Netty, Stub and In-Process. Protobuf and the gRPC services are not included; add
  `grpc-protobuf` or `grpc-services` yourself if you use them
- Netty 4.2.22.Final and Guava 33.8.0-jre, only to raise the versions gRPC 1.86.0 brings, which have security
  advisories. If your build manages Netty's version, through a BOM for instance, keep it at that version or later
- Netty tcnative (BoringSSL) for TLS, with its native libraries for Linux (x86_64, aarch_64), macOS (x86_64,
  aarch_64) and Windows (x86_64) as runtime dependencies. Netty uses OpenSSL on those platforms and falls back to
  the JDK TLS provider elsewhere. Exclude `io.netty:netty-tcnative-boringssl-static` to always use the JDK provider.

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/grpc-utils)](https://central.sonatype.com/artifact/com.pambrose.common-utils/grpc-utils)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:grpc-utils:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>grpc-utils</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Testing

The in-process transport makes gRPC tests hermetic — no ports are bound. Pass the same
`inProcessServerName` to `server` and `channel`, and use `directExecutor()` to keep calls on the test
thread.

## License

Licensed under the Apache License, Version 2.0.
