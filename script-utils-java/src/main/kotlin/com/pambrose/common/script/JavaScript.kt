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
import ch.obermuhlner.scriptengine.java.JavaScriptEngine
import io.github.oshai.kotlinlogging.KotlinLogging
import javax.lang.model.SourceVersion
import javax.script.ScriptContext
import javax.script.ScriptException
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.KTypeProjection
import kotlin.reflect.KVariance

// https://github.com/eobermuhlner/java-scriptengine
// https://gitter.im/java-scriptengine/community

/**
 * A script engine wrapper for dynamically compiling and evaluating Java source code.
 *
 * Supports adding named variables with type parameters, import declarations, and
 * configurable isolation levels. The Java engine needs a global scope: [resetForReuse] always keeps one, while
 * `resetContext(true)` removes it, after which [evalScript] fails.
 *
 * Variable declarations use fully-qualified type names, so they need no imports. A value whose runtime class cannot be
 * named, such as the private list class behind `listOf(1, 2)`, is declared as its nearest public class or interface.
 * A use-site `out T` or `in T` type argument is declared as `? extends T` or `? super T`.
 *
 * Common literal JVM-termination calls (`System.exit`, `Runtime.getRuntime().exit/halt`) are rejected
 * on a best-effort basis via [ScriptGuards]. This is a convenience against accidental termination,
 * **not** a security sandbox (see [ScriptGuards]) — run untrusted scripts in an isolated process or JVM.
 *
 * The engine is a java-scriptengine `JavaScriptEngine` that closes the compiler's file manager after every compilation,
 * which java-scriptengine itself does not do: each evaluation would otherwise keep one file descriptor per classpath
 * jar open until garbage collection. [close] does nothing, because the engine holds no resources between evaluations.
 *
 * @see AbstractScript
 * @see <a href="https://github.com/eobermuhlner/java-scriptengine">java-scriptengine</a>
 */
class JavaScript : AbstractScript(ClosingJavaScriptEngine(), false) {
  private val imports: MutableList<String> = []

  override fun isReserved(name: String) = SourceVersion.isKeyword(name)

  /**
   * Generates Java-style public field declarations for all registered variables.
   *
   * Each declaration includes the Java type name and any type parameters.
   *
   * @throws ScriptException if a variable has a type argument Java source cannot name, such as a local class
   */
  val varDecls: String
    @Synchronized get() = valueMap.entries.joinToString("\n") { (name, value) ->
      "  public ${fieldType(name, value)} $name;"
    }

  // A primitive for a boxed primitive; an array of the registered element type for an object array; otherwise the
  // accessible class with its type arguments, raw when none were registered. Object, the fallback when no nameable
  // class takes the registered type arguments, is used without them.
  private fun fieldType(
    name: String,
    value: Any,
  ): String {
    value.javaClass.kotlin.javaPrimitiveType?.let { return it.name }
    val clazz = accessibleClass(name, value).java
    return when {
      value is Array<*> -> "${params(name).removeSurrounding("<", ">")}[]"
      clazz == Any::class.java -> clazz.canonicalName
      else -> "${clazz.canonicalName}${params(name)}"
    }
  }

  /**
   * Generates Java import statements for all registered import classes.
   */
  val importDecls: String
    @Synchronized get() = imports.joinToString("\n") { "import $it;" }

  /**
   * Registers a Java class to be imported in generated scripts, by its canonical name, so a nested class is imported
   * as `Outer.Inner`. Java callers use [addImport], since `import` is a Java keyword.
   *
   * @param T the type of the class to import
   * @param clazz the class to add to the import list
   * @throws IllegalArgumentException if [clazz] cannot be imported: it has no canonical name (a local, anonymous or
   *   hidden class, or an array of one), which Java source cannot name, or it is a primitive type, an array class, or a
   *   class in the unnamed package, none of which a Java import declaration can name
   */
  @Synchronized
  fun <T> import(clazz: Class<T>) {
    val canonicalName =
      requireNotNull(clazz.canonicalName) { "${clazz.name} has no canonical name, so it cannot be imported" }
    require(!clazz.isPrimitive) { "$canonicalName is a primitive type, so it cannot be imported" }
    require(!clazz.isArray) { "$canonicalName is an array class, so it cannot be imported" }
    require(clazz.packageName.isNotEmpty()) { "$canonicalName is in the unnamed package, so it cannot be imported" }
    imports += canonicalName
  }

  /**
   * Registers a Java class to be imported in generated scripts; the same as [import], under a name Java can call.
   *
   * @param T the type of the class to import
   * @param clazz the class to add to the import list
   * @throws IllegalArgumentException if [clazz] cannot be imported (see [import])
   */
  fun <T> addImport(clazz: Class<T>) = import(clazz)

  /**
   * Sets the isolation level for the underlying [JavaScriptEngine].
   *
   * [Isolation.IsolatedClassLoader] hides the host application's classes from the script, so a variable whose class
   * comes from the host, rather than the JDK, cannot be used under it; keep the default [Isolation.CallerClassLoader]
   * for those. Both levels compile each script into a class loader of its own.
   *
   * @param isolation the [Isolation] level to apply
   */
  @Synchronized
  fun assignIsolation(isolation: Isolation) {
    (scriptEngine as JavaScriptEngine).setIsolation(isolation)
  }

  /**
   * Resets the context and also clears the imports and restores the default isolation, so the next borrower from a
   * pool starts clean.
   *
   * @param nullGlobalContext ignored: the Java engine needs a global scope, so one is always kept
   */
  @Synchronized
  override fun resetForReuse(nullGlobalContext: Boolean) {
    super.resetForReuse(false)
    imports.clear()
    assignIsolation(DEFAULT_ISOLATION)
  }

  /**
   * Renders [type] as Java source: `kotlin.collections.List<kotlin.Int>` becomes `java.util.List<java.lang.Integer>`,
   * and a use-site `out T` or `in T` type argument becomes `? extends T` or `? super T`.
   *
   * @throws ScriptException if [type], or one of its type arguments, is a class Java source cannot name: a local,
   *   anonymous or hidden class, or an array of one
   */
  override fun renderType(type: KType): String {
    val clazz = (type.classifier as? KClass<*>)?.javaObjectType
    return when {
      clazz == null -> "Object"
      clazz.isArray -> "${arrayElementType(clazz, type.arguments.singleOrNull())}[]"
      type.arguments.isEmpty() -> clazz.sourceName()
      else -> "${clazz.sourceName()}<${type.arguments.joinToString(", ", transform = ::renderArgument)}>"
    }
  }

  // A star projection has no type: it is ? as a type argument.
  private fun renderArgument(argument: KTypeProjection): String {
    val type = argument.type ?: return "?"
    return when (argument.variance) {
      KVariance.OUT -> "? extends ${renderType(type)}"
      KVariance.IN -> "? super ${renderType(type)}"
      else -> renderType(type)
    }
  }

  // Java arrays are covariant, so Array<out T> is a T[], like Array<T>. Java has no array of ? or of ? super T, so
  // Array<*> and Array<in T> are rendered with the array's erased component type: java.lang.Object[] for the types
  // typeOf creates, as in Kotlin's own JVM signatures. A primitive array, such as an IntArray, has no type argument and
  // is rendered as itself.
  private fun arrayElementType(
    clazz: Class<*>,
    argument: KTypeProjection?,
  ): String {
    val elementType = argument?.type
    return if (elementType == null || argument.variance == KVariance.IN)
      clazz.componentType.sourceName()
    else
      renderType(elementType)
  }

  /**
   * Evaluates a raw Java script string, prepending any registered import declarations.
   *
   * Each variable added with [add] is assigned to the public field of the same name in the script's class, so that
   * class must declare a public, assignable field of a compatible type for every added variable.
   *
   * @param script the Java source code to evaluate
   * @param verbose if `true`, logs the generated script before evaluation
   * @return the result of the script evaluation, or `null` if the script evaluates to `null`
   * @throws ScriptException if [script] contains a literal JVM-termination call, fails to compile or run, or a variable
   *   cannot be assigned to its field
   */
  @Synchronized
  fun evalScript(
    script: String,
    verbose: Boolean = false,
  ): Any? {
    prepare(script)

    val code = importDecls + script

    if (verbose)
      logger.info { "Script:\n$code" }

    return try {
      evaluate(code)
    } finally {
      removeUnregisteredBindings()
    }
  }

  // java-scriptengine copies every public field of the evaluated class back into the engine scope, and before each
  // later evaluation sets a field for every binding, failing with NoSuchFieldException when the class lacks one. A
  // field that is not a registered variable would therefore break every evaluation after the one that declared it.
  private fun removeUnregisteredBindings() {
    scriptEngine.getBindings(ScriptContext.ENGINE_SCOPE)?.keys?.retainAll(valueMap.keys)
  }

  /**
   * Evaluates a Java [expr] (optionally preceded by an [action] statement block) inside a generated
   * `Main.getValue()` method, prepending any registered imports and variable declarations.
   *
   * Variables added with [add] are bound first, including any added after an earlier evaluation.
   *
   * @param expr the Java expression whose value is returned
   * @param action optional Java statements executed before [expr] is evaluated
   * @param verbose if `true`, logs the generated script before evaluation
   * @return the result of evaluating [expr], or `null` if it evaluates to `null`
   * @throws ScriptException if [expr] or [action] contains a literal JVM-termination call, or fails to compile or run,
   *   or a variable has a type argument Java source cannot name, such as a local class
   */
  @Synchronized
  fun eval(
    expr: String,
    action: String = "",
    verbose: Boolean = false,
  ): Any? {
    prepare("$action\n$expr")

    val code = """
$importDecls
public class Main {

$varDecls
  public Object getValue() {
    $action
    return $expr;
  }
}
"""

    if (verbose)
      logger.info { "Script:\n$code" }

    return evaluate(code)
  }

  // java-scriptengine lets some failures escape unwrapped, such as the IllegalArgumentException from assigning a
  // variable to a field of an incompatible type, or the NoClassDefFoundError from using a host class under
  // Isolation.IsolatedClassLoader, so report them as ScriptExceptions like every other script failure.
  private fun evaluate(code: String): Any? =
    runCatching { scriptEngine.eval(code) }.getOrElse { e ->
      throw when (e) {
        is RuntimeException -> ScriptException(e)
        is LinkageError -> ScriptException(e.toString()).apply { initCause(e) }
        else -> e
      }
    }

  private companion object {
    private val logger = KotlinLogging.logger {}

    // java-scriptengine's own default isolation.
    val DEFAULT_ISOLATION = Isolation.CallerClassLoader

    // Java source names a class by its canonical name, which a local, anonymous or hidden class, or an array of one,
    // does not have.
    fun Class<*>.sourceName(): String =
      canonicalName ?: throw ScriptException("$typeName has no canonical name, so Java source cannot name it")
  }
}
