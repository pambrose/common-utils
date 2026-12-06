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

package com.pambrose.common.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import jakarta.servlet.Filter
import jakarta.servlet.FilterConfig
import jakarta.servlet.ServletConfig
import jakarta.servlet.ServletContext
import jakarta.servlet.http.HttpServlet

// A container's config for a wrapper, named after it, with one init parameter.
private fun containerConfig(context: ServletContext = mockk()): ServletConfig =
  mockk {
    every { servletContext } returns context
    every { servletName } returns "the-wrapper"
    // HttpServlet.init reads jakarta.servlet.http.legacyDoHead.
    every { getInitParameter(any()) } returns null
    every { getInitParameter("param") } returns "value"
  }

// A servlet that records its init and destroy in trail, and throws from either when asked to.
private class LifecycleServlet(
  private val trail: MutableList<String>,
  private val failInit: Boolean = false,
  private val failDestroy: Boolean = false,
) : HttpServlet() {
  override fun init() {
    trail += "servlet init"
    check(!failInit) { "servlet init failed" }
  }

  override fun destroy() {
    trail += "servlet destroy"
    check(!failDestroy) { "servlet destroy failed" }
  }

  override fun getServletInfo() = "lifecycle servlet"
}

// A mocked filter that records its init and destroy in trail, and throws from destroy when asked to.
private fun recordingFilter(
  name: String,
  trail: MutableList<String>,
  failDestroy: Boolean = false,
): Filter =
  mockk(relaxed = true) {
    every { init(any()) } answers { trail += "$name init" }
    every { destroy() } answers {
      trail += "$name destroy"
      check(!failDestroy) { "$name destroy failed" }
    }
  }

class ServletFiltersTests : StringSpec() {
  init {
    wrapTests()
    initFailureTests()
    destroyTests()
  }

  private fun wrapTests() {
    "without filters, wrap returns the servlet itself" {
      val servlet = LifecycleServlet([])
      ServletFilters([]).wrap(servlet) shouldBeSameInstanceAs servlet
    }

    "a wrapper and its servlet take the servlet's name and info, and its filters get the container's context" {
      val context = mockk<ServletContext>()
      val servlet = LifecycleServlet([])
      val filter = mockk<Filter>(relaxed = true)
      val filterConfig = slot<FilterConfig>()
      every { filter.init(capture(filterConfig)) } returns Unit

      val wrapped = ServletFilters([filter]).wrap(servlet)
      wrapped.init(containerConfig(context))

      wrapped.servletInfo shouldBe "lifecycle servlet"
      wrapped.servletName shouldBe LifecycleServlet::class.java.name
      wrapped.getInitParameter("param") shouldBe "value"
      servlet.servletName shouldBe LifecycleServlet::class.java.name
      servlet.servletContext shouldBeSameInstanceAs context
      servlet.getInitParameter("param") shouldBe "value"
      filterConfig.captured.apply {
        servletContext shouldBeSameInstanceAs context
        filterName shouldBe filter.javaClass.name
        getInitParameter("param") shouldBe null
        initParameterNames.hasMoreElements() shouldBe false
      }
    }
  }

  private fun initFailureTests() {
    "a servlet that fails to initialize gives back the filters, which are destroyed when no servlet holds them" {
      val trail = mutableListOf<String>()
      val filters = ServletFilters([recordingFilter("filter", trail)])

      shouldThrow<IllegalStateException> {
        filters.wrap(LifecycleServlet(trail, failInit = true)).init(containerConfig())
      }.message shouldBe "servlet init failed"

      trail shouldContainExactly ["filter init", "servlet init", "filter destroy"]
    }

    "a filter that fails to initialize destroys those before it, and the servlet is never initialized" {
      val trail = mutableListOf<String>()
      val failing = mockk<Filter> { every { init(any()) } throws IllegalStateException("filter init failed") }
      val filters = ServletFilters([recordingFilter("first", trail), failing, recordingFilter("third", trail)])

      shouldThrow<IllegalStateException> { filters.wrap(LifecycleServlet(trail)).init(containerConfig()) }
      trail shouldContainExactly ["first init", "first destroy"]
    }
  }

  private fun destroyTests() {
    "the filters are destroyed with the last servlet, in reverse order, all of them even when one throws" {
      val trail = mutableListOf<String>()
      val first = recordingFilter("first", trail, failDestroy = true)
      val second = recordingFilter("second", trail)
      val filters = ServletFilters([first, second])
      val (one, two) = List(2) { filters.wrap(LifecycleServlet(trail)).apply { init(containerConfig()) } }
      trail.clear()

      one.destroy()
      trail shouldContainExactly ["servlet destroy"]

      shouldThrow<IllegalStateException> { two.destroy() }.message shouldBe "first destroy failed"
      trail shouldContainExactly ["servlet destroy", "servlet destroy", "second destroy", "first destroy"]
      verifyOrder {
        second.destroy()
        first.destroy()
      }
    }

    "a servlet that fails to stop still gives back the filters, and its failure comes first" {
      val trail = mutableListOf<String>()
      val filter = recordingFilter("filter", trail, failDestroy = true)
      val wrapped = ServletFilters([filter]).wrap(LifecycleServlet(trail, failDestroy = true))
      wrapped.init(containerConfig())

      val failure = shouldThrow<IllegalStateException> { wrapped.destroy() }
      failure.message shouldBe "servlet destroy failed"
      failure.suppressed.map { it.message } shouldContainExactly ["filter destroy failed"]
      verify(exactly = 1) { filter.destroy() }
    }

    "filters a servlet never initialized are never destroyed" {
      val trail = mutableListOf<String>()
      ServletFilters([recordingFilter("filter", trail)]).wrap(LifecycleServlet(trail))
      trail.shouldBeEmpty()
    }
  }
}
