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

package com.pambrose.common.recaptcha

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.origin
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import java.io.Closeable
import kotlin.concurrent.atomics.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.div
import kotlinx.html.script
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Provides Google reCAPTCHA verification and HTML widget rendering for Ktor applications.
 *
 * Includes server-side token verification via the Google reCAPTCHA API, a Ktor route-level
 * validation extension, and kotlinx.html helpers for embedding the reCAPTCHA script and widget.
 *
 * Holds a long-lived [HttpClient], built by the first verification rather than when the object loads, so an
 * application that never verifies a token (reCAPTCHA disabled, or only rendering forms) never starts one. Call
 * [close] on application shutdown to release its resources. A later verification builds a new client, so an
 * application that stops and starts again in the same JVM (Ktor auto-reload, successive `testApplication`s) keeps
 * verifying.
 */
object RecaptchaService : Closeable {
  private val logger = KotlinLogging.logger {}
  private const val RECAPTCHA_VERIFY_URL = "https://www.google.com/recaptcha/api/siteverify"

  // Internal (not private) so tests can swap in a MockEngine-backed client, and the factory that replaces it
  // after close(), to exercise the verification response branches hermetically; production code always uses CIO.
  internal var clientFactory: () -> HttpClient = { HttpClient(CIO) { configureVerification() } }

  // Null until the first verification builds a client: HttpClient(CIO) opens an NIO Selector as soon as it exists.
  // After close() it keeps the closed client, which is how activeClient() tells a rebuild from the first build.
  // Guarded by clientLock.
  internal var httpClient: HttpClient? = null

  private val clientLock = Any()

  // Whether the enabled-but-misconfigured warning has been logged; internal so tests can reset it.
  internal val misconfiguredWarningLogged = AtomicBoolean(false)

  /**
   * Builds a client around [engine] configured exactly like [httpClient], so tests run against the production
   * configuration rather than a copy of it. The caller owns [engine]: closing the client does not close it.
   */
  internal fun verificationClient(engine: HttpClientEngine): HttpClient = HttpClient(engine) { configureVerification() }

  private fun HttpClientConfig<*>.configureVerification() {
    // Only a 2xx reply counts. Without this, an error or redirect whose body parses would still be believed.
    expectSuccess = true
    install(ContentNegotiation) {
      json(
        Json {
          ignoreUnknownKeys = true
          coerceInputValues = true
        },
      )
    }
  }

  // The keys of a fully configured reCAPTCHA, each read from the config exactly once.
  private class ConfiguredKeys(
    val siteKey: String,
    val secretKey: String,
  )

  // The optional checks a successful reply must also pass, each read from the config exactly once per verification.
  private class ResponseChecks(
    config: RecaptchaConfig,
  ) {
    private val expectedHostnames = config.recaptchaExpectedHostnames.mapTo(HashSet()) { it.lowercase() }
    private val minScore = config.recaptchaMinScore
    private val expectedAction = config.recaptchaExpectedAction

    // Returns why response fails a configured check, or null when it passes every one. A missing field fails a
    // configured check, and so does a NaN minScore, since no score compares as at least NaN.
    fun failure(response: RecaptchaResponse): String? =
      when {
        expectedHostnames.isNotEmpty() && response.hostname?.lowercase() !in expectedHostnames -> {
          "hostname ${response.hostname ?: "(none)"} is not an expected hostname"
        }

        minScore != null && response.score?.let { it >= minScore } != true -> {
          "score ${response.score ?: "(none)"} is below the minimum $minScore"
        }

        expectedAction != null && response.action != expectedAction -> {
          "action is not the expected $expectedAction"
        }

        else -> {
          null
        }
      }
  }

  /**
   * Represents the JSON response from Google's reCAPTCHA verification endpoint.
   *
   * @property success whether the reCAPTCHA token was valid.
   * @property errorCodes error codes returned by the API, if any.
   * @property hostname the hostname of the site where the reCAPTCHA was solved.
   * @property challengeTs the timestamp of the challenge in ISO 8601 format.
   * @property score the reCAPTCHA v3 score, from 0.0 to 1.0; absent for v2.
   * @property action the reCAPTCHA v3 action the token was issued for; absent for v2.
   */
  @Serializable
  internal data class RecaptchaResponse(
    val success: Boolean,
    @SerialName("error-codes")
    val errorCodes: List<String> = emptyList(),
    val hostname: String? = null,
    @SerialName("challenge_ts")
    val challengeTs: String? = null,
    val score: Double? = null,
    val action: String? = null,
  )

  private suspend fun verifyRecaptcha(
    secretKey: String,
    recaptchaResponse: String,
    remoteIp: String,
    checks: ResponseChecks,
  ): Boolean {
    val parameters =
      Parameters.build {
        append("secret", secretKey)
        append("response", recaptchaResponse)
        if (remoteIp.isNotBlank()) {
          append("remoteip", remoteIp)
        }
      }

    // A close() from elsewhere in the JVM (another application, Ktor auto-reload) that lands as the request starts
    // fails it with a CancellationException, but the caller was not cancelled and still needs an answer: retry once
    // with a new client. Only once, so a second closure fails closed instead of looping.
    return submitVerification(parameters, checks) ?: run {
      logger.info { "RecaptchaService.close() interrupted a reCAPTCHA verification; retrying with a new HttpClient" }
      submitVerification(parameters, checks) ?: false.also {
        logger.error { "RecaptchaService.close() interrupted the reCAPTCHA verification retry; treating it as failed" }
      }
    }
  }

  // Sends one verification request and returns its outcome, or null when a concurrent close() closed the client
  // under the request while the caller itself is still active.
  private suspend fun submitVerification(
    parameters: Parameters,
    checks: ResponseChecks,
  ): Boolean? {
    val client = activeClient()

    return runCatching {
      logger.info { "Verifying reCAPTCHA" }
      val response: RecaptchaResponse =
        client.submitForm(
          url = RECAPTCHA_VERIFY_URL,
          formParameters = parameters,
        ).body()

      accepts(response, checks)
    }.getOrElse { e ->
      if (e is CancellationException) {
        // The caller's own cancellation propagates as itself, closed client or not.
        currentCoroutineContext().ensureActive()
        // Ktor fails a request on a closed client with a CancellationException that is not the caller's. Any
        // other cancellation propagates as before.
        if (client.isActive) throw e
        null
      } else {
        logger.error(e) { "Error verifying reCAPTCHA" }
        false
      }
    }
  }

  // Whether Google reported success and the reply passes every configured check, logging why when it does not.
  private fun accepts(
    response: RecaptchaResponse,
    checks: ResponseChecks,
  ): Boolean {
    if (!response.success) {
      logger.warn { "reCAPTCHA verification failed: ${response.errorCodes.joinToString()}" }
      return false
    }
    val failure = checks.failure(response)
    if (failure != null) {
      logger.warn { "reCAPTCHA verification rejected: $failure" }
      return false
    }
    logger.debug { "reCAPTCHA verification successful" }
    return true
  }

  /**
   * Validates the reCAPTCHA response token from form parameters within a Ktor [RoutingContext].
   *
   * If reCAPTCHA is configured and the token is missing or invalid, this function responds
   * with an HTTP 400 Bad Request and returns `false`. Returns `true` when validation succeeds
   * or reCAPTCHA is not configured.
   *
   * A token Google reports as valid must also pass the checks [config] configures: the hostname it was solved on
   * ([RecaptchaConfig.recaptchaExpectedHostnames]) and, for reCAPTCHA v3, its score
   * ([RecaptchaConfig.recaptchaMinScore]) and action ([RecaptchaConfig.recaptchaExpectedAction]). One that fails
   * a check is treated like an invalid token.
   *
   * Cancellation is not swallowed: if the call is cancelled while Google is being contacted, for example
   * because the client disconnected, the [kotlinx.coroutines.CancellationException] propagates instead of
   * being reported as a failed verification. A [close] made elsewhere while the request is starting does not
   * cancel the caller: the verification is retried once with a new client, and fails if that one is closed too.
   *
   * @param config the [RecaptchaConfig] providing keys and enabled status.
   * @param params the form [Parameters] containing the `g-recaptcha-response` token.
   * @return `true` if validation passed or reCAPTCHA is disabled, `false` otherwise.
   * @throws kotlinx.coroutines.CancellationException if the surrounding coroutine is cancelled.
   */
  suspend fun RoutingContext.validateRecaptcha(
    config: RecaptchaConfig,
    params: Parameters,
  ): Boolean {
    val keys = configuredKeys(config) ?: return true
    val recaptchaResponse = params["g-recaptcha-response"]

    if (recaptchaResponse.isNullOrBlank()) {
      call.respondText(
        "reCAPTCHA verification required",
        status = HttpStatusCode.BadRequest,
      )
      return false
    }

    val checks = ResponseChecks(config)
    // Google expects an IP address here; remoteHost can be a reverse-DNS hostname.
    val remoteIp = call.request.origin.remoteAddress
    val isValid = verifyRecaptcha(keys.secretKey, recaptchaResponse, remoteIp, checks)

    if (!isValid) {
      call.respondText(
        "reCAPTCHA verification failed",
        status = HttpStatusCode.BadRequest,
      )
      return false
    }

    return true
  }

  /**
   * Checks [config] the way [validateRecaptcha], [loadRecaptchaScript] and [recaptchaWidget] do, and returns whether
   * reCAPTCHA is fully configured: enabled, with both keys present and non-blank.
   *
   * When it is enabled with a key missing or blank, the helpers let every request through, and this logs the
   * warning they log the first time they see that state. Each call logs it, and the helpers then do not repeat it.
   * The helpers first read the config when a page renders the widget or a form is submitted, so call this when the
   * application starts to have the warning appear in its startup log, or to refuse to start.
   *
   * @param config the [RecaptchaConfig] to check.
   * @return `true` if reCAPTCHA is enabled with both keys, `false` if it is disabled or misconfigured.
   */
  fun checkRecaptchaConfig(config: RecaptchaConfig): Boolean = configuredKeys(config, alwaysWarn = true) != null

  /**
   * Adds the Google reCAPTCHA JavaScript to the HTML [HEAD] if reCAPTCHA is enabled and both the site key and
   * secret key are configured (kept in lockstep with server-side verification).
   *
   * This is an extension function on kotlinx.html [HEAD].
   *
   * @param config the [RecaptchaConfig] providing the site key and enabled status.
   */
  fun HEAD.loadRecaptchaScript(config: RecaptchaConfig) {
    if (configuredKeys(config) != null) {
      script {
        src = "https://www.google.com/recaptcha/api.js"
        async = true
        defer = true
      }
    }
  }

  /**
   * Renders the reCAPTCHA widget `<div>` in the HTML body if reCAPTCHA is enabled and both the site key and
   * secret key are configured (kept in lockstep with server-side verification).
   *
   * This is an extension function on kotlinx.html [FlowContent].
   *
   * @param config the [RecaptchaConfig] providing the site key and enabled status.
   */
  fun FlowContent.recaptchaWidget(config: RecaptchaConfig) {
    val keys = configuredKeys(config) ?: return
    div(classes = "g-recaptcha") {
      attributes["data-sitekey"] = keys.siteKey
    }
  }

  // Returns the keys only when reCAPTCHA is enabled *and* both the site key and secret key are present,
  // and null otherwise.
  //
  // Requiring both keys keeps rendering and validation in lockstep: the widget is never shown unless
  // its response can actually be verified server-side, closing a fail-open gap where a missing secret
  // key would render a widget but silently skip validation.
  //
  // Each key is read once and the caller uses the value that passed this check, so a config whose getters
  // return different values on each read cannot pass the check with a key and then supply null.
  //
  // Enabled with a key missing is a configuration mistake that leaves no bot protection at all, so it logs a
  // warning the first time it is seen rather than passing silently, and every time when alwaysWarn is set.
  private fun configuredKeys(
    config: RecaptchaConfig,
    alwaysWarn: Boolean = false,
  ): ConfiguredKeys? {
    if (!config.isRecaptchaEnabled)
      return null

    val siteKey = config.recaptchaSiteKey
    val secretKey = config.recaptchaSecretKey

    return if (!siteKey.isNullOrBlank() && !secretKey.isNullOrBlank()) {
      ConfiguredKeys(siteKey, secretKey)
    } else {
      val alreadyWarned = misconfiguredWarningLogged.exchange(true)
      if (alwaysWarn || !alreadyWarned)
        logger.warn {
          "reCAPTCHA is enabled but the site key or secret key is missing: " +
            "no widget is rendered and no verification is performed"
        }
      null
    }
  }

  /**
   * Releases the underlying [HttpClient] and its connection/thread pool.
   *
   * Call this when the application that uses reCAPTCHA verification shuts down. Before the first verification
   * there is no client, and closing does nothing. A verification after [close] builds a new client, so closing is
   * safe even when the application may start again in the same JVM.
   */
  override fun close() {
    synchronized(clientLock) { httpClient?.close() }
  }

  // The first verification builds the client. After that, a closed client fails every request with a
  // CancellationException, which would be mistaken for a cancelled call. close() is documented for
  // ApplicationStopped, which also fires on Ktor auto-reload and between testApplications in one JVM, so build a
  // new client rather than failing every later verification.
  private fun activeClient(): HttpClient =
    synchronized(clientLock) {
      val current = httpClient
      current?.takeIf { it.isActive } ?: clientFactory().also { client ->
        if (current != null)
          logger.info { "Creating a new reCAPTCHA HttpClient after RecaptchaService.close()" }
        httpClient = client
      }
    }
}
