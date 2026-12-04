package pt.sightings.core.data.error

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

/**
 * What went wrong, independent of how it is shown. Screens map each kind to a string resource,
 * so ViewModels never hold user-facing text.
 */
enum class ErrorKind {
    NETWORK,             // no connection, or the gateway is unreachable
    SERVICE_UNAVAILABLE, // gateway up, but this feature's service is down (503)
    UNAUTHORIZED,        // 401: not logged in, wrong password or expired token
    FORBIDDEN,           // 403
    NOT_FOUND,           // 404
    CONFLICT,            // 409: e.g. username already taken
    INVALID,             // 400/422: the server rejected the input
    SERVER,              // 5xx or a response we could not read
    UNKNOWN,
}

class AppException(
    val kind: ErrorKind,
    val detail: String? = null,
    cause: Throwable? = null,
) : Exception(detail ?: kind.name, cause)

/** Runs a network/database call and turns failures into Result.failure(AppException). */
suspend inline fun <T> apiCall(crossinline block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e // never swallow coroutine cancellation
    } catch (e: Throwable) {
        Result.failure(e.toAppException())
    }

fun Throwable.toAppException(): AppException = when (this) {
    is AppException -> this
    is HttpException -> AppException(kindForStatus(code()), errorDetail(), this)
    is IOException -> AppException(ErrorKind.NETWORK, cause = this)
    is SerializationException -> AppException(ErrorKind.SERVER, cause = this)
    else -> AppException(ErrorKind.UNKNOWN, message, this)
}

val Throwable.errorKind: ErrorKind get() = toAppException().kind

private fun kindForStatus(code: Int): ErrorKind = when (code) {
    400, 422 -> ErrorKind.INVALID
    401 -> ErrorKind.UNAUTHORIZED
    403 -> ErrorKind.FORBIDDEN
    404 -> ErrorKind.NOT_FOUND
    409 -> ErrorKind.CONFLICT
    502, 503, 504 -> ErrorKind.SERVICE_UNAVAILABLE
    else -> ErrorKind.SERVER
}

/** FastAPI errors look like {"detail": "..."}; keep the text for logs and debugging. */
private fun HttpException.errorDetail(): String? = try {
    response()?.errorBody()?.string()?.let { body ->
        Json.parseToJsonElement(body).jsonObject["detail"]?.let { detail ->
            runCatching { detail.jsonPrimitive.content }.getOrDefault(detail.toString())
        }
    }
} catch (_: Exception) {
    null
}
