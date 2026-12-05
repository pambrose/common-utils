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

package com.pambrose.common.exposed

import org.jetbrains.exposed.v1.core.Function
import org.jetbrains.exposed.v1.core.IColumnType
import org.jetbrains.exposed.v1.core.QueryBuilder
import org.jetbrains.exposed.v1.jodatime.JodaLocalDateTimeColumnType
import org.joda.time.DateTime

/**
 * Creates a nullable [DateTime] [CustomExpr] from the given SQL [text].
 *
 * **Security:** [text] is copied into the generated SQL verbatim, with no escaping or parameter binding, so never
 * build it from user input or other request data: anything that reaches it is executed as SQL (SQL injection).
 * Pass only fixed SQL such as `"NOW()"`, and use Exposed's parameterized expressions for values.
 *
 * @param text the raw SQL expression text (e.g., `"NOW()"`); a fixed SQL fragment, never user input
 * @return a [CustomExpr] typed as nullable [DateTime]
 */
fun customDateTimeConstant(text: String) = CustomExpr<DateTime?>(text, JodaLocalDateTimeColumnType())

/**
 * Creates a non-null [DateTime] [CustomExpr] from the given SQL [str].
 *
 * **Security:** [str] is copied into the generated SQL verbatim, with no escaping or parameter binding, so never
 * build it from user input or other request data: anything that reaches it is executed as SQL (SQL injection).
 * Pass only fixed SQL such as `"CURRENT_TIMESTAMP"`, and use Exposed's parameterized expressions for values.
 *
 * @param str the raw SQL expression text; a fixed SQL fragment, never user input
 * @return a [CustomExpr] typed as [DateTime]
 */
fun dateTimeExpr(str: String): CustomExpr<DateTime> = CustomExpr(str, JodaLocalDateTimeColumnType())

/**
 * An Exposed [Function] that embeds raw SQL text as a typed expression in queries.
 *
 * **Security:** [text] is appended to the generated SQL verbatim, with no escaping or parameter binding, so never
 * build it from user input or other request data: anything that reaches it is executed as SQL (SQL injection).
 * Reserve it for fixed SQL fragments such as `NOW()` or `CURRENT_DATE`, and use Exposed's parameterized
 * expressions (for example `stringParam(...)` or a comparison against a column) for anything derived from a
 * request.
 *
 * @param T the Kotlin type this expression evaluates to
 * @property text the raw SQL expression text; a fixed SQL fragment, never user input
 * @param columnType the Exposed column type used for result mapping
 */
open class CustomExpr<T>(
  val text: String,
  columnType: IColumnType<T & Any>,
) : Function<T>(columnType) {
  override fun toQueryBuilder(queryBuilder: QueryBuilder): Unit =
    queryBuilder {
      append(text)
    }
}
