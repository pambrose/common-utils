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

import java.io.Closeable
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Abstract base class for a fixed-size pool of script engines, shared by [AbstractScriptPool] and
 * [AbstractExprEvaluatorPool].
 *
 * Uses a coroutine [Channel] as a bounded buffer of instances. Subclasses create the instances with [populate] in their
 * `init` block, borrow one with [withInstance], and prepare a returned instance for its next borrower in [reset]. An
 * instance handed to a borrower that is cancelled before it resumes goes back into the pool instead of being lost.
 * Closing the pool closes its instances.
 *
 * An instance the pool can no longer trust is closed and discarded rather than returned: one whose [reset] threw, and
 * one whose timed evaluation did not finish in time (see [withInstance] with a timeout). Its place is not lost: the
 * next borrower to take it gets a fresh instance from the factory given to [populate]. If creating that instance
 * throws, that borrower gets the exception and the place stays empty for the next borrower to try again, so the pool
 * keeps its [size], and no borrower waits for an instance that is gone.
 *
 * @param T the type of engine in the pool
 * @param size the number of instances in the pool; must be positive
 * @throws IllegalArgumentException if [size] is not positive
 */
abstract class AbstractEnginePool<T : AbstractEngine>(
  val size: Int,
) : Closeable {
  init {
    require(size > 0) { "Pool size must be positive, but was $size" }
  }

  // Bounded buffer holding the pool's free places. Private, so every instance goes out through borrow and back through
  // recycle.
  private val channel: Channel<Slot<T>> = Channel(size) { returnSlot(it) }

  // Creates the instance for a place whose instance was discarded. Set by populate, before any place is lent.
  @Volatile
  private var factory: (() -> T)? = null

  /**
   * Returns an approximate, point-in-time indication of whether every place in the pool is currently borrowed, so that
   * a borrower would have to wait. Delegates to [Channel.isEmpty], which is racy under concurrent borrow/recycle and may
   * return a stale result, so do not rely on it for correctness.
   */
  val isEmpty get() = channel.isEmpty

  /**
   * Prepares [instance] for its next borrower. Called each time an instance is returned to the pool. If it throws, the
   * instance is closed and discarded instead of returned, and a fresh instance takes its place.
   *
   * @param instance the instance being returned
   */
  protected abstract fun reset(instance: T)

  /**
   * Creates the pool's [size] instances with [factory] and adds them to the pool. If creating one fails, the instances
   * already created are closed, with any failure to close one attached to the original exception, before it
   * propagates. The pool keeps [factory] to replace any instance it later discards.
   *
   * @param factory creates one instance
   */
  protected fun populate(factory: () -> T) {
    val created: MutableList<T> = []
    runCatching { repeat(size) { created += factory() } }.exceptionOrNull()?.let { e ->
      created.forEach { instance -> runCatching { instance.close() }.exceptionOrNull()?.let(e::addSuppressed) }
      throw e
    }
    this.factory = factory
    created.forEach { channel.trySend(Slot(it)).getOrThrow() }
  }

  /**
   * Suspends until an instance can be borrowed, runs [block] with it on the calling thread, then resets it with [reset]
   * and returns it to the pool, even if [block] throws. If [reset] throws, the instance is closed and replaced instead,
   * and the reset's exception propagates to the caller, unless [block] threw too: then the block's exception
   * propagates, with the reset failure attached as suppressed. A failure to close that instance is attached to the
   * reset failure as suppressed. When the pool was closed while the instance was borrowed, returning it closes it, and
   * a failure to close it propagates the way a reset failure does.
   *
   * Only the wait to borrow is cancellable. [block] runs on the caller's thread, so once it starts, neither a timeout
   * around this call nor cancelling the caller can stop it; the overload that takes a timeout can.
   *
   * @param block the work to do with the borrowed instance
   * @return the result of [block]
   * @throws kotlinx.coroutines.channels.ClosedReceiveChannelException if the pool has been closed
   */
  protected suspend fun <R> withInstance(block: (T) -> R): R {
    val instance = borrow()
    // use() keeps the block's exception, with a recycling failure attached as suppressed.
    return AutoCloseable { recycle(instance) }.use { block(instance) }
  }

  /**
   * Like [withInstance], but runs [block] on a new thread and waits at most [timeout] for it to finish; the wait to
   * borrow does not count toward the timeout. If [block] finishes in time, its result or exception is returned as
   * [withInstance] would return it. Otherwise the thread is interrupted, the instance is taken out of the pool for
   * good, a fresh instance takes its place, and a [ScriptTimeoutException] is thrown. Cancelling the caller while
   * [block] runs does the same, except that the cancellation propagates instead.
   *
   * An engine that ignores the interrupt keeps the thread running until the script returns, if it ever does, and the
   * instance is closed then. [Duration.INFINITE] waits as long as [block] runs, but still lets a cancelled caller stop.
   *
   * @param timeout how long [block] may run; must be positive
   * @param block the work to do with the borrowed instance
   * @return the result of [block]
   * @throws ScriptTimeoutException if [block] does not finish within [timeout]
   * @throws IllegalArgumentException if [timeout] is not positive
   * @throws kotlinx.coroutines.channels.ClosedReceiveChannelException if the pool has been closed
   */
  protected suspend fun <R> withInstance(
    timeout: Duration,
    block: (T) -> R,
  ): R {
    require(timeout.isPositive()) { "timeout must be positive, but was $timeout" }
    val instance = borrow()
    val call =
      try {
        TimedCall(instance, block)
      } catch (e: Throwable) {
        recycleAfter(instance, e)
        throw e
      }
    val result = awaitWithin(call, timeout)
    return AutoCloseable { recycle(instance) }.use { result.getOrThrow() }
  }

  // Waits up to [timeout] for [call] and returns its outcome. If the timeout expires, or the caller is cancelled, while
  // the call still runs, the call is abandoned: its place goes back into the pool empty, and a ScriptTimeoutException,
  // or the cancellation, is thrown. A call that finished meanwhile counts as finished.
  private suspend fun <R> awaitWithin(
    call: TimedCall<T, R>,
    timeout: Duration,
  ): Result<R> {
    val outcome =
      try {
        withTimeoutOrNull(timeout) { call.await() }
      } catch (e: CancellationException) {
        if (call.abandon()) returnSlot(Slot(null)) else recycleAfter(call.instance, e)
        throw e
      }
    if (outcome == null && call.abandon()) {
      returnSlot(Slot(null))
      throw ScriptTimeoutException(
        "Evaluation did not finish within $timeout, so it was interrupted and its instance discarded",
      )
    }
    // When the timeout expired just as the block finished, the block's outcome counts.
    return outcome ?: call.outcome
  }

  // Suspends until a place is free and returns its instance, creating one first if the place is empty. If creating it
  // fails, the place goes back into the pool still empty, so the next borrower tries again.
  private suspend fun borrow(): T {
    val slot = channel.receive()
    slot.instance?.let { return it }
    try {
      return checkNotNull(factory) { "The pool was never populated" }()
    } catch (e: Throwable) {
      returnSlot(slot)
      throw e
    }
  }

  // Resets instance and returns it to the pool. An instance whose reset throws is closed instead, and its place goes
  // back empty, for a fresh instance, so that no borrower gets an instance that a failed reset left half-cleared. The
  // reset's exception propagates, with any failure to close the instance attached as suppressed.
  private fun recycle(instance: T) {
    runCatching { reset(instance) }.exceptionOrNull()?.let { e ->
      runCatching { instance.close() }.exceptionOrNull()?.let(e::addSuppressed)
      returnSlot(Slot(null))
      throw e
    }
    returnSlot(Slot(instance))
  }

  // Recycles instance once failure has stopped its borrower, attaching any recycling failure to it.
  private fun recycleAfter(
    instance: T,
    failure: Throwable,
  ) {
    runCatching { recycle(instance) }.exceptionOrNull()?.let(failure::addSuppressed)
  }

  // Puts slot back into the channel, or closes its instance once the pool has been closed.
  private fun returnSlot(slot: Slot<T>) {
    if (channel.trySend(slot).isFailure)
      slot.instance?.close()
  }

  /**
   * Closes the pool and the instances it holds. An instance still borrowed is closed when it is returned, and later
   * borrows throw [kotlinx.coroutines.channels.ClosedReceiveChannelException]. Every instance the pool holds is closed
   * even when closing one throws; the first failure then propagates, with the later ones attached as suppressed. An
   * instance whose timed evaluation was abandoned is closed when that evaluation returns, if it ever does.
   */
  override fun close() {
    channel.close()
    generateSequence { channel.tryReceive().getOrNull() }.mapNotNull { it.instance }.runEach { it.close() }
  }

  // Runs action on every element, even after it throws for an earlier one, then throws the first failure, with the
  // later ones attached to it as suppressed.
  private fun <E> Sequence<E>.runEach(action: (E) -> Unit) {
    val failures = mapNotNull { element -> runCatching { action(element) }.exceptionOrNull() }.toList()
    failures.firstOrNull()?.let { first ->
      failures.drop(1).forEach(first::addSuppressed)
      throw first
    }
  }

  // One of the pool's size places: it holds an instance, or none once the pool has discarded the one it held.
  private class Slot<T>(
    val instance: T?,
  )
}
