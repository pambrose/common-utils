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

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.incrementAndFetch
import kotlinx.coroutines.CompletableDeferred

/**
 * Runs `block(instance)` on a new daemon thread, so that its caller can stop waiting for it, which it cannot do for an
 * engine call on its own thread.
 *
 * Exactly one side decides what becomes of [instance]. If the block finishes first, the instance is the caller's again,
 * to recycle as usual. If the caller [abandon]s the call first, the thread is interrupted, and whenever the block
 * finally returns, the thread closes the instance, which nothing else then uses.
 *
 * @param instance the instance [block] uses
 * @param block the work to run
 */
internal class TimedCall<T : AutoCloseable, R>(
  val instance: T,
  block: (T) -> R,
) {
  // Set by whichever side decides the instance's fate first: the thread when the block finishes, or abandon().
  private val claimed = AtomicBoolean(false)

  // Completed before the thread claims the instance, so the outcome is there whenever abandon() returns false.
  private val finished = CompletableDeferred<Result<R>>()

  private val thread =
    Thread({ run(block) }, "script-eval-${threadCount.incrementAndFetch()}").apply { isDaemon = true }

  init {
    thread.start()
  }

  // The block's outcome, once it has finished.
  val outcome: Result<R> get() = finished.getCompleted()

  private fun run(block: (T) -> R) {
    val _ = finished.complete(runCatching { block(instance) })
    if (!claimed.compareAndSet(false, true))
      runCatching { instance.close() }.exceptionOrNull()?.let { e ->
        logger.warn(e) { "Failed to close an instance whose evaluation was abandoned" }
      }
  }

  /** Suspends until the block finishes, and returns its outcome. Cancellable: a cancelled caller stops waiting. */
  suspend fun await(): Result<R> = finished.await()

  /**
   * Abandons the call, unless the block has already finished, and interrupts its thread.
   *
   * @return `true` if the call was abandoned, `false` if the block had already finished, so its outcome is available
   */
  fun abandon(): Boolean =
    claimed.compareAndSet(false, true).also { abandoned ->
      if (abandoned) thread.interrupt()
    }

  private companion object {
    private val logger = KotlinLogging.logger {}

    val threadCount = AtomicLong(0)
  }
}
