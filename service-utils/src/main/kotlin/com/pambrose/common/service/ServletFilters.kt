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

package com.pambrose.common.service

import io.dropwizard.metrics.servlets.HealthCheckServlet
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.FilterConfig
import jakarta.servlet.ServletConfig
import jakarta.servlet.ServletContext
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServlet
import java.util.Collections
import java.util.Enumeration

/**
 * Runs [filters] in front of the servlets that [KtorServletService] mounts through ktor-server-utils' `Route.servlet`,
 * the way a servlet container runs filters mapped to every path in front of every servlet.
 *
 * [wrap] gives each servlet a wrapper whose requests pass through the filters in list order and then reach the
 * servlet, unless a filter answers the request itself by not calling [FilterChain.doFilter]. The filters are
 * initialized, with the first wrapped servlet's context, when the first wrapper is, and destroyed after the last
 * wrapper is, so each filter is initialized and destroyed once however many servlets it guards. When a filter fails to
 * initialize, the ones initialized before it are destroyed and the failure is rethrown, which fails the server's start.
 */
internal class ServletFilters(
  private val filters: List<Filter>,
) {
  private val lock = Any()

  // The wrappers initialized and not yet destroyed. Guarded by lock.
  private var activeWrappers = 0

  /**
   * [servlet] wrapped so that its requests pass through the filters first, or [servlet] itself when there are none.
   *
   * A [HealthCheckServlet] is wrapped even without filters. The servlet bridge gives each servlet a context of its own,
   * so the wrapper's `init` is where that context can get the mapper of [provideHealthCheckMapper].
   */
  fun wrap(servlet: HttpServlet): HttpServlet =
    if (filters.isEmpty() && servlet !is HealthCheckServlet) servlet else FilteredServlet(servlet, this)

  internal fun acquire(context: ServletContext) =
    synchronized(lock) {
      if (activeWrappers == 0)
        initFilters(context)
      activeWrappers += 1
    }

  internal fun release() =
    synchronized(lock) {
      activeWrappers -= 1
      if (activeWrappers == 0)
        destroyFilters(filters).throwFirst()
    }

  internal fun chain(servlet: HttpServlet): FilterChain = Chain(servlet)

  private fun initFilters(context: ServletContext) {
    filters.forEachIndexed { index, filter ->
      try {
        filter.init(InstanceFilterConfig(filter, context))
      } catch (e: Throwable) {
        destroyFilters(filters.take(index)).forEach(e::addSuppressed)
        throw e
      }
    }
  }

  // Passes a request through the filters in order, and then to the servlet. One chain serves one request.
  private inner class Chain(
    private val servlet: HttpServlet,
  ) : FilterChain {
    private var next = 0

    override fun doFilter(
      request: ServletRequest,
      response: ServletResponse,
    ) {
      val filter = filters.getOrNull(next)
      next += 1
      if (filter != null)
        filter.doFilter(request, response, this)
      else
        servlet.service(request, response)
    }
  }
}

// An HttpServlet that runs the filters of its ServletFilters before servlet, and ties their initialization and
// destruction to its own.
private class FilteredServlet(
  @Transient private val servlet: HttpServlet,
  @Transient private val filters: ServletFilters,
) : HttpServlet() {
  override fun init(config: ServletConfig) {
    // The config is named after this wrapper's class. The servlet gets its own name, as it would unwrapped, and so does
    // the wrapper, so that ktor-server-utils' servlet bridge, which logs the wrapper's name, names the servlet.
    val named = RenamedServletConfig(servlet.javaClass.name, config)
    super.init(named)
    if (servlet is HealthCheckServlet)
      config.servletContext.provideHealthCheckMapper()
    filters.acquire(config.servletContext)
    try {
      servlet.init(named)
    } catch (e: Throwable) {
      runCatching { filters.release() }.exceptionOrNull()?.let(e::addSuppressed)
      throw e
    }
  }

  override fun service(
    request: ServletRequest,
    response: ServletResponse,
  ) = filters.chain(servlet).doFilter(request, response)

  override fun destroy() = listOf({ servlet.destroy() }, filters::release).runEach().throwFirst()

  override fun getServletInfo(): String = servlet.servletInfo.orEmpty()

  private companion object {
    private const val serialVersionUID = 4_218_552_119_346_617_801L
  }
}

private class RenamedServletConfig(
  private val name: String,
  private val config: ServletConfig,
) : ServletConfig by config {
  override fun getServletName(): String = name
}

// The config of a filter instance mounted without init parameters, as Jetty's FilterHolder(Filter) gives one.
private class InstanceFilterConfig(
  private val filter: Filter,
  private val context: ServletContext,
) : FilterConfig {
  override fun getFilterName(): String = filter.javaClass.name

  override fun getServletContext(): ServletContext = context

  override fun getInitParameter(name: String): String? = null

  override fun getInitParameterNames(): Enumeration<String> = Collections.emptyEnumeration()
}

// Destroys filters in reverse order, every one even when another throws, and returns what they threw.
private fun destroyFilters(filters: List<Filter>): List<Throwable> =
  filters.asReversed().map { filter -> { filter.destroy() } }.runEach()
