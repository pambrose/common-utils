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

package com.pambrose.common.util;

import java.util.Random;

public class MiscJavaFuncs {
  private static final Random random = new Random();

  /**
   * Returns a random int between 0 (inclusive) and {@code upper} (exclusive).
   *
   * <p>It draws from a shared {@link java.util.Random}, which is <b>not cryptographically secure</b>: do not use it
   * for tokens, IDs, salts or anything else an attacker must not guess. Use {@code randomId()} or
   * {@code newByteArraySalt()}, which draw from {@link java.security.SecureRandom}, instead.
   *
   * @param upper the exclusive upper bound, which must be positive
   * @return the random value
   */
  public static int random(int upper) {
    return random.nextInt(upper);
  }

  /**
   * Returns a random long between 0 (inclusive) and {@code upper} (exclusive).
   *
   * <p>It draws from a shared {@link java.util.Random}, which is <b>not cryptographically secure</b>: do not use it
   * for tokens, IDs, salts or anything else an attacker must not guess. Use {@code randomId()} or
   * {@code newByteArraySalt()}, which draw from {@link java.security.SecureRandom}, instead.
   *
   * @param upper the exclusive upper bound, which must be positive
   * @return the random value
   */
  public static long random(long upper) {
    return random.nextLong(upper);
  }

  public static void sleepSecs(long time) {
    // Checked before converting: the clamp below guards only positive overflow, and a large negative value
    // overflows to 0 or to a huge positive sleep instead of reaching Thread.sleep's own negative check.
    if (time < 0) {
      throw new IllegalArgumentException("timeout value is negative");
    }
    sleepMillis(Math.min(time, Long.MAX_VALUE / 1000) * 1000);
  }

  public static void sleepMillis(long time) {
    try {
      Thread.sleep(time);
    } catch (InterruptedException e) {
      // Thread.sleep clears the interrupt flag when it throws; restore it so callers can
      // still detect the interruption. An interrupted sleep is a normal cancellation
      // signal, not an error, so we do not log a stack trace.
      Thread.currentThread().interrupt();
    }
  }
}
