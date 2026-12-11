package com.shaurya.shopfront.data.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.CancellationException
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.IOException

/** `{"error":{"code","message", ...extra}}`; [extra] holds every other key inside `error`. */
data class ApiError(val code: String, val message: String, val extra: JsonObject)

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Http(val status: Int, val error: ApiError?) : ApiResult<Nothing>
    data class Network(val cause: Throwable) : ApiResult<Nothing>
    /** A 2xx body that did not decode. Retrying replays the same bytes, so it cannot help. */
    data class Decode(val cause: Throwable) : ApiResult<Nothing>
}

fun parseApiError(body: String?): ApiError? {
    if (body.isNullOrBlank()) return null
    return try {
        val err = Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject ?: return null
        val code = err["code"]?.jsonPrimitive?.contentOrNull ?: return null
        ApiError(
            code,
            err["message"]?.jsonPrimitive?.contentOrNull ?: "",
            JsonObject(err.filterKeys { it != "code" && it != "message" }),
        )
    } catch (_: Exception) {
        null // not JSON, or not the error shape
    }
}

/** IOException -> Network. A 2xx body that fails to decode -> Decode. */
suspend fun <T> call(block: suspend () -> Response<T>): ApiResult<T> = try {
    val r = block()
    if (r.isSuccessful) {
        @Suppress("UNCHECKED_CAST")
        ApiResult.Ok(r.body() as T)
    } else {
        ApiResult.Http(r.code(), parseApiError(r.errorBody()?.use(ResponseBody::string)))
    }
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    ApiResult.Network(e)
} catch (e: kotlinx.serialization.SerializationException) {
    ApiResult.Decode(e)
}
