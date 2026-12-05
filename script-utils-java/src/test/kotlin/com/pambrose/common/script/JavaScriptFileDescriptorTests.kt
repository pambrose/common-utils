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

import com.sun.management.UnixOperatingSystemMXBean
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeLessThan
import java.io.File
import java.lang.management.ManagementFactory

/**
 * Tests that compiling a script releases the file descriptors the compiler opens (SA-016). java-scriptengine opens a
 * standard file manager for every compilation and never closes it, so each evaluation left one descriptor per jar on
 * the classpath open until garbage collection.
 */
class JavaScriptFileDescriptorTests : StringSpec() {
  init {
    fileDescriptorTests()
  }

  private fun fileDescriptorTests() {
    // The count is read after each evaluation, and the highest reading is compared with the one before them, so a
    // garbage collection that happens to close leaked descriptors partway through cannot hide the leak.
    "repeated evaluations do not leave the classpath jars open".config(enabled = osBean != null) {
      val os = checkNotNull(osBean)
      // Each leaked evaluation held one descriptor per jar, so the leak is only visible on a classpath of many jars.
      classpathJarCount shouldBeGreaterThan MAX_GROWTH * 2

      JavaScript().use { script ->
        // The first evaluations open what the compiler keeps for the life of the JVM, such as the JDK's module image.
        repeat(WARM_UP_EVALS) { script.eval("1") }
        val before = os.openFileDescriptorCount
        val peak = (1..EVALS).maxOf {
          script.eval("1")
          os.openFileDescriptorCount
        }
        peak - before shouldBeLessThan MAX_GROWTH.toLong()
      }
    }
  }

  private companion object {
    const val WARM_UP_EVALS = 2
    const val EVALS = 10

    // Leaves room for descriptors other threads of the test JVM open meanwhile.
    const val MAX_GROWTH = 10

    val osBean = ManagementFactory.getOperatingSystemMXBean() as? UnixOperatingSystemMXBean

    val classpathJarCount =
      System.getProperty("java.class.path").split(File.pathSeparator).count { it.endsWith(".jar") }
  }
}
