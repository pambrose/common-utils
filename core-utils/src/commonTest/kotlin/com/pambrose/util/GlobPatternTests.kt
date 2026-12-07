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

package com.pambrose.util

import com.pambrose.common.util.asRegex
import com.pambrose.common.util.toPattern
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldNotMatch
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/**
 * SA-001: `toPattern` used to turn every `*` into `.*`, so a glob with k stars took about n^k steps to fail against
 * an n-character subject (`"********b"` against 60 `a`s took 14 s on the JVM). These specs check that matching now
 * stays linear, and that the new pattern accepts exactly the strings the old one did, on every platform.
 */
class GlobPatternTests : StringSpec() {
  init {
    backtrackingTests()
    largeGlobTests()
    patternShapeTests()
    backReferenceNumberingTests()
    exhaustiveEquivalenceTests()
    randomEquivalenceTests()
    edgeCaseEquivalenceTests()
  }

  private fun backtrackingTests() {
    "eight consecutive stars fail to match in linear time" {
      "********b".asRegex().shouldStayFast(expected = false) { "a".repeat(it) }
    }

    "eight separate stars fail to match in linear time" {
      ("*a".repeat(8) + "*b").asRegex().shouldStayFast(expected = false) { "a".repeat(it) }
    }

    "longer segments with ? fail to match in linear time" {
      ("*a?a".repeat(6) + "*c").asRegex().shouldStayFast(expected = false) { "ab".repeat(it / 2) }
    }

    "a case-insensitive glob fails to match in linear time" {
      ("*A".repeat(8) + "*B").asRegex(ignoreCase = true).shouldStayFast(expected = false) { "a".repeat(it) }
    }

    "find fails in linear time before a final line terminator" {
      ("*a".repeat(8) + "*b").asRegex().shouldStayFast(expected = false, probe = { containsMatchIn(it) }) {
        "a".repeat(it) + "\n"
      }
    }

    "find fails in linear time when a line terminator splits the subject" {
      ("*a".repeat(8) + "*").asRegex().shouldStayFast(expected = false, probe = { containsMatchIn(it) }) {
        "a".repeat(it) + "\nb"
      }
    }

    "a matching subject is found in linear time" {
      ("*a".repeat(8) + "*b").asRegex().shouldStayFast(expected = true) { "a".repeat(it) + "b" }
    }
  }

  private fun largeGlobTests() {
    // The glob grows with the subject, up to 400 stars. Against one fixed glob of hundreds of stars, V8 rejects the
    // old pattern at once for a subject of up to about 260 characters, but the cost then doubles with each extra
    // character (60 ms at 270; still running after nine minutes at 289), so a regression would hang the JS tests
    // instead of failing them.
    "a glob with hundreds of stars fails to match in linear time" {
      shouldStayFast(expected = false, label = "'*a' repeated up to 400 times, then '*b',") { length ->
        ("*a".repeat(minOf(length / 2, 400)) + "*b").asRegex().matches("a".repeat(length))
      }
    }

    "long segments fail to match in linear time" {
      ("*" + "a".repeat(20)).repeat(4).plus("*b").asRegex().shouldStayFast(expected = false) { "a".repeat(it) }
    }

    // The old conversion failed this one quickly too; it checks that the scan for a segment stays linear when
    // every position compares most of a long segment.
    "a long segment that never matches is scanned in linear time" {
      ("*" + "a".repeat(50) + "b").repeat(4).plus("*").asRegex().shouldStayFast(expected = false) {
        "a".repeat(it)
      }
    }
  }

  private fun patternShapeTests() {
    "toPattern merges runs of stars and keeps a glob without middle segments as before" {
      "".toPattern shouldBe "^$"
      "abc".toPattern shouldBe "^abc$"
      "*".toPattern shouldBe "^.*$"
      "***".toPattern shouldBe "^.*$"
      "**x".toPattern shouldBe "^.*x$"
      "a*b".toPattern shouldBe "^a.*b$"
      "a?*".toPattern shouldBe "^a..*$"
      "?.*".toPattern shouldBe "^.\\..*$"
      """(1)*[x]""".toPattern shouldBe """^\(1\).*\[x\]$"""
    }

    "toPattern scans each segment between two stars once" {
      if (testPlatform == TestPlatform.JS) {
        "*a?b*".toPattern shouldBe "^(?=(.*?a.b))\\1.*$"
        "*a**b*c".toPattern shouldBe "^(?=(.*?a))\\1(?=(.*?b))\\2.*c$"
      } else {
        "*a?b*".toPattern shouldBe "^(?>.*?a.b).*$"
        "*a**b*c".toPattern shouldBe "^(?>.*?a)(?>.*?b).*c$"
      }
      "*st*".toPattern shouldBe "^${firstOccurrence("st", 1)}.*$"
      "a*1*2".toPattern shouldBe "^a${firstOccurrence("1", 1)}.*2$"
      """*\.$*""".toPattern shouldBe "^${firstOccurrence("""\\\.\$""", 1)}.*$"
    }

    // Only the JS form, a lookahead and a back reference, needs a capturing group for each segment.
    "segments between two stars add capturing groups on JS only" {
      val groups = "*a*b*c".asRegex().find("xaybzc")?.groupValues
      groups shouldBe if (testPlatform == TestPlatform.JS) listOf("xaybzc", "xa", "yb") else listOf("xaybzc")
      "*".asRegex().find("abc")?.groupValues shouldBe listOf("abc")
      "a*b".asRegex().find("axb")?.groupValues shouldBe listOf("axb")
    }
  }

  private fun backReferenceNumberingTests() {
    // On JS, with ten or more groups, \1 followed by a literal 0 would read as \10. A back reference is always
    // followed by the next lookahead or by the final .*, never by a segment, so the digits below stay literal.
    "segments of digits after ten or more back references stay literal" {
      val glob = (1..12).joinToString("*", prefix = "*", postfix = "*")
      "123456789101112" shouldMatch glob.asRegex()
      "x1x2x3x4x5x6x7x8x9x10x11x12x" shouldMatch glob.asRegex()
      "1234567891011" shouldNotMatch glob.asRegex()
      "12345678910111" shouldNotMatch glob.asRegex()
    }

    "eleven back references followed by a digit segment" {
      val glob = "*a".repeat(11) + "*0"
      "a".repeat(11) + "0" shouldMatch glob.asRegex()
      "a".repeat(10) + "0" shouldNotMatch glob.asRegex()
      "a".repeat(11) + "00" shouldMatch glob.asRegex()
      "a".repeat(12) shouldNotMatch glob.asRegex()
    }

    "digit segments match like the old conversion" {
      val globs = listOf("*1*0", "*1*0*", "1*0*1", "*0*1*1*0", "*10*1*0") +
        (8..12).map { n -> "*a".repeat(n) + "*0" } +
        (8..12).map { n -> (1..n).joinToString("*", prefix = "*") { "${it % 10}" } + "*0" }
      val subjects = listOf("", "0", "1", "10", "01", "1x0", "110", "1010", "0110", "1234567890") +
        (8..12).map { n -> "a".repeat(n) + "0" } +
        (8..12).map { n -> (1..n).joinToString("") { "${it % 10}" } + "0" }
      legacyMismatches(globs, subjects).shouldBeEmpty()
    }
  }

  private fun exhaustiveEquivalenceTests() {
    "every glob of up to four characters over a, b, * and ? matches what the old conversion did" {
      legacyMismatches(allStrings("ab*?", 4), allStrings("ab", 6)).shouldBeEmpty()
    }

    "every glob of up to four characters over a, A, *, ? and a line feed matches what the old conversion did" {
      val globs = allStrings("aA*?\n", 4)
      val subjects = allStrings("aA\n", 4)
      legacyMismatches(globs, subjects).shouldBeEmpty()
      legacyMismatches(globs, subjects, ignoreCase = true).shouldBeEmpty()
    }
  }

  private fun randomEquivalenceTests() {
    "random globs match what the old conversion did" {
      val random = Random(SEED)
      repeat(RANDOM_GLOBS) {
        val glob = random.glob()
        val subjects = List(SUBJECTS_PER_GLOB) { random.subjectFor(glob) } +
          List(SUBJECTS_PER_GLOB) { random.text(random.nextInt(8)) }
        legacyMismatches(listOf(glob), subjects).shouldBeEmpty()
        legacyMismatches(listOf(glob), subjects, ignoreCase = true).shouldBeEmpty()
      }
    }
  }

  private fun edgeCaseEquivalenceTests() {
    "edge cases match what the old conversion did" {
      legacyMismatches(EDGE_GLOBS, EDGE_SUBJECTS).shouldBeEmpty()
      legacyMismatches(EDGE_GLOBS, EDGE_SUBJECTS, ignoreCase = true).shouldBeEmpty()
    }

    // JS matches a surrogate pair as one character, so `?` matches the whole emoji there and half of it nowhere. On
    // the JVM, the lookahead and back reference that JS uses threw StringIndexOutOfBoundsException here when
    // ignoring case (JDK 17's case-insensitive back reference steps through a surrogate pair as one character but
    // counts it as two), which is why the JVM uses an atomic group instead.
    "surrogate pairs match what the old conversion did" {
      legacyMismatches(SURROGATE_GLOBS, SURROGATE_SUBJECTS).shouldBeEmpty()
      legacyMismatches(SURROGATE_GLOBS, SURROGATE_SUBJECTS, ignoreCase = true).shouldBeEmpty()
    }
  }

  private fun Regex.shouldStayFast(
    expected: Boolean,
    probe: Regex.(String) -> Boolean = { matches(it) },
    subjectOf: (Int) -> String,
  ) = shouldTakeLinearTime(subjectLengths(), subjectOf, describe = { "'${pattern.take(60)}'" }, HANG_BOUND) {
    probe(it) shouldBe expected
  }

  private fun shouldStayFast(
    expected: Boolean,
    label: String,
    matchAt: (length: Int) -> Boolean,
  ) = shouldTakeLinearTime(subjectLengths(), subjectOf = { it }, describe = { label }, HANG_BOUND) {
    matchAt(it) shouldBe expected
  }

  // The length grows by an eighth at a time. The old patterns took time like n^k for k stars, so a regression takes
  // about 1.125^k times as long at each step (2.6 times for eight stars), and fails within a few multiples of
  // HANG_BOUND instead of hanging on the longest subject. The fixed code still reaches subjects of tens of thousands of
  // characters.
  private fun subjectLengths() =
    generateSequence(MIN_SUBJECT_LENGTH) { it + it / 8 }.takeWhile { it <= MAX_SUBJECT_LENGTH }

  // The pattern toPattern writes for a segment between two stars that is the groupNumber-th such segment.
  private fun firstOccurrence(
    segment: String,
    groupNumber: Int,
  ) = if (testPlatform == TestPlatform.JS) "(?=(.*?$segment))\\$groupNumber" else "(?>.*?$segment)"

  private fun legacyMismatches(
    globs: Iterable<String>,
    subjects: Iterable<String>,
    ignoreCase: Boolean = false,
  ): List<String> =
    buildList {
      for (glob in globs) {
        val fixed = glob.asRegex(ignoreCase)
        val legacy = legacyRegex(glob, ignoreCase)
        for (subject in subjects) {
          val sameMatch = fixed.matches(subject) == legacy.matches(subject)
          val sameFind = fixed.find(subject)?.range == legacy.find(subject)?.range
          if (!sameMatch || !sameFind)
            add("glob='${glob.visible()}' subject='${subject.visible()}' ignoreCase=$ignoreCase")
        }
      }
    }

  private fun Random.glob() = text(nextInt(8), GLOB_CHARS)

  // Expands the glob into a subject it matches, then usually mutates it into a near miss.
  private fun Random.subjectFor(glob: String): String {
    val expanded =
      buildString {
        glob.forEach { ch ->
          when (ch) {
            '*' -> append(text(nextInt(3)))
            '?' -> append(SUBJECT_CHARS.random(this@subjectFor))
            else -> append(ch)
          }
        }
      }
    val at = if (expanded.isEmpty()) 0 else nextInt(expanded.length)
    val ch = SUBJECT_CHARS.random(this)
    return when (nextInt(5)) {
      0 -> expanded
      1 -> expanded.substring(0, at) + ch + expanded.substring(at)
      2 -> if (expanded.isEmpty()) expanded else expanded.removeRange(at, at + 1)
      3 -> if (expanded.isEmpty()) expanded else expanded.replaceRange(at, at + 1, ch.toString())
      else -> expanded.uppercase()
    }
  }

  private fun Random.text(
    length: Int,
    chars: String = SUBJECT_CHARS,
  ) = buildString { repeat(length) { append(chars.random(this@text)) } }

  private companion object {
    const val MIN_SUBJECT_LENGTH = 16
    const val MAX_SUBJECT_LENGTH = 40_000

    // Every subject took under 15 ms on each platform on an M-series Mac, and a backtracking regression grows about
    // 2.6 times a step, so it fails within seconds.
    val HANG_BOUND = 2.seconds

    const val SEED = 1_234_567
    const val RANDOM_GLOBS = 400
    const val SUBJECTS_PER_GLOB = 8

    // U+2028 LINE SEPARATOR is a line terminator on every platform; U+0085 NEXT LINE is one for the JVM and
    // Native regex engines but not for JS, so `?` and `*` match it on JS only. Both regexes agree either way.
    val LS = Char(0x2028)
    val NEL = Char(0x85)

    // U+1F600, written as its two UTF-16 halves.
    val HIGH = Char(0xD83D)
    val LOW = Char(0xDE00)
    val EMOJI = "$HIGH$LOW"

    val GLOB_CHARS = "aAb01***??.\\$(\n\r$LS$NEL"
    val SUBJECT_CHARS = "abAB01.\\$(\n\r$LS$NEL"

    val EDGE_GLOBS =
      listOf("", "*", "**", "?", "??", "*?", "?*", "*?*", "**?**", "a*", "*a", "*a*", "a*a", "*a*a*", "a**b") +
        listOf("a*?*b", "*\n*", "\n*", "*\n", "*a\n*", "*\na*", "*\r\n", "*?\n*", "*$LS*", "*$NEL*", "*.*") +
        listOf("*\\*", "*$*", "*^*", "*(*)*", "*[*]*", "*{*}*", "*|*", "*+*", "\\*\\", "*a.b*", "*A*b*") +
        listOf("*ab*ab*", "*aba*ab*", "*aab*ab*b")
    val EDGE_SUBJECTS =
      listOf("", "a", "A", "b", "\n", "\r\n", "ab", "aB", "Ab", "a\n", "\na", "a\nb", "a\r\nb", "ab\n", "ab\r\n") +
        listOf("\n\n", "a\n\nb", "$LS", "a$LS", "$NEL", "a${NEL}b", ".", "a.b", "axb", "\\", "a\\b", "$", "^") +
        listOf("()", "[]", "{}", "|", "+", "ababab", "abaab", "aabab", "aabaab", "aaabab\n", "AbAbAB", "a\nab") +
        listOf("ab\nab")

    val SURROGATE_GLOBS =
      listOf("?", "??", "*?*", "*$EMOJI*", "$EMOJI*", "*$EMOJI", "$HIGH*", "*$LOW", "*$HIGH*", "*$LOW*") +
        listOf("*$HIGH*$LOW*", "*$EMOJI*a*", "*a*$EMOJI*", "*?$EMOJI*", "*$EMOJI?*")
    val SURROGATE_SUBJECTS =
      listOf(EMOJI, "a$EMOJI", "${EMOJI}a", "$HIGH", "$LOW", "$LOW$HIGH", "a${EMOJI}b$EMOJI", "$EMOJI$EMOJI") +
        listOf("a$HIGH", "${LOW}a", "a${EMOJI}a")

    // The conversion toPattern used before SA-001, kept as the oracle for which strings a glob matches.
    const val LEGACY_METACHARACTERS = """\^$.|+()[]{}"""

    fun legacyPattern(glob: String) =
      buildString {
        append('^')
        glob.forEach { ch ->
          when (ch) {
            '*' -> append(".*")
            '?' -> append('.')
            in LEGACY_METACHARACTERS -> append('\\').append(ch)
            else -> append(ch)
          }
        }
        append('$')
      }

    fun legacyRegex(
      glob: String,
      ignoreCase: Boolean,
    ) = if (ignoreCase) Regex(legacyPattern(glob), RegexOption.IGNORE_CASE) else Regex(legacyPattern(glob))

    fun allStrings(
      alphabet: String,
      maxLength: Int,
    ): List<String> =
      (1..maxLength).runningFold(listOf("")) { previous, _ ->
        previous.flatMap { prefix -> alphabet.map { prefix + it } }
      }.flatten()

    fun String.visible() =
      buildString {
        this@visible.forEach { ch ->
          if (ch.code < 0x20 || ch.code in 0x7F..0x9F || ch == LS || ch.isSurrogate())
            append("\\u").append(ch.code.toString(16).padStart(4, '0'))
          else
            append(ch)
        }
      }
  }
}
