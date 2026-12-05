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

@file:Suppress("UndocumentedPublicClass", "UndocumentedPublicFunction")

package com.pambrose.common.script

import ch.obermuhlner.scriptengine.java.Isolation
import ch.obermuhlner.scriptengine.java.constructor.NullConstructorStrategy
import ch.obermuhlner.scriptengine.java.execution.ExecutionStrategy
import ch.obermuhlner.scriptengine.java.name.FixNameStrategy
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import javax.script.ScriptException

/**
 * Tests that [ClosingJavaScriptEngine], which compiles scripts itself so that it can close the compiler's file manager
 * (SA-016), still honours every setting of java-scriptengine's `JavaScriptEngine` that compiling reads.
 */
class ClosingJavaScriptEngineTests : StringSpec() {
  init {
    defaultTests()
    settingTests()
  }

  private fun defaultTests() {
    "a script compiles, runs, and keeps its variables as with java-scriptengine's own engine" {
      val engine = ClosingJavaScriptEngine()
      engine.put("count", 41)
      engine.eval("public class Main { public int count; public Object getValue() { return count + 1; } }") shouldBe 42
    }

    "by default a script's classes are loaded below this library's class loader" {
      val compiled = ClosingJavaScriptEngine().compile(GET_42)
      compiled.compiledClass.classLoader.parent shouldBe ClosingJavaScriptEngine::class.java.classLoader
    }

    "a script that fails to compile throws a ScriptException with the compiler's diagnostics" {
      shouldThrow<ScriptException> {
        ClosingJavaScriptEngine().eval("public class Main { oops }")
      }.message shouldContain
        "Main.java"
    }
  }

  private fun settingTests() {
    // The default name strategy takes the first "public class" it finds, here the one in the comment.
    "the name strategy decides which class is compiled and loaded" {
      val script = "// public class Decoy\n$GET_42"
      shouldThrow<ScriptException> { ClosingJavaScriptEngine().eval(script) }
      val engine = ClosingJavaScriptEngine().apply { setNameStrategy(FixNameStrategy("Main")) }
      engine.eval(script) shouldBe 42
    }

    "the constructor strategy decides how the script's class is instantiated" {
      val engine = ClosingJavaScriptEngine().apply { setConstructorStrategy(NullConstructorStrategy()) }
      val compiled = engine.compile("public class Main { public static Object getValue() { return 7; } }")
      compiled.compiledInstance shouldBe null
      compiled.eval() shouldBe 7
    }

    "the execution strategy factory decides how the script is run" {
      val engine = ClosingJavaScriptEngine().apply { setExecutionStrategyFactory { ExecutionStrategy { "custom" } } }
      engine.eval(GET_42) shouldBe "custom"
    }

    "the execution class loader is the parent of the script's class loader" {
      val loader = object : ClassLoader(ClosingJavaScriptEngine::class.java.classLoader) {}
      val engine = ClosingJavaScriptEngine().apply { setExecutionClassLoader(loader) }
      engine.compile(GET_42).compiledClass.classLoader.parent shouldBe loader
    }

    "an isolated script's class loader has only the bootstrap loader above it" {
      val engine = ClosingJavaScriptEngine().apply { setIsolation(Isolation.IsolatedClassLoader) }
      val compiled = engine.compile(GET_42)
      compiled.compiledClass.classLoader.parent shouldBe null
      compiled.eval() shouldBe 42
    }
  }

  private companion object {
    const val GET_42 = "public class Main { public Object getValue() { return 42; } }"
  }
}
