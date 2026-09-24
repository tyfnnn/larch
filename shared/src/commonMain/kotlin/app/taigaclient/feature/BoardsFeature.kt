package app.taigaclient.feature

import app.taigaclient.api.TaigaApi
import app.taigaclient.api.VersionConflictException
import app.taigaclient.model.ItemType
import app.taigaclient.model.Milestone
import app.taigaclient.model.MilestoneStats
import app.taigaclient.model.Project
import app.taigaclient.model.Status
import app.taigaclient.model.Task
import app.taigaclient.model.UserStory
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.todayIn
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

/** Creates a story with just a subject, as the inline "+ Add item" of boards and lists does. */
private suspend fun TaigaApi.quickStory(project: Project, subject: String, extra: JsonObjectBuilder.() -> Unit): UserStory =
    createItem(ItemType.UserStory, buildJsonObject {
        put("project", project.id)
        put("subject", subject.trim())
        extra()
    }) as UserStory

internal fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

// region Backlog (Scrum)

/**
 * A sprint as the backlog shows it — GitHub Projects' "iteration" with its progress. [stories]
 * are already filtered by the board filter.
 */
data class SprintSummary(
    val milestone: Milestone,
    val stories: List<UserStory>,
    /** Today falls within the sprint's dates. */
    val isCurrent: Boolean,
    /** Days until the sprint ends (0 on the last day); negative once it is over. Null without dates. */
    val daysLeft: Int?,
    val totalDays: Int?,
    /** Days until the sprint starts; zero or negative once it has started. Null without dates. */
    val daysUntilStart: Int?,
    val points: Double,
    val closedPoints: Double,
    val storyCount: Int,
    val closedStoryCount: Int,
) {
    val progress: Double get() = if (points > 0) (closedPoints / points).coerceIn(0.0, 1.0) else if (storyCount > 0) closedStoryCount.toDouble() / storyCount else 0.0
    val isOverdue: Boolean get() = (daysLeft ?: 0) < 0
    val hasStarted: Boolean get() = isCurrent || isOverdue

    /** "3 days left", "Last day", "Ended 2 days ago", "Starts in 5 days". */
    val timing: String
        get() {
            val left = daysLeft ?: return ""
            val startsIn = daysUntilStart ?: 0
            return when {
                left < 0 -> if (left == -1) "Ended yesterday" else "Ended ${-left} days ago"
                startsIn > 0 -> if (startsIn == 1) "Starts tomorrow" else "Starts in $startsIn days"
                left == 0 -> "Last day"
                left == 1 -> "1 day left"
                else -> "$left days left"
            }
        }

    companion object {
        fun of(milestone: Milestone, filter: BoardFilter, today: LocalDate): SprintSummary {
            val start = milestone.estimatedStart?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val end = milestone.estimatedFinish?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val all = milestone.userStories.sortedBy { it.sprintOrder }
            return SprintSummary(
                milestone = milestone,
                stories = all.filter(filter::matches),
                isCurrent = start != null && end != null && today in start..end,
                daysLeft = end?.let { today.daysUntil(it) },
                totalDays = if (start != null && end != null) start.daysUntil(end) + 1 else null,
                daysUntilStart = start?.let { today.daysUntil(it) },
                points = milestone.totalPoints ?: all.sumOf { it.totalPoints ?: 0.0 },
                closedPoints = milestone.closedPoints ?: all.filter { it.isClosed }.sumOf { it.totalPoints ?: 0.0 },
                storyCount = all.size,
                closedStoryCount = all.count { it.isClosed },
            )
        }
    }
}

data class BacklogState(
    val sprints: List<SprintSummary> = emptyList(),
    val backlog: List<UserStory> = emptyList(),
    val backlogTotal: Int? = null,
    val hasMore: Boolean = false,
    val filter: BoardFilter = BoardFilter(),
    val filterOptions: FilterOptions = FilterOptions(),
    val load: LoadState = LoadState.Idle,
    val loadingMore: Boolean = false,
    val isAdding: Boolean = false,
    val error: String? = null,
) {
    val backlogPoints: Double get() = backlog.sumOf { it.totalPoints ?: 0.0 }

    /** The sprint running today, else the next one to start — the "current iteration". */
    val currentSprint: SprintSummary? get() = sprints.firstOrNull { it.isCurrent } ?: sprints.firstOrNull()
    val otherSprints: List<SprintSummary> get() = sprints.filter { it !== currentSprint }
}

/**
 * The Scrum view: open sprints with their stories, and the product backlog
 * (`GET /userstories?milestone=null`, paged, in backlog order).
 */
class BacklogStore(private val api: TaigaApi, private val project: Project) : Store<BacklogState>(BacklogState()) {
    private var page = 1
    private var milestones: List<Milestone> = emptyList()
    private var allBacklog: List<UserStory> = emptyList()

    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (allBacklog.isEmpty() && milestones.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = ::fail) {
            coroutineScope {
                val sprints = async { api.milestones(project.id, closed = false) }
                val first = async { api.userStoriesPage(project.id, 1, PAGE_SIZE, backlogFilters) }
                val p = first.await()
                milestones = sprints.await().sortedBy(Milestone::estimatedStart)
                allBacklog = p.items
                page = 1
                publish()
                update { it.copy(backlogTotal = p.total, hasMore = p.hasNext, load = LoadState.Loaded) }
            }
        }
    }

    fun loadMore() {
        if (!current.hasMore || current.loadingMore) return
        update { it.copy(loadingMore = true) }
        launch(onError = { msg -> update { it.copy(loadingMore = false, error = msg) } }) {
            val next = api.userStoriesPage(project.id, page + 1, PAGE_SIZE, backlogFilters)
            page = next.page
            val known = allBacklog.map { it.id }.toSet()
            allBacklog = allBacklog + next.items.filterNot { it.id in known }
            update { it.copy(hasMore = next.hasNext, loadingMore = false) }
            publish()
        }
    }

    fun setFilter(filter: BoardFilter) {
        update { it.copy(filter = filter) }
        publish()
    }

    /** Moves a story into a sprint, or back to the backlog when [milestoneId] is null. */
    fun moveToSprint(story: UserStory, milestoneId: Long?) {
        launch(onError = ::fail) {
            api.patchItem(ItemType.UserStory, story.id, story.version, buildJsonObject {
                if (milestoneId == null) put("milestone", JsonNull) else put("milestone", milestoneId)
            })
            refresh()
        }
    }

    /** The swipe action: into the current sprint. */
    fun moveToCurrentSprint(story: UserStory) {
        current.currentSprint?.let { moveToSprint(story, it.milestone.id) }
    }

    /** Inline "+ Add story": into the backlog, or straight into a sprint. */
    fun quickAdd(subject: String, milestoneId: Long?) {
        if (subject.isBlank()) return
        update { it.copy(isAdding = true, error = null) }
        launch(onError = { msg -> update { it.copy(isAdding = false, error = msg) } }) {
            api.quickStory(project, subject) {
                project.defaultUsStatus?.let { put("status", it) }
                milestoneId?.let { put("milestone", it) }
            }
            update { it.copy(isAdding = false) }
            refresh()
        }
    }

    fun createSprint(name: String, start: String, finish: String) {
        launch(onError = ::fail) {
            api.createMilestone(project.id, name.trim(), start, finish)
            refresh()
        }
    }

    fun dismissError() = update { it.copy(error = null) }

    private fun publish() {
        val filter = current.filter
        val date = today()
        val sprintSummaries = milestones.map { SprintSummary.of(it, filter, date) }
        val everything = allBacklog + milestones.flatMap { it.userStories }
        update {
            it.copy(
                sprints = sprintSummaries,
                backlog = allBacklog.filter(filter::matches),
                filterOptions = FilterOptions.from(project, everything),
            )
        }
    }

    private fun fail(msg: String) = update { it.copy(load = if (it.load == LoadState.Loading) LoadState.Failed else it.load, error = msg) }

    private companion object {
        const val PAGE_SIZE = 50

        // In the companion, not the instance: `init` calls refresh() before instance properties
        // declared below it are initialised.
        val backlogFilters = mapOf("milestone" to "null", "order_by" to "backlog_order", "status__is_archived" to "false")
    }
}

// endregion

// region Kanban

data class KanbanColumn(
    val status: Status,
    /** Stories after filtering. */
    val stories: List<UserStory>,
    /** Stories in this status before filtering — what the WIP limit counts. */
    val totalCount: Int,
) {
    val isOverWipLimit: Boolean get() = status.wipLimit?.let { totalCount > it } ?: false
}

data class KanbanState(
    val columns: List<KanbanColumn> = emptyList(),
    /** null = all swimlanes. Only meaningful when the project defines swimlanes (Taiga 6.6+). */
    val swimlaneId: Long? = null,
    val filter: BoardFilter = BoardFilter(),
    val filterOptions: FilterOptions = FilterOptions(),
    val load: LoadState = LoadState.Idle,
    val isAdding: Boolean = false,
    val error: String? = null,
) {
    val visibleCount: Int get() = columns.sumOf { it.stories.size }
}

/**
 * Kanban board: one column per non-archived user story status. Stories are loaded with
 * `include_tasks` so cards can show task progress, like sub-issue progress on GitHub.
 */
class KanbanStore(private val api: TaigaApi, private val project: Project) : Store<KanbanState>(KanbanState()) {
    private var stories: List<UserStory> = emptyList()

    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (stories.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = if (stories.isEmpty()) LoadState.Failed else LoadState.Loaded, error = msg) } }) {
            stories = api.userStories(
                project.id,
                mapOf("status__is_archived" to "false", "order_by" to "kanban_order", "include_tasks" to "1"),
            )
            publish()
            update { it.copy(load = LoadState.Loaded) }
        }
    }

    fun selectSwimlane(id: Long?) {
        update { it.copy(swimlaneId = id) }
        publish()
    }

    fun setFilter(filter: BoardFilter) {
        update { it.copy(filter = filter) }
        publish()
    }

    /** Moves a story to another column, optimistically; reverts and reloads if the server refuses. */
    fun move(story: UserStory, toStatusId: Long) {
        if (story.status == toStatusId) return
        val target = project.usStatuses.firstOrNull { it.id == toStatusId } ?: return
        val before = stories
        stories = stories.map {
            if (it.id == story.id) it.copy(
                status = toStatusId,
                isClosed = target.isClosed,
                statusExtraInfo = it.statusExtraInfo?.copy(name = target.name, color = target.color, isClosed = target.isClosed),
            ) else it
        }
        publish()
        launch(onError = { msg ->
            stories = before
            publish()
            update { it.copy(error = msg) }
        }) {
            try {
                val updated = api.patchItem(ItemType.UserStory, story.id, story.version, buildJsonObject { put("status", toStatusId) }) as UserStory
                // The PATCH response has no `tasks`; keep the ones the card already shows.
                stories = stories.map { if (it.id == updated.id) updated.copy(tasks = it.tasks) else it }
                publish()
            } catch (e: VersionConflictException) {
                refresh()
                throw e
            }
        }
    }

    /** Inline "+ Add item" at the bottom of a column. */
    fun quickAdd(subject: String, statusId: Long) {
        if (subject.isBlank()) return
        update { it.copy(isAdding = true, error = null) }
        launch(onError = { msg -> update { it.copy(isAdding = false, error = msg) } }) {
            val created = api.quickStory(project, subject) {
                put("status", statusId)
                current.swimlaneId?.let { put("swimlane", it) }
            }
            stories = stories + created
            publish()
            update { it.copy(isAdding = false) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }

    private fun publish() {
        val lane = current.swimlaneId
        val filter = current.filter
        val inLane = if (lane == null) stories else stories.filter { it.swimlane == lane }
        val byStatus = inLane.groupBy { it.status }
        val columns = project.usStatuses
            .filterNot { it.isArchived }
            .sortedBy { it.order }
            .map { status ->
                val all = byStatus[status.id].orEmpty().sortedBy { it.kanbanOrder }
                KanbanColumn(status, all.filter(filter::matches), all.size)
            }
        update { it.copy(columns = columns, filterOptions = FilterOptions.from(project, inLane)) }
    }
}

// endregion

// region Taskboard

data class TaskboardRow(
    /** null for tasks that don't belong to any story. */
    val story: UserStory?,
    /** Status id → tasks, for every task status column. */
    val cells: Map<Long, List<Task>>,
    val closedTasks: Int,
    val totalTasks: Int,
) {
    val taskCount: Int get() = cells.values.sumOf { it.size }
    val progress: Double get() = if (totalTasks == 0) 0.0 else closedTasks.toDouble() / totalTasks
}

data class TaskColumn(val status: Status, val tasks: List<Task>)

data class TaskboardState(
    val milestone: Milestone? = null,
    val summary: SprintSummary? = null,
    val stats: MilestoneStats? = null,
    val statuses: List<Status> = emptyList(),
    val rows: List<TaskboardRow> = emptyList(),
    val columns: List<TaskColumn> = emptyList(),
    val filter: BoardFilter = BoardFilter(),
    val filterOptions: FilterOptions = FilterOptions(),
    val load: LoadState = LoadState.Idle,
    val isAdding: Boolean = false,
    val error: String? = null,
) {
    val progress: Double get() = summary?.progress ?: 0.0

    /** Tasks per status id, after filtering. */
    fun tasksIn(statusId: Long): List<Task> = columns.firstOrNull { it.status.id == statusId }?.tasks.orEmpty()
}

/** A sprint's taskboard: its stories as rows, task statuses as columns, plus its burndown. */
class TaskboardStore(
    private val api: TaigaApi,
    private val project: Project,
    private val milestoneId: Long,
) : Store<TaskboardState>(TaskboardState(statuses = project.taskStatuses.sortedBy { it.order })) {
    private var tasks: List<Task> = emptyList()

    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.milestone == null) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = if (it.milestone == null) LoadState.Failed else LoadState.Loaded, error = msg) } }) {
            coroutineScope {
                val milestone = async { api.milestone(milestoneId) }
                val t = async { api.tasks(project.id, mapOf("milestone" to milestoneId, "order_by" to "taskboard_order")) }
                // The burndown is a nice-to-have; a server that can't compute it mustn't break the board.
                val stats = async { runCatching { api.milestoneStats(milestoneId) }.getOrNull() }
                tasks = t.await()
                val loaded = milestone.await()
                val loadedStats = stats.await()
                update { it.copy(milestone = loaded, stats = loadedStats) }
                publish()
                update { it.copy(load = LoadState.Loaded) }
            }
        }
    }

    fun setFilter(filter: BoardFilter) {
        update { it.copy(filter = filter) }
        publish()
    }

    fun move(task: Task, toStatusId: Long) {
        if (task.status == toStatusId) return
        val target = project.taskStatuses.firstOrNull { it.id == toStatusId } ?: return
        val before = tasks
        tasks = tasks.map {
            if (it.id == task.id) it.copy(
                status = toStatusId, isClosed = target.isClosed,
                statusExtraInfo = it.statusExtraInfo?.copy(name = target.name, color = target.color, isClosed = target.isClosed),
            ) else it
        }
        publish()
        launch(onError = { msg ->
            tasks = before
            publish()
            update { it.copy(error = msg) }
        }) {
            val updated = api.patchItem(ItemType.Task, task.id, task.version, buildJsonObject { put("status", toStatusId) }) as Task
            tasks = tasks.map { if (it.id == updated.id) updated else it }
            publish()
        }
    }

    /** Inline "+ Add task" in a column (optionally under a story). */
    fun quickAdd(subject: String, statusId: Long, storyId: Long?) {
        if (subject.isBlank()) return
        update { it.copy(isAdding = true, error = null) }
        launch(onError = { msg -> update { it.copy(isAdding = false, error = msg) } }) {
            val created = api.createItem(ItemType.Task, buildJsonObject {
                put("project", project.id)
                put("subject", subject.trim())
                put("status", statusId)
                put("milestone", milestoneId)
                storyId?.let { put("user_story", it) }
            }) as Task
            tasks = tasks + created
            publish()
            update { it.copy(isAdding = false) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }

    private fun publish() {
        val statuses = current.statuses
        val filter = current.filter
        val milestone = current.milestone
        val stories = milestone?.userStories.orEmpty().sortedBy { it.sprintOrder }
        val visible = tasks.filter(filter::matches)
        fun cells(forTasks: List<Task>) = statuses.associate { s -> s.id to forTasks.filter { it.status == s.id }.sortedBy { it.taskboardOrder } }
        val byStory = visible.groupBy { it.userStory }
        val allByStory = tasks.groupBy { it.userStory }
        val rows = stories.map { story ->
            val all = allByStory[story.id].orEmpty()
            TaskboardRow(story, cells(byStory[story.id].orEmpty()), all.count { it.isClosed }, all.size)
        } + listOfNotNull(allByStory[null]?.takeIf { it.isNotEmpty() }?.let { all ->
            TaskboardRow(null, cells(byStory[null].orEmpty()), all.count { it.isClosed }, all.size)
        })
        val columns = statuses.map { s -> TaskColumn(s, visible.filter { it.status == s.id }.sortedBy { it.taskboardOrder }) }
        update {
            it.copy(
                rows = rows,
                columns = columns,
                summary = milestone?.let { m -> SprintSummary.of(m, BoardFilter(), today()) },
                filterOptions = FilterOptions.from(project, tasks),
            )
        }
    }
}

// endregion
