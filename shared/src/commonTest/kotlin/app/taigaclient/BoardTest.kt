package app.taigaclient

import app.taigaclient.api.TaigaJson
import app.taigaclient.feature.BoardFilter
import app.taigaclient.feature.FilterOptions
import app.taigaclient.feature.SprintSummary
import app.taigaclient.model.Milestone
import app.taigaclient.model.MilestoneStats
import app.taigaclient.model.Project
import app.taigaclient.model.Tag
import app.taigaclient.model.TaskRef
import app.taigaclient.model.UserStory
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoardFilterTest {
    private val login = UserStory(id = 1, ref = 12, subject = "Login with Authentik", assignedTo = 5, tags = listOf(Tag("auth")))
    private val flaky = UserStory(id = 2, ref = 13, subject = "Fix flaky test", isBlocked = true, tags = listOf(Tag("ci")))
    private val pair = UserStory(id = 3, ref = 14, subject = "Pairing", assignedUsers = listOf(7, 8))

    @Test
    fun text_matches_subject_ref_and_tags() {
        assertEquals(listOf(login), listOf(login, flaky).filter(BoardFilter(text = "authentik")::matches))
        assertEquals(listOf(flaky), listOf(login, flaky).filter(BoardFilter(text = "#13")::matches))
        assertEquals(listOf(flaky), listOf(login, flaky).filter(BoardFilter(text = "ci")::matches))
    }

    @Test
    fun assignee_filter_covers_multiple_assignees_and_unassigned() {
        val all = listOf(login, flaky, pair)
        assertEquals(listOf(pair), all.filter(BoardFilter().toggleAssignee(8)::matches))
        assertEquals(listOf(flaky), all.filter(BoardFilter().toggleUnassigned()::matches))
        assertEquals(listOf(login, flaky), all.filter(BoardFilter().toggleAssignee(5).toggleUnassigned()::matches))
    }

    @Test
    fun chips_combine() {
        val f = BoardFilter().toggleBlocked().toggleTag("ci")
        assertEquals(2, f.activeCount)
        assertTrue(f.matches(flaky))
        assertFalse(f.matches(login))
        assertFalse(f.cleared().isActive)
    }

    @Test
    fun options_only_offer_values_that_occur() {
        val project = TaigaJson.decodeFromString(Project.serializer(), Fixtures.PROJECT_GET)
        val options = FilterOptions.from(project, listOf(login, flaky))
        assertEquals(listOf("auth", "ci"), options.tags.map { it.name })
        assertTrue(options.hasUnassigned)
        assertTrue(options.hasBlocked)
        assertEquals(listOf(5L), options.assignees.map { it.id })
    }

    @Test
    fun task_progress_counts_closed_tasks() {
        val s = login.copy(tasks = listOf(TaskRef(id = 1, isClosed = true), TaskRef(id = 2), TaskRef(id = 3, isClosed = true)))
        assertEquals(2, s.closedTaskCount)
    }
}

class SprintSummaryTest {
    private val sprint = Milestone(
        id = 1, name = "Sprint 7", estimatedStart = "2026-09-21", estimatedFinish = "2026-10-02",
        totalPoints = 20.0, closedPoints = 5.0,
        userStories = listOf(UserStory(id = 1, isClosed = true), UserStory(id = 2), UserStory(id = 3, isBlocked = true)),
    )

    @Test
    fun running_sprint() {
        val s = SprintSummary.of(sprint, BoardFilter(), LocalDate(2026, 9, 24))
        assertTrue(s.isCurrent)
        assertEquals(8, s.daysLeft)
        assertEquals(12, s.totalDays)
        assertEquals("8 days left", s.timing)
        assertEquals(0.25, s.progress)
        assertEquals(1, s.closedStoryCount)
    }

    @Test
    fun last_day_upcoming_and_overdue() {
        assertEquals("Last day", SprintSummary.of(sprint, BoardFilter(), LocalDate(2026, 10, 2)).timing)
        assertEquals("Starts in 3 days", SprintSummary.of(sprint, BoardFilter(), LocalDate(2026, 9, 18)).timing)
        val over = SprintSummary.of(sprint, BoardFilter(), LocalDate(2026, 10, 5))
        assertTrue(over.isOverdue)
        assertEquals("Ended 3 days ago", over.timing)
    }

    @Test
    fun filter_applies_to_the_stories_shown_but_not_the_totals() {
        val s = SprintSummary.of(sprint, BoardFilter().toggleBlocked(), LocalDate(2026, 9, 24))
        assertEquals(listOf(3L), s.stories.map { it.id })
        assertEquals(3, s.storyCount)
    }

    @Test
    fun burndown_stats_decode() {
        val stats = TaigaJson.decodeFromString(MilestoneStats.serializer(), Fixtures.MILESTONE_STATS)
        assertTrue(stats.days.size > 5)
        assertEquals(124.0, stats.days.first().optimalPoints)
        assertEquals(124.0, stats.maxPoints)
    }
}
