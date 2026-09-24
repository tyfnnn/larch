package app.taigaclient.api

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.taigaclient.model.RefreshResponse
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalSerializationApi::class)
val TaigaJson: Json = Json {
    ignoreUnknownKeys = true
    // Taiga sends explicit nulls for many fields that are non-null in the model (e.g. an empty
    // `blocked_note` on some versions); fall back to the default instead of failing the whole list.
    coerceInputValues = true
    explicitNulls = false
    namingStrategy = JsonNamingStrategy.SnakeCase
    isLenient = true
}

/** One page of a paginated list, from Taiga's `x-pagination-*` headers. */
data class Page<T>(val items: List<T>, val page: Int, val hasNext: Boolean, val total: Int?)

/**
 * Where [TaigaHttp] gets its tokens and reports refreshed ones. Implemented by the session layer
 * so a rotated refresh token is persisted the moment it is issued.
 */
interface Credentials {
    val authToken: String
    val refreshToken: String?
    suspend fun onRefreshed(authToken: String, refreshToken: String?)
    suspend fun onExpired()
}

/**
 * The transport under [TaigaApi]: auth header, refresh-and-retry on 401, language header,
 * pagination headers and error decoding. Anything Taiga-resource-specific lives in [TaigaApi].
 */
class TaigaHttp(
    val instance: TaigaInstance,
    private val client: HttpClient,
    private val credentials: Credentials?,
    private val language: () -> String? = { null },
) {
    private val refreshMutex = Mutex()

    suspend fun <T> get(
        path: String,
        deserializer: DeserializationStrategy<T>,
        params: Map<String, Any?> = emptyMap(),
    ): T = decode(execute(HttpMethod.Get, path, params), deserializer)

    suspend fun <T> list(
        path: String,
        deserializer: KSerializer<T>,
        params: Map<String, Any?> = emptyMap(),
    ): List<T> {
        val response = execute(HttpMethod.Get, path, params) { header("x-disable-pagination", "True") }
        return decode(response, ListSerializer(deserializer))
    }

    suspend fun <T> page(
        path: String,
        deserializer: KSerializer<T>,
        page: Int,
        pageSize: Int,
        params: Map<String, Any?> = emptyMap(),
    ): Page<T> {
        val response = execute(HttpMethod.Get, path, params + mapOf("page" to page, "page_size" to pageSize))
        val items = decode(response, ListSerializer(deserializer))
        return pageFrom(response.headers, items, page)
    }

    suspend fun <T> send(
        method: HttpMethod,
        path: String,
        body: JsonObject?,
        deserializer: DeserializationStrategy<T>,
        params: Map<String, Any?> = emptyMap(),
    ): T = decode(execute(method, path, params) { jsonBody(body) }, deserializer)

    /** For endpoints that answer 204 / an empty body. */
    suspend fun sendNoContent(
        method: HttpMethod,
        path: String,
        body: JsonObject? = null,
        params: Map<String, Any?> = emptyMap(),
    ) {
        execute(method, path, params) { jsonBody(body) }
    }

    suspend fun <T> upload(
        path: String,
        fields: Map<String, String>,
        fileField: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        deserializer: DeserializationStrategy<T>,
    ): T {
        val response = execute(HttpMethod.Post, path, emptyMap(), timeoutMillis = 5 * 60_000) {
            setBody(MultiPartFormDataContent(formData {
                fields.forEach { (k, v) -> append(k, v) }
                append(fileField, bytes, Headers.build {
                    append(HttpHeaders.ContentType, mimeType)
                    append(HttpHeaders.ContentDisposition, "filename=\"${fileName.replace("\"", "")}\"")
                })
            }))
        }
        return decode(response, deserializer)
    }

    private fun HttpRequestBuilder.jsonBody(body: JsonObject?) {
        if (body != null) {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
    }

    private suspend fun execute(
        method: HttpMethod,
        path: String,
        params: Map<String, Any?>,
        timeoutMillis: Long = 30_000,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val sentToken = credentials?.authToken
        var response = rawRequest(method, path, params, sentToken, timeoutMillis, configure)

        if (response.status.value == 401 && credentials != null) {
            val fresh = refreshedToken(sentToken)
            response = rawRequest(method, path, params, fresh, timeoutMillis, configure)
            if (response.status.value == 401) {
                credentials.onExpired()
                throw SessionExpiredException()
            }
        }

        if (!response.status.isSuccess()) {
            val body = runCatching { TaigaJson.parseToJsonElement(response.bodyAsText()) }.getOrNull()
            throw apiExceptionFrom(response.status.value, body)
        }
        return response
    }

    /**
     * Refreshes once for any number of concurrent 401s: whoever gets the lock first refreshes,
     * everyone after sees that the token already changed and reuses it.
     */
    private suspend fun refreshedToken(rejectedToken: String?): String = refreshMutex.withLock {
        val creds = credentials ?: throw SessionExpiredException()
        if (creds.authToken != rejectedToken) return creds.authToken

        val refresh = creds.refreshToken ?: run {
            creds.onExpired()
            throw SessionExpiredException()
        }
        val response = rawRequest(
            HttpMethod.Post, "auth/refresh", emptyMap(), token = null, timeoutMillis = 30_000,
        ) { jsonBody(buildJsonObject { put("refresh", refresh) }) }

        if (!response.status.isSuccess()) {
            creds.onExpired()
            throw SessionExpiredException()
        }
        val refreshed = TaigaJson.decodeFromString(RefreshResponse.serializer(), response.bodyAsText())
        creds.onRefreshed(refreshed.authToken, refreshed.refresh ?: refresh)
        refreshed.authToken
    }

    private suspend fun rawRequest(
        method: HttpMethod,
        path: String,
        params: Map<String, Any?>,
        token: String?,
        timeoutMillis: Long,
        configure: HttpRequestBuilder.() -> Unit,
    ): HttpResponse = try {
        client.request(instance.apiUrl + path.trimStart('/')) {
            this.method = method
            header(HttpHeaders.Accept, "application/json")
            // A blank token is an anonymous session: public projects are readable without one.
            if (!token.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $token")
            language()?.let { header(HttpHeaders.AcceptLanguage, it) }
            params.forEach { (key, value) ->
                if (value != null) url.parameters.append(key, value.toString())
            }
            timeout { requestTimeoutMillis = timeoutMillis }
            configure()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: TaigaException) {
        throw e
    } catch (e: Exception) {
        throw NetworkException(networkMessage(e), e)
    }

    private suspend fun <T> decode(response: HttpResponse, deserializer: DeserializationStrategy<T>): T {
        val text = response.bodyAsText()
        return try {
            TaigaJson.decodeFromString(deserializer, text.ifBlank { "{}" })
        } catch (e: Exception) {
            throw TaigaException("Unexpected response from the server: ${e.message}", e)
        }
    }

    private fun networkMessage(e: Exception): String {
        val detail = e.message.orEmpty()
        return when {
            e::class.simpleName.orEmpty().contains("Timeout") || detail.contains("timeout", ignoreCase = true) ->
                "The server took too long to respond."
            detail.contains("certificate", ignoreCase = true) || detail.contains("SSL", ignoreCase = true) ->
                "Secure connection to ${instance.displayHost} failed (certificate problem)."
            else -> "Couldn't reach ${instance.displayHost}. Check your connection."
        }
    }

    internal companion object {
        fun <T> pageFrom(headers: Headers, items: List<T>, requested: Int): Page<T> {
            val paginated = headers["x-paginated"]?.equals("true", ignoreCase = true) ?: false
            val current = headers["x-pagination-current"]?.toIntOrNull() ?: requested
            val hasNext = paginated && !headers["x-pagination-next"].isNullOrBlank()
            val total = headers["x-pagination-count"]?.toIntOrNull()
            return Page(items, current, hasNext, total)
        }
    }
}

/** Configures a platform [HttpClient] for Taiga: timeouts, no default response validation. */
fun HttpClient.forTaiga(): HttpClient = config {
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
        requestTimeoutMillis = 30_000
    }
}

/** Shorthand for PATCH bodies: always carries the OCC `version`. */
fun versioned(version: Int, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
    buildJsonObject {
        block()
        put("version", version)
    }
