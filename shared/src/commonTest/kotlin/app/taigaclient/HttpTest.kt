package app.taigaclient

import app.taigaclient.api.ApiException
import app.taigaclient.api.Credentials
import app.taigaclient.api.InstanceResolver
import app.taigaclient.api.SessionExpiredException
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaException
import app.taigaclient.api.TaigaHttp
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.VersionConflictException
import app.taigaclient.api.forTaiga
import app.taigaclient.model.ItemType
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
    HttpClient(MockEngine(handler)).forTaiga()

private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK, extra: Map<String, String> = emptyMap()) =
    respond(body, status, headersOf(*(mapOf(HttpHeaders.ContentType to "application/json") + extra).map { it.key to listOf(it.value) }.toTypedArray()))

private class FakeCredentials(var token: String, var refresh: String?) : Credentials {
    var expired = false
    var refreshCount = 0
    override val authToken get() = token
    override val refreshToken get() = refresh
    override suspend fun onRefreshed(authToken: String, refreshToken: String?) {
        refreshCount++
        token = authToken
        refresh = refreshToken
    }
    override suspend fun onExpired() {
        expired = true
    }
}

private val instance = TaigaInstance("https://taiga.example.com/api/v1/", "https://taiga.example.com/")

class InstanceResolverTest {

    @Test
    fun cloud_aliases_resolve_to_taiga_cloud_with_its_sso_options() = runTest {
        val resolver = InstanceResolver(client { req ->
            when (req.url.toString()) {
                "https://tree.taiga.io/conf.json" -> json(Fixtures.CLOUD_CONF)
                "https://api.taiga.io/api/v1/locales" -> json("[]")
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        for (alias in listOf("taiga.io", "https://tree.taiga.io", "api.taiga.io/", "TREE.TAIGA.IO")) {
            val cloud = resolver.resolve(alias)
            assertEquals(TaigaInstance.CLOUD_API, cloud.apiUrl)
            assertEquals(TaigaInstance.CLOUD_WEB, cloud.webUrl)
            assertEquals(listOf("GitHub", "GitLab"), cloud.ssoProviders.map { it.name })
        }
    }

    @Test
    fun cloud_falls_back_offline() = runTest {
        val resolver = InstanceResolver(client { respond("", HttpStatusCode.ServiceUnavailable) })
        assertEquals(TaigaInstance.Cloud, resolver.resolve("taiga.io"))
    }

    @Test
    fun conf_json_api_url_wins_even_on_another_host() = runTest {
        val resolver = InstanceResolver(client { req ->
            when (req.url.toString()) {
                "https://pm.example.com/conf.json" -> json("""{"api": "https://api.example.com/taiga/api/v1/", "publicRegisterEnabled": true}""")
                "https://api.example.com/taiga/api/v1/locales" -> json("""[{"code": "en", "name": "English"}]""")
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        val resolved = resolver.resolve("pm.example.com")
        assertEquals("https://api.example.com/taiga/api/v1/", resolved.apiUrl)
        assertEquals("https://pm.example.com/", resolved.webUrl)
        assertTrue(resolved.publicRegisterEnabled)
    }

    @Test
    fun relative_conf_json_api_is_resolved_against_the_front() = runTest {
        val resolver = InstanceResolver(client { req ->
            when (req.url.toString()) {
                "https://example.com/taiga/conf.json" -> json("""{"api": "/taiga/api/v1/"}""")
                "https://example.com/taiga/api/v1/locales" -> json("[]")
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        assertEquals("https://example.com/taiga/api/v1/", resolver.resolve("https://example.com/taiga/").apiUrl)
    }

    @Test
    fun falls_back_to_the_docker_layout_when_conf_json_is_missing_or_wrong() = runTest {
        val resolver = InstanceResolver(client { req ->
            when (req.url.toString()) {
                // A classic misconfiguration: conf.json still points at localhost.
                "http://192.168.1.10:9000/conf.json" -> json("""{"api": "http://localhost:8000/api/v1/"}""")
                "http://192.168.1.10:9000/api/v1/locales" -> json("[]")
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        assertEquals("http://192.168.1.10:9000/api/v1/", resolver.resolve("http://192.168.1.10:9000").apiUrl)
    }

    @Test
    fun typing_the_api_url_directly_works() = runTest {
        val resolver = InstanceResolver(client { req ->
            if (req.url.toString() == "https://x.org/api/v1/locales") json("[]") else respond("", HttpStatusCode.NotFound)
        })
        val resolved = resolver.resolve("x.org/api/v1")
        assertEquals("https://x.org/api/v1/", resolved.apiUrl)
        assertEquals("https://x.org/", resolved.webUrl)
    }

    @Test
    fun a_non_taiga_server_is_rejected() = runTest {
        val resolver = InstanceResolver(client { respond("<html>hello</html>", HttpStatusCode.OK) })
        assertFailsWith<TaigaException> { resolver.resolve("example.org") }
    }
}

class TaigaHttpTest {

    @Test
    fun expired_access_token_is_refreshed_once_and_the_request_retried() = runTest {
        val seenTokens = mutableListOf<String?>()
        val creds = FakeCredentials("old", "r1")
        val http = TaigaHttp(instance, client { req ->
            when (req.url.encodedPath) {
                "/api/v1/auth/refresh" -> {
                    val body = (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                    assertTrue("\"refresh\":\"r1\"" in body)
                    json("""{"auth_token": "new", "refresh": "r2"}""")
                }
                else -> {
                    seenTokens += req.headers[HttpHeaders.Authorization]
                    if (req.headers[HttpHeaders.Authorization] == "Bearer new") json(Fixtures.USERS_ME)
                    else json("""{"detail": "Given token not valid for any token type", "code": "token_not_valid"}""", HttpStatusCode.Unauthorized)
                }
            }
        }, creds)

        TaigaApi(http).me().username
        assertEquals(listOf<String?>("Bearer old", "Bearer new"), seenTokens)
        assertEquals(1, creds.refreshCount)
        assertEquals("r2", creds.refresh, "rotated refresh token must be persisted")
    }

    @Test
    fun refresh_keeps_the_old_refresh_token_when_the_server_does_not_rotate() = runTest {
        val creds = FakeCredentials("old", "r1")
        val http = TaigaHttp(instance, client { req ->
            when {
                req.url.encodedPath.endsWith("auth/refresh") -> json("""{"auth_token": "new"}""")
                req.headers[HttpHeaders.Authorization] == "Bearer new" -> json(Fixtures.USERS_ME)
                else -> json("{}", HttpStatusCode.Unauthorized)
            }
        }, creds)
        TaigaApi(http).me().username
        assertEquals("r1", creds.refresh)
    }

    @Test
    fun rejected_refresh_token_ends_the_session() = runTest {
        val creds = FakeCredentials("old", "dead")
        val http = TaigaHttp(instance, client { json("""{"detail": "Token is invalid or expired", "code": "token_not_valid"}""", HttpStatusCode.Unauthorized) }, creds)
        assertFailsWith<SessionExpiredException> { TaigaApi(http).me() }
        assertTrue(creds.expired)
    }

    @Test
    fun error_bodies_become_readable_messages() = runTest {
        val http = TaigaHttp(instance, client { req ->
            when (req.url.encodedPath) {
                "/api/v1/auth" -> json("""{"_error_message": "Username or password does not matches user.", "_error_type": "taiga.base.exceptions.WrongArguments"}""", HttpStatusCode.BadRequest)
                "/api/v1/userstories" -> json("""{"subject": ["This field is required."]}""", HttpStatusCode.BadRequest)
                else -> json("""{"_error_message": "No UserStory matches the given query.", "_error_type": "taiga.base.exceptions.NotFound"}""", HttpStatusCode.NotFound)
            }
        }, null)
        val api = TaigaApi(http)

        val login = assertFailsWith<ApiException> {
            TaigaApi.login(client { json("""{"_error_message": "Username or password does not matches user."}""", HttpStatusCode.BadRequest) }, instance, "u", "p")
        }
        assertEquals("Username or password does not matches user.", login.message)

        val validation = assertFailsWith<ApiException> { api.createItem(ItemType.UserStory, buildJsonObject { put("project", 1) }) }
        assertEquals("Subject: This field is required.", validation.message)
        assertEquals(listOf("This field is required."), validation.fieldErrors["subject"])

        val notFound = assertFailsWith<ApiException> { api.item(ItemType.UserStory, 999) }
        assertEquals(404, notFound.status)
    }

    @Test
    fun stale_version_is_reported_as_a_conflict() = runTest {
        var patchBody = ""
        val http = TaigaHttp(instance, client { req ->
            patchBody = (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            json("""{"version": "The version doesn't match with the current one"}""", HttpStatusCode.BadRequest)
        }, FakeCredentials("t", "r"))
        assertFailsWith<VersionConflictException> {
            TaigaApi(http).patchItem(ItemType.Task, 1, 7, buildJsonObject { put("status", 3) })
        }
        assertTrue("\"version\":7" in patchBody && "\"status\":3" in patchBody, patchBody)
    }

    @Test
    fun pagination_headers_are_read() = runTest {
        var params = ""
        val http = TaigaHttp(instance, client { req ->
            params = req.url.encodedQuery
            json(
                "[]",
                extra = mapOf(
                    "x-paginated" to "true", "x-paginated-by" to "50", "x-pagination-count" to "120",
                    "x-pagination-current" to "2", "x-pagination-next" to "https://taiga.example.com/api/v1/issues?page=3",
                ),
            )
        }, FakeCredentials("t", "r"))
        val page = TaigaApi(http).issuesPage(9, 2, 50, mapOf("status__is_closed" to "false"))
        assertTrue(page.hasNext)
        assertEquals(120, page.total)
        assertEquals(2, page.page)
        assertTrue("project=9" in params && "page=2" in params && "page_size=50" in params && "status__is_closed=false" in params, params)
    }

    @Test
    fun unpaginated_lists_send_the_disable_header() = runTest {
        var header: String? = null
        val http = TaigaHttp(instance, client { req ->
            header = req.headers["x-disable-pagination"]
            json("[]")
        }, FakeCredentials("t", "r"))
        TaigaApi(http).tasks(1)
        assertEquals("True", header)
    }
}
