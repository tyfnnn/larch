package app.taigaclient

import app.taigaclient.api.TaigaJson
import app.taigaclient.model.Attachment
import app.taigaclient.model.AuthResponse
import app.taigaclient.model.CustomAttributesValues
import app.taigaclient.model.DueDateStatus
import app.taigaclient.model.Epic
import app.taigaclient.model.HistoryEntry
import app.taigaclient.model.Issue
import app.taigaclient.model.Milestone
import app.taigaclient.model.Project
import app.taigaclient.model.ProjectSummary
import app.taigaclient.model.RefreshResponse
import app.taigaclient.model.SearchResults
import app.taigaclient.model.Tag
import app.taigaclient.model.Task
import app.taigaclient.model.User
import app.taigaclient.model.UserStory
import app.taigaclient.model.WikiPage
import app.taigaclient.model.toJson
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The doc generator records only the first element of list responses; wrap it back into a list. */
private fun asList(json: String) = if (json.trimStart().startsWith("{")) "[$json]" else json

/** Every model decodes the responses taiga-back actually produces (see [Fixtures]). */
class ModelDecodingTest {

    @Test
    fun login_and_refresh() {
        val auth = TaigaJson.decodeFromString(AuthResponse.serializer(), Fixtures.LOGIN)
        assertTrue(auth.authToken.isNotBlank())
        assertNotNull(auth.refresh)
        assertTrue(auth.id > 0)

        val refreshed = TaigaJson.decodeFromString(RefreshResponse.serializer(), Fixtures.REFRESH)
        assertTrue(refreshed.authToken.isNotBlank())
    }

    @Test
    fun users_me() {
        val me = TaigaJson.decodeFromString(User.serializer(), Fixtures.USERS_ME)
        assertTrue(me.username.isNotBlank())
        assertTrue(me.displayName.isNotBlank())
    }

    @Test
    fun project_list_has_member_ids() {
        val projects = TaigaJson.decodeFromString(ListSerializer(ProjectSummary.serializer()), asList(Fixtures.PROJECTS_LIST))
        assertTrue(projects.isNotEmpty())
        assertTrue(projects.first().members.isNotEmpty())
    }

    @Test
    fun project_detail_carries_everything_the_screens_need() {
        val project = TaigaJson.decodeFromString(Project.serializer(), Fixtures.PROJECT_GET)
        assertTrue(project.members.isNotEmpty())
        assertEquals("admin", project.members.first { it.id == 5L }.username)
        assertTrue(project.usStatuses.isNotEmpty())
        assertTrue(project.taskStatuses.isNotEmpty())
        assertTrue(project.issueStatuses.isNotEmpty())
        assertTrue(project.issueTypes.isNotEmpty())
        assertTrue(project.priorities.isNotEmpty())
        assertTrue(project.severities.isNotEmpty())
        assertTrue(project.points.isNotEmpty())
        assertTrue(project.roles.any { it.computable })
        assertTrue(project.milestones.isNotEmpty())
        assertTrue(project.myPermissions.isNotEmpty())
        // Real projects can have null defaults; the editor must not rely on them.
        assertEquals(null, project.defaultUsStatus)
    }

    @Test
    fun user_story_detail() {
        val story = TaigaJson.decodeFromString(UserStory.serializer(), Fixtures.US_GET)
        assertEquals(listOf(Tag("cum", null)), story.tags)
        assertEquals(12L, story.points["1"])
        assertEquals(121, story.epics!!.single().ref)
        assertNotNull(story.neighbors?.next)
        assertTrue(story.version > 0)
        assertNotNull(story.statusExtraInfo)

        val list = TaigaJson.decodeFromString(ListSerializer(UserStory.serializer()), asList(Fixtures.US_LIST))
        assertTrue(list.isNotEmpty())
    }

    @Test
    fun tasks_issues_epics() {
        val task = TaigaJson.decodeFromString(Task.serializer(), Fixtures.TASK_GET)
        assertTrue(task.ref > 0)
        TaigaJson.decodeFromString(ListSerializer(Task.serializer()), asList(Fixtures.TASKS_LIST))

        val issue = TaigaJson.decodeFromString(Issue.serializer(), Fixtures.ISSUE_GET)
        assertNotNull(issue.type)
        assertNotNull(issue.priority)
        assertNotNull(issue.severity)
        TaigaJson.decodeFromString(ListSerializer(Issue.serializer()), asList(Fixtures.ISSUES_LIST))

        val epic = TaigaJson.decodeFromString(Epic.serializer(), Fixtures.EPIC_GET)
        assertNotNull(epic.color)
        val epics = TaigaJson.decodeFromString(ListSerializer(Epic.serializer()), asList(Fixtures.EPICS_LIST))
        assertTrue(epics.any { it.userStoriesCounts != null })
    }

    @Test
    fun milestones_include_nested_stories() {
        val milestone = TaigaJson.decodeFromString(Milestone.serializer(), Fixtures.MILESTONE_GET)
        assertNotNull(milestone.estimatedStart)
        TaigaJson.decodeFromString(ListSerializer(Milestone.serializer()), asList(Fixtures.MILESTONES_LIST))
    }

    @Test
    fun history_attachments_custom_values_wiki_search() {
        val entry = TaigaJson.decodeFromString(HistoryEntry.serializer(), Fixtures.US_HISTORY)
        assertTrue(entry.isComment)
        assertEquals(13L, entry.user.pk)

        val attachments = TaigaJson.decodeFromString(ListSerializer(Attachment.serializer()), asList(Fixtures.US_ATTACHMENTS))
        assertTrue(attachments.all { it.name.isNotBlank() })

        val values = TaigaJson.decodeFromString(CustomAttributesValues.serializer(), Fixtures.US_CUSTOM_VALUES)
        assertTrue(values.version > 0)

        val page = TaigaJson.decodeFromString(WikiPage.serializer(), Fixtures.WIKI_GET)
        assertTrue(page.slug.isNotBlank())
        TaigaJson.decodeFromString(ListSerializer(WikiPage.serializer()), asList(Fixtures.WIKI_LIST))

        TaigaJson.decodeFromString(SearchResults.serializer(), Fixtures.SEARCH)
    }

    @Test
    fun tags_round_trip_in_the_pair_format() {
        assertEquals("""["bug","#ff0000"]""", Tag("bug", "#ff0000").toJson().toString())
        assertEquals("""["bug",null]""", Tag("bug").toJson().toString())
    }

    @Test
    fun unknown_due_date_status_falls_back() {
        assertEquals(DueDateStatus.PastDue, DueDateStatus.from("past_due"))
        assertEquals(DueDateStatus.NotSet, DueDateStatus.from("something_new"))
    }

    @Test
    fun explicit_nulls_on_non_null_fields_fall_back_to_defaults() {
        val story = TaigaJson.decodeFromString(
            UserStory.serializer(),
            """{"id": 1, "ref": 2, "subject": "s", "blocked_note": null, "tags": null, "watchers": null, "future_field": {"x": 1}}""",
        )
        assertEquals("", story.blockedNote)
        assertEquals(emptyList(), story.tags)
    }
}
