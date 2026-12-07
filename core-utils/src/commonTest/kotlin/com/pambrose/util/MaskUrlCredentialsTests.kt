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

import com.pambrose.common.util.maskUrlCredentials
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

// SA-003: maskUrlCredentials masked only user:pass@ in a URL authority, so the JDBC forms that carry the password in
// a query parameter or a ;-separated property were logged in the clear.
class MaskUrlCredentialsTests : StringSpec() {
  init {
    queryParameterTests()
    jdbcPropertyTests()
    unmaskedFormTests()
    linearTimeTests()
  }

  private fun queryParameterTests() {
    "a password query parameter is masked" {
      "jdbc:postgresql://db:5432/app?user=app&password=s3cret".maskUrlCredentials() shouldBe
        "jdbc:postgresql://db:5432/app?user=app&password=*****"
      "jdbc:mysql://db:3306/app?password=s3cret&useSSL=true".maskUrlCredentials() shouldBe
        "jdbc:mysql://db:3306/app?password=*****&useSSL=true"
      "https://api.example.com/login?password=s3cret#top".maskUrlCredentials() shouldBe
        "https://api.example.com/login?password=*****"
    }

    "the password key is matched in any case" {
      "jdbc:mysql://db/app?PASSWORD=s3cret".maskUrlCredentials() shouldBe "jdbc:mysql://db/app?PASSWORD=*****"
      "jdbc:mysql://db/app?user=a&Password=s3cret".maskUrlCredentials() shouldBe
        "jdbc:mysql://db/app?user=a&Password=*****"
    }

    "a query value ends at the next & or whitespace, and a ; is part of it" {
      "connecting to jdbc:postgresql://db/app?password=s3cret now".maskUrlCredentials() shouldBe
        "connecting to jdbc:postgresql://db/app?password=***** now"
      "jdbc:postgresql://db/app?password=s3;cret&ssl=true".maskUrlCredentials() shouldBe
        "jdbc:postgresql://db/app?password=*****&ssl=true"
    }

    // Lenient drivers accept an unencoded quote in a password, so ending the value at one would leave the rest visible.
    "a quote does not end a query value, so the masking runs on past a quoted URL to the next & or whitespace" {
      """{"url":"jdbc:postgresql://h/db?password=s3"cret","user":"bob"} next""".maskUrlCredentials() shouldBe
        """{"url":"jdbc:postgresql://h/db?password=***** next"""
      "'jdbc:mysql://h/db?password=s3cret', retrying".maskUrlCredentials() shouldBe
        "'jdbc:mysql://h/db?password=***** retrying"
    }

    "every password parameter is masked, together with the authority credentials" {
      "https://u:p@h/db?password=a&password=b".maskUrlCredentials() shouldBe
        "https://*****:*****@h/db?password=*****&password=*****"
      "a?password=x b;password=y".maskUrlCredentials() shouldBe "a?password=***** b;password=*****"
    }

    "an empty password value is masked like any other" {
      "jdbc:postgresql://db/app?password=&user=app".maskUrlCredentials() shouldBe
        "jdbc:postgresql://db/app?password=*****&user=app"
      "jdbc:postgresql://db/app?password=".maskUrlCredentials() shouldBe "jdbc:postgresql://db/app?password=*****"
    }
  }

  private fun jdbcPropertyTests() {
    "a password property in a ;-separated JDBC URL is masked" {
      "jdbc:sqlserver://db:1433;databaseName=app;user=app;password=s3cret".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db:1433;databaseName=app;user=app;password=*****"
      "jdbc:sqlserver://db:1433;password=s3cret;encrypt=true".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db:1433;password=*****;encrypt=true"
      "Server=db;User Id=app;Password=s3cret;".maskUrlCredentials() shouldBe "Server=db;User Id=app;Password=*****;"
    }

    "a property value ends at the next ; or whitespace, and an & is part of it" {
      "jdbc:sqlserver://db;password=s3&cret;encrypt=true".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db;password=*****;encrypt=true"
      "jdbc:sqlserver://db;password=s3cret encrypt".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db;password=***** encrypt"
    }

    // SQL Server reads a value in braces as a literal, ; and spaces included, with }} standing for one }.
    "a braced property value is masked up to its closing brace" {
      "jdbc:sqlserver://db;password={s3c;r et};encrypt=true".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db;password=*****;encrypt=true"
      "jdbc:sqlserver://db;password={a}}b;c}}};encrypt=true".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db;password=*****;encrypt=true"
      "jdbc:sqlserver://db;password={unclosed;encrypt=true".maskUrlCredentials() shouldBe
        "jdbc:sqlserver://db;password=*****"
    }
  }

  // The README lists these as forms the function does not mask; a change here needs the README changed too.
  private fun unmaskedFormTests() {
    "forms the README lists as unmasked come back unchanged" {
      val unmasked =
        listOf(
          "jdbc:oracle:thin:scott/tiger@//db:1521/svc",
          "jdbc:oracle:thin:scott/tiger@db:1521:orcl",
          """{"url":"https:\/\/app:s3cret@host"}""",
          "https%3A%2F%2Fapp%3As3cret%40host",
          "jdbc:postgresql://db/app?pass%77ord=s3cret",
          "password=s3cret",
          "host=db password=s3cret",
          "jdbc:sqlserver://db; password=s3cret",
          "jdbc:sqlserver://db;password = s3cret",
          "jdbc:postgresql://db/app?sslpassword=s3cret&pwd=s3cret&token=s3cret",
        )
      for (text in unmasked) {
        withClue(text) { text.maskUrlCredentials() shouldBeSameInstanceAs text }
      }
    }

    "a key that only starts with password is not a password key" {
      "https://h/reset?password_hint=pet&passwordless=true".maskUrlCredentials() shouldBe
        "https://h/reset?password_hint=pet&passwordless=true"
    }
  }

  private fun linearTimeTests() {
    // The authority's @ was looked for with lastIndexOf, which scanned back to the start of the string for every
    // :// that had none, so a string of many URLs without credentials took time quadratic in its length.
    "many URLs without credentials are scanned in linear time" {
      shouldStayFast { length -> "a://".repeat(length / 4) }
    }

    "many password keys and near misses are scanned in linear time" {
      shouldStayFast { length -> "&password=".repeat(length / 10) }
      shouldStayFast { length -> ";passwor".repeat(length / 8) }
      shouldStayFast { length -> ";password={".repeat(length / 11) }
    }
  }

  // Each subject is GROWTH times as long as the one before, so a linear scan takes about GROWTH times as long and a
  // quadratic one about GROWTH² times. A subject fails when it takes MAX_SLOWDOWN times as long as the one before,
  // rather than at a fixed bound, which a linear scan failed on a slow platform: Kotlin/Native's debug test binary took
  // 1.16 s over 677,450 characters on a busy macOS runner. Only a subject that took MIN_TIMED is compared with, since
  // timer and scheduler noise swamp a shorter time, so on a fast platform a regression fails as soon as its times
  // reach that. HANG_BOUND caps every subject, so a regression fails instead of hanging on the largest.
  private fun shouldStayFast(subjectOf: (Int) -> String) {
    var previous = Duration.ZERO
    var length = MIN_SUBJECT_LENGTH
    while (length <= MAX_SUBJECT_LENGTH) {
      val subject = subjectOf(length)
      val bound = if (previous < MIN_TIMED) HANG_BOUND else minOf(HANG_BOUND, previous * MAX_SLOWDOWN)
      val elapsed = timeToMask(subject, bound)
      withClue("'${subject.take(20)}...' at length ${subject.length} took $elapsed, and $previous at 1/$GROWTH of it") {
        elapsed shouldBeLessThan bound
      }
      previous = elapsed
      length *= GROWTH
    }
  }

  // The time of the first of ATTEMPTS runs to finish within bound, or the fastest when none does, so a GC pause or a
  // busy runner would have to slow every attempt to fail the test. A run past HANG_BOUND isn't repeated.
  private fun timeToMask(
    subject: String,
    bound: Duration,
  ): Duration {
    var fastest = Duration.INFINITE
    repeat(ATTEMPTS) {
      val elapsed = measureTime { subject.maskUrlCredentials() }
      if (elapsed < bound || elapsed >= HANG_BOUND) return elapsed
      fastest = minOf(fastest, elapsed)
    }
    return fastest
  }

  private companion object {
    const val GROWTH = 4
    const val MIN_SUBJECT_LENGTH = 1_024
    const val MAX_SUBJECT_LENGTH = 1_048_576
    const val MAX_SLOWDOWN = 10
    const val ATTEMPTS = 3
    val MIN_TIMED = 20.milliseconds
    val HANG_BOUND = 10.seconds
  }
}
