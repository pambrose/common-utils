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

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for what the README's Security Considerations say about passing data to a script (SA-019): text spliced into
 * an expression is code, while a value bound with `add` stays data. The hostile text closes the string literal it is
 * spliced into and runs code that sets a system property, which shows whether it ran.
 */
class KotlinScriptDataTests : StringSpec() {
  init {
    dataTests()
  }

  private fun dataTests() {
    "text spliced into an expression runs as code" {
      try {
        KotlinExprEvaluator().use { evaluator ->
          evaluator.eval(""""$HOSTILE" == "admin"""") shouldBe false
        }
        System.getProperty(PROPERTY) shouldBe "ran"
      } finally {
        val _ = System.clearProperty(PROPERTY)
      }
    }

    "text bound with add is compared as data, even when it would close a string literal" {
      try {
        KotlinScript().use { script ->
          script.add("userName", HOSTILE)
          script.eval("""userName == "admin"""") shouldBe false
          script.eval("userName") shouldBe HOSTILE
        }
        System.getProperty(PROPERTY) shouldBe null
      } finally {
        val _ = System.clearProperty(PROPERTY)
      }
    }
  }

  private companion object {
    const val PROPERTY = "com.pambrose.common.script.injected"

    // Closes the literal it is spliced into, sets PROPERTY, and opens a new literal for the closing quote.
    const val HOSTILE = """" + run { System.setProperty("$PROPERTY", "ran"); "" } + """"
  }
}
