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

package com.pambrose.common.script

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.withTimeout

/**
 * Tests, on the real Java engine, of the script pool's timed evaluation (SA-017). The timeout covers compiling the
 * script as well as running it, and the script sleeps for an hour, so the timeout expires however slowly the runner
 * compiles, and a timeout that did not stop the script fails a bound instead of passing slowly.
 */
class JavaScriptPoolTimeoutTests : StringSpec() {
  init {
    timeoutTests()
  }

  private fun timeoutTests() {
    "a Java script pool's timed eval interrupts a script that runs past its timeout, and replaces its instance" {
      withTimeout(TIMEOUT) {
        JavaScriptPool(1).use { pool ->
          val elapsed =
            measureTime {
              shouldThrow<ScriptTimeoutException> { pool.eval(SHORT) { eval("true", SLEEP_FOR_AN_HOUR) } }
            }
          elapsed shouldBeLessThan MAX_ELAPSED

          pool.eval(TIMEOUT) {
            add("x", 41)
            eval("x + 1")
          } shouldBe 42
        }
      }
    }
  }

  private companion object {
    val TIMEOUT = 60.seconds
    val SHORT = 2.seconds

    // Far below the hour the script sleeps for, and generous for slow runners.
    val MAX_ELAPSED = 20.seconds

    const val SLEEP_FOR_AN_HOUR =
      "try { Thread.sleep(3600000L); } catch (InterruptedException e) { throw new RuntimeException(e); }"
  }
}
