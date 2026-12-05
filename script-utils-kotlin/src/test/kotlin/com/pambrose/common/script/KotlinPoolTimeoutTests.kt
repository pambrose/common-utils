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
 * Tests, on the real Kotlin engine, of the pools' timed evaluations (SA-017). Each timeout covers compiling the snippet
 * as well as running it, and the snippets sleep for an hour, so the timeout expires however slowly the runner compiles,
 * and a timeout that did not stop the snippet fails a bound instead of passing slowly.
 */
class KotlinPoolTimeoutTests : StringSpec() {
  init {
    timeoutTests()
  }

  private fun timeoutTests() {
    "a timed Kotlin evaluation that runs past its timeout is interrupted, and the pool replaces its evaluator" {
      withTimeout(TIMEOUT) {
        KotlinExprEvaluatorPool(size = 1).use { pool ->
          val elapsed =
            measureTime {
              shouldThrow<ScriptTimeoutException> { pool.eval("Thread.sleep(3_600_000); true", SHORT) }
            }
          elapsed shouldBeLessThan MAX_ELAPSED

          // A size-1 pool still waiting for the stuck evaluator would wait here until the timeout.
          pool.eval("1 > 0") shouldBe true
          // The REPL keeps what a timed call, on a thread of its own, declares for a later call on the caller's thread.
          pool.eval("val y = 1; y < 0", TIMEOUT) shouldBe false
          pool.eval("y > 0") shouldBe true
        }
      }
    }

    "a Kotlin script pool's timed eval interrupts a script that runs past its timeout" {
      withTimeout(TIMEOUT) {
        KotlinScriptPool(size = 1, nullGlobalContext = false).use { pool ->
          shouldThrow<ScriptTimeoutException> { pool.eval(SHORT) { eval("Thread.sleep(3_600_000)") } }

          pool.eval(TIMEOUT) {
            add("x", 41)
            eval("x + 1")
          } shouldBe 42
        }
      }
    }
  }

  private companion object {
    val TIMEOUT = 120.seconds
    val SHORT = 5.seconds

    // Far below the hour the snippets sleep for, and generous for slow runners.
    val MAX_ELAPSED = 30.seconds
  }
}
