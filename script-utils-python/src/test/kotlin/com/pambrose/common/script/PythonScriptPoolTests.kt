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

// DEPRECATION: the nullGlobalContext test reads the deprecated public engine.
@file:Suppress("DEPRECATION")

package com.pambrose.common.script

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import javax.script.ScriptContext.GLOBAL_SCOPE
import javax.script.ScriptException
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/**
 * Tests for the borrow/recycle and context-reset contracts of [PythonScriptPool].
 *
 * A pool size of 1 is used deliberately: any failure to recycle (on success OR on exception)
 * drains the pool, which a subsequent borrow would expose. Kotest test bodies are already
 * suspending, so the pool's `suspend` APIs are called directly. Each body is wrapped in
 * [withTimeout] so that a recycle regression (which would otherwise suspend the next
 * `channel.receive()` forever) fails fast instead of hanging until the CI wall-clock kills the job.
 *
 * The `eval` calls below execute fixed literal Python snippets in-process via the Jython engine;
 * script evaluation is the API under test, so no untrusted input is involved.
 */
class PythonScriptPoolTests : StringSpec() {
  init {
    recycleTests()
    lifecycleTests()
    nullGlobalContextTests()
  }

  private fun recycleTests() {
    "python script pool eagerly creates the requested number of instances" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 2, nullGlobalContext = false)
        pool.size shouldBe 2
        pool.isEmpty shouldBe false
      }
    }

    "python script pool of size 1 can be reused repeatedly (recycle on success)" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = false)
        repeat(5) { i ->
          pool.eval { eval("$i + 1") } shouldBe i + 1
        }
      }
    }

    "python script pool recycles the instance and resets context when the eval block throws" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = false)

        shouldThrow<RuntimeException> {
          pool.eval {
            add("leak", 1) // mutate the context before throwing, to test reset on the exception path
            throw RuntimeException("boom")
          }
        }

        // The single instance was returned (else the next borrow would hang)...
        pool.isEmpty shouldBe false
        // ...and resetContext ran on recycle even though the block threw, so "leak" is unbound.
        shouldThrow<ScriptException> { pool.eval { eval("leak") } }
        pool.eval { eval("40 + 2") } shouldBe 42
      }
    }

    "python script pool resets context between borrows (a var added in one eval is gone in the next)" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = false)

        pool.eval {
          add("x", 99)
          eval("x")
        } shouldBe 99

        shouldThrow<ScriptException> {
          pool.eval { eval("x") }
        }
      }
    }

    // SA-018: a reset swaps the script context, which holds the variables; the interpreter's own state, such as its
    // loaded modules, stays. The README says so rather than promising full isolation.
    "python script pool resets do not clear module state, which carries over to the next borrower" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        PythonScriptPool(size = 1, nullGlobalContext = false).use { pool ->
          pool.eval {
            add("secret", "s3cret")
            eval("import string\nstring.cached_key = secret")
          }

          pool.eval {
            shouldThrow<ScriptException> { eval("secret") }
            eval("__import__('string').cached_key")
          } shouldBe "s3cret"
        }
      }
    }
  }

  private fun lifecycleTests() {
    "python script pool isEmpty is true while borrowed and false after recycle" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = false)
        pool.isEmpty shouldBe false

        pool.eval {
          pool.isEmpty shouldBe true // the sole instance is borrowed for the duration of the block
          eval("1 + 1")
        } shouldBe 2

        pool.isEmpty shouldBe false
      }
    }

    "closing a python script pool fails later borrows" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = false)
        pool.close()
        shouldThrow<ClosedReceiveChannelException> { pool.eval { eval("1") } }
      }
    }
  }

  private fun nullGlobalContextTests() {
    "python script pool with nullGlobalContext true still evaluates" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        val pool = PythonScriptPool(size = 1, nullGlobalContext = true)
        pool.eval { eval("2 ** 3") } shouldBe 8
      }
    }

    "python script pool keeps the global context null for recycled instances" {
      withTimeout(TIMEOUT_MS.milliseconds) {
        PythonScriptPool(size = 1, nullGlobalContext = true).use { pool ->
          // A size-1 pool lends the same instance each time, so every borrow after the first gets a recycled one.
          repeat(3) { i ->
            pool.eval {
              add("x", i)
              eval("x * 2") shouldBe i * 2
              engine.getBindings(GLOBAL_SCOPE)
            } shouldBe null
          }
        }
      }
    }
  }

  companion object {
    // Generous enough for the Jython engine init, but bounded so a broken recycle fails
    // fast instead of hanging.
    private const val TIMEOUT_MS = 30_000L
  }
}
