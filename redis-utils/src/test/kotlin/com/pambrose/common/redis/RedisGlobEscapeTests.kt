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

package com.pambrose.common.redis

import com.pambrose.common.redis.RedisUtils.escapeGlob
import com.pambrose.common.redis.RedisUtils.scanKeys
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import redis.clients.jedis.UnifiedJedis
import redis.clients.jedis.params.ScanParams
import redis.clients.jedis.params.ScanParams.SCAN_POINTER_START
import redis.clients.jedis.resps.ScanResult

private const val BACKSLASH = '\\'

// The match pattern scanKeys hands to Jedis' SCAN, captured from a mock that answers with an empty, complete page.
private fun patternSentBy(scan: (UnifiedJedis) -> Unit): ScanParams {
  val jedis = mockk<UnifiedJedis>()
  val params = slot<ScanParams>()
  every { jedis.scan(SCAN_POINTER_START, capture(params)) } returns ScanResult(SCAN_POINTER_START, emptyList())
  scan(jedis)
  return params.captured
}

// SA-027: a scanKeys pattern built from request data, such as "session:$userId:*", let a userId of "*" enumerate
// every user's keys. escapeGlob makes such a value match only itself.
class RedisGlobEscapeTests : StringSpec() {
  init {
    escapingTests()
    scanPatternTests()
  }

  private fun escapingTests() {
    "escapeGlob puts a backslash before each glob metacharacter" {
      "*".escapeGlob() shouldBe "$BACKSLASH*"
      "?".escapeGlob() shouldBe "$BACKSLASH?"
      "[".escapeGlob() shouldBe "$BACKSLASH["
      "]".escapeGlob() shouldBe "$BACKSLASH]"
      "$BACKSLASH".escapeGlob() shouldBe "$BACKSLASH$BACKSLASH"
    }

    "escapeGlob escapes every metacharacter in a mixed value, and repeated ones each time" {
      "a*b?c[d-f]g".escapeGlob() shouldBe "a$BACKSLASH*b$BACKSLASH?c$BACKSLASH[d-f$BACKSLASH]g"
      "**".escapeGlob() shouldBe "$BACKSLASH*$BACKSLASH*"
      // An escape already in the value is data too, so its backslash is doubled rather than trusted.
      "$BACKSLASH*".escapeGlob() shouldBe "$BACKSLASH$BACKSLASH$BACKSLASH*"
    }

    // Outside [...], Redis treats ^ and - as literals, so they are left alone. Ordinary ids (UUIDs, kebab-case
    // names) then pass through byte for byte, which keeps a {hash-tag} built from one naming the key's slot.
    "escapeGlob leaves every other character, ^ and - included, unchanged" {
      "".escapeGlob() shouldBe ""
      "alice".escapeGlob() shouldBe "alice"
      "550e8400-e29b-41d4-a716-446655440000".escapeGlob() shouldBe "550e8400-e29b-41d4-a716-446655440000"
      "^a-z{tag}:x_y.z/é 雪".escapeGlob() shouldBe "^a-z{tag}:x_y.z/é 雪"
    }

    "escaping is not idempotent: escaping twice escapes the added backslashes too" {
      "*".escapeGlob().escapeGlob() shouldBe "$BACKSLASH$BACKSLASH$BACKSLASH*"
    }
  }

  private fun scanPatternTests() {
    "an unescaped * from request data reaches SCAN as a wildcard" {
      val userId = "*"
      patternSentBy { it.scanKeys("session:$userId:*").toList() } shouldBe ScanParams().match("session:*:*").count(100)
    }

    "an escaped * from request data reaches SCAN as a literal *" {
      val userId = "*"
      patternSentBy { it.scanKeys("session:${userId.escapeGlob()}:*").toList() } shouldBe
        ScanParams().match("session:$BACKSLASH*:*").count(100)
    }

    "an ordinary escaped id reaches SCAN unchanged" {
      val userId = "alice-01"
      patternSentBy { it.scanKeys("session:${userId.escapeGlob()}:*").toList() } shouldBe
        ScanParams().match("session:alice-01:*").count(100)
    }
  }
}
