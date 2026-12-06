# Script Utils Common

The shared base for the `script-utils-*` engine modules: JSR 223 engine wrappers that manage named variable bindings
and context resets, fixed-size pools of those engines, and a best-effort guard against accidental JVM termination.

## Features

### Engines

- **`AbstractEngine(extension)`**: resolves a JSR 223 engine by file extension and is `Closeable`; a subclass that
  creates its engine itself passes it to the protected `AbstractEngine(scriptEngine)` constructor instead
- **`AbstractScript`**: named variable bindings with type parameters, generated declarations, and context resets
- **`AbstractExprEvaluator`**: evaluates a single expression as a `Boolean` or as an arbitrary value

### Pools

- **`AbstractEnginePool`**: the shared fixed-size pool, built on a coroutine `Channel`
- **`AbstractScriptPool`**: a pool of `AbstractScript` instances, reset with `resetForReuse` on return
- **`AbstractExprEvaluatorPool`**: a pool of evaluators, with `eval` and `blockingEval`
- **Timed evaluations**: `eval(expr, timeout)`, `blockingEval(expr, timeout)` and `eval(timeout) { }` run the script on
  a thread of their own, interrupt it when the timeout expires, and replace its instance (`ScriptTimeoutException`).
  Java callers pass `blockingEval` a `java.time.Duration`

### Utilities

- **`ScriptUtils`**: `ScriptEngine` extensions for bindings and context resets
- **`ScriptGuards`**: best-effort rejection of literal JVM-termination calls

## Usage Examples

### Engines

`AbstractEngine` looks the engine up by file extension and throws a `ScriptException` when no engine is registered
for it:

```kotlin
import com.pambrose.common.script.AbstractEngine

class MyEngine : AbstractEngine("kts")
```

A subclass that needs an engine the lookup cannot give it, such as a subclass of the registered engine, creates the
engine itself and passes it to the protected `AbstractEngine(scriptEngine)` constructor (`AbstractScript` has a matching
`AbstractScript(scriptEngine, nullGlobalContext)`). `JavaScript` does this, to close the compiler's file manager after
every compilation.

It is `Closeable`, and `close()` does nothing unless a subclass overrides it — `PythonScript` does, because the Jython
engine holds resources; the Kotlin and Java engines do not.

The engine itself is available to subclasses as the protected `scriptEngine`. The public `engine` property is
`@Deprecated`: using it directly bypasses the variable bindings and context resets these classes manage.

Every evaluation runs `checkCode(code)` first. The default rejects literal JVM-termination calls with `ScriptGuards`;
subclasses override it to add checks for their language, such as a house rule against `while` loops:

```kotlin
import com.pambrose.common.script.AbstractExprEvaluator

class GuardedEvaluator : AbstractExprEvaluator("kts") {
  override fun checkCode(code: String) {
    super.checkCode(code)
    if ("while" in code) throw javax.script.ScriptException("Loops are not allowed")
  }
}
```

A check like this catches mistakes in code you trust; it is **not** a security boundary. Matching text cannot restrict
what a program does: this one is bypassed by `repeat`, `for`, recursion or `generateSequence`, and it also rejects a
harmless `"while"` inside a string literal. Never rely on `checkCode` to make untrusted code safe to run (see
[Security Considerations](#security-considerations)).

### Adding Variables

`add(name, value, vararg types)` records a variable to bind before the next evaluation. Variables can be added at any
time, including after an evaluation — they are bound before the next one:

```kotlin
import com.pambrose.common.script.PythonScript
import kotlin.reflect.typeOf

PythonScript().use { script ->
  script.add("count", 1)
  script.eval("count")

  script.add("total", 2)
  script.eval("count + total")
}
```

`add` validates two things:

| Check                                                       | Failure message                                        |
|-------------------------------------------------------------|--------------------------------------------------------|
| A valid identifier (`[A-Za-z_][A-Za-z0-9_]*`), not reserved | `Variable "my-var" is not a valid identifier`          |
| One type parameter per generic type parameter of the value  | `Expected 1 type parameter to be specified for "list"` |

Names are spliced into generated source, so the identifier check also keeps a name from injecting code. Reserved words
come from the subclass's `isReserved`, which reserves nothing by default.

A generic value needs one `KType` per type parameter, and a non-generic value must be given none:

```kotlin
import com.pambrose.common.script.KotlinScript
import kotlin.reflect.typeOf

KotlinScript().use { script ->
  script.add("list", mutableListOf(1), typeOf<Int>())
  script.add("map", mutableMapOf("k" to 1), typeOf<String>(), typeOf<Int>())
  script.add("count", 5)
}
```

`params(name)` renders the registered types as a type-argument string such as `<kotlin.Int, kotlin.String>`, with each
type rendered by the subclass's `renderType`.

A value whose runtime class cannot be named in generated code — the private list class behind `listOf(1, 2)`, for
example — is declared as the nearest class or interface that generated code can name, found breadth-first through its
superclasses and interfaces, with fully-qualified type arguments. A class qualifies only if it and every class
enclosing it are public, it is not an inner class of a generic class (naming one takes the outer class's type
arguments, which a value does not carry), and it declares as many type parameters as were registered; the search
falls back to `Any`, which is declared without type arguments. When the nearest class that qualifies takes no type
arguments, the value needs none either, whatever its own class declares: the value of `IntStream.of(1, 2)`, a
package-private `IntPipeline.Head<E_IN>`, is added without type arguments and declared as an `IntStream`. An array
keeps its own class and is declared with its registered element type, such as `kotlin.Array<kotlin.Int>` or
`java.lang.Integer[]`. A value that is a local or anonymous class is rejected by `add` outright.

### Resetting

- **`resetContext(nullGlobalContext)`** clears the value and type maps and gives the engine a fresh
  `SimpleScriptContext`, emptying the engine-scope bindings it replaces, which the instance owns (see
  [Engine Bindings](#engine-bindings))
- **`resetForReuse(nullGlobalContext)`** prepares an instance for its next user; `AbstractScriptPool` calls it when an
  instance is returned, and subclasses holding more state extend it — `JavaScript` also clears its imports and
  restores the default isolation

### Expression Evaluators

```kotlin
import com.pambrose.common.script.PythonExprEvaluator

PythonExprEvaluator().use { evaluator ->
  evaluator.eval("1 < 2")        // true
  evaluator.compute("1 + 2")     // 3
  evaluator.resetContext()
}
```

`eval` throws `IllegalArgumentException` when the expression does not evaluate to a `Boolean`; `compute` returns
whatever the expression produced, including `null`. `ScriptEngineManager` hands every engine it creates the same global
`Bindings`, so each evaluator resets its context on construction to get bindings of its own.

Engine state accumulates across evaluations — the Kotlin engine's REPL history grows with every expression — so call
`resetContext` periodically, or use a pool, which resets each evaluator every `resetEvery` returns (every return
unless a subclass passes more; `KotlinExprEvaluatorPool` defaults to 20).

### Pools

```kotlin
import com.pambrose.common.script.KotlinScriptPool
import kotlinx.coroutines.runBlocking

val pool = KotlinScriptPool(size = 4, nullGlobalContext = false)

runBlocking {
  val answer = pool.eval {
    add("x", 40)
    eval("x + 2")
  }
}

pool.close()
```

`size` must be positive, or the constructor throws `IllegalArgumentException`. Subclasses create every instance
eagerly in their `init` block with `populate { }`; if creating one fails, the instances already created are closed —
any failure to close one is attached to the original exception as a suppressed exception — before it propagates.

Borrowing suspends until an instance is free, and the instance is reset and returned even when the block throws. If
the reset itself throws, the instance is closed instead of returned, since it may still hold what the reset failed to
clear, and the reset's exception propagates to the borrower. The pool does not shrink: the next borrower to take that
place gets a fresh instance from the factory given to `populate`. If creating it throws, that borrower gets the
exception and the place stays empty for the next borrower to try again, so even a pool of one never waits for an
instance that is gone.

`AbstractScriptPool` resets every returned instance with `resetForReuse`, so no borrower sees the previous borrower's
variables. `AbstractExprEvaluatorPool` resets an evaluator with `resetContext` only once it has been returned
`resetEvery` times, so until then a top-level declaration an expression makes, such as `val y = 1; y > 0`, stays
visible to the evaluator's later borrowers. A reset isolates variables and declarations, not the interpreter's own
state or the JVM's: each Jython engine keeps its `PySystemState` (`sys.modules` and the attributes of loaded modules),
and static fields, system properties and all other JVM-wide state outlive a reset in every engine. A value one
borrower stores as `string.cached_key` in Jython can be read by the next.

Only the wait to borrow is cancellable. The block runs on the borrower's own thread, so once it starts, neither
`withTimeout` nor cancelling the borrower can stop it: it runs to completion and holds its instance until then. A
borrower that is cancelled while it waits takes nothing from the pool, and an instance handed to a borrower that is
cancelled before it resumes goes back into the pool rather than being lost. To stop a script that runs too long, use a
[timed evaluation](#timeouts).

`close()` closes the pool and the instances it holds; an instance still borrowed is closed when it is returned, and
later borrows throw `ClosedReceiveChannelException`. Every instance the pool holds is closed even when closing one
throws: the first failure propagates, with the later ones attached as suppressed. Likewise, when the reset of an
instance returned after the pool closed throws, and closing that instance throws too, the reset's exception propagates
with the close failure attached as suppressed.

A custom pool supplies its own factory:

```kotlin
import com.pambrose.common.script.AbstractExprEvaluatorPool
import com.pambrose.common.script.PythonExprEvaluator

class MyEvaluatorPool(size: Int) : AbstractExprEvaluatorPool<PythonExprEvaluator>(size) {
  init {
    populate { PythonExprEvaluator() }
  }
}
```

### Timeouts

The timed overloads run the script on a thread of their own and wait at most `timeout` for it; the wait to borrow an
instance does not count toward it:

```kotlin
import com.pambrose.common.script.KotlinExprEvaluatorPool
import com.pambrose.common.script.KotlinScriptPool
import com.pambrose.common.script.ScriptTimeoutException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking

val evaluators = KotlinExprEvaluatorPool(size = 4)
val scripts = KotlinScriptPool(size = 4, nullGlobalContext = false)

runBlocking {
  try {
    evaluators.eval("1 > 0", 5.seconds)
    scripts.eval(5.seconds) {
      add("x", 40)
      eval("x + 2")
    }
  } catch (e: ScriptTimeoutException) {
    // the script ran for more than 5 seconds
  }
}

evaluators.blockingEval("1 > 0", 5.seconds)   // from a non-suspending context
```

When the timeout expires, the script's thread is interrupted, its instance is taken out of the pool for good — a fresh
instance takes its place — and the call throws `ScriptTimeoutException`, a `ScriptException`. Cancelling the caller
while the script runs stops it the same way, except that the cancellation propagates. `Duration.INFINITE` lets the
script run as long as it likes while still letting a cancelled caller stop it. A non-positive timeout throws
`IllegalArgumentException`.

The interrupt is all the pool can do: an engine or a script that ignores it keeps its thread running until the script
returns, if it ever does, and the discarded instance is closed then. Java's `Thread.sleep` and Jython's `time.sleep`
end on an interrupt; a busy loop such as `while (true) {}` does not, so it keeps a thread and a CPU busy for good.
Timeouts bound how long a caller waits, not what a script can do (see
[Security Considerations](#security-considerations)).

### Guards

```kotlin
import com.pambrose.common.script.ScriptGuards

ScriptGuards.checkNoJvmExit(action, expr)
```

`checkNoJvmExit` throws a `ScriptException` when any fragment contains a recognized literal JVM-termination call:
`System.exit(...)`, bare or fully-qualified `exitProcess(...)`, and `Runtime.getRuntime().exit/halt(...)`, including
the statically-imported `getRuntime().halt(...)` form. All fragments are joined before matching, so a call split
across an expression and a separate action block is still found. Whitespace around the dots and parentheses does not
evade it, and `mySystem.exit(0)` or `obj.exitProcess(args)` are not matched.

### Engine Bindings

```kotlin
import com.pambrose.common.script.ScriptUtils.engineBindings
import com.pambrose.common.script.ScriptUtils.globalBindings
import com.pambrose.common.script.ScriptUtils.resetContext

engine.resetContext(nullGlobalContext = false)
engine.engineBindings["key"] = "value"
```

`resetContext` installs a new `SimpleScriptContext` with fresh engine-scope bindings; the global scope gets fresh
bindings, or `null` when `nullGlobalContext` is `true`. `globalBindings` and `bindings(scope)` are nullable for that
reason; `engineBindings` never is.

`resetContext` leaves the bindings it replaces as they are (since 6.0.0; 5.4.0 to 5.5.0 emptied the engine-scope
ones), since they may be yours, or shared with other engines. The Kotlin and Jython engines keep the context of their
last evaluation until the next one, so an idle engine keeps the previous engine-scope variables, and the Kotlin engine
its whole REPL state, reachable until it evaluates again: clear the engine-scope bindings before `resetContext` to
release them sooner. `AbstractScript` and `AbstractExprEvaluator`, which own their engines' bindings, empty the
engine-scope ones when they reset, and leave the global-scope ones alone, since `ScriptEngineManager` gives the same
ones to every engine it creates.

## API Reference

### `AbstractEngine(extension: String) : Closeable`

- `protected constructor(scriptEngine: ScriptEngine)` — wraps an engine the subclass created itself
- `protected val scriptEngine: ScriptEngine` — throws `ScriptException` if no engine matches `extension`
- `val engine: ScriptEngine` — **deprecated**; bypasses the managed bindings and context resets
- `protected open fun checkCode(code: String)` — defaults to `ScriptGuards.checkNoJvmExit(code)`
- `override fun close()` — does nothing by default

### `AbstractScript(extension: String, nullGlobalContext: Boolean) : AbstractEngine`

- `protected constructor(scriptEngine: ScriptEngine, nullGlobalContext: Boolean)`
- `open fun add(name: String, value: Any, vararg types: KType)`
- `open fun params(name: String, types: Array<out KType> = ...): String`
- `fun resetContext(nullGlobalContext: Boolean)`
- `open fun resetForReuse(nullGlobalContext: Boolean)`
- `protected val valueMap: Map<String, Any>`
- `protected fun register(name, value, types)`, `protected fun checkName(name)`, `protected fun prepare(code)`
- `protected open fun isReserved(name: String): Boolean`, `protected open fun renderType(type: KType): String`
- `protected open fun bindVariables(variables: Map<String, Any>)`
- `protected fun accessibleClass(name: String, value: Any): KClass<*>`
- `protected var initialized` — **deprecated** and no longer used

### `AbstractExprEvaluator(extension: String) : AbstractEngine`

- `fun eval(expr: String): Boolean`
- `fun compute(expr: String): Any?`
- `fun resetContext(nullGlobalContext: Boolean = false)`

### `AbstractEnginePool<T : AbstractEngine>(size: Int) : Closeable`

- `val size: Int`, `val isEmpty: Boolean`
- `protected abstract fun reset(instance: T)` — an instance whose reset throws is closed and replaced
- `protected fun populate(factory: () -> T)` — the pool keeps `factory` to replace discarded instances
- `protected suspend fun <R> withInstance(block: (T) -> R): R`
- `protected suspend fun <R> withInstance(timeout: Duration, block: (T) -> R): R`
- `override fun close()`

### `AbstractScriptPool<T : AbstractScript>(size: Int, nullGlobalContext: Boolean)`

- `suspend fun <R> eval(block: T.() -> R): R`
- `suspend fun <R> eval(timeout: Duration, block: T.() -> R): R`

### `AbstractExprEvaluatorPool<T : AbstractExprEvaluator>(size: Int, resetEvery: Int)`

- `constructor(size: Int)` — resets each evaluator's context on every return (`resetEvery = 1`)
- `val resetEvery: Int` — how many times an evaluator is returned between resets of its context; must be positive
- `suspend fun eval(expr: String): Boolean`, `suspend fun eval(expr: String, timeout: Duration): Boolean`
- `fun blockingEval(expr: String): Boolean`, `fun blockingEval(expr: String, timeout: Duration): Boolean`

### `ScriptTimeoutException(message: String) : ScriptException`

- Thrown by a timed evaluation that does not finish in time

### `ScriptGuards`

- `fun checkNoJvmExit(vararg fragments: String)`

### `ScriptUtils`

- `val ScriptEngine.engineBindings: Bindings`, `val ScriptEngine.globalBindings: Bindings?`
- `fun ScriptEngine.bindings(scope: Int = ENGINE_SCOPE): Bindings?`
- `fun ScriptEngine.resetContext(nullGlobalContext: Boolean = false)`

## Dependencies

This module depends on:

- Kotlin Standard Library
- Kotlin Reflection
- core-utils
- kotlinx-coroutines (for the pools' `Channel`)

It brings no script engine of its own: add `script-utils-kotlin`, `script-utils-java`, or `script-utils-python` for a
concrete engine.

## Installation

[![Maven Central](https://img.shields.io/maven-central/v/com.pambrose.common-utils/script-utils-common)](https://central.sonatype.com/artifact/com.pambrose.common-utils/script-utils-common)

### Gradle

```kotlin
dependencies {
  implementation("com.pambrose.common-utils:script-utils-common:LATEST_VERSION")
}
```

### Maven

```xml
<dependency>
  <groupId>com.pambrose.common-utils</groupId>
  <artifactId>script-utils-common</artifactId>
  <version>LATEST_VERSION</version>
</dependency>
```

## Notes

- `isEmpty` delegates to `Channel.isEmpty`, which is racy under concurrent borrow and recycle. It is a point-in-time
  hint, not something to rely on for correctness.
- `blockingEval` blocks the calling thread until an evaluator is free. Do not call it more than `size` times
  concurrently, or from a context that already holds the pool's only evaluator, or it can deadlock.
- A timed evaluation runs its script on a new daemon thread named `script-eval-<n>`, which inherits the caller's
  context class loader but not its other thread-local state.
- The engine is resolved through `ScriptEngineManager`, unless a subclass passes its own, so the engine implementation
  must be on the classpath and must register a `ScriptEngineFactory` in `META-INF/services`.

## Thread Safety

- `AbstractScript` synchronizes `add`, `register`, `resetContext`, and `prepare` on the instance, and subclasses
  synchronize their evaluation methods, so one instance can be shared — though evaluations then serialize
- `AbstractEngine` and `AbstractExprEvaluator` add no synchronization of their own; the underlying JSR 223 engines are
  not generally thread-safe, so give each thread its own instance or borrow one from a pool
- The pools are safe for concurrent use: instances are handed out through a coroutine `Channel`, and a borrowed
  instance is used by one borrower at a time

## Security Considerations

⚠️ **Nothing in these modules is a security sandbox.** A script runs in the host JVM with the host's full privileges.

- **Evaluating text is running a program.** An evaluator runs whatever code it is given, so building that code from
  user data is code injection: `pool.eval("\"$userName\" == \"admin\"")` lets a `userName` that closes the string
  literal run code of its own. An expression evaluator takes nothing but code, so pass data to a script instead: bind
  it with `add` on a `KotlinScript`, `PythonScript` or `JavaScript`, or on one borrowed from their pools, and refer to
  it by name in fixed code
- **`checkCode` overrides are not a boundary.** A deny-list of words or patterns cannot restrict what a program does;
  see the `GuardedEvaluator` caveat above
- **Pool resets are not isolation.** They clear variables and declarations, not interpreter or JVM state, so borrowers
  that must not see each other's data need pools, or JVMs, of their own
- **Timeouts are not containment.** A timed evaluation interrupts its script, but a script that ignores interrupts keeps
  running on its thread
- Untrusted scripts belong in a separate process or JVM with a restrictive policy — never in the host JVM

⚠️ **`ScriptGuards` is NOT a security sandbox.**

- It matches only obvious, literal call forms by simple pattern matching, and is trivially bypassed — by building the
  call from string fragments (`"ex" + "it"`), by reflection, by aliasing the runtime
  (`val r = Runtime.getRuntime(); r.halt(0)`), or by any other indirection
- It also matches calls that appear inside string literals and comments, so it can reject harmless code
- It stops nothing else a script can do: file access, network access, and loading arbitrary classes are all untouched
- Its purpose is to catch *accidental* JVM termination during development
- Untrusted scripts belong in a separate process or JVM with a restrictive policy — never in the host JVM

## License

Licensed under the Apache License, Version 2.0.
