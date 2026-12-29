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

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module
import io.dropwizard.metrics.servlets.HealthCheckServlet
import jakarta.servlet.ServletContext

/**
 * Gives every Dropwizard [HealthCheckServlet] that is initialized with this context a Jackson mapper that can write the
 * `Optional` values a check puts in its details, unless the context already names a mapper.
 *
 * By default the servlet uses a mapper without modules, and since 2.16 Jackson refuses to write an `Optional` with one.
 * The response then fails partway, so a healthy service looks down to its probe.
 */
internal fun ServletContext.provideHealthCheckMapper() {
  if (getAttribute(HealthCheckServlet.HEALTH_CHECK_MAPPER) == null)
    setAttribute(HealthCheckServlet.HEALTH_CHECK_MAPPER, ObjectMapper().registerModule(Jdk8Module()))
}
