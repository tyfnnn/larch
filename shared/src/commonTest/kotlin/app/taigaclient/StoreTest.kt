package app.taigaclient

import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaHttp
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.TaigaJson
import app.taigaclient.api.forTaiga
import app.taigaclient.feature.ItemEditorStore
import app.taigaclient.feature.IssueFilters
import app.taigaclient.feature.statusesFor
import app.taigaclient.model.ItemType
import app.taigaclient.model.Project
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.flow.first
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StoreTest {
    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private val project = TaigaJson.decodeFromString(Project.serializer(), Fixtures.PROJECT_GET)
    private val api = TaigaApi(TaigaHttp(TaigaInstance.Cloud, HttpClient(MockEngine { respond("{}") }).forTaiga(), null))

    @Test
    fun editor_falls_back_to_first_status_when_project_default_is_null() {
        val store = ItemEditorStore(api, project, ItemType.Issue)
        assertEquals(project.statusesFor(ItemType.Issue).first().id, store.current.draft.statusId)
        assertEquals(project.issueTypes.minBy { it.order }.id, store.current.draft.typeId)
        store.close()
    }

    @Test
    fun backlog_loads_on_creation() = kotlinx.coroutines.test.runTest {
        var backlogQuery = ""
        val http = HttpClient(MockEngine { req ->
            val json = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json")
            when (req.url.encodedPath) {
                "/api/v1/milestones" -> respond("[]", io.ktor.http.HttpStatusCode.OK, json)
                "/api/v1/userstories" -> {
                    backlogQuery = req.url.encodedQuery
                    respond("[${Fixtures.US_LIST}]", io.ktor.http.HttpStatusCode.OK, json)
                }
                else -> respond("", io.ktor.http.HttpStatusCode.NotFound)
            }
        }).forTaiga()
        val store = app.taigaclient.feature.BacklogStore(TaigaApi(TaigaHttp(TaigaInstance.Cloud, http, null)), project)
        kotlinx.coroutines.withContext(Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { store.state.first { it.load == app.taigaclient.feature.LoadState.Loaded || it.error != null } }
        }
        assertEquals(null, store.current.error)
        assertEquals(1, store.current.backlog.size)
        kotlin.test.assertTrue("milestone=null" in backlogQuery, backlogQuery)
        store.close()
    }

    @Test
    fun issue_filters_use_taiga_parameter_names() {
        val params = IssueFilters(text = " crash ", assignedToMe = true, typeIds = setOf(1, 2)).params(myUserId = 42)
        assertEquals("crash", params["q"])
        assertEquals(42L, params["assigned_to"])
        assertEquals("1,2", params["type"])
        assertEquals("false", params["status__is_closed"])
        assertEquals("-modified_date", params["order_by"])
    }
}
