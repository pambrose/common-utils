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
import javax.script.ScriptEngine
import javax.script.ScriptEngineManager
import javax.script.ScriptException

/**
 * Abstract base class that wraps a JSR 223 [ScriptEngine], resolved by file extension or created by the subclass.
 *
 * Subclasses usually specify the script language via the `extension` constructor parameter (e.g., `"kts"` for Kotlin,
 * `"py"` for Python, `"java"` for Java). One that needs an engine the extension lookup cannot give it, such as a
 * subclass of the registered engine, passes the engine itself instead.
 */
@Suppress("AbstractClassCanBeConcreteClass")
abstract class AbstractEngine : Closeable {
  /** The underlying JSR 223 script engine. */
  protected val scriptEngine: ScriptEngine

  /**
   * Wraps the engine registered for [extension].
   *
   * @param extension the file extension used to look up the script engine (e.g., `"kts"`, `"py"`, `"java"`)
   * @throws ScriptException if no engine is found for the given extension
   */
  constructor(extension: String) {
    scriptEngine =
      scriptManager.getEngineByExtension(extension)
        ?: ScriptEngineManager().getEngineByExtension(extension)
        ?: throw ScriptException("Unrecognized script extension: $extension")
  }

  /**
   * Wraps [scriptEngine], which the subclass created itself rather than looking it up by extension.
   *
   * @param scriptEngine the engine to wrap
   */
  protected constructor(scriptEngine: ScriptEngine) {
    this.scriptEngine = scriptEngine
  }

  /**
   * The underlying JSR 223 script engine for this extension.
   *
   * Using it directly bypasses the variable bindings and context resets that this class manages.
   */
  @Deprecated(
    "Using the engine directly bypasses variable bindings and context resets; " +
      "use the evaluation and resetContext methods instead.",
  )
  val engine: ScriptEngine get() = scriptEngine

  /**
   * Throws a [ScriptException] if [code] must not be evaluated. The default rejects literal JVM-termination calls with
   * [ScriptGuards] on a best-effort basis; subclasses add checks for their language.
   *
   * @param code the code about to be evaluated
   */
  protected open fun checkCode(code: String) = ScriptGuards.checkNoJvmExit(code)

  /** Releases resources held by the engine. The default does nothing; engines that hold resources override it. */
  override fun close() {
    // Nothing to release by default.
  }

  @Deprecated(
    "This companion object has no public members. It becomes private in 6.0.0.",
    level = DeprecationLevel.WARNING,
  )
  companion object {
    // Discovers engines with this library's class loader. The no-argument constructor would use the context class
    // loader of whichever thread happened to construct the first engine, and keep it for every later lookup. An engine
    // visible only to the current thread's context class loader is still found, by the fallback above.
    private val scriptManager by lazy { ScriptEngineManager(AbstractEngine::class.java.classLoader) }
  }
}
