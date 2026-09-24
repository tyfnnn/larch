package app.taigaclient

import app.taigaclient.api.InstanceResolver
import app.taigaclient.api.SsoKind
import app.taigaclient.api.SsoProvider
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.TaigaJson
import app.taigaclient.api.WebLoginFlow
import app.taigaclient.api.WebLoginOutcome
import app.taigaclient.api.forTaiga
import app.taigaclient.feature.LoginStore
import app.taigaclient.feature.ServerChoice
import app.taigaclient.session.AccountManager
import app.taigaclient.session.SecureStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val server = TaigaInstance(
    apiUrl = "https://taiga.example.com/api/v1/",
    webUrl = "https://taiga.example.com/",
    ssoProviders = emptyList(),
)

/** A conf.json as the Authentik/Keycloak docs configure taiga-contrib-openid-auth. */
private const val AUTHENTIK_CONF = """{
  "api": "https://taiga.example.com/api/v1/",
  "loginFormType": "normal",
  "openidAuth": "https://auth.example.com/application/o/authorize/",
  "openidName": "Authentik",
  "openidScope": "openid email profile",
  "openidClientId": "taiga-client-id",
  "contribPlugins": ["/plugins/openid-auth/openid-auth.json"]
}"""

class SsoProviderTest {

    @Test
    fun providers_are_detected_from_conf_json() {
        val cloud = SsoProvider.fromConf(TaigaJson.parseToJsonElement(Fixtures.CLOUD_CONF).jsonObject, TaigaInstance.CLOUD_API)
        assertEquals(listOf(SsoKind.GitHub, SsoKind.GitLab), cloud.map { it.kind })

        val authentik = SsoProvider.fromConf(TaigaJson.parseToJsonElement(AUTHENTIK_CONF).jsonObject, server.apiUrl).single()
        assertEquals(SsoKind.OpenId, authentik.kind)
        assertEquals("Authentik", authentik.name)
        assertEquals("taiga-client-id", authentik.clientId)

        val mozilla = SsoProvider.fromConf(
            TaigaJson.parseToJsonElement("""{"api": "x", "contribPlugins": ["/plugins/oidc-auth/oidc-auth.json"], "oidcButtonText": "Company SSO"}""").jsonObject,
            apiUrl = "https://taiga.example.com/api/v1/",
        ).single()
        assertEquals(SsoKind.Oidc, mozilla.kind)
        assertEquals("Company SSO", mozilla.name)
        assertEquals("https://taiga.example.com/oidc/authenticate/?next=/", mozilla.startUrl(server.loginPageUrl))
    }

    @Test
    fun disabled_or_unsubstituted_values_are_ignored() {
        val conf = """{"gitHubClientId": "", "gitLabClientId": null, "gitLabUrl": "https://gitlab.com", "openidAuth": "${'$'}{OPENID_URL}"}"""
        assertEquals(emptyList(), SsoProvider.fromConf(TaigaJson.parseToJsonElement(conf).jsonObject, server.apiUrl))
    }

    @Test
    fun start_urls_match_what_each_plugin_sends() {
        val login = "https://taiga.example.com/login"
        val github = Url(SsoProvider(SsoKind.GitHub, "GitHub", clientId = "abc").startUrl(login))
        assertEquals("github.com", github.host)
        assertEquals(login, github.parameters["redirect_uri"])
        assertEquals("github", github.parameters["state"])
        assertEquals("user:email", github.parameters["scope"])

        val gitlab = Url(SsoProvider(SsoKind.GitLab, "GitLab", clientId = "id", authorizeUrl = "https://git.example.com/").startUrl(login))
        assertEquals("https://git.example.com/oauth/authorize", gitlab.toString().substringBefore('?'))
        assertEquals("gitlab", gitlab.parameters["state"])
        assertEquals("code", gitlab.parameters["response_type"])

        val authentik = Url(
            SsoProvider(SsoKind.OpenId, "Authentik", clientId = "taiga", authorizeUrl = "https://auth.example.com/application/o/authorize/", scope = "openid email profile")
                .startUrl(login)
        )
        assertEquals("auth.example.com", authentik.host)
        assertEquals(login, authentik.parameters["redirect_uri"])
        assertEquals("taiga", authentik.parameters["client_id"])
        assertEquals("openid email profile", authentik.parameters["scope"])
    }
}

class WebLoginFlowTest {

    private fun flow(kind: SsoKind?) = WebLoginFlow(server, kind?.let { SsoProvider(it, it.name, clientId = "c", authorizeUrl = "https://auth.example.com/authorize") })

    @Test
    fun ignores_pages_that_are_not_the_login_callback() {
        val f = flow(SsoKind.OpenId)
        assertNull(f.interpret("https://auth.example.com/if/flow/default-authentication-flow/?next=%2F"))
        assertNull(f.interpret("https://github.com/login?return_to=%2Flogin%2Foauth%2Fauthorize"))
        assertNull(f.interpret("https://taiga.example.com/login"))
        // A /login?code=… on the identity provider itself is not ours.
        assertNull(f.interpret("https://auth.example.com/login?code=abc"))
    }

    @Test
    fun openid_code_is_posted_with_the_redirect_url() {
        val outcome = assertIs<WebLoginOutcome.Code>(flow(SsoKind.OpenId).interpret("https://taiga.example.com/login?code=xyz&session_state=1"))
        assertEquals("openid", outcome.body["type"]!!.jsonPrimitive.content)
        assertEquals("xyz", outcome.body["code"]!!.jsonPrimitive.content)
        assertEquals("https://taiga.example.com/login", outcome.body["url"]!!.jsonPrimitive.content)
    }

    @Test
    fun github_and_gitlab_codes_carry_their_type() {
        val gh = assertIs<WebLoginOutcome.Code>(flow(SsoKind.GitHub).interpret("https://taiga.example.com/login?code=1&state=github"))
        assertEquals("github", gh.body["type"]!!.jsonPrimitive.content)
        val gl = assertIs<WebLoginOutcome.Code>(flow(null).interpret("https://taiga.example.com/login?code=2&state=gitlab"))
        assertEquals("gitlab", gl.body["type"]!!.jsonPrimitive.content)
        assertEquals("https://taiga.example.com/login", gl.body["redirectUri"]!!.jsonPrimitive.content)
    }

    @Test
    fun backend_driven_oidc_returns_tokens_in_the_redirect() {
        val outcome = assertIs<WebLoginOutcome.Tokens>(
            flow(SsoKind.Oidc).interpret("https://taiga.example.com/login?type=oidc&next=%2F&id=7&username=me&auth_token=AAA&refresh=RRR")
        )
        assertEquals("AAA", outcome.authToken)
        assertEquals("RRR", outcome.refreshToken)
    }

    @Test
    fun provider_errors_are_reported() {
        val outcome = assertIs<WebLoginOutcome.Failed>(
            flow(SsoKind.OpenId).interpret("https://taiga.example.com/login?error=access_denied&error_description=User+not+in+group")
        )
        assertEquals("User not in group", outcome.message)
    }

    @Test
    fun front_end_session_is_read_from_local_storage() {
        val f = flow(null)
        // The front-end JSON-encodes values; iOS returns the script result as-is…
        val ios = """["\"eyJaccess\"","\"eyJrefresh\""]"""
        assertEquals(WebLoginOutcome.Tokens("eyJaccess", "eyJrefresh"), f.fromStorage(ios))
        // …Android wraps string results in another layer of JSON quoting.
        val android = TaigaJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(ios))
        assertEquals(WebLoginOutcome.Tokens("eyJaccess", "eyJrefresh"), f.fromStorage(android))
        assertNull(f.fromStorage("""[null,null]"""))
        assertNull(f.fromStorage("null"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SsoLoginStoreTest {
    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private class MemoryStore : SecureStore {
        val map = mutableMapOf<String, String>()
        override fun read(key: String) = map[key]
        override fun write(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    private fun body(content: Any?) = ((content as OutgoingContent.ByteArrayContent).bytes().decodeToString())

    @Test
    fun authentik_sign_in_completes_natively() = runTest {
        val posted = mutableListOf<JsonObject>()
        val http = HttpClient(MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (req.url.toString()) {
                "https://taiga.example.com/conf.json" -> respond(AUTHENTIK_CONF, HttpStatusCode.OK, json)
                "https://taiga.example.com/api/v1/locales" -> respond("[]", HttpStatusCode.OK, json)
                "https://taiga.example.com/api/v1/auth" -> {
                    posted += TaigaJson.parseToJsonElement(body(req.body)).jsonObject
                    respond(Fixtures.LOGIN, HttpStatusCode.OK, json)
                }
                "https://tree.taiga.io/conf.json" -> respond("", HttpStatusCode.NotFound)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }).forTaiga()
        val manager = AccountManager(MemoryStore(), http) { null }
        val store = LoginStore(manager, InstanceResolver(http))

        store.setServer(ServerChoice.SelfHosted)
        store.setServerAddress("taiga.example.com")
        store.checkServer()
        withContext(Dispatchers.Default) { withTimeout(5_000) { store.state.first { it.resolvedInstance != null } } }
        assertEquals("Authentik", store.current.ssoProviders.single().name)

        store.startWebLogin(store.current.ssoProviders.single())
        val start = Url(store.current.webLogin!!.url)
        assertEquals("auth.example.com", start.host)

        // Authentik's own pages load normally…
        assertEquals(false, store.onWebNavigation("https://auth.example.com/if/flow/default-authentication-flow/"))
        // …the redirect back to Taiga is intercepted and exchanged natively.
        assertEquals(true, store.onWebNavigation("https://taiga.example.com/login?code=the-code&state="))
        withContext(Dispatchers.Default) { withTimeout(5_000) { store.state.first { it.signedIn || it.error != null } } }
        assertTrue(store.current.signedIn, store.current.error)
        assertNull(store.current.webLogin)
        assertEquals("openid", posted.single()["type"]!!.jsonPrimitive.content)
        assertEquals("the-code", posted.single()["code"]!!.jsonPrimitive.content)
        assertEquals(server.apiUrl, manager.active!!.instance.apiUrl)
        store.close()
    }

    @Test
    fun ldap_servers_use_their_login_form_type() = runTest {
        var type = ""
        val http = HttpClient(MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (req.url.encodedPath) {
                "/conf.json" -> respond("""{"api": "https://ldap.example.com/api/v1/", "loginFormType": "ldap"}""", HttpStatusCode.OK, json)
                "/api/v1/locales" -> respond("[]", HttpStatusCode.OK, json)
                "/api/v1/auth" -> {
                    type = TaigaJson.parseToJsonElement(body(req.body)).jsonObject["type"]!!.jsonPrimitive.content
                    respond(Fixtures.LOGIN, HttpStatusCode.OK, json)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }).forTaiga()
        val instance = InstanceResolver(http).resolve("ldap.example.com")
        assertTrue(instance.isLdap)
        TaigaApi.login(http, instance, "jdoe", "secret")
        assertEquals("ldap", type)
    }
}
