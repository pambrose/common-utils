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

/**
 * Thrown by a pool's timed evaluation, such as [AbstractExprEvaluatorPool.eval] with a timeout, when the evaluation does
 * not finish in time.
 *
 * By then the evaluation's thread has been interrupted, and its instance taken out of the pool for good: the pool
 * creates a fresh instance in its place. An engine that ignores the interrupt keeps running on that thread until the
 * script returns, if it ever does, and the instance is closed then.
 *
 * It is a [ScriptException], so code that already handles failed evaluations handles a timed-out one too.
 *
 * @param message the detail message
 */
class ScriptTimeoutException(
  message: String,
) : ScriptException(message)
