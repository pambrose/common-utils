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

import ch.obermuhlner.scriptengine.java.Isolation
import ch.obermuhlner.scriptengine.java.JavaCompiledScript
import ch.obermuhlner.scriptengine.java.JavaScriptEngine
import ch.obermuhlner.scriptengine.java.MemoryFileManager
import ch.obermuhlner.scriptengine.java.constructor.ConstructorStrategy
import ch.obermuhlner.scriptengine.java.constructor.DefaultConstructorStrategy
import ch.obermuhlner.scriptengine.java.execution.DefaultExecutionStrategy
import ch.obermuhlner.scriptengine.java.execution.ExecutionStrategy
import ch.obermuhlner.scriptengine.java.execution.ExecutionStrategyFactory
import ch.obermuhlner.scriptengine.java.name.DefaultNameStrategy
import ch.obermuhlner.scriptengine.java.name.NameStrategy
import java.lang.reflect.Constructor
import javax.script.ScriptException
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.StandardLocation
import javax.tools.ToolProvider

/**
 * A [JavaScriptEngine] whose [compile] closes the compiler's standard file manager once the script's class is loaded.
 *
 * java-scriptengine 2.0.0 opens a standard file manager for every compilation and never closes it, and the file manager
 * keeps every jar on the classpath it read open, so each evaluation left one file descriptor per classpath jar open
 * until garbage collection. This compiles the same way, then closes the file manager: the class loader that loads the
 * script's classes holds their bytes in memory, so nothing needs the file manager afterwards.
 *
 * The strategies, isolation, and execution class loader that [compile] reads are private to [JavaScriptEngine], so each
 * setter records its value here too, and the defaults below match the engine's own.
 */
internal class ClosingJavaScriptEngine : JavaScriptEngine() {
  private var nameStrategy: NameStrategy = DefaultNameStrategy()
  private var constructorStrategy: ConstructorStrategy = DefaultConstructorStrategy.byDefaultConstructor()
  private var executionStrategyFactory = ExecutionStrategyFactory { DefaultExecutionStrategy(it) }
  private var isolation = Isolation.CallerClassLoader

  // JavaScriptEngine's default is getClass().getClassLoader(), which for this subclass is this class's loader.
  private var executionClassLoader: ClassLoader = javaClass.classLoader

  override fun setNameStrategy(nameStrategy: NameStrategy) {
    super.setNameStrategy(nameStrategy)
    this.nameStrategy = nameStrategy
  }

  override fun setConstructorStrategy(constructorStrategy: ConstructorStrategy) {
    super.setConstructorStrategy(constructorStrategy)
    this.constructorStrategy = constructorStrategy
  }

  override fun setExecutionStrategyFactory(executionStrategyFactory: ExecutionStrategyFactory) {
    super.setExecutionStrategyFactory(executionStrategyFactory)
    this.executionStrategyFactory = executionStrategyFactory
  }

  override fun setExecutionClassLoader(executionClassLoader: ClassLoader) {
    super.setExecutionClassLoader(executionClassLoader)
    this.executionClassLoader = executionClassLoader
  }

  override fun setIsolation(isolation: Isolation) {
    super.setIsolation(isolation)
    this.isolation = isolation
  }

  /**
   * Compiles [script] as [JavaScriptEngine.compile] does, but closes the standard file manager once the class is
   * loaded.
   *
   * @throws ScriptException if [script] fails to compile, or no Java compiler is available
   */
  override fun compile(script: String): JavaCompiledScript {
    val compiler =
      ToolProvider.getSystemJavaCompiler() ?: throw ScriptException("No Java compiler is available: run on a JDK")
    val diagnostics = DiagnosticCollector<JavaFileObject>()
    val fullClassName = nameStrategy.getFullName(script)
    val clazz =
      compiler.getStandardFileManager(diagnostics, null, null).use { standardFileManager ->
        val parentClassLoader = executionClassLoader.takeIf { isolation == Isolation.CallerClassLoader }
        val fileManager = MemoryFileManager(standardFileManager, parentClassLoader)
        val source =
          fileManager.createSourceFileObject(null, NameStrategy.extractSimpleName(fullClassName), script)
        if (!compiler.getTask(null, fileManager, diagnostics, null, null, listOf(source)).call())
          throw ScriptException(diagnostics.diagnostics.joinToString("\n"))
        try {
          fileManager.getClassLoader(StandardLocation.CLASS_OUTPUT).loadClass(fullClassName)
        } catch (e: ClassNotFoundException) {
          throw ScriptException(e)
        }
      }
    val instance = constructorStrategy.construct(clazz)
    return compiledScriptConstructor.newInstance(this, clazz, instance, executionStrategyFactory.create(clazz))
  }

  private companion object {
    // JavaCompiledScript's only constructor is package-private. java-scriptengine has no module descriptor, so it is
    // in the unnamed module on the classpath and an automatic module, whose packages are all open, on the module path.
    val compiledScriptConstructor: Constructor<JavaCompiledScript> by lazy {
      JavaCompiledScript::class.java
        .getDeclaredConstructor(
          JavaScriptEngine::class.java,
          Class::class.java,
          Any::class.java,
          ExecutionStrategy::class.java,
        ).apply { isAccessible = true }
    }
  }
}
