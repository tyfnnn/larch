package app.taigaclient

import app.taigaclient.api.HistoryKind
import app.taigaclient.api.InstanceResolver
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaHttp
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.forTaiga
import app.taigaclient.model.ItemType
import app.taigaclient.model.ProjectSummary
import app.taigaclient.platform.platformHttpClient
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Read-only checks against the real Taiga Cloud API, anonymously, on public projects. Off by
 * default; run with `TAIGA_LIVE=1 ./gradlew :shared:jvmTest --tests '*LiveApiTest*'`.
 * Point it at a self-hosted server with `TAIGA_LIVE_URL=https://taiga.example.com`.
 */
class LiveApiTest {
    private val enabled = System.getenv("TAIGA_LIVE") == "1"
    private val client = platformHttpClient().forTaiga()

    @Test
    fun public_projects_decode_end_to_end() = runBlocking {
        if (!enabled) return@runBlocking

        val instance = System.getenv("TAIGA_LIVE_URL")?.let { InstanceResolver(client).resolve(it) } ?: TaigaInstance.Cloud
        if (System.getenv("TAIGA_LIVE_URL") == null) {
            val cloud = InstanceResolver(client).resolve("https://tree.taiga.io/")
            assertEquals(TaigaInstance.CLOUD_API, cloud.apiUrl)
            println("cloud sign-in: ${cloud.loginType} + ${cloud.ssoProviders.map { it.name }}")
            assertTrue(cloud.ssoProviders.isNotEmpty(), "Taiga Cloud should offer SSO providers")
        }
        val api = TaigaApi(TaigaHttp(instance, client, credentials = null))
        val log = StringBuilder()

        val candidates = api.http.page("projects", ProjectSummary.serializer(), 1, 30, mapOf("is_featured" to "true")).items
            .ifEmpty { api.http.page("projects", ProjectSummary.serializer(), 1, 30).items }
        assertTrue(candidates.isNotEmpty(), "no public projects visible")
        log.appendLine("projects: ${candidates.size} (e.g. ${candidates.take(5).joinToString { it.slug }})")

        var checkedItems = 0
        for (summary in candidates.take(6)) {
            val project = api.project(summary.id)
            log.appendLine("• ${project.slug}: ${project.usStatuses.size} US statuses, ${project.members.size} members, perms=${project.myPermissions.size}")

            if (project.isBacklogActivated || project.isKanbanActivated) {
                val stories = api.userStoriesPage(project.id, 1, 20)
                val backlog = api.userStoriesPage(project.id, 1, 20, mapOf("milestone" to "null", "order_by" to "backlog_order"))
                log.appendLine("  stories: ${stories.items.size}/${stories.total} backlog=${backlog.total}")
                stories.items.firstOrNull()?.let { s ->
                    val detail = api.item(ItemType.UserStory, s.id)
                    api.history(ItemType.UserStory, s.id, HistoryKind.Comments)
                    api.history(ItemType.UserStory, s.id, HistoryKind.Activity).forEach { it.changeSummaries() }
                    api.attachments(ItemType.UserStory, project.id, s.id)
                    val byRef = api.itemByRef(ItemType.UserStory, project.id, detail.ref)
                    assertEquals(detail.id, byRef.id)
                    checkedItems++
                }
                val sprints = api.milestones(project.id, closed = null)
                log.appendLine("  sprints: ${sprints.size}")
                sprints.firstOrNull()?.let { m ->
                    api.milestone(m.id)
                    val tasks = api.tasks(project.id, mapOf("milestone" to m.id))
                    tasks.firstOrNull()?.let { api.item(ItemType.Task, it.id); checkedItems++ }
                }
            }
            if (project.isIssuesActivated) {
                val issues = api.issuesPage(project.id, 1, 20, mapOf("order_by" to "-modified_date"))
                log.appendLine("  issues: ${issues.items.size}/${issues.total} hasNext=${issues.hasNext}")
                issues.items.firstOrNull()?.let { api.item(ItemType.Issue, it.id); checkedItems++ }
            }
            if (project.isEpicsActivated) {
                val epics = api.epics(project.id)
                log.appendLine("  epics: ${epics.size}")
                epics.firstOrNull()?.let { api.item(ItemType.Epic, it.id); checkedItems++ }
            }
            if (project.isWikiActivated) {
                val pages = api.wikiPages(project.id)
                api.wikiLinks(project.id)
                pages.firstOrNull()?.let { api.wikiPage(project.id, it.slug) }
                log.appendLine("  wiki pages: ${pages.size}")
            }
            if (project.userstoryCustomAttributes.isNotEmpty()) {
                api.userStoriesPage(project.id, 1, 1).items.firstOrNull()?.let { api.customAttributeValues(ItemType.UserStory, it.id) }
            }
            api.search(project.id, "a")
        }
        println(log)
        assertTrue(checkedItems > 0, "no items were checked:\n$log")
    }
}
