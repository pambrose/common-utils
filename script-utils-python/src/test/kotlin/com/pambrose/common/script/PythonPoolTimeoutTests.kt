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
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/**
 * Tests, on the real Jython engine, of the pools' timed evaluations (SA-017). The audit reproduced the problem on a
 * `PythonExprEvaluatorPool(1)`: `withTimeout(300) { pool.eval("__import__('time').sleep(3) or True") }` returned
 * `true` after 3 s, and a cancelled evaluation kept the only evaluator, so the next borrow timed out.
 *
 * The scripts sleep for an hour, so a timeout that did not stop them fails a bound instead of passing slowly. Jython's
 * `time.sleep` ends on an interrupt, so the evaluation's thread finishes too.
 */
class PythonPoolTimeoutTests : StringSpec() {
  init {
    timeoutTests()
  }

  private fun timeoutTests() {
    "a timed evaluation that sleeps past its timeout is interrupted, and the pool replaces its evaluator" {
      withTimeout(TIMEOUT) {
        PythonExprEvaluatorPool(1).use { pool ->
          val elapsed =
            measureTime {
              shouldThrow<ScriptTimeoutException> { pool.eval("__import__('time').sleep(3600) or True", SHORT) }
            }
          elapsed shouldBeLessThan MAX_ELAPSED
          awaitNoEvaluationThreads()

          pool.eval("1 < 2") shouldBe true
          pool.eval("2 < 1", TIMEOUT) shouldBe false
          pool.eval("3 > 2") shouldBe true
        }
      }
    }

    "a script pool's timed eval interrupts a script that sleeps past its timeout" {
      withTimeout(TIMEOUT) {
        PythonScriptPool(size = 1, nullGlobalContext = false).use { pool ->
          shouldThrow<ScriptTimeoutException> {
            pool.eval(SHORT) { eval("import time\ntime.sleep(3600)") }
          }
          awaitNoEvaluationThreads()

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
    val SHORT = 500.milliseconds

    // Far below the hour the scripts sleep for, and generous for slow runners.
    val MAX_ELAPSED = 20.seconds

    // The thread of an interrupted evaluation ends once Jython's sleep throws.
    suspend fun awaitNoEvaluationThreads() {
      while (Thread.getAllStackTraces().keys.any { it.name.startsWith("script-eval-") && it.isAlive }) {
        delay(20.milliseconds)
      }
    }
  }
}
