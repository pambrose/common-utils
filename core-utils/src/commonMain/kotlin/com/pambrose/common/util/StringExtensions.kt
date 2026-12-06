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
@file:JvmName("StringExtensionsKt")
@file:JvmMultifileClass

package com.pambrose.common.util

import kotlin.jvm.JvmMultifileClass
import kotlin.jvm.JvmName
import kotlin.math.log10

/** Returns `true` if this trimmed [String] is wrapped in single quotes. */
fun String.isSingleQuoted() = isBracketed('\'', '\'')

/** Returns `true` if this trimmed [String] is not wrapped in single quotes. */
fun String.isNotSingleQuoted() = !isSingleQuoted()

/** Returns `true` if this trimmed [String] is wrapped in double quotes. */
fun String.isDoubleQuoted() = isBracketed('"', '"')

/** Returns `true` if this trimmed [String] is not wrapped in double quotes. */
fun String.isNotDoubleQuoted() = !isDoubleQuoted()

/** Returns `true` if this [String] is either single-quoted or double-quoted. */
fun String.isQuoted() = isSingleQuoted() || isDoubleQuoted()

/** Returns `true` if this [String] is not quoted. */
fun String.isNotQuoted() = !isQuoted()

/** Wraps this [String] in single quotes. */
fun String.toSingleQuoted() = "'$this'"

/** Wraps this [String] in double quotes. */
fun String.toDoubleQuoted() = "\"$this\""

/**
 * Appends [suffix] to this [String] when [cnt] is not 1 (simple English pluralization).
 *
 * @param cnt the count to check
 * @param suffix the suffix to append for plural form (default `"s"`)
 * @return the original string if [cnt] is 1, otherwise the string with [suffix] appended
 */
fun String.pluralize(
  cnt: Int,
  suffix: String = "s",
) = if (cnt == 1) this else "$this$suffix"

/**
 * Converts a single-quoted [String] to a double-quoted [String]. Surrounding whitespace is dropped, and inner
 * backslashes and double quotes are backslash-escaped so the result is a well-formed double-quoted string.
 * A string that is not single-quoted is returned unchanged.
 */
fun String.singleToDoubleQuoted() =
  when {
    !isSingleQuoted() -> {
      this
    }

    else -> {
      trim()
        .let { it.substring(1, it.length - 1) }
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .toDoubleQuoted()
    }
  }

/** Returns `null` if this [String] is blank, otherwise returns the string itself. */
fun String.nullIfBlank() = ifBlank { null }

/**
 * Ensures this [String] starts with [prefix], prepending it if absent.
 *
 * @param prefix the required prefix
 * @return the string guaranteed to start with [prefix]
 */
fun String.ensurePrefix(prefix: CharSequence) = if (startsWith(prefix)) this else "$prefix$this"

/**
 * Ensures this [String] ends with [suffix], appending it if absent.
 *
 * @param suffix the required suffix
 * @return the string guaranteed to end with [suffix]
 */
fun String.ensureSuffix(suffix: CharSequence) = if (this.endsWith(suffix)) this else "$this$suffix"

/** Ensures this [String] starts with a leading `/`. */
fun String.ensureLeadingSlash() = ensurePrefix("/")

/**
 * Joins this list of strings into a path, adding no leading or trailing separator of its own: a separator the first
 * element starts with, or the last one ends with, is kept.
 *
 * Extension function on [List]<[String]>.
 *
 * @param separator the path separator (default `"/"`)
 * @return the joined path string
 */
fun List<String>.join(separator: CharSequence = "/") = toPath(addPrefix = false, addTrailing = false, separator)

/**
 * Joins this list of strings into a root-relative path (with a leading separator).
 *
 * Extension function on [List]<[String]>.
 *
 * @param addTrailing whether to add a trailing separator (default `false`)
 * @param separator the path separator (default `"/"`)
 * @return the joined path string
 */
fun List<String>.toRootPath(
  addTrailing: Boolean = false,
  separator: CharSequence = "/",
) = toPath(addPrefix = true, addTrailing = addTrailing, separator = separator)

/**
 * Joins this list of strings into a path with configurable leading and trailing separators.
 *
 * Extension function on [List]<[String]>. Every leading [separator] on an element after the first, and every
 * trailing one on an element before the last, is removed, and elements left empty are skipped, so elements never
 * produce doubled separators.
 *
 * @param addPrefix whether to prepend [separator] to the first element if it lacks one (default `true`)
 * @param addTrailing whether to append [separator] to the last element (default `true`)
 * @param separator the path separator (default `"/"`)
 * @return the joined path string
 */
fun List<String>.toPath(
  addPrefix: Boolean = true,
  addTrailing: Boolean = true,
  separator: CharSequence = "/",
): String {
  val nonEmpty = filter { it.isNotEmpty() }
  if (separator.isEmpty()) return nonEmpty.joinToString("")
  // The first element keeps its leading separators; a later one loses them, and is skipped if nothing is left.
  val elems = nonEmpty.take(1) + nonEmpty.drop(1).map { it.trimStart(separator) }.filter { it.isNotEmpty() }
  return elems
    .mapIndexed { i, s ->
      val start = if (i == 0 && addPrefix) s.ensurePrefix(separator) else s
      when {
        i < elems.lastIndex -> start.trimEnd(separator)
        addTrailing -> start.ensureSuffix(separator)
        else -> start
      }
    }.joinToString(separator)
}

private fun String.trimStart(separator: CharSequence): String {
  var s = this
  while (s.startsWith(separator)) s = s.removePrefix(separator)
  return s
}

private fun String.trimEnd(separator: CharSequence): String {
  var s = this
  while (s.endsWith(separator)) s = s.removeSuffix(separator)
  return s
}

/**
 * Returns the 0-based line number of the first line matching [regex], or -1 if not found.
 *
 * Extension function on [String].
 */
fun String.firstLineNumberOf(regex: Regex) = lines().firstLineNumberOf(regex)

/**
 * Returns the 0-based index of the first element matching [regex], or -1 if not found.
 *
 * Extension function on [List]<[String]>.
 */
fun List<String>.firstLineNumberOf(regex: Regex) =
  asSequence()
    .mapIndexed { i, str -> i to str }
    .filter { it.second.contains(regex) }
    .map { it.first }
    .firstOrNull() ?: -1

/**
 * Returns the 0-based line number of the last line matching [regex], or -1 if not found.
 *
 * Extension function on [String].
 */
fun String.lastLineNumberOf(regex: Regex) = lines().lastLineNumberOf(regex)

/**
 * Returns the 0-based index of the last element matching [regex], or -1 if not found.
 *
 * Extension function on [List]<[String]>.
 */
fun List<String>.lastLineNumberOf(regex: Regex) =
  mapIndexed { i, str -> i to str }
    .asReversed()
    .asSequence()
    .filter { it.second.contains(regex) }
    .map { it.first }
    .firstOrNull() ?: -1

/**
 * Returns the lines between the first match of [start] and the last match of [end], exclusive.
 *
 * Extension function on [String].
 *
 * @param start the regex marking the start boundary
 * @param end the regex marking the end boundary
 * @return the lines between the boundaries, or an empty list if boundaries are not found
 */
fun String.linesBetween(
  start: Regex,
  end: Regex,
) = lines().linesBetween(start, end)

/**
 * Returns the elements between the first match of [start] and the last match of [end], exclusive.
 *
 * Extension function on [List]<[String]>.
 *
 * @param start the regex marking the start boundary
 * @param end the regex marking the end boundary
 * @return the elements between the boundaries, or an empty list if boundaries are not found
 */
fun List<String>.linesBetween(
  start: Regex,
  end: Regex,
): List<String> {
  val startIdx = firstLineNumberOf(start)
  val endIdx = lastLineNumberOf(end)
  if (startIdx == -1 || endIdx == -1 || startIdx + 1 > endIdx) return emptyList()
  return subList(startIdx + 1, endIdx)
}

/**
 * Returns `true` if this trimmed [String] starts with [startChar] and ends with [endChar].
 *
 * As with [isSingleQuoted], the trimmed string must be at least two characters long, so a single character is not
 * bracketed even when [startChar] and [endChar] are the same.
 *
 * @param startChar the expected opening character (default `'['`)
 * @param endChar the expected closing character (default `']'`)
 */
fun String.isBracketed(
  startChar: Char = '[',
  endChar: Char = ']',
) = trim().run { length >= 2 && startsWith(startChar) && endsWith(endChar) }

/**
 * Returns `true` if this [String] is not bracketed by [startChar] and [endChar].
 *
 * @param startChar the opening character to check (default `'['`)
 * @param endChar the closing character to check (default `']'`)
 */
fun String.isNotBracketed(
  startChar: Char = '[',
  endChar: Char = ']',
) = !isBracketed(startChar, endChar)

/**
 * Wraps this [String] with [startChar] and [endChar].
 *
 * @param startChar the opening character (default `'['`)
 * @param endChar the closing character (default `']'`)
 * @return the bracketed string
 */
fun String.asBracketed(
  startChar: Char = '[',
  endChar: Char = ']',
) = "$startChar$this$endChar"

/** Returns `true` if this [String] can be parsed as an [Int]. */
fun String.isInt() = toIntOrNull() != null

/** Returns `true` if this [String] cannot be parsed as an [Int]. */
fun String.isNotInt() = !isInt()

/**
 * Returns `true` if this [String] can be parsed as a [Float].
 *
 * Parsing is the platform's own [toFloatOrNull]. All platforms accept a sign, an exponent, surrounding
 * whitespace, `NaN` and `Infinity`. They differ on other forms: the JVM, Kotlin/Native and wasmJs also accept a
 * trailing `f`/`d` and hexadecimal floating-point literals (`0x1p3`), and JS instead accepts hexadecimal integers
 * (`0x10`).
 */
fun String.isFloat() = toFloatOrNull() != null

/** Returns `true` if this [String] cannot be parsed as a [Float]. */
fun String.isNotFloat() = !isFloat()

/**
 * Returns `true` if this [String] can be parsed as a [Double].
 *
 * Parsing is the platform's own [toDoubleOrNull], so the same platform differences as [isFloat] apply.
 */
fun String.isDouble() = toDoubleOrNull() != null

/** Returns `true` if this [String] cannot be parsed as a [Double]. */
fun String.isNotDouble() = !isDouble()

/**
 * Trims whitespace and removes [len] characters from both ends of this [String].
 *
 * @param len the number of characters to remove from each end (default 1)
 * @return the trimmed substring
 * @throws IllegalArgumentException if [len] is negative or the trimmed string is shorter than `2 * len`.
 */
fun String.trimEnds(len: Int = 1): String {
  // Checked explicitly because JS's substring swaps or clamps out-of-range indices instead of throwing.
  require(len >= 0) { "len must not be negative but was $len" }
  val trimmed = trim()
  // Compared against half the length because 2 * len overflows to a negative Int for len >= 2^30.
  require(len <= trimmed.length / 2) { "Cannot remove $len characters from each end of \"$trimmed\"" }
  return trimmed.substring(len, trimmed.length - len)
}

/**
 * Returns the substring between the first occurrence of [begin] and the last occurrence of [end].
 *
 * @param begin the start delimiter
 * @param end the end delimiter
 * @return the substring between the delimiters
 */
fun String.substringBetween(
  begin: String,
  end: String,
) = substringAfter(begin).substringBeforeLast(end)

/**
 * Prepends line numbers to each line of this [String].
 *
 * @param separator the character between the line number and content (default `':'`)
 * @return the string with line numbers
 */
fun String.withLineNumbers(separator: Char = ':'): String {
  val lines = lines()
  val len = (log10(lines.size.toDouble()) + 1).toInt()
  return lines.mapIndexed { i, s -> "${(i + 1).toString().padEnd(len + 1)}$separator $s" }
    .joinToString("\n")
}

private const val REGEX_METACHARACTERS = """\^$.|+()[]{}"""

/**
 * Converts a glob-style pattern (using `*` and `?` wildcards) to a regex pattern string.
 *
 * Extension property on [String]. `*` matches any run of characters other than line terminators, as `.*` does, and
 * `?` becomes `.`. Every other character matches itself, with the regex metacharacters `\ ^ $ . | + ( ) [ ] { }`
 * escaped. The result is anchored with `^` and `$`.
 *
 * A run of `*`s is written once, and a glob with no segment between two `*`s converts as before (`"a*b"` becomes
 * `^a.*b$`). Each segment between two `*`s is matched where it first occurs, and a failed match never comes back to
 * try a later occurrence: for a glob, the first occurrence is always the right one. On the JVM, Native and Wasm the
 * segment becomes an atomic group (`"*a?b*"` becomes `^(?>.*?a.b).*$`). JavaScript's `RegExp` has no atomic groups,
 * so on Kotlin/JS it becomes an atomic lookahead followed by a back reference that consumes what it matched
 * (`^(?=(.*?a.b))\1.*$`), and each such segment is a capturing group, numbered from 1, that holds the text from the
 * end of the previous segment through the end of this one.
 *
 * Matching an n-character subject against an m-character glob therefore takes `O(n * m)` steps, where writing `.*`
 * for each `*` took about n^k steps to fail for a glob with k `*`s.
 */
val String.toPattern: String
  get() {
    val segments = split('*')
    return buildString {
      append('^')
      appendGlobSegment(segments.first())
      if (segments.size > 1) {
        // Empty middle segments come from a run of stars, which matches what a single star does.
        segments.subList(1, segments.lastIndex)
          .filter { it.isNotEmpty() }
          .forEachIndexed { i, segment -> appendFirstOccurrence(segment, i + 1) }
        append(".*")
        appendGlobSegment(segments.last())
      }
      append('$')
    }
  }

// Matches up to and including the first occurrence of the segment, and never backtracks into it. An atomic group is
// used wherever the engine has one: it adds no capturing group, and the lookahead form fails on the JVM, whose
// case-insensitive back reference (JDK 17's Pattern.CIBackRef) counts a group's length in chars but steps through it
// by code points, so a group holding a surrogate pair can read past the end of the input and throw
// StringIndexOutOfBoundsException.
private fun StringBuilder.appendFirstOccurrence(
  segment: String,
  groupNumber: Int,
) {
  if (regexHasAtomicGroups) {
    append("(?>.*?")
    appendGlobSegment(segment)
    append(')')
  } else {
    // A lookahead is atomic, and the back reference consumes what it matched. The back reference is always followed
    // by the next lookahead or by the final .*, never by a literal digit that could extend its group number (\1
    // followed by 0 reading as \10).
    append("(?=(.*?")
    appendGlobSegment(segment)
    append("))\\")
    append(groupNumber)
  }
}

private fun StringBuilder.appendGlobSegment(segment: String) {
  segment.forEach { ch ->
    when (ch) {
      '?' -> append('.')
      in REGEX_METACHARACTERS -> append('\\').append(ch)
      else -> append(ch)
    }
  }
}

/**
 * Converts this glob-style pattern string to a [Regex]; see [toPattern] for the conversion.
 *
 * Matching takes `O(n * m)` steps for an n-character subject and an m-character glob, so a glob taken from user input
 * cannot cause catastrophic backtracking. That bound still grows with both lengths, so limit the length of an
 * untrusted glob and of the text matched against it. A very long glob can also exceed a regex engine's own limits:
 * on Kotlin/JS, V8 throws a `SyntaxError` on the first match against a glob with around a thousand segments between
 * `*`s, as it did for around 1,500 `*`s before.
 *
 * @param ignoreCase whether to ignore case when matching (default `false`)
 * @return the compiled [Regex]
 */
fun String.asRegex(ignoreCase: Boolean = false) =
  if (ignoreCase)
    Regex(this.toPattern, RegexOption.IGNORE_CASE)
  else
    Regex(this.toPattern)

/**
 * Joins the given [elems] into a `/`-separated path, filtering out empty elements.
 *
 * @param elems the path elements
 * @return the joined path string
 */
fun pathOf(vararg elems: Any): String = elems.toList().map { it.toString() }.filter { it.isNotEmpty() }.join("/")

// Only the characters that end an authority for URL parsers. Lenient ones (MongoDB's, libpq's) accept a raw ", ', <,
// >, { or } in a password, so ending the authority at one of those would leave such a password visible.
private val AUTHORITY_TERMINATORS = charArrayOf('/', '?', '#')

// A password key is recognized after these: the query's ? and &, and the ; of JDBC URLs such as SQL Server's.
private val PARAMETER_SEPARATORS = charArrayOf('?', '&', ';')
private const val PASSWORD_KEY = "password="
private const val MASK = "*****"
private const val MASKED_CREDENTIALS = "$MASK:$MASK"

/**
 * Masks the credentials in every URL and connection string in a string, replacing each one with `*****`.
 *
 * It masks two forms:
 * - **Credentials in a URL authority** (`scheme://user:pass@host`). The credentials in `"https://user:pass@host.com"`
 *   become `*****:*****`, and in a log line holding several URLs each one is masked, whatever separates them. Only an
 *   `@` inside an authority (between `://` and the first `/`, `?`, `#`, whitespace, or the next `://`) separates
 *   credentials, so an `@` in the path, query, or fragment is left alone. Credentials must be percent-encoded as
 *   RFC 3986 requires: an unencoded `/`, `?`, `#` or space in a password ends the authority early.
 * - **A `password` query parameter or property**, the key in any case, as JDBC URLs carry it: `?password=s3cret` or
 *   `&password=s3cret` becomes `password=*****`, as does `;password=s3cret` in a `;`-separated URL such as
 *   SQL Server's. The key must follow `?`, `&` or `;` directly and be followed by `=` directly. A value after `?` or
 *   `&` ends at the next `&` or whitespace, and one after `;` at the next `;` or whitespace or, when it starts with
 *   `{`, after the closing `}` (SQL Server's escape, in which `}}` stands for `}`). So an unencoded space in a
 *   password, an `&` in a query value or a `;` in an unbraced property value ends it early. Nothing else ends a
 *   value, a quote included, since lenient drivers accept an unencoded one in a password: for a URL inside quotes or
 *   JSON, the mask runs on past the closing quote to the end just described, hiding the text before that end too.
 *
 * Other forms are left as they are: the Oracle `user/pass@host` form, JSON-escaped (`https:\/\/`) and
 * percent-encoded URLs, other keys (such as `pwd`, `sslpassword`, tokens and API keys), and a `password` key that
 * starts the string or follows whitespace, as in a libpq `host=db password=s3cret` string. Mask those before logging.
 *
 * The string is scanned once, so the time taken is linear in its length.
 *
 * @return the string with masked credentials, or the original string if no credentials are present
 */
fun String.maskUrlCredentials(): String = maskAuthorityCredentials().maskPasswordParameters()

private fun String.maskAuthorityCredentials(): String {
  val masked = StringBuilder()
  var copied = 0
  var schemeEnd = indexOf("://")
  while (schemeEnd != -1) {
    val authorityStart = schemeEnd + 3
    // The next URL bounds this authority, so a URL with no path cannot run on into the next one and hide it
    val nextSchemeEnd = indexOf("://", authorityStart)
    val at = lastAtInAuthority(authorityStart, if (nextSchemeEnd == -1) length else nextSchemeEnd)
    if (at != -1) {
      masked.append(this, copied, authorityStart).append(MASKED_CREDENTIALS)
      copied = at
    }
    schemeEnd = nextSchemeEnd
  }
  return if (copied == 0) this else masked.append(this, copied, length).toString()
}

// The index of the last @ in the authority that starts at [start] and ends at [limit] or at the first terminator or
// whitespace before it, or -1 when it holds none. Noting it during the one scan of the authority keeps the masking
// linear: searching back from the authority's end with lastIndexOf went on to the start of the string whenever the
// authority held no @, which took quadratic time over many URLs.
private fun String.lastAtInAuthority(
  start: Int,
  limit: Int,
): Int {
  var at = -1
  var index = start
  while (index < limit && !this[index].endsAuthority()) {
    if (this[index] == '@') at = index
    index++
  }
  return at
}

private fun Char.endsAuthority(): Boolean = this in AUTHORITY_TERMINATORS || isWhitespace()

private fun String.maskPasswordParameters(): String {
  val masked = StringBuilder()
  var copied = 0
  var index = 0
  while (index < length) {
    val separator = this[index]
    if (separator in PARAMETER_SEPARATORS && startsWith(PASSWORD_KEY, index + 1, ignoreCase = true)) {
      val valueStart = index + 1 + PASSWORD_KEY.length
      masked.append(this, copied, valueStart).append(MASK)
      copied = passwordValueEnd(valueStart, separator)
      index = copied
    } else {
      index++
    }
  }
  return if (copied == 0) this else masked.append(this, copied, length).toString()
}

// The end of the password value that starts at [valueStart], after the key that followed [separator].
private fun String.passwordValueEnd(
  valueStart: Int,
  separator: Char,
): Int {
  if (separator != ';') return plainValueEnd(valueStart, '&')
  return if (getOrNull(valueStart) == '{') bracedValueEnd(valueStart + 1) else plainValueEnd(valueStart, ';')
}

// A value after ? or & ends at the next &, and an unbraced one after ; at the next ;. Either ends at whitespace.
private fun String.plainValueEnd(
  start: Int,
  terminator: Char,
): Int {
  var index = start
  while (index < length && !this[index].endsValue(terminator)) index++
  return index
}

private fun Char.endsValue(terminator: Char): Boolean = this == terminator || isWhitespace()

// A ;-separated value in braces, whose content starts at [start], is SQL Server's escape for one holding a ; or a
// space. It ends at the first } that is not doubled, and an unclosed brace runs to the end of the string, so nothing
// after it is left visible.
private fun String.bracedValueEnd(start: Int): Int {
  var index = start
  while (index < length) {
    when {
      this[index] != '}' -> index++
      getOrNull(index + 1) == '}' -> index += 2
      else -> return index + 1
    }
  }
  return length
}

/**
 * Obfuscates this [String] by replacing characters at every [freq]-th position with `'*'`.
 *
 * Positions count code points, so a surrogate pair (such as an emoji) is replaced or kept as a whole.
 *
 * This is a display hint, **not redaction**: it keeps the string's length and, by default, half of its characters,
 * which is enough to recover a short secret or narrow a guess. Do not use it to keep passwords, tokens or keys out of
 * logs; leave the secret out, or replace it whole, as [maskUrlCredentials] does for URL credentials.
 *
 * @param freq the replacement frequency (default every 2nd character, starting at index 0)
 * @return the obfuscated string
 * @throws IllegalArgumentException if [freq] is not positive (it is used as a modulus divisor).
 */
fun String.obfuscate(freq: Int = 2): String {
  require(freq > 0) { "freq must be positive but was $freq" }
  return buildString {
    var index = 0
    var position = 0
    while (index < this@obfuscate.length) {
      val end = index + if (this@obfuscate.isSurrogatePairAt(index)) 2 else 1
      if (position % freq == 0) append('*') else append(this@obfuscate, index, end)
      index = end
      position++
    }
  }
}

private fun String.isSurrogatePairAt(index: Int) =
  this[index].isHighSurrogate() && index + 1 < length && this[index + 1].isLowSurrogate()

/**
 * Truncates this [String] to at most [len] characters.
 *
 * A surrogate pair (such as an emoji) that would be cut in half is dropped whole, so the result can be one
 * character shorter than [len].
 *
 * @param len the maximum length
 * @return the original string if its length is within [len], otherwise its first [len] characters
 * @throws IllegalArgumentException if [len] is negative.
 */
fun String.maxLength(len: Int): String {
  // Checked explicitly because JS's substring clamps a negative index instead of throwing.
  require(len >= 0) { "len must not be negative but was $len" }
  return when {
    length <= len -> this
    len > 0 && isSurrogatePairAt(len - 1) -> substring(0, len - 1)
    else -> substring(0, len)
  }
}
