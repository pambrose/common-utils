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

package com.pambrose.common.script

import javax.script.ScriptException
import kotlin.time.Duration
import kotlin.time.toKotlinDuration
import kotlinx.coroutines.runBlocking

/**
 * Abstract base class for a pool of [AbstractExprEvaluator] instances.
 *
 * Each evaluator's context is reset once it has been returned [resetEvery] times, so engine state such as Kotlin's
 * REPL history cannot grow without bound. Resetting is not free: a fresh Kotlin REPL costs several times an evaluation,
 * so resetting on every return would make the pool slower than a lone evaluator. Between resets, a top-level
 * declaration an expression makes (such as `val y = 1; y > 0`) stays visible to the evaluator's later borrowers. A
 * reset clears variables and declarations, not the interpreter's own state or the JVM's: a module attribute an
 * expression sets in Jython, or a static field it sets anywhere, is still there for the next borrower. Subclasses
 * populate the pool with [populate] in their `init` block. [AbstractEnginePool] describes borrowing and closing.
 *
 * [eval] and [blockingEval] run the expression on the caller's thread and cannot be stopped once it starts: a timeout
 * or cancellation around them bounds only the wait for an evaluator. Their overloads that take a timeout run it on a
 * thread of their own and interrupt it when the timeout expires.
 *
 * @param T the concrete type of [AbstractExprEvaluator] managed by this pool
 * @param size the number of evaluator instances in the pool; must be positive
 * @param resetEvery how many times an evaluator is returned between resets of its context; 1 resets on every return
 * @throws IllegalArgumentException if [size] or [resetEvery] is not positive
 */
@Suppress("AbstractClassCanBeConcreteClass")
abstract class AbstractExprEvaluatorPool<T : AbstractExprEvaluator>(
  size: Int,
  val resetEvery: Int,
) : AbstractEnginePool<T>(size) {
  /**
   * Creates a pool that resets each evaluator's context every time it is returned.
   *
   * @param size the number of evaluator instances in the pool; must be positive
   */
  constructor(size: Int) : this(size, 1)

  init {
    require(resetEvery > 0) { "resetEvery must be positive, but was $resetEvery" }
  }

  override fun reset(instance: T) {
    if (++instance.returnsSinceReset >= resetEvery) {
      // A reset that throws gets the evaluator discarded, so the count only matters once it succeeds.
      instance.resetContext()
      instance.returnsSinceReset = 0
    }
  }

  /**
   * Evaluates [expr] by borrowing an evaluator from the pool, blocking the current thread until one is
   * available and recycling it afterwards.
   *
   * The pool is a bounded buffer of [size] evaluators, so this blocks when all are in use and waits for
   * one to be recycled. Do not call it more than [size] times concurrently, or from a context that
   * already holds the pool's only evaluator, or it can deadlock.
   *
   * The expression runs on the calling thread and cannot be stopped once it starts, so an expression that never
   * finishes blocks this thread, and holds its evaluator, for good. Use the overload that takes a timeout for
   * expressions that might not finish.
   *
   * @param expr the expression to evaluate
   * @return the boolean result of the evaluation
   * @throws ScriptException if the expression fails
   * @throws InterruptedException if the calling thread is interrupted while it waits for an evaluator
   */
  @Throws(ScriptException::class, InterruptedException::class)
  fun blockingEval(expr: String): Boolean =
    runBlocking {
      eval(expr)
    }

  /**
   * Like [blockingEval], but runs the expression on a thread of its own and fails with a [ScriptTimeoutException] if it
   * does not finish within [timeout]. See [eval] with a timeout; the wait for an evaluator does not count toward
   * [timeout].
   *
   * @param expr the expression to evaluate
   * @param timeout how long the expression may run; must be positive
   * @return the boolean result of the evaluation
   * @throws ScriptTimeoutException if the expression does not finish within [timeout]
   * @throws IllegalArgumentException if [timeout] is not positive
   */
  fun blockingEval(
    expr: String,
    timeout: Duration,
  ): Boolean =
    runBlocking {
      eval(expr, timeout)
    }

  /**
   * [blockingEval] with a timeout given as a [java.time.Duration], for Java callers: the overload taking a Kotlin
   * [Duration] cannot be called from Java.
   *
   * @param expr the expression to evaluate
   * @param timeout how long the expression may run; must be positive
   * @return the boolean result of the evaluation
   * @throws ScriptTimeoutException if the expression does not finish within [timeout]
   * @throws ScriptException if the expression fails
   * @throws InterruptedException if the calling thread is interrupted while it waits
   * @throws IllegalArgumentException if [timeout] is not positive
   */
  @Throws(ScriptException::class, InterruptedException::class)
  fun blockingEval(
    expr: String,
    timeout: java.time.Duration,
  ): Boolean = blockingEval(expr, timeout.toKotlinDuration())

  /**
   * Suspends until an evaluator can be borrowed from the pool, evaluates [expr], and recycles the
   * evaluator afterwards. Suspends (rather than blocking) when all [size] evaluators are in use.
   *
   * Only the wait for an evaluator is cancellable. The expression runs on the calling thread, so once it starts,
   * neither `withTimeout` nor cancelling the caller can stop it: it runs to completion, holding its evaluator. Use the
   * overload that takes a timeout for expressions that might not finish.
   *
   * @param expr the expression to evaluate
   * @return the boolean result of the evaluation
   * @throws kotlinx.coroutines.channels.ClosedReceiveChannelException if the pool has been closed
   */
  suspend fun eval(expr: String): Boolean = withInstance { it.eval(expr) }

  /**
   * Like [eval], but runs the expression on a thread of its own and waits at most [timeout] for it; the wait for an
   * evaluator does not count toward [timeout]. If the expression does not finish in time, its thread is interrupted,
   * the evaluator is taken out of the pool for good and a fresh one takes its place, and a [ScriptTimeoutException] is
   * thrown. Cancelling the caller while the expression runs stops it the same way.
   *
   * An engine that ignores the interrupt keeps the thread running until the expression returns, if it ever does; the
   * evaluator is closed then.
   *
   * @param expr the expression to evaluate
   * @param timeout how long the expression may run; must be positive
   * @return the boolean result of the evaluation
   * @throws ScriptTimeoutException if the expression does not finish within [timeout]
   * @throws IllegalArgumentException if [timeout] is not positive
   * @throws kotlinx.coroutines.channels.ClosedReceiveChannelException if the pool has been closed
   */
  suspend fun eval(
    expr: String,
    timeout: Duration,
  ): Boolean = withInstance(timeout) { it.eval(expr) }
}
