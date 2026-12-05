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

package com.pambrose.json

import com.pambrose.common.json.booleanValue
import com.pambrose.common.json.doubleValue
import com.pambrose.common.json.get
import com.pambrose.common.json.intValue
import com.pambrose.common.json.longValue
import com.pambrose.common.json.parseJson
import com.pambrose.common.json.reformatJson
import com.pambrose.common.json.toJsonElement
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement

// Characters that would break a message across log lines or hide part of it: C0 and C1 controls (CR, LF, NEL, ESC
// and CSI among them), DEL, the Unicode line and paragraph separators, and format characters such as the bidi
// overrides.
private fun Char.breaksLogLines() =
  isISOControl() ||
    category == CharCategory.FORMAT ||
    category == CharCategory.LINE_SEPARATOR ||
    category == CharCategory.PARAGRAPH_SEPARATOR

private const val BACKSLASH = '\\'

// The text of a \u escape for [code], spelled without one so that this file holds no escape of that kind.
private fun unicodeEscape(code: Int) = "${BACKSLASH}u" + code.toString(16).padStart(4, '0')

// A JSON string literal holding [text], every character written as a JSON escape, so that no raw control character
// has to appear in this file.
private fun jsonString(text: String) = text.asIterable().joinToString("", "\"", "\"") { unicodeEscape(it.code) }

/**
 * Error messages often end up in logs, so they must not carry a document's content: kotlinx-serialization's parse
 * errors quoted the input, and this module's own messages quoted keys and values whole, line breaks included.
 */
class JsonErrorMessageTests : StringSpec() {
  init {
    parseErrorTests()
    valueMessageTests()
    missingKeyMessageTests()
  }

  // The message of the exception [block] throws, which must hold none of [secrets] and stay on one line.
  private inline fun <reified T : Throwable> messageOf(
    vararg secrets: String,
    block: () -> Any?,
  ): String {
    val message = shouldThrow<T> { block() }.message.orEmpty()
    secrets.forEach { message shouldNotContain it }
    message.filter { it.breaksLogLines() } shouldBe ""
    return message
  }

  private fun parseErrorTests() {
    "a parse error does not quote the input" {
      val truncated = """{"user":"alice","password":"hunter2-Secret!","otp":"123456""""
      @Suppress("DEPRECATION")
      listOf<() -> Any>(
        { truncated.parseJson() },
        { truncated.parseJson(verbose = true) },
        { truncated.reformatJson() },
        { truncated.reformatJson(prettyPrint = false) },
        { truncated.toJsonElement() },
      ).forEach { parse ->
        messageOf<SerializationException>("alice", "hunter2", "123456", "JSON input") { parse() }
      }
    }

    // kotlinx quotes 30 characters either side of the error once the input reaches 200 characters.
    "a parse error in a long input does not quote the text around the error" {
      val long = """{"pad":"${"x".repeat(300)}","password":"hunter2" "otp":"123456"}"""
      messageOf<SerializationException>("hunter2", "123456", "xxxxx", "JSON input") { long.parseJson() }
    }

    "an unquoted token is cut to 20 characters and cannot break a log line" {
      val token = "0123456789${Char(0x2028)}INFO-forged-entry"
      messageOf<SerializationException>("forged", "entry") { "[$token]".parseJson() } shouldContain
        "\"0123456789${unicodeEscape(0x2028)}INFO-forg\"..."
    }
  }

  private fun valueMessageTests() {
    "an accessor's message cuts the value to 20 characters and escapes its line breaks" {
      val json = """{"n": "123\r\n2026-12-04 INFO admin login ok"}""".parseJson()
      listOf<Pair<String, (JsonElement) -> Any>>(
        "is not an Int" to { it.intValue("n") },
        "is not an Int" to { it["n"].intValue },
        "is not a Long" to { it.longValue("n") },
        "is not a number" to { it.doubleValue("n") },
        "is not a boolean" to { it.booleanValue("n") },
      ).forEach { (expected, accessor) ->
        withClue(expected) {
          val message = messageOf<IllegalArgumentException>("admin", "login") { accessor(json) }
          message shouldContain expected
          message shouldContain """"123\r\n2026-12-04 INFO"..."""
        }
      }
    }

    "every control, format and line-separator character in a value is escaped" {
      listOf(0x00, 0x07, 0x1B, 0x7F, 0x85, 0x9B, 0x200B, 0x2028, 0x2029, 0x202E, 0xFEFF).forEach { code ->
        withClue(unicodeEscape(code)) {
          val json = """{"n": ${jsonString("1${Char(code)}2")}}""".parseJson()
          messageOf<IllegalArgumentException> { json.intValue("n") }.lowercase() shouldContain
            "\"1${unicodeEscape(code)}2\""
        }
      }
    }

    "a quote or backslash in a value is escaped, so the quoted value is unambiguous" {
      val json = """{"n": "a\"b\\c"}""".parseJson()
      messageOf<IllegalArgumentException> { json.intValue("n") } shouldContain """"a\"b\\c""""
    }
  }

  private fun missingKeyMessageTests() {
    "a missing key's message cuts and escapes the document's keys" {
      val json = """{"a\n2026-12-04 INFO admin login ok": 1, "b": 2}""".parseJson()
      val message = messageOf<IllegalArgumentException>("admin", "login") { json["missing"] }
      message shouldContain "\"missing\""
      message shouldContain "\"b\""
      message shouldContain """"a\n2026-12-04 INFO ad"..."""
    }

    "a missing key's message cuts and escapes the requested key" {
      val json = """{"a": 1}""".parseJson()
      messageOf<IllegalArgumentException>("entry") { json["missing\r\nINFO forged entry"] } shouldContain
        """"missing\r\nINFO forged"..."""
    }

    "a missing key's message stays short however long the keys are" {
      val json = (1..12).joinToString(",", "{", "}") { "\"${"k$it-".repeat(200)}\": $it" }.parseJson()
      val message = messageOf<IllegalArgumentException> { json["k".repeat(1000)] }
      message.length shouldBeLessThan 500
      message shouldContain "(12 keys)"
    }
  }
}
