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

@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction", "InjectDispatcher")

package com.pambrose.common.script

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.script.ScriptException
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTime
import kotlin.time.toJavaDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tests for the pools' timed evaluations (SA-017), run on [FakeEvaluatorPool] and [FakeScriptPool] so that no compiler
 * starts. A plain evaluation runs on its caller's thread, so neither a timeout nor a cancellation could stop it, and a
 * runaway one kept its instance for good. A timed evaluation runs on a thread of its own, which is interrupted when the
 * timeout expires, and the pool replaces the instance.
 *
 * The evaluations that time out sleep or wait far longer than any bound checked here, so a timeout that did not work
 * fails a bound rather than passing slowly. The bounds themselves are generous, for slow CI runners.
 */
class AbstractEnginePoolTimeoutTests : StringSpec() {
  init {
    timedEvalTests()
    timeoutTests()
    cancellationTests()
    abandonedInstanceTests()
    timedScriptPoolTests()
    blockingEvalTests()
    blockingEvalInterruptTests()
  }

  private fun abandonedInstanceTests() {
    // The thread that closes an abandoned instance has no caller to report to, so a failure to close it is logged.
    "a failure to close an abandoned instance neither escapes nor stops the pool" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1, failClose = true)
        val release = CountDownLatch(1)
        val stuck = pool.created.single()
        stuck.onCheck = { awaitIgnoringInterrupts(release) }
        shouldThrow<ScriptTimeoutException> { pool.eval("true", SHORT) }

        release.countDown()
        awaitTrue { stuck.closed }
        pool.eval("true", TIMEOUT) shouldBe true
        pool.created.size shouldBe 2
      }
    }

    "an abandoned instance is closed when its evaluation returns, even after the pool is closed" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val release = CountDownLatch(1)
        val stuck = pool.created.single()
        stuck.onCheck = { awaitIgnoringInterrupts(release) }
        shouldThrow<ScriptTimeoutException> { pool.eval("true", SHORT) }

        pool.close()
        stuck.closed shouldBe false
        release.countDown()
        awaitTrue { stuck.closed }
      }
    }
  }

  private fun timedEvalTests() {
    "a timed evaluation that finishes in time returns its result and recycles the instance" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        pool.eval("true", TIMEOUT) shouldBe true
        pool.eval("false", TIMEOUT) shouldBe false
        pool.created.size shouldBe 1
        pool.created.single().closed shouldBe false
      }
    }

    "a timed evaluation runs on a thread of its own" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val evaluator = AtomicReference<Thread?>(null)
        pool.created.single().onCheck = { evaluator.store(Thread.currentThread()) }
        pool.eval("true", TIMEOUT) shouldBe true
        evaluator.load() shouldNotBe null
        evaluator.load() shouldNotBe Thread.currentThread()
      }
    }

    "a timed evaluation's failure propagates, and its instance is recycled" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        shouldThrow<ScriptException> { pool.eval("unknown", TIMEOUT) }.message shouldBe "Cannot evaluate: unknown"
        pool.eval("true", TIMEOUT) shouldBe true
        pool.created.size shouldBe 1
      }
    }

    "a timeout must be positive" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        shouldThrow<IllegalArgumentException> { pool.eval("true", Duration.ZERO) }.message shouldBe
          "timeout must be positive, but was 0s"
        shouldThrow<IllegalArgumentException> { pool.blockingEval("true", (-1).seconds) }
        // Nothing was borrowed, so the only instance is still there.
        pool.eval("true") shouldBe true
      }
    }
  }

  private fun timeoutTests() {
    "an evaluation that runs past its timeout fails with ScriptTimeoutException and is interrupted" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val interrupted = CountDownLatch(1)
        pool.created.single().onCheck = { sleepUntilInterrupted(interrupted) }
        val elapsed =
          measureTime {
            shouldThrow<ScriptTimeoutException> { pool.eval("true", SHORT) }.message shouldBe
              "Evaluation did not finish within 200ms, so it was interrupted and its instance discarded"
          }
        elapsed shouldBeLessThan MAX_ELAPSED
        withContext(Dispatchers.IO) { interrupted.await(LATCH_SECS, TimeUnit.SECONDS) } shouldBe true
      }
    }

    "a timed-out instance never goes back into the pool, which replaces it" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val release = CountDownLatch(1)
        val stuck = pool.created.single()
        stuck.onCheck = { awaitIgnoringInterrupts(release) }
        shouldThrow<ScriptTimeoutException> { pool.eval("true", SHORT) }

        // A size-1 pool still waiting for the stuck instance would suspend here until the timeout.
        pool.eval("true") shouldBe true
        pool.created.size shouldBe 2
        stuck.closed shouldBe false

        // Once the stuck evaluation finally returns, its instance is closed rather than returned.
        release.countDown()
        awaitTrue { stuck.closed }
        repeat(2) { pool.borrow { evaluator -> evaluator.index } shouldBe 1 }
      }
    }
  }

  private fun cancellationTests() {
    // Before SA-017 a cancelled caller kept waiting for the evaluation, which kept its instance.
    "cancelling the caller of a timed evaluation interrupts it and replaces the instance" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val interrupted = CountDownLatch(1)
        pool.created.single().onCheck = { sleepUntilInterrupted(interrupted) }
        // With an infinite timeout, only the caller's own cancellation can end the wait.
        val elapsed = measureTime { withTimeoutOrNull(SHORT) { pool.eval("true", Duration.INFINITE) } shouldBe null }
        elapsed shouldBeLessThan MAX_ELAPSED
        withContext(Dispatchers.IO) { interrupted.await(LATCH_SECS, TimeUnit.SECONDS) } shouldBe true
        pool.eval("true") shouldBe true
        pool.created.size shouldBe 2
      }
    }

    "a timed caller cancelled while it waits to borrow neither starts an evaluation nor discards an instance" {
      withTimeout(TIMEOUT) {
        val pool = FakeEvaluatorPool(size = 1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        pool.created.single().onCheck = {
          entered.countDown()
          release.await(LATCH_SECS, TimeUnit.SECONDS)
        }
        val holder = launch(Dispatchers.IO) { pool.eval("true") }
        withContext(Dispatchers.IO) { entered.await(LATCH_SECS, TimeUnit.SECONDS) } shouldBe true

        withTimeoutOrNull(SHORT) { pool.eval("true", TIMEOUT) } shouldBe null

        release.countDown()
        holder.join()
        pool.created.single().onCheck = {}
        pool.eval("true", TIMEOUT) shouldBe true
        pool.created.size shouldBe 1
      }
    }
  }

  private fun timedScriptPoolTests() {
    "a script pool's timed eval interrupts a block that runs too long, and replaces its instance" {
      withTimeout(TIMEOUT) {
        val pool = FakeScriptPool(size = 1, nullGlobalContext = false)
        val first = pool.eval { this }
        val interrupted = CountDownLatch(1)
        shouldThrow<ScriptTimeoutException> { pool.eval(SHORT) { sleepUntilInterrupted(interrupted) } }
        withContext(Dispatchers.IO) { interrupted.await(LATCH_SECS, TimeUnit.SECONDS) } shouldBe true

        pool.eval(TIMEOUT) {
          add("x", 1)
          eval("x")
        } shouldBe 1
        (pool.eval { this } === first) shouldBe false
      }
    }
  }

  // blockingEval with a Kotlin Duration, and the overload for Java callers, who cannot pass one.
  private fun blockingEvalTests() {
    val overloads =
      listOf<Pair<String, FakeEvaluatorPool.(Duration) -> Boolean>>(
        "a timeout" to { timeout -> blockingEval("true", timeout) },
        "a java.time.Duration timeout" to { timeout -> blockingEval("true", timeout.toJavaDuration()) },
      )
    overloads.forEach { (kind, evalWithin) ->
      "blockingEval with $kind fails with ScriptTimeoutException" {
        withTimeout(TIMEOUT) {
          val pool = FakeEvaluatorPool(size = 1)
          val interrupted = CountDownLatch(1)
          pool.created.single().onCheck = { sleepUntilInterrupted(interrupted) }
          withContext(Dispatchers.IO) {
            shouldThrow<ScriptTimeoutException> { pool.evalWithin(SHORT) }.message shouldBe
              "Evaluation did not finish within 200ms, so it was interrupted and its instance discarded"
            pool.evalWithin(TIMEOUT) shouldBe true
          }
          pool.created.size shouldBe 2
        }
      }
    }

    // Without the declaration, javac rejects a catch of either around the call as unreachable.
    "both blockingEval overloads declare what a Java caller must catch" {
      listOf(
        arrayOf(String::class.java),
        arrayOf(String::class.java, java.time.Duration::class.java),
      ).forEach { params ->
        AbstractExprEvaluatorPool::class.java
          .getMethod("blockingEval", *params)
          .exceptionTypes.toList() shouldBe [ScriptException::class.java, InterruptedException::class.java]
      }
    }
  }

  private fun blockingEvalInterruptTests() {
    "interrupting a blockingEval caller waiting for an evaluator throws InterruptedException" {
      val pool = FakeEvaluatorPool(size = 1)
      val entered = CountDownLatch(1)
      val release = CountDownLatch(1)
      pool.created.single().onCheck = {
        entered.countDown()
        release.await(LATCH_SECS, TimeUnit.SECONDS)
      }
      val holder = thread { pool.blockingEval("true") }
      entered.await(LATCH_SECS, TimeUnit.SECONDS) shouldBe true

      val failure = AtomicReference<Throwable?>(null)
      val waiter = thread { failure.store(runCatching { pool.blockingEval("true") }.exceptionOrNull()) }
      waiter.interrupt()
      waiter.join(MAX_ELAPSED.inWholeMilliseconds)
      waiter.isAlive shouldBe false
      failure.load().shouldBeInstanceOf<InterruptedException>()

      // The interrupted waiter took nothing, so the pool gets its evaluator back.
      release.countDown()
      holder.join(MAX_ELAPSED.inWholeMilliseconds)
      pool.created.single().onCheck = {}
      withTimeout(TIMEOUT) { pool.eval("true") } shouldBe true
    }

    "interrupting a Java-style blockingEval caller throws InterruptedException and stops the evaluation" {
      val pool = FakeEvaluatorPool(size = 1)
      val started = CountDownLatch(1)
      val interrupted = CountDownLatch(1)
      pool.created.single().onCheck = {
        started.countDown()
        sleepUntilInterrupted(interrupted)
      }
      val failure = AtomicReference<Throwable?>(null)
      val caller =
        thread {
          failure.store(runCatching { pool.blockingEval("true", TIMEOUT.toJavaDuration()) }.exceptionOrNull())
        }
      started.await(LATCH_SECS, TimeUnit.SECONDS) shouldBe true
      caller.interrupt()
      caller.join(MAX_ELAPSED.inWholeMilliseconds)
      caller.isAlive shouldBe false
      failure.load().shouldBeInstanceOf<InterruptedException>()
      interrupted.await(LATCH_SECS, TimeUnit.SECONDS) shouldBe true
    }
  }

  private companion object {
    val TIMEOUT = 30.seconds
    val SHORT = 200.milliseconds

    // Far below the hour the timed-out evaluations would otherwise run for, and generous for slow runners.
    val MAX_ELAPSED = 15.seconds
    const val LATCH_SECS = 15L
    const val HOUR_MILLIS = 3_600_000L

    // Sleeps far longer than any test waits, and counts down interrupted when the sleep is interrupted.
    fun sleepUntilInterrupted(interrupted: CountDownLatch) {
      try {
        Thread.sleep(HOUR_MILLIS)
      } catch (e: InterruptedException) {
        interrupted.countDown()
        throw e
      }
    }

    // Waits for release, as an engine that ignores interrupts would keep running, but gives up after a while, so a
    // failing test does not leave the thread behind for good.
    fun awaitIgnoringInterrupts(release: CountDownLatch) {
      val deadline = TimeSource.Monotonic.markNow() + TIMEOUT
      while (deadline.hasNotPassedNow()) {
        try {
          if (release.await(LATCH_SECS, TimeUnit.SECONDS)) return
        } catch (_: InterruptedException) {
          // An engine that ignores interrupts keeps running.
        }
      }
    }

    suspend fun awaitTrue(condition: () -> Boolean) {
      while (!condition()) delay(10.milliseconds)
    }
  }
}
