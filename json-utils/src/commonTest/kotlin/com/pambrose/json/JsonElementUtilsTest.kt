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

package com.pambrose.json

import com.pambrose.common.json.booleanValue
import com.pambrose.common.json.booleanValueOrNull
import com.pambrose.common.json.containsKeys
import com.pambrose.common.json.deepCopy
import com.pambrose.common.json.doubleValue
import com.pambrose.common.json.doubleValueOrNull
import com.pambrose.common.json.forEachJsonObject
import com.pambrose.common.json.get
import com.pambrose.common.json.getByPath
import com.pambrose.common.json.getOrNull
import com.pambrose.common.json.intValue
import com.pambrose.common.json.intValueOrNull
import com.pambrose.common.json.isArray
import com.pambrose.common.json.isEmpty
import com.pambrose.common.json.isNotEmpty
import com.pambrose.common.json.isNumber
import com.pambrose.common.json.isObject
import com.pambrose.common.json.isPrimitive
import com.pambrose.common.json.isString
import com.pambrose.common.json.jsonElementList
import com.pambrose.common.json.jsonElementListOrNull
import com.pambrose.common.json.jsonObjectValue
import com.pambrose.common.json.jsonObjectValueOrNull
import com.pambrose.common.json.keys
import com.pambrose.common.json.reformatJson
import com.pambrose.common.json.size
import com.pambrose.common.json.stringValue
import com.pambrose.common.json.stringValueOrNull
import com.pambrose.common.json.parseJson
import com.pambrose.common.json.toJsonElement
import com.pambrose.common.json.toJsonString
import com.pambrose.common.json.toMap
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.SerializationException

@Serializable
data class TestUser(
  val id: Int,
  val name: String,
  val email: String?,
  val active: Boolean,
  val score: Double,
  val tags: List<String> = emptyList(),
)

@Serializable
data class TestCompany(
  val name: String,
  val users: List<TestUser>,
  val metadata: Map<String, String> = emptyMap(),
)

class JsonElementUtilsTest : StringSpec() {
  private val sampleUser = TestUser(
    id = 1,
    name = "John Doe",
    email = "john@example.com",
    active = true,
    score = 95.5,
    tags = ["developer", "kotlin"],
  )

  private val complexJsonString = """
        {
            "user": {
                "id": 123,
                "profile": {
                    "name": "Jane Smith",
                    "contact": {
                        "email": "jane@example.com",
                        "phone": "+1234567890"
                    }
                },
                "preferences": {
                    "theme": "dark",
                    "notifications": true,
                    "score": 87.3
                }
            },
            "metadata": {
                "version": "1.0",
                "features": ["auth", "api", "ui"],
                "config": {
                    "debug": false,
                    "maxRetries": 3
                }
            }
        }
    """.trimIndent()

  init {
    typeCheckTests()
    valueAccessorTests()
    pathAccessTests()
    containerAccessTests()
    toMapTests()
    sizeAndEmptinessTests()
    deepCopyTests()
    forEachJsonObjectTests()
    accessorErrorTests()
    nullAndEmptyValueTests()
    nestedStructureTests()
    parsingTests()
    numberAccessorTests()
  }

  private fun typeCheckTests() {
    "basic type checking properties" {
      val jsonString = """{"name": "test", "count": 42, "active": true, "items": [1,2,3]}"""
      val json = jsonString.parseJson() as JsonObject

      // Test root object
      json.isObject shouldBe true
      json.isArray shouldBe false
      json.isPrimitive shouldBe false

      // Test string field
      val nameElement = json["name"]!!
      nameElement.isObject shouldBe false
      nameElement.isArray shouldBe false
      nameElement.isPrimitive shouldBe true
      nameElement.isString shouldBe true
      nameElement.isNumber shouldBe false

      // Test number field
      val countElement = json["count"]!!
      countElement.isPrimitive shouldBe true
      countElement.isString shouldBe false
      countElement.isNumber shouldBe true

      // Test array field
      val itemsElement = json["items"]!!
      itemsElement.isObject shouldBe false
      itemsElement.isArray shouldBe true
      itemsElement.isPrimitive shouldBe false
    }

    "isNumber is false for quoted numeric strings and JSON null" {
      JsonPrimitive("42").isNumber shouldBe false
      JsonPrimitive(42).isNumber shouldBe true
      JsonNull.isNumber shouldBe false
    }

    "type checks and OrNull accessors are false or null for objects and arrays" {
      val nonPrimitives: List<JsonElement> = [JsonObject(emptyMap()), JsonArray([])]
      for (element in nonPrimitives) {
        withClue(element) {
          element.isString shouldBe false
          element.isNumber shouldBe false
          element.stringValueOrNull() shouldBe null
          element.intValueOrNull() shouldBe null
          element.doubleValueOrNull() shouldBe null
          element.booleanValueOrNull() shouldBe null
        }
      }
      val json = """{"obj": {"k": 1}, "list": [true]}""".parseJson()
      json.intValueOrNull("list") shouldBe null
      json.doubleValueOrNull("obj") shouldBe null
      json.booleanValueOrNull("list") shouldBe null
    }
  }

  private fun valueAccessorTests() {
    "primitive value extraction" {
      val userJson = sampleUser.toJsonElement()

      userJson.intValue("id") shouldBe 1
      userJson.stringValue("name") shouldBe "John Doe"
      userJson.booleanValue("active") shouldBe true
      userJson.doubleValue("score") shouldBe 95.5
    }

    "primitive value extraction with null safety" {
      val userJson = sampleUser.toJsonElement()

      userJson.intValueOrNull("id") shouldBe 1
      userJson.stringValueOrNull("name") shouldBe "John Doe"
      userJson.booleanValueOrNull("active") shouldBe true
      userJson.doubleValueOrNull("score") shouldBe 95.5

      // Test missing keys
      userJson.stringValueOrNull("missing") shouldBe null
      userJson.intValueOrNull("missing") shouldBe null
      userJson.booleanValueOrNull("missing") shouldBe null
      userJson.doubleValueOrNull("missing") shouldBe null
    }

    "OrNull accessors return null on a type mismatch" {
      val json = """{"name": "test", "obj": {}, "list": [1], "flag": "maybe", "num": 3.5}""".parseJson()
      json.intValueOrNull("name") shouldBe null
      json.doubleValueOrNull("name") shouldBe null
      json.stringValueOrNull("obj") shouldBe null
      json.booleanValueOrNull("flag") shouldBe null
      json.intValueOrNull("num") shouldBe null
      json.jsonObjectValueOrNull("list") shouldBe null
      json.jsonElementListOrNull("obj") shouldBe null
      json.intValueOrNull("name.child") shouldBe null
    }

    "booleanValue accepts only true and false" {
      val json = """{"yes": "yes", "one": 1, "t": true, "f": false}""".parseJson()
      json.booleanValue("t") shouldBe true
      json.booleanValue("f") shouldBe false
      shouldThrow<IllegalArgumentException> { json.booleanValue("yes") }
      shouldThrow<IllegalArgumentException> { json.booleanValue("one") }
      json.booleanValueOrNull("yes") shouldBe null
    }

    "OrNull accessors return the value when the type matches" {
      val json = """{"obj": {"k": 1}, "list": [1, "two"]}""".parseJson()
      json.jsonObjectValueOrNull("obj") shouldBe JsonObject(mapOf("k" to JsonPrimitive(1)))
      json.jsonObjectValueOrNull("obj")?.intValue("k") shouldBe 1
      json.jsonElementListOrNull("list") shouldBe [JsonPrimitive(1), JsonPrimitive("two")]
    }
  }

  private fun pathAccessTests() {
    "nested path access using dot notation" {
      val complexJson = complexJsonString.parseJson()

      complexJson.intValue("user.id") shouldBe 123
      complexJson.stringValue("user.profile.name") shouldBe "Jane Smith"
      complexJson.stringValue("user.profile.contact.email") shouldBe "jane@example.com"
      complexJson.stringValue("user.preferences.theme") shouldBe "dark"
      complexJson.booleanValue("user.preferences.notifications") shouldBe true
      complexJson.doubleValue("user.preferences.score") shouldBe 87.3
      complexJson.stringValue("metadata.version") shouldBe "1.0"
      complexJson.booleanValue("metadata.config.debug") shouldBe false
      complexJson.intValue("metadata.config.maxRetries") shouldBe 3
    }

    "path access using forward slash notation" {
      val complexJson = complexJsonString.parseJson()

      complexJson.getByPath("user/profile/name")?.stringValue shouldBe "Jane Smith"
      complexJson.getByPath("user/profile/contact/email")?.stringValue shouldBe "jane@example.com"
      complexJson.getByPath("user/preferences/theme")?.stringValue shouldBe "dark"
      complexJson.getByPath("user/missing/path") shouldBe null
      complexJson.getByPath("missing/path") shouldBe null
    }

    "path navigation ignores empty segments consistently" {
      val json = """{"a": {"b": 1}}""".parseJson()
      json.intValue("a..b") shouldBe 1
      json.intValueOrNull(".a.b.") shouldBe 1
      json.containsKeys("a..b") shouldBe true
      json.getByPath("a//b")?.intValue shouldBe 1
    }

    "a key containing a dot is reachable through getByPath" {
      val json = """{"a.b": 1}""".parseJson()
      json.getByPath("a.b")?.intValue shouldBe 1
      json.getOrNull("a.b") shouldBe null
    }

    "getByPath returns null when the path crosses a non-object" {
      """{"a": 1}""".parseJson().getByPath("a/b") shouldBe null
      """{"a": null}""".parseJson().getByPath("a/b") shouldBe null
      """{"a": [{"b": 1}]}""".parseJson().getByPath("a/b") shouldBe null
      JsonPrimitive("x").getByPath("a") shouldBe null
    }

    "getByPath returns JsonNull for a key that is present but null" {
      """{"a": {"b": null}}""".parseJson().getByPath("a/b") shouldBe JsonNull
    }
  }

  private fun containerAccessTests() {
    "contains key functionality" {
      val userJson = sampleUser.toJsonElement()
      val complexJson = complexJsonString.parseJson()

      // Simple keys
      userJson.containsKeys("id") shouldBe true
      userJson.containsKeys("name") shouldBe true
      userJson.containsKeys("email") shouldBe true
      userJson.containsKeys("missing") shouldBe false

      // Nested keys with dot notation
      complexJson.containsKeys("user.id") shouldBe true
      complexJson.containsKeys("user.profile.name") shouldBe true
      complexJson.containsKeys("user.profile.contact.email") shouldBe true
      complexJson.containsKeys("metadata.config.debug") shouldBe true
      complexJson.containsKeys("user.missing") shouldBe false
      complexJson.containsKeys("user.profile.missing") shouldBe false
      complexJson.containsKeys("missing.path") shouldBe false
    }

    "array operations" {
      val userJson = sampleUser.toJsonElement()
      val complexJson = complexJsonString.parseJson()

      // Test list extraction
      val tags = userJson.jsonElementList("tags")
      tags.size shouldBe 2
      tags[0].stringValue shouldBe "developer"
      tags[1].stringValue shouldBe "kotlin"

      // Test nested array
      val features = complexJson.jsonElementList("metadata.features")
      features.size shouldBe 3
      features[0].stringValue shouldBe "auth"
      features[1].stringValue shouldBe "api"
      features[2].stringValue shouldBe "ui"

      // Test null safety
      userJson.jsonElementListOrNull("missing") shouldBe null
    }

    "object operations" {
      val complexJson = complexJsonString.parseJson()

      val userObject = complexJson.jsonObjectValue("user")
      userObject.containsKeys("id") shouldBe true
      userObject.containsKeys("profile") shouldBe true

      val profileObject = complexJson.jsonObjectValue("user.profile")
      profileObject.containsKeys("name") shouldBe true
      profileObject.containsKeys("contact") shouldBe true

      // Test null safety
      complexJson.jsonObjectValueOrNull("missing") shouldBe null
      complexJson.jsonObjectValueOrNull("user.missing") shouldBe null
    }
  }

  private fun toMapTests() {
    "to map conversion" {
      val userJson = sampleUser.toJsonElement()
      val map = userJson.toMap()

      (map["id"] as String).toInt() shouldBe 1
      map["name"] shouldBe "John Doe"
      map["email"] shouldBe "john@example.com"
      (map["active"] as String).toBoolean() shouldBe true
      (map["score"] as String).toDouble() shouldBe 95.5

      @Suppress("UNCHECKED_CAST")
      val tags = map["tags"] as List<String>
      tags.size shouldBe 2
      tags[0] shouldBe "developer"
      tags[1] shouldBe "kotlin"
    }

    "to map conversion with nested objects" {
      val complexJson = complexJsonString.parseJson()
      val map = complexJson.toMap()

      @Suppress("UNCHECKED_CAST")
      val userMap = map["user"] as Map<String, Any?>
      (userMap["id"] as String).toInt() shouldBe 123

      @Suppress("UNCHECKED_CAST")
      val profileMap = userMap["profile"] as Map<String, Any?>
      profileMap["name"] shouldBe "Jane Smith"

      @Suppress("UNCHECKED_CAST")
      val contactMap = profileMap["contact"] as Map<String, Any?>
      contactMap["email"] shouldBe "jane@example.com"
    }

    "to map conversion rejects non-object elements" {
      val exception =
        shouldThrow<IllegalArgumentException> {
          JsonPrimitive("scalar").toMap()
        }
      exception.message shouldContain "Can only convert JsonObject to Map"
    }

    "toMap keeps the source text of a parsed number" {
      val map = """{"a": 1.0, "b": 1e3, "c": -0}""".parseJson().toMap()
      map shouldBe mapOf("a" to "1.0", "b" to "1e3", "c" to "-0")
    }
  }

  private fun sizeAndEmptinessTests() {
    "is empty and is not empty" {
      // Typed as JsonElement so the library's extensions are called, not Map.isEmpty.
      val emptyObject: JsonElement = JsonObject(emptyMap())
      val nonEmptyObject = sampleUser.toJsonElement()
      val primitiveElement = JsonPrimitive("test")

      emptyObject.isEmpty() shouldBe true
      emptyObject.isNotEmpty() shouldBe false

      nonEmptyObject.isEmpty() shouldBe false
      nonEmptyObject.isNotEmpty() shouldBe true

      // Non-empty primitive strings are not empty
      primitiveElement.isEmpty() shouldBe false
      primitiveElement.isNotEmpty() shouldBe true

      // Empty primitive strings are empty
      val emptyPrimitive = JsonPrimitive("")
      emptyPrimitive.isEmpty() shouldBe true
      emptyPrimitive.isNotEmpty() shouldBe false
    }

    "size property" {
      val userJson = sampleUser.toJsonElement()
      userJson.size shouldBe 6 // id, name, email, active, score, tags

      val emptyObject: JsonElement = JsonObject(emptyMap())
      emptyObject.size shouldBe 0
      val emptyArray: JsonElement = JsonArray(emptyList())
      emptyArray.size shouldBe 0
    }

    "keys property" {
      val userJson = sampleUser.toJsonElement()
      val keys = userJson.keys

      keys.contains("id") shouldBe true
      keys.contains("name") shouldBe true
      keys.contains("email") shouldBe true
      keys.contains("active") shouldBe true
      keys.contains("score") shouldBe true
      keys.contains("tags") shouldBe true
      keys.size shouldBe 6
    }

    "size counts array elements as well as object entries" {
      """["apple", "banana", "orange"]""".parseJson().size shouldBe 3
      """{"a": 1}""".parseJson().size shouldBe 1
      shouldThrow<IllegalArgumentException> { JsonPrimitive("x").size }
    }

    "isEmpty treats JSON null as empty and a whitespace-only string as non-empty" {
      JsonNull.isEmpty() shouldBe true
      JsonPrimitive("   ").isEmpty() shouldBe false
    }
  }

  private fun deepCopyTests() {
    "deep copy functionality" {
      val original = sampleUser.toJsonElement()
      val copy = original.deepCopy()

      copy shouldBe original
    }

    "deepCopy preserves non-finite numbers" {
      val original =
        JsonObject(
          mapOf(
            "x" to JsonPrimitive(Double.NaN),
            "nested" to JsonArray([JsonPrimitive(Double.POSITIVE_INFINITY)]),
          ),
        )
      original.deepCopy() shouldBe original
    }

    "deepCopy rebuilds every object and array and shares the primitives" {
      val original = """{"obj": {"list": [{"k": 1}]}, "s": "x"}""".parseJson()
      val copy = original.deepCopy()

      copy shouldBe original
      copy shouldNotBeSameInstanceAs original
      copy["obj"] shouldNotBeSameInstanceAs original["obj"]
      copy["obj.list"] shouldNotBeSameInstanceAs original["obj.list"]
      copy.jsonElementList("obj.list")[0] shouldNotBeSameInstanceAs original.jsonElementList("obj.list")[0]
      copy["s"] shouldBeSameInstanceAs original["s"]
    }
  }

  private fun forEachJsonObjectTests() {
    val sampleCompany = TestCompany(
      name = "Tech Corp",
      users = [sampleUser],
      metadata = mapOf("founded" to "2020", "size" to "startup"),
    )

    "for each json object with object" {
      val userJson = sampleUser.toJsonElement() as JsonObject
      var callCount = 0

      userJson.forEachJsonObject { obj ->
        callCount++
        obj.containsKeys("id") shouldBe true
      }

      callCount shouldBe 1
    }

    "for each json object with array of objects" {
      val companyJson = sampleCompany.toJsonElement()
      val usersArray = companyJson.jsonElementList("users")

      // Create a JsonArray from the list
      val jsonArray = JsonArray(usersArray)
      var callCount = 0

      jsonArray.forEachJsonObject { obj ->
        callCount++
        obj.containsKeys("id") shouldBe true
      }

      callCount shouldBe 1 // One user object
    }

    "forEachJsonObject skips array elements that are not objects without recursing" {
      val seen: MutableList<JsonObject> = []
      """[{"a": 1}, 2, "x", null, [{"b": 2}], {"c": 3}]""".parseJson().forEachJsonObject { seen += it }
      seen.map { it.keys } shouldBe [setOf("a"), setOf("c")]
    }

    "forEachJsonObject rejects a primitive or JSON null" {
      val primitives: List<JsonElement> = [JsonPrimitive(1), JsonPrimitive("x"), JsonNull]
      for (element in primitives) {
        shouldThrow<IllegalArgumentException> {
          element.forEachJsonObject { error("action must not run for $element") }
        }.message shouldBe "Not an object or array"
      }
    }
  }

  private fun accessorErrorTests() {
    "error handling for missing keys" {
      val userJson = sampleUser.toJsonElement()

      shouldThrow<IllegalArgumentException> {
        userJson.stringValue("missing")
      }

      shouldThrow<IllegalArgumentException> {
        userJson.intValue("missing")
      }

      shouldThrow<IllegalArgumentException> {
        userJson.booleanValue("missing")
      }

      shouldThrow<IllegalArgumentException> {
        userJson.doubleValue("missing")
      }
    }

    "error handling for type mismatches" {
      val jsonString = """{"name": "test", "count": 42}"""
      val json = jsonString.parseJson()

      // These should throw exceptions due to type mismatches
      shouldThrow<NumberFormatException> {
        json.intValue("name") // "test" is not a number
      }

      shouldThrow<IllegalArgumentException> {
        json.stringValue("count", "missing") // nested path on primitive
      }
    }

    "non-OrNull accessors reject JSON null instead of returning placeholder values" {
      val json = """{"value": null}""".parseJson()
      shouldThrow<IllegalArgumentException> { json.stringValue("value") }
      shouldThrow<IllegalArgumentException> { json.intValue("value") }
      shouldThrow<IllegalArgumentException> { json.doubleValue("value") }
      shouldThrow<IllegalArgumentException> { json.booleanValue("value") }
    }
  }

  private fun nullAndEmptyValueTests() {
    "null handling" {
      val jsonString = """{"name": "test", "value": null, "count": 42}"""
      val json = jsonString.parseJson()

      // Null values should be handled gracefully
      json.containsKeys("value") shouldBe true

      json.booleanValueOrNull("value") shouldBe null
      json.stringValueOrNull("value") shouldBe null
      json.intValueOrNull("value") shouldBe null
      json.doubleValueOrNull("value") shouldBe null

      json.booleanValueOrNull("value2") shouldBe null
      json.stringValueOrNull("value2") shouldBe null
      json.intValueOrNull("value2") shouldBe null
      json.doubleValueOrNull("value2") shouldBe null

      shouldThrow<IllegalArgumentException> { json.stringValue("value2") }
    }

    "edge cases with empty strings and arrays" {
      val edgeCaseJson = """
            {
                "emptyString": "",
                "emptyArray": [],
                "emptyObject": {},
                "whitespace": "   "
            }
        """.trimIndent().parseJson()

      edgeCaseJson.stringValue("emptyString") shouldBe ""
      edgeCaseJson.stringValue("whitespace") shouldBe "   "

      val emptyArray = edgeCaseJson.jsonElementList("emptyArray")
      emptyArray.size shouldBe 0

      val emptyObj = edgeCaseJson.jsonObjectValue("emptyObject")
      emptyObj.size shouldBe 0
    }
  }

  private fun nestedStructureTests() {
    "complex nested operations" {
      val nestedJson = """
            {
                "level1": {
                    "level2": {
                        "level3": {
                            "value": "deep",
                            "number": 42,
                            "array": [1, 2, 3]
                        }
                    }
                }
            }
        """.trimIndent().parseJson()

      nestedJson.stringValue("level1.level2.level3.value") shouldBe "deep"
      nestedJson.intValue("level1.level2.level3.number") shouldBe 42

      val deepArray = nestedJson.jsonElementList("level1.level2.level3.array")
      deepArray.size shouldBe 3
      deepArray[0].intValue shouldBe 1
      deepArray[1].intValue shouldBe 2
      deepArray[2].intValue shouldBe 3
    }

    "performance with large nested structure" {
      // Create a moderately complex structure to test performance
      val json = buildJsonObject {
        repeat(10) { i ->
          put(
            "section$i",
            buildJsonObject {
              put("id", i)
              put("name", "Section $i")
              put(
                "items",
                buildJsonArray {
                  repeat(5) { j ->
                    add(
                      buildJsonObject {
                        put("itemId", j)
                        put("value", "Item $j")
                        put("active", j % 2 == 0)
                      },
                    )
                  }
                },
              )
            },
          )
        }
      }

      json.containsKeys("section5.items") shouldBe true
      json.jsonElementList("section5.items").size shouldBe 5
      json.stringValue("section3.name") shouldBe "Section 3"
    }
  }

  private fun parsingTests() {
    "to json element with valid JSON" {
      val validJson = """{"name": "test", "value": 42}"""

      // Should work with verbose = false (default)
      val result1 = validJson.parseJson()
      result1.stringValue("name") shouldBe "test"
      result1.intValue("value") shouldBe 42

      // Should work with verbose = true
      val result2 = validJson.parseJson(verbose = true)
      result2.stringValue("name") shouldBe "test"
      result2.intValue("value") shouldBe 42
    }

    "to json element with invalid JSON throws exception" {
      val invalidJson = "not valid json {"

      // Should throw with verbose = false (default)
      shouldThrow<SerializationException> {
        invalidJson.parseJson()
      }

      // Should throw with verbose = true (logs warning before throwing)
      shouldThrow<SerializationException> {
        invalidJson.parseJson(verbose = true)
      }
    }

    "reformatJson re-encodes a JSON string, honoring prettyPrint" {
      val compact = """{"name":"compact","value":123}"""
      compact.reformatJson(prettyPrint = false) shouldBe compact
      compact.reformatJson() shouldBe
        """
        {
          "name": "compact",
          "value": 123
        }
        """.trimIndent()
      // Any argument selects the generic toJsonString, which serializes the String as a JSON string literal.
      compact.toJsonString(prettyPrint = false) shouldBe """"{\"name\":\"compact\",\"value\":123}""""
    }

    "the deprecated String.toJsonString still reformats" {
      @Suppress("DEPRECATION")
      val formatted = """{"a":1}""".toJsonString()
      formatted shouldBe "{\n  \"a\": 1\n}"
    }
  }

  private fun numberAccessorTests() {
    "number accessors accept every form of JSON number" {
      val json = """{"int": -12, "zero": 0, "frac": 3.25, "exp": 1e3, "negExp": 25E-1, "posExp": 1.5e+2}"""
        .parseJson()
      json.doubleValue("int") shouldBe -12.0
      json.doubleValue("zero") shouldBe 0.0
      json.doubleValue("frac") shouldBe 3.25
      json.doubleValue("exp") shouldBe 1000.0
      json.doubleValue("negExp") shouldBe 2.5
      json.doubleValue("posExp") shouldBe 150.0
      for (key in json.keys) {
        withClue(key) {
          json[key].isNumber shouldBe true
          json.doubleValueOrNull(key) shouldBe json.doubleValue(key)
        }
      }
      // -0.0 == 0.0, so check the sign through the infinity it divides into.
      1 / JsonUnquotedLiteral("-0").doubleValue shouldBe Double.NEGATIVE_INFINITY
    }

    "number accessors accept the non-finite values kotlinx writes" {
      val nonFinite: List<JsonElement> =
        [JsonPrimitive(Double.NaN), JsonPrimitive(Double.POSITIVE_INFINITY), JsonPrimitive(Double.NEGATIVE_INFINITY)]
      nonFinite.map { it.isNumber } shouldBe [true, true, true]
      nonFinite[0].doubleValue.isNaN() shouldBe true
      nonFinite[1].doubleValue shouldBe Double.POSITIVE_INFINITY
      nonFinite[2].doubleValueOrNull() shouldBe Double.NEGATIVE_INFINITY
    }

    // Each platform's own parser accepts some of these. All of them take a leading "+" or zero, ".5", "5." and
    // surrounding whitespace; the JVM and Apple native targets also take a float suffix and hex floats, and JS takes
    // hex and binary integers and any case of "nan". The accessors must reject all of them everywhere. The text is
    // read from the element itself, since a key containing "." is a path.
    "number accessors reject text that is not a JSON number on every platform" {
      val notNumbers = ["1.5f", "1.5d", "0x1p3", "0x10", "0b101", " 1.5 ", "+1.5", ".5", "5.", "01", "1e", "nan", ""]
      for (text in notNumbers) {
        withClue("\"$text\"") {
          JsonUnquotedLiteral(text).isNumber shouldBe false
          JsonPrimitive(text).doubleValueOrNull() shouldBe null
          shouldThrow<NumberFormatException> { JsonPrimitive(text).doubleValue }
        }
      }
    }

    "a quoted JSON number is still read by the number accessors but is not isNumber" {
      val json = """{"n": "2.5"}""".parseJson()
      json.doubleValue("n") shouldBe 2.5
      json.doubleValueOrNull("n") shouldBe 2.5
      json["n"].isNumber shouldBe false
    }
  }
}
