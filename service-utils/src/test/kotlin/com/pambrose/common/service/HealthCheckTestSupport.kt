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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory
import java.io.IOException
import java.sql.SQLException

/** The message of [secretHealthFailure], which may reach the server log but never a `/healthcheck` response. */
internal const val HEALTH_SECRET =
  "Access denied for user 'app'@'10.0.0.5' to jdbc:postgresql://db.internal:5432/prod?password=hunter2"

/** The message of [secretHealthFailure]'s cause. */
internal const val HEALTH_SECRET_CAUSE = "secret-root-cause-detail"

/** The name of the logger [RedactingHealthCheckRegistry] logs failing checks with. */
internal val redactingRegistryLogger: String = RedactingHealthCheckRegistry::class.java.name

/** An exception such as a database health check might throw, with a distinctive message and cause. */
internal fun secretHealthFailure() = SQLException(HEALTH_SECRET, IOException(HEALTH_SECRET_CAUSE))

/**
 * Runs [block] with a function that snapshots the events logged under [loggerName] in the meantime, DEBUG events
 * included.
 */
internal inline fun <T> capturingLogsOf(
  loggerName: String,
  block: (logs: () -> List<ILoggingEvent>) -> T,
): T {
  val appender = ListAppender<ILoggingEvent>().apply { start() }
  val logger = LoggerFactory.getLogger(loggerName) as Logger
  val savedLevel = logger.level
  logger.level = Level.DEBUG
  logger.addAppender(appender)
  return try {
    block { synchronized(appender) { appender.list.toList() } }
  } finally {
    logger.detachAppender(appender)
    logger.level = savedLevel
  }
}

/** The events logged at [level] whose message mentions [text]. */
internal fun List<ILoggingEvent>.loggedAt(
  level: Level,
  text: String,
) = filter { it.level == level && text in it.formattedMessage }
