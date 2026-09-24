package app.taigaclient.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Everything the client can fail with. The UI only ever needs [message]; the subclasses exist so
 * callers can react to the few cases that need special handling.
 */
open class TaigaException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The server could not be reached at all (DNS, TLS, offline, timeout). */
class NetworkException(message: String, cause: Throwable? = null) : TaigaException(message, cause)

/** The session is gone: the refresh token was rejected too. The user has to log in again. */
class SessionExpiredException : TaigaException("Your session has expired. Please sign in again.")

/**
 * An HTTP error response. Taiga (see `taiga/base/exceptions.py: format_exception`) sends one of:
 * - `{"_error_message": "...", "_error_type": "..."}` for plain errors,
 * - `{"field": ["message", …], …}` for validation errors,
 * - `{"detail": "...", "code": "..."}` from the JWT authentication layer.
 */
open class ApiException(
    val status: Int,
    message: String,
    val fieldErrors: Map<String, List<String>> = emptyMap(),
    val errorType: String? = null,
) : TaigaException(message)

/**
 * Optimistic concurrency conflict: someone else changed the same fields since this client read
 * the item (`OCCResourceMixin` answers 400 with a `version` field error). Reload and retry.
 */
class VersionConflictException(status: Int, fieldErrors: Map<String, List<String>>) :
    ApiException(
        status,
        "This item was changed by someone else in the meantime. It has been reloaded — please apply your change again.",
        fieldErrors,
    )

internal fun apiExceptionFrom(status: Int, body: JsonElement?): ApiException {
    val obj = body as? JsonObject
    val errorMessage = (obj?.get("_error_message") as? JsonPrimitive)?.contentOrNull
    val errorType = (obj?.get("_error_type") as? JsonPrimitive)?.contentOrNull
    val detail = (obj?.get("detail") as? JsonPrimitive)?.contentOrNull

    val fieldErrors = obj.orEmpty()
        .filterKeys { !it.startsWith("_") && it != "detail" && it != "code" }
        .mapValues { (_, v) -> v.messages() }
        .filterValues { it.isNotEmpty() }

    if (status == 400 && "version" in fieldErrors) return VersionConflictException(status, fieldErrors)

    val message = errorMessage
        ?: detail
        ?: fieldErrors.entries.firstOrNull()?.let { (field, msgs) ->
            if (field == "non_field_errors" || field == "__all__") msgs.first() else "${field.humanize()}: ${msgs.first()}"
        }
        ?: defaultMessage(status)

    return ApiException(status, message, fieldErrors, errorType)
}

private fun JsonElement.messages(): List<String> = when (this) {
    is JsonPrimitive -> listOfNotNull(contentOrNull)
    is JsonArray -> flatMap { it.messages() }
    is JsonObject -> values.flatMap { it.messages() }
}

private fun String.humanize() = replace('_', ' ').replaceFirstChar { it.uppercase() }

private fun defaultMessage(status: Int) = when (status) {
    401 -> "You are not signed in."
    403 -> "You don't have permission to do that."
    404 -> "Not found. It may have been deleted or you may not have access."
    429 -> "Too many requests. Please wait a moment and try again."
    451 -> "This project is blocked."
    in 500..599 -> "The Taiga server had a problem ($status). Please try again later."
    else -> "Request failed ($status)."
}
