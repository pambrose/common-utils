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

package com.pambrose.util

import io.kotest.assertions.withClue
import io.kotest.matchers.comparables.shouldBeLessThan
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

// The longest input is at least REFERENCE_RATIO times the length of the input it is compared with.
private const val REFERENCE_RATIO = 4
private const val MAX_SLOWDOWN = 10
private const val ATTEMPTS = 3
private val MIN_TIMED = 20.milliseconds
private val DEFAULT_HANG_BOUND = 10.seconds

/**
 * Fails unless [run] takes time linear in the length of its subject, for a subject of each of [lengths], which ascend.
 *
 * Each subject is compared with the latest one at most a quarter of its length: a linear operation takes about 4 times
 * as long on it, a quadratic one about 16 times, and one with k nested backtracking loops about 4^k times. A subject
 * fails when it takes [MAX_SLOWDOWN] times as long as that one. A fixed bound instead failed a linear scan on a slow
 * platform: Kotlin/Native's debug test binary took 1.16 s over 677,450 characters on a busy macOS runner. Only a
 * subject that took [MIN_TIMED] is compared with, since timer and scheduler noise swamp a shorter time, so on a fast
 * platform a regression fails once its times reach that. [hangBound] caps every subject, so a regression fails instead
 * of running on to the longest; [lengths] must grow slowly enough that the first subject past it still finishes.
 *
 * A run over its bound is repeated, up to [ATTEMPTS] runs in all, and the first within it counts (or the closest to it,
 * when none is). Each repeat first times the shorter subject again, so both times come from the same moment: a machine
 * that turns busy after the shorter subject was timed slows every attempt, and against the old time they would all
 * fail. A run past [hangBound] isn't repeated. [run] may make its own assertions, which fail with [describe]'s text and
 * the length as their clue.
 */
internal fun <S> shouldTakeLinearTime(
  lengths: Sequence<Int>,
  subjectOf: (length: Int) -> S,
  describe: (subject: S) -> String,
  hangBound: Duration = DEFAULT_HANG_BOUND,
  run: (subject: S) -> Unit,
) {
  val earlier = mutableListOf<Timed<S>>()
  for (length in lengths) {
    val subject = subjectOf(length)
    val reference = earlier.lastOrNull { it.length * REFERENCE_RATIO <= length }
    val label = "${describe(subject)} at length $length"
    val attempt = withClue(label) { attemptOn(subject, reference, hangBound, run) }
    val compared = reference?.let { ", and at length ${it.length} took ${attempt.referenceTime}" }.orEmpty()
    withClue("$label took ${attempt.elapsed}$compared") {
      attempt.elapsed shouldBeLessThan attempt.bound
    }
    earlier += Timed(length, subject, attempt.elapsed)
  }
}

private class Timed<S>(
  val length: Int,
  val subject: S,
  val elapsed: Duration,
)

private class Attempt(
  val elapsed: Duration,
  val bound: Duration,
  val referenceTime: Duration?,
) {
  fun isRepeatable(hangBound: Duration): Boolean = elapsed in bound..<hangBound
}

private fun <S> attemptOn(
  subject: S,
  reference: Timed<S>?,
  hangBound: Duration,
  run: (subject: S) -> Unit,
): Attempt {
  val first = Attempt(
    elapsed = measureTime { run(subject) },
    bound = reference?.elapsed?.takeIf { it >= MIN_TIMED }?.let { boundFrom(it, hangBound) } ?: hangBound,
    referenceTime = reference?.elapsed,
  )
  val attempts = mutableListOf(first)
  while (reference != null && attempts.size < ATTEMPTS && attempts.last().isRepeatable(hangBound)) {
    val referenceTime = measureTime { run(reference.subject) }
    attempts += Attempt(measureTime { run(subject) }, boundFrom(referenceTime, hangBound), referenceTime)
  }
  return attempts.minBy { it.elapsed / it.bound }
}

private fun boundFrom(
  referenceTime: Duration,
  hangBound: Duration,
): Duration = minOf(hangBound, referenceTime * MAX_SLOWDOWN)
