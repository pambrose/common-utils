description = "gRPC client and server utilities for Kotlin"

dependencies {
    // Used internally (string and null-check helpers, AtomicDelegates), but no core-utils type is in the public API.
    implementation(project(":core-utils"))

    api(libs.grpc.stub)
    // TlsContext.sslContext and TlsContextBuilder.builder are Netty types (SslContext,
    // SslContextBuilder) that arrive through grpc-netty, so consumers need it on their compile classpath.
    api(libs.grpc.netty)
    // Raise the Netty that grpc-netty brings (4.2.17.Final, which a client can make run out of memory, without
    // credentials: GHSA-whc2-39p9-7866, GHSA-2p3h-phr9-jf38 and 35 more), the way email-utils raises Resend's Jackson.
    // These are the three Netty modules grpc-netty declares, in its scopes, and they bring every other one at their own
    // version, for Maven consumers too.
    api(libs.netty.codec.http2)
    runtimeOnly(libs.netty.handler.proxy)
    runtimeOnly(libs.netty.transport.native.unix.common)
    // Raise the Guava that grpc-stub brings (33.7.2-android, GHSA-v5x9-67m3-7m56) the same way. Its API uses Guava.
    api(libs.guava)

    // The in-process transport; grpc-netty comes in through the api line above.
    implementation(libs.grpc.inprocess)

    implementation(libs.kotlin.logging)

    runtimeOnly(libs.netty.tcnative)
    // The main tcnative jar holds no native code. Its POM adds the per-platform jars as classifier dependencies on
    // itself, which Gradle drops, so without these OpenSSL never loads and Netty falls back to the JDK TLS provider.
    // The classifiers are the ones that POM lists.
    listOf("linux-x86_64", "linux-aarch_64", "osx-x86_64", "osx-aarch_64", "windows-x86_64").forEach { platform ->
        runtimeOnly(variantOf(libs.netty.tcnative) { classifier(platform) })
    }

    // On the test compile classpath, not only the runtime one, so a spec can capture GrpcDsl's log lines.
    testImplementation(libs.logback.classic)
    testImplementation(libs.mockk)
}
