package smoke

import com.pambrose.common.dsl.KtorDsl
import com.pambrose.common.json.intValue
import com.pambrose.common.util.isFloat
import kotlinx.serialization.json.JsonPrimitive

// One use of each multiplatform module, compiled for every target. JsonPrimitive also needs json-utils to export
// kotlinx-serialization as `api`.
fun commonSmoke(): List<Any> = listOf("1.5".isFloat(), JsonPrimitive(42).intValue, KtorDsl)
