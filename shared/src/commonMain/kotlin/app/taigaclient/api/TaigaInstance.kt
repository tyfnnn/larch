package app.taigaclient.api

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.cancellation.CancellationException

/**
 * A Taiga server. [apiUrl] always ends in `/` (e.g. `https://api.taiga.io/api/v1/`) so that
 * resource paths can be appended directly. [webUrl] is the front-end (also ending in `/`), used
 * for "open in browser" and as the OAuth redirect target of the SSO plugins.
 */
@Serializable
data class TaigaInstance(
    val apiUrl: String,
    val webUrl: String,
    val publicRegisterEnabled: Boolean = false,
    /**
     * The `type` the front-end's password form logs in with (`conf.json: loginFormType`):
     * `normal` by default, `ldap` on servers with an LDAP plugin.
     */
    val loginType: String = "normal",
    /** Single sign-on methods the server's front-end offers, from its `conf.json`. */
    val ssoProviders: List<SsoProvider> = emptyList(),
) {
    val isTaigaCloud: Boolean get() = apiUrl.startsWith(CLOUD_API)

    /** Host shown in the UI to tell accounts on different servers apart. */
    val displayHost: String get() = if (isTaigaCloud) "taiga.io" else runCatching { Url(webUrl).host }.getOrDefault(webUrl)

    /** The front-end's login page, which every SSO plugin uses as its redirect target. */
    val loginPageUrl: String get() = webUrl.trimEnd('/') + "/login"

    val isLdap: Boolean get() = loginType == "ldap"

    fun projectWebUrl(slug: String) = "${webUrl.trimEnd('/')}/project/$slug/"
    fun itemWebUrl(projectSlug: String, kind: String, ref: Int) = "${projectWebUrl(projectSlug)}$kind/$ref"

    companion object {
        const val CLOUD_API = "https://api.taiga.io/api/v1/"
        const val CLOUD_WEB = "https://tree.taiga.io/"

        /** Offline fallback for Taiga Cloud; normally Cloud is resolved like any server. */
        val Cloud = TaigaInstance(apiUrl = CLOUD_API, webUrl = CLOUD_WEB, publicRegisterEnabled = true)
    }
}

/**
 * Turns whatever the user typed ("taiga.example.com", "https://pm.example.com/taiga",
 * "http://192.168.1.10:9000", "https://api.example.com/api/v1") into a verified [TaigaInstance].
 *
 * Self-hosted Taiga serves its front-end configuration at `{front}/conf.json`, whose `api` key is
 * the authoritative API URL — it may live on another host or path than the front-end. The same
 * file names the login form type and the SSO plugins (see [SsoProvider.fromConf]). When the file
 * is missing or unreachable, the standard docker layout (`{front}/api/v1/`) is tried. A candidate
 * is only accepted once `GET {api}locales` (public, cheap, present on every version) answers with
 * a JSON list, so a typo can't produce an account that fails on every request.
 */
class InstanceResolver(private val client: HttpClient) {

    suspend fun resolve(input: String): TaigaInstance {
        val raw = input.trim()
        if (raw.isEmpty()) throw TaigaException("Enter the address of your Taiga server.")
        if (isCloudAlias(raw)) return resolveCloud()

        val base = normalize(raw)
        val baseString = base.toString().trimEnd('/')

        // Typed the API URL itself. Its front-end is probably one level up; try its conf.json too.
        if (base.encodedPath.trimEnd('/').endsWith("/api/v1")) {
            val api = "$baseString/"
            val front = baseString.removeSuffix("/api/v1")
            if (probe(api)) {
                val conf = conf(front)?.takeIf { it.api == api }
                return instance(api, front, conf)
            }
            throw unreachable(raw)
        }

        val conf = conf(baseString)
        val candidates = listOfNotNull(conf?.api, "$baseString/api/v1/").distinct()
        for (api in candidates) {
            if (probe(api)) return instance(api, baseString, conf?.takeIf { it.api == api } ?: conf)
        }
        throw unreachable(raw)
    }

    /** Taiga Cloud, with its current SSO options read from its own conf.json. */
    suspend fun resolveCloud(): TaigaInstance {
        val conf = conf(TaigaInstance.CLOUD_WEB.trimEnd('/'))
        return if (conf != null && conf.api == TaigaInstance.CLOUD_API) instance(conf.api, TaigaInstance.CLOUD_WEB.trimEnd('/'), conf)
        else TaigaInstance.Cloud
    }

    private fun instance(api: String, front: String, conf: Conf?) = TaigaInstance(
        apiUrl = api,
        webUrl = "$front/",
        publicRegisterEnabled = conf?.publicRegister ?: false,
        loginType = conf?.loginType ?: "normal",
        ssoProviders = conf?.providers.orEmpty(),
    )

    private data class Conf(
        val api: String,
        val publicRegister: Boolean,
        val loginType: String,
        val providers: List<SsoProvider>,
    )

    private suspend fun conf(base: String): Conf? = try {
        val response = client.get("$base/conf.json") { header(HttpHeaders.Accept, "application/json") }
        if (!response.status.isSuccess()) null
        else {
            val json = TaigaJson.parseToJsonElement(response.bodyAsText()) as? JsonObject
            val api = (json?.get("api") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            if (json == null || api == null) null
            else {
                // `api` may be relative ("/api/v1/") behind a reverse proxy.
                val resolved = URLBuilder("$base/").takeFrom(api).buildString().trimEnd('/') + "/"
                Conf(
                    api = resolved,
                    publicRegister = (json["publicRegisterEnabled"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    loginType = (json["loginFormType"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "normal",
                    providers = SsoProvider.fromConf(json, apiUrl = resolved),
                )
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun probe(api: String): Boolean = try {
        val response = client.get("${api}locales") { header(HttpHeaders.Accept, "application/json") }
        response.status.isSuccess() && TaigaJson.parseToJsonElement(response.bodyAsText()) is JsonArray
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun unreachable(input: String) = TaigaException(
        "Couldn't find a Taiga server at \"$input\". Check the address, and that the server is reachable from this device."
    )

    internal companion object {
        private val cloudHosts = setOf("taiga.io", "tree.taiga.io", "api.taiga.io", "www.taiga.io")

        fun isCloudAlias(raw: String): Boolean {
            val host = runCatching { normalize(raw).host }.getOrNull() ?: return false
            return host.lowercase() in cloudHosts
        }

        /** Adds `https://` when no scheme was typed and drops query, fragment and a trailing `/`. */
        fun normalize(raw: String): Url {
            val withScheme = if ("://" in raw) raw else "https://$raw"
            val url = Url(withScheme)
            if (url.host.isBlank()) throw TaigaException("\"$raw\" is not a valid server address.")
            return URLBuilder(url).apply {
                parameters.clear()
                fragment = ""
            }.build()
        }
    }
}
