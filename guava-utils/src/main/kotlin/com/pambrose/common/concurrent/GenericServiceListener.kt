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

package com.pambrose.common.concurrent

import com.pambrose.common.dsl.GuavaDsl
import com.pambrose.common.dsl.GuavaDsl.serviceListener
import com.google.common.util.concurrent.Service
import io.github.oshai.kotlinlogging.KLogger

/**
 * Creates a [Service.Listener] for this [Service] that logs all lifecycle transitions using the provided [logger]:
 * running and terminated at INFO, the starting and stopping that lead to them at DEBUG, and failed at ERROR with
 * its cause.
 *
 * Before 6.0.0, Java callers got a method declared to return the mutable [GuavaDsl.ServiceListenerHelper].
 *
 * @param logger the [KLogger] instance to use for logging lifecycle events.
 * @return a configured [Service.Listener].
 */
fun Service.genericServiceListener(logger: KLogger): Service.Listener =
  serviceListener {
    val service = this@genericServiceListener
    starting { logger.debug { "Starting $service" } }
    running { logger.info { "Running $service" } }
    stopping { logger.debug { "Stopping $service" } }
    terminated { logger.info { "Terminated $service" } }
    failed { from, t -> logger.error(t) { "Failed on $from $service" } }
  }
