package app.taigaclient.api

import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The single sign-on plugins Taiga servers use. Each one is detected from the front-end's
 * `conf.json` and started exactly the way its front-end plugin starts it, so the identity
 * provider sees the redirect URI it was configured with.
 */
@Serializable
enum class SsoKind {
    /** taiga-contrib-github-auth. Code comes back to `{front}/login?code=…&state=github`. */
    GitHub,

    /** taiga-contrib-gitlab-auth. Code comes back to `{front}/login?code=…&state=gitlab`. */
    GitLab,

    /**
     * taiga-contrib-openid-auth (Keycloak, Authentik, …): the front-end runs the authorization
     * code flow; the code comes back to `{front}/login?code=…` and is posted as `type: openid`.
     */
    OpenId,

    /**
     * taiga-contrib-oidc-auth (mozilla-django-oidc): the *backend* runs the whole flow from
     * `{api root}/oidc/authenticate/` and finally redirects to `{front}/login?type=oidc&auth_token=…`.
     */
    Oidc,
}

@Serializable
data class SsoProvider(
    val kind: SsoKind,
    /** Button label: "GitHub", "GitLab", or the name the server gives its OpenID provider. */
    val name: String,
    val clientId: String? = null,
    /** Authorization endpoint (GitLab base URL for [SsoKind.GitLab]; full start URL for [SsoKind.Oidc]). */
    val authorizeUrl: String? = null,
    val scope: String? = null,
) {
    /** Where the in-app browser starts, for a server whose login page is [loginPage]. */
    fun startUrl(loginPage: String): String {
        val redirect = loginPage.encodeURLParameter()
        return when (kind) {
            SsoKind.GitHub ->
                "https://github.com/login/oauth/authorize?client_id=${clientId.orEmpty().encodeURLParameter()}" +
                    "&redirect_uri=$redirect&state=github&scope=user:email"
            SsoKind.GitLab ->
                "${authorizeUrl.orEmpty().trimEnd('/')}/oauth/authorize?client_id=${clientId.orEmpty().encodeURLParameter()}" +
                    "&state=gitlab&response_type=code&scope=read_user&redirect_uri=$redirect"
            SsoKind.OpenId ->
                "${authorizeUrl.orEmpty()}${if ('?' in authorizeUrl.orEmpty()) '&' else '?'}redirect_uri=$redirect" +
                    "&client_id=${clientId.orEmpty().encodeURLParameter()}&response_type=code" +
                    "&scope=${(scope ?: "openid email").encodeURLParameter()}"
            SsoKind.Oidc -> authorizeUrl.orEmpty()
        }
    }

    companion object {
        /** Reads the providers a server's `conf.json` enables. [apiUrl] is its resolved API URL. */
        fun fromConf(conf: JsonObject, apiUrl: String): List<SsoProvider> = buildList {
            fun str(key: String) = (conf[key] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() && it != "null" && !it.startsWith("\${") }

            val plugins = (conf["contribPlugins"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }

            str("gitHubClientId")?.let { add(SsoProvider(SsoKind.GitHub, "GitHub", clientId = it)) }
            val gitLabId = str("gitLabClientId")
            val gitLabUrl = str("gitLabUrl")
            if (gitLabId != null && gitLabUrl != null) {
                val name = if (Url(gitLabUrl).host == "gitlab.com") "GitLab" else "GitLab (${Url(gitLabUrl).host})"
                add(SsoProvider(SsoKind.GitLab, name, clientId = gitLabId, authorizeUrl = gitLabUrl))
            }
            str("openidAuth")?.let { url ->
                add(
                    SsoProvider(
                        SsoKind.OpenId, str("openidName") ?: "OpenID Connect",
                        clientId = str("openidClientId") ?: "taiga", authorizeUrl = url, scope = str("openidScope"),
                    )
                )
            }
            if (plugins.any { "oidc-auth" in it } || str("oidcButtonText") != null || str("oidcMountPoint") != null) {
                // Same computation as the plugin: the API URL minus its last path segments ("/api/v1/").
                val root = apiUrl.trimEnd('/').removeSuffix("/v1").removeSuffix("/api")
                val mount = str("oidcMountPoint") ?: "/oidc"
                add(
                    SsoProvider(
                        SsoKind.Oidc, str("oidcButtonText") ?: "OpenID Connect",
                        authorizeUrl = "$root/${mount.trim('/')}/authenticate/?next=/",
                    )
                )
            }
        }
    }
}

/** What an in-app browser sign-in produced. */
sealed interface WebLoginOutcome {
    /** A one-time code to hand to `POST /auth` with this body. */
    data class Code(val body: JsonObject) : WebLoginOutcome

    /** Finished tokens, from the backend-driven OIDC redirect or the front-end's storage. */
    data class Tokens(val authToken: String, val refreshToken: String?) : WebLoginOutcome

    data class Failed(val message: String) : WebLoginOutcome
}

/**
 * The platform-independent half of an in-app browser sign-in. The platform web view reports every
 * navigation to [interpret]; when it returns non-null the web view must cancel that navigation
 * (so the web front-end doesn't consume the one-time code) and the login completes natively.
 *
 * With no [provider] the browser simply opens the server's own login page: whatever sign-in the
 * page offers — including plugins this app doesn't know — either redirects through a URL that
 * [interpret] recognises, or ends with the front-end holding a session, which [fromStorage] picks
 * up from `localStorage` via [STORAGE_SCRIPT].
 */
class WebLoginFlow(val instance: TaigaInstance, val provider: SsoProvider?) {
    val startUrl: String = provider?.startUrl(instance.loginPageUrl) ?: instance.loginPageUrl
    val title: String = provider?.let { "Sign in with ${it.name}" } ?: "Sign in to ${instance.displayHost}"

    private val front = Url(instance.webUrl)

    fun interpret(url: String): WebLoginOutcome? {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return null
        if (!parsed.encodedPath.trimEnd('/').endsWith("/login")) return null
        val q = parsed.parameters

        // Backend-driven OIDC hands over the finished session in the redirect.
        q["auth_token"]?.takeIf { it.isNotBlank() }?.let { return WebLoginOutcome.Tokens(it, q["refresh"]?.takeIf(String::isNotBlank)) }

        val onFront = parsed.host.equals(front.host, ignoreCase = true)
        val error = q["error"]
        if (error != null && (onFront || q["type"] == "oidc")) {
            return WebLoginOutcome.Failed(q["error_description"]?.takeIf { it.isNotBlank() } ?: "Sign-in was refused ($error).")
        }

        val code = q["code"]?.takeIf { it.isNotBlank() } ?: return null
        if (!onFront) return null
        val loginPage = instance.loginPageUrl
        val body = when (q["state"] ?: provider?.kind?.stateName) {
            "github" -> buildJsonObject { put("type", "github"); put("code", code) }
            "gitlab" -> buildJsonObject { put("type", "gitlab"); put("code", code); put("redirectUri", loginPage) }
            // taiga-contrib-openid-auth sends no state; the plugin posts `url` = the redirect URI.
            else -> buildJsonObject { put("type", "openid"); put("code", code); put("url", loginPage) }
        }
        return WebLoginOutcome.Code(body)
    }

    /**
     * [storageJson] is the result of evaluating [STORAGE_SCRIPT] in the page: a JSON array of the
     * raw `localStorage` values, which the front-end itself JSON-encodes.
     */
    fun fromStorage(storageJson: String?): WebLoginOutcome.Tokens? {
        val array = runCatching { TaigaJson.parseToJsonElement(unwrapJsString(storageJson ?: return null)) as? JsonArray }.getOrNull() ?: return null
        fun value(i: Int): String? {
            val raw = (array.getOrNull(i) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull ?: return null
            return runCatching { (TaigaJson.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull }.getOrNull() ?: raw
        }
        val token = value(0)?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return WebLoginOutcome.Tokens(token, value(1)?.takeIf { it.isNotBlank() && it != "null" })
    }

    /** Android's evaluateJavascript returns string results JSON-quoted; iOS returns them raw. */
    private fun unwrapJsString(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("\"")) (TaigaJson.parseToJsonElement(trimmed) as? JsonPrimitive)?.contentOrNull ?: trimmed else trimmed
    }

    /** Only ask the page for its session while it is the Taiga front-end itself. */
    fun isFrontEnd(url: String): Boolean = runCatching { Url(url).host.equals(front.host, ignoreCase = true) }.getOrDefault(false)

    companion object {
        const val STORAGE_SCRIPT = "JSON.stringify([localStorage.getItem('token'), localStorage.getItem('refresh')])"
    }
}

private val SsoKind.stateName: String?
    get() = when (this) {
        SsoKind.GitHub -> "github"
        SsoKind.GitLab -> "gitlab"
        else -> null
    }
