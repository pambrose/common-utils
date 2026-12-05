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

/**
 * Configuration interface for Google reCAPTCHA integration.
 *
 * Implement this interface to provide the necessary keys and enable/disable reCAPTCHA functionality.
 *
 * The other three members are checks that a verification Google reports as successful must also pass. Each has a
 * default that turns it off, so a verification passes on Google's `success` alone unless they are overridden. Once
 * configured, a check fails closed: a reply that lacks the field it checks is rejected.
 *
 * @property isRecaptchaEnabled Indicates whether reCAPTCHA validation is enabled.
 * @property recaptchaSiteKey The public site key for reCAPTCHA, or null if not set.
 * @property recaptchaSecretKey The secret key for reCAPTCHA, or null if not set.
 */
interface RecaptchaConfig {
  val isRecaptchaEnabled: Boolean
  val recaptchaSiteKey: String?
  val recaptchaSecretKey: String?

  /**
   * The hostnames a token may have been solved on, compared case-insensitively with the `hostname` Google
   * returns. A token from any other hostname, or with none (such as an Android app's), is rejected. Each
   * hostname must be listed: a subdomain does not match its parent.
   *
   * Google requires this check when the key's "Domain/Package Name Validation" is turned off, since anyone can
   * then use the public site key on their own pages. Empty, the default, skips the check.
   */
  val recaptchaExpectedHostnames: Set<String> get() = emptySet()

  /**
   * The lowest reCAPTCHA v3 `score` that passes, from 0.0 (very likely a bot) to 1.0 (very likely a human);
   * Google suggests starting at 0.5. A lower score, or a reply with none (as for a v2 token), is rejected. Null,
   * the default, skips the check.
   */
  val recaptchaMinScore: Double? get() = null

  /**
   * The reCAPTCHA v3 `action` a token must have been issued for, compared exactly, so a token minted for one
   * action cannot be used for another. A reply with another action, or with none (as for a v2 token), is
   * rejected. Null, the default, skips the check.
   */
  val recaptchaExpectedAction: String? get() = null
}
