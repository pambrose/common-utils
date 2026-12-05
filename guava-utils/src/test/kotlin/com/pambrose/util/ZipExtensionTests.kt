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

package com.pambrose.util

import com.pambrose.common.util.isZipped
import com.pambrose.common.util.unzip
import com.pambrose.common.util.zip
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowExactly
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import java.io.EOFException
import java.io.IOException
import java.util.zip.ZipException

class ZipExtensionTests : StringSpec() {
  init {
    roundTripTests()
    inputFormatTests()
    maxBytesTests()
    javaCallerTests()
  }

  private fun roundTripTests() {
    "short string zip test" {
      val s = "kjwkjfhwekfjhwwewewerrr\nwdfwefwefwef\n"
      s.zip().unzip() shouldBe s

      val t = "kjwkjfhwekfjhwwewewerrr\nwdfwefwefwef\n"
      t.zip().unzip() shouldBe t
    }

    "long string zip test" {
      val s =
        "kjwkjfhwekf cdsc  ##444445 wekfnkfn ew fwefwejfewkjfwef  qweqweqweqwe wef w ef wefwef ezzzzxdweere\n"
      val g = buildString { repeat(100_000) { append(s) } }
      g.zip().unzip() shouldBe g
    }

    "empty string zip test" {
      "".zip() shouldBe ByteArray(0)
      "".zip().unzip() shouldBe ""
      ByteArray(0).unzip() shouldBe ""
    }

    "byte array zip round-trips through unzip" {
      val s = "metric_value 42\nhttp_requests_total{code=\"200\"} 1027\n# EOF\n"
      s.toByteArray(Charsets.UTF_8).zip().unzip() shouldBe s
    }

    "byte array zip round-trips multi-byte UTF-8 content" {
      val s = "世界 metrics: éèê\n"
      s.toByteArray(Charsets.UTF_8).zip().unzip() shouldBe s
    }

    "byte array zip produces identical output to string zip for the same content" {
      val s = "kjwkjfhwekf cdsc ##444445 世界 wefwef\n".repeat(1000)
      // ByteArray.zip() must be a drop-in for String.zip() when fed the string's UTF-8 bytes.
      s.toByteArray(Charsets.UTF_8).zip().toList() shouldBe s.zip().toList()
    }

    "empty byte array zip test" {
      ByteArray(0).zip() shouldBe ByteArray(0)
      ByteArray(0).zip().unzip() shouldBe ""
    }

    "EMPTY_BYTE_ARRAY is not part of the public API" {
      val methods = Class.forName("com.pambrose.common.util.ZipExtensionsKt").methods.map { it.name }
      methods.none { it == "getEMPTY_BYTE_ARRAY" } shouldBe true
    }
  }

  private fun inputFormatTests() {
    "unzip decodes non-gzipped bytes as UTF-8, not the platform default charset" {
      val s = "héllo wörld 世界"
      val raw = s.toByteArray(Charsets.UTF_8)
      raw.isZipped() shouldBe false
      // Locks the UTF-8 contract for the passthrough branch; previously it used the JVM default charset.
      raw.unzip() shouldBe s
    }

    "corrupt gzip input throws an IOException" {
      shouldThrow<IOException> { byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 1, 2).unzip() }
    }

    // Only both magic bytes, in order, mark gzip input; anything else is passed through as UTF-8.
    "bytes that match only part of the gzip magic are not treated as gzipped" {
      val nearMisses = [byteArrayOf(0x1f, 0x00), byteArrayOf(0x00, 0x8b.toByte()), byteArrayOf(0x8b.toByte(), 0x1f)]
      for (bytes in nearMisses) {
        bytes.isZipped() shouldBe false
        bytes.unzip() shouldBe String(bytes, Charsets.UTF_8)
      }
    }

    "a corrupt CRC or length in the gzip trailer throws ZipException" {
      val zipped = "some content to check".zip()
      // The trailer is the last 8 bytes: the CRC-32, then the uncompressed length.
      for (index in [zipped.size - 8, zipped.size - 1]) {
        val corrupt = zipped.copyOf().apply { this[index] = (this[index].toInt() xor 0xFF).toByte() }
        shouldThrowExactly<ZipException> { corrupt.unzip() }.message shouldBe "Corrupt GZIP trailer"
      }
    }

    "a gzip stream cut short in the body or the trailer throws EOFException" {
      val zipped = "0123456789".repeat(1_000).zip()
      shouldThrowExactly<EOFException> { zipped.copyOf(zipped.size / 2).unzip() }
      shouldThrowExactly<EOFException> { zipped.copyOf(zipped.size - 4).unzip() }
    }
  }

  private fun maxBytesTests() {
    "unzip rejects content that expands beyond maxBytes" {
      val bomb = ByteArray(1_000_000).zip()
      (bomb.size < 10_000) shouldBe true
      shouldThrow<IllegalArgumentException> { bomb.unzip(maxBytes = 1_000) }
    }

    "unzip accepts content up to exactly maxBytes" {
      "abc".zip().unzip(maxBytes = 3) shouldBe "abc"
    }

    "a zero maxBytes accepts only empty content" {
      ByteArray(0).unzip(maxBytes = 0) shouldBe ""
      shouldThrow<IllegalArgumentException> { "a".zip().unzip(maxBytes = 0) }.message shouldBe
        "Decompressed content is larger than 0 bytes"
    }

    "a negative maxBytes is rejected whatever the input" {
      for (input in [ByteArray(0), "plain".toByteArray(), "zipped".zip()]) {
        shouldThrow<IllegalArgumentException> { input.unzip(maxBytes = -1) }.message shouldBe
          "maxBytes must not be negative, but was -1"
      }
    }

    // SA-015: input without the gzip header was returned at any size, although the KDoc promised the limit.
    "maxBytes limits input that is not gzipped too" {
      shouldThrow<IllegalArgumentException> {
        "longer than the limit".toByteArray().unzip(maxBytes = 3)
      }.message shouldBe
        "Content is larger than 3 bytes"
      shouldThrow<IllegalArgumentException> { ByteArray(5_000_000) { 'a'.code.toByte() }.unzip(maxBytes = 1_000) }
    }

    "unzip accepts input that is not gzipped up to exactly maxBytes" {
      "abc".toByteArray().unzip(maxBytes = 3) shouldBe "abc"
      "plain".toByteArray().unzip() shouldBe "plain"
      // maxBytes counts bytes, not characters: "é" is two bytes in UTF-8.
      shouldThrow<IllegalArgumentException> { "é".toByteArray().unzip(maxBytes = 1) }
    }
  }

  private fun javaCallerTests() {
    // @JvmOverloads gives Java a no-arg form and a maxBytes form. Both must declare the checked IOException, or a Java
    // caller cannot catch the ZipException or EOFException that corrupt input throws.
    "both Java forms of unzip declare IOException" {
      val facade = Class.forName("com.pambrose.common.util.ZipExtensionsKt")
      val signatures = listOf(listOf(ByteArray::class.java), listOf(ByteArray::class.java, Long::class.java))
      for (params in signatures) {
        facade.getMethod("unzip", *params.toTypedArray()).exceptionTypes.toList() shouldContain IOException::class.java
      }
    }
  }
}
