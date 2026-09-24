package app.taigaclient.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** The four "work item" resources share most of their shape and all of their editing rules. */
enum class ItemType(
    /** REST collection: `/api/v1/{path}`. */
    val path: String,
    /** Key used by `/history/{key}/{id}` and `…/custom-attributes-values`. */
    val historyKey: String,
) {
    Epic("epics", "epic"),
    UserStory("userstories", "userstory"),
    Task("tasks", "task"),
    Issue("issues", "issue"),
}

/** Fields every work item carries (the mixins stacked on each `*ListSerializer`). */
interface WorkItem {
    val id: Long
    val ref: Int
    val project: Long
    val subject: String
    val description: String?
    val status: Long?
    val statusExtraInfo: StatusExtraInfo?
    val isClosed: Boolean
    val assignedTo: Long?
    val assignedToExtraInfo: UserBasicInfo?
    val owner: Long?
    val ownerExtraInfo: UserBasicInfo?
    val tags: List<Tag>
    val version: Int
    val isBlocked: Boolean
    val blockedNote: String
    val createdDate: String?
    val modifiedDate: String?
    val watchers: List<Long>
    val isWatcher: Boolean
    val totalWatchers: Int
    val isVoter: Boolean
    val totalVoters: Int
    val itemType: ItemType
}

/** Due-date support (`DueDateSerializerMixin`), present on stories, tasks and issues. */
interface HasDueDate {
    val dueDate: String?
    val dueDateReason: String?
    val dueDateStatus: String?
    val dueState: DueDateStatus get() = DueDateStatus.from(dueDateStatus)
}

/** `UserStoryListSerializer` / `UserStorySerializer` / `UserStoryNeighborsSerializer`. */
@Serializable
data class UserStory(
    override val id: Long = 0,
    override val ref: Int = 0,
    override val project: Long = 0,
    val projectExtraInfo: ProjectExtraInfo? = null,
    override val subject: String = "",
    override val description: String? = null,
    val descriptionHtml: String? = null,
    override val status: Long? = null,
    override val statusExtraInfo: StatusExtraInfo? = null,
    override val isClosed: Boolean = false,
    val milestone: Long? = null,
    val milestoneName: String? = null,
    val milestoneSlug: String? = null,
    override val assignedTo: Long? = null,
    override val assignedToExtraInfo: UserBasicInfo? = null,
    val assignedUsers: List<Long> = emptyList(),
    override val owner: Long? = null,
    override val ownerExtraInfo: UserBasicInfo? = null,
    /** Role id (as a string key) → points id. */
    val points: Map<String, Long?> = emptyMap(),
    val totalPoints: Double? = null,
    override val tags: List<Tag> = emptyList(),
    override val version: Int = 0,
    override val isBlocked: Boolean = false,
    override val blockedNote: String = "",
    override val dueDate: String? = null,
    override val dueDateReason: String? = null,
    override val dueDateStatus: String? = null,
    override val createdDate: String? = null,
    override val modifiedDate: String? = null,
    val finishDate: String? = null,
    val backlogOrder: Long = 0,
    val sprintOrder: Long = 0,
    val kanbanOrder: Long = 0,
    val clientRequirement: Boolean = false,
    val teamRequirement: Boolean = false,
    val swimlane: Long? = null,
    /** `epics_attr`; null when the story belongs to no epic. */
    val epics: List<EpicRef>? = null,
    /** Only filled when listed with `include_tasks`. */
    val tasks: List<TaskRef> = emptyList(),
    val originIssue: ItemRef? = null,
    val originTask: ItemRef? = null,
    override val watchers: List<Long> = emptyList(),
    override val isWatcher: Boolean = false,
    override val totalWatchers: Int = 0,
    override val isVoter: Boolean = false,
    override val totalVoters: Int = 0,
    val totalComments: Int = 0,
    val totalAttachments: Int = 0,
    val neighbors: Neighbors? = null,
) : WorkItem, HasDueDate {
    override val itemType: ItemType get() = ItemType.UserStory

    /** Closed tasks and all tasks, when listed with `include_tasks` (a sub-item progress bar). */
    val closedTaskCount: Int get() = tasks.count { it.isClosed }

    /** The points id estimated for [roleId], or null when not estimated. */
    fun pointsFor(roleId: Long): Long? = points[roleId.toString()]
}

/** Epic as embedded in a story's `epics` list. */
@Serializable
data class EpicRef(
    val id: Long = 0,
    val ref: Int = 0,
    val subject: String = "",
    val color: String? = null,
    val project: ProjectExtraInfo? = null,
)

/** Task as embedded in a story listed with `include_tasks` (a raw `row_to_json`). */
@Serializable
data class TaskRef(
    val id: Long = 0,
    val ref: Int = 0,
    val subject: String = "",
    val statusId: Long? = null,
    val isBlocked: Boolean = false,
    val isIocaine: Boolean = false,
    /** From the task's status (`projects_taskstatus.is_closed`). */
    val isClosed: Boolean = false,
)

/** `TaskListSerializer` / `TaskSerializer`. */
@Serializable
data class Task(
    override val id: Long = 0,
    override val ref: Int = 0,
    override val project: Long = 0,
    val projectExtraInfo: ProjectExtraInfo? = null,
    override val subject: String = "",
    override val description: String? = null,
    val descriptionHtml: String? = null,
    override val status: Long? = null,
    override val statusExtraInfo: StatusExtraInfo? = null,
    override val isClosed: Boolean = false,
    val userStory: Long? = null,
    val userStoryExtraInfo: ItemRef? = null,
    val milestone: Long? = null,
    val milestoneSlug: String? = null,
    override val assignedTo: Long? = null,
    override val assignedToExtraInfo: UserBasicInfo? = null,
    override val owner: Long? = null,
    override val ownerExtraInfo: UserBasicInfo? = null,
    override val tags: List<Tag> = emptyList(),
    override val version: Int = 0,
    override val isBlocked: Boolean = false,
    override val blockedNote: String = "",
    val isIocaine: Boolean = false,
    override val dueDate: String? = null,
    override val dueDateReason: String? = null,
    override val dueDateStatus: String? = null,
    override val createdDate: String? = null,
    override val modifiedDate: String? = null,
    val finishedDate: String? = null,
    val usOrder: Long = 0,
    val taskboardOrder: Long = 0,
    override val watchers: List<Long> = emptyList(),
    override val isWatcher: Boolean = false,
    override val totalWatchers: Int = 0,
    override val isVoter: Boolean = false,
    override val totalVoters: Int = 0,
    val totalComments: Int = 0,
    val neighbors: Neighbors? = null,
) : WorkItem, HasDueDate {
    override val itemType: ItemType get() = ItemType.Task
}

/** `IssueListSerializer` / `IssueSerializer`. */
@Serializable
data class Issue(
    override val id: Long = 0,
    override val ref: Int = 0,
    override val project: Long = 0,
    val projectExtraInfo: ProjectExtraInfo? = null,
    override val subject: String = "",
    override val description: String? = null,
    val descriptionHtml: String? = null,
    override val status: Long? = null,
    override val statusExtraInfo: StatusExtraInfo? = null,
    override val isClosed: Boolean = false,
    val type: Long? = null,
    val priority: Long? = null,
    val severity: Long? = null,
    val milestone: Long? = null,
    override val assignedTo: Long? = null,
    override val assignedToExtraInfo: UserBasicInfo? = null,
    override val owner: Long? = null,
    override val ownerExtraInfo: UserBasicInfo? = null,
    override val tags: List<Tag> = emptyList(),
    override val version: Int = 0,
    override val isBlocked: Boolean = false,
    override val blockedNote: String = "",
    override val dueDate: String? = null,
    override val dueDateReason: String? = null,
    override val dueDateStatus: String? = null,
    override val createdDate: String? = null,
    override val modifiedDate: String? = null,
    val finishedDate: String? = null,
    val generatedUserStories: List<ItemRef>? = null,
    override val watchers: List<Long> = emptyList(),
    override val isWatcher: Boolean = false,
    override val totalWatchers: Int = 0,
    override val isVoter: Boolean = false,
    override val totalVoters: Int = 0,
    val totalComments: Int = 0,
    val neighbors: Neighbors? = null,
) : WorkItem, HasDueDate {
    override val itemType: ItemType get() = ItemType.Issue
}

/** `EpicListSerializer` / `EpicSerializer`. */
@Serializable
data class Epic(
    override val id: Long = 0,
    override val ref: Int = 0,
    override val project: Long = 0,
    val projectExtraInfo: ProjectExtraInfo? = null,
    override val subject: String = "",
    override val description: String? = null,
    val descriptionHtml: String? = null,
    val color: String? = null,
    override val status: Long? = null,
    override val statusExtraInfo: StatusExtraInfo? = null,
    override val isClosed: Boolean = false,
    override val assignedTo: Long? = null,
    override val assignedToExtraInfo: UserBasicInfo? = null,
    override val owner: Long? = null,
    override val ownerExtraInfo: UserBasicInfo? = null,
    override val tags: List<Tag> = emptyList(),
    override val version: Int = 0,
    override val isBlocked: Boolean = false,
    override val blockedNote: String = "",
    override val createdDate: String? = null,
    override val modifiedDate: String? = null,
    val epicsOrder: Long = 0,
    val clientRequirement: Boolean = false,
    val teamRequirement: Boolean = false,
    val userStoriesCounts: UserStoriesCounts? = null,
    override val watchers: List<Long> = emptyList(),
    override val isWatcher: Boolean = false,
    override val totalWatchers: Int = 0,
    override val isVoter: Boolean = false,
    override val totalVoters: Int = 0,
    val neighbors: Neighbors? = null,
) : WorkItem {
    override val itemType: ItemType get() = ItemType.Epic
}

/** `json_build_object('total', …, 'progress', …)`; progress is the summed completion percentage. */
@Serializable
data class UserStoriesCounts(val total: Int = 0, val progress: Double? = null) {
    /** 0.0–1.0 */
    val fraction: Double get() = if (total == 0) 0.0 else ((progress ?: 0.0) / total / 100.0).coerceIn(0.0, 1.0)
}

/** `MilestoneSerializer` (a sprint). Dates are `YYYY-MM-DD`. */
@Serializable
data class Milestone(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val project: Long = 0,
    val owner: Long? = null,
    val estimatedStart: String? = null,
    val estimatedFinish: String? = null,
    val createdDate: String? = null,
    val modifiedDate: String? = null,
    val closed: Boolean = false,
    val disponibility: Double? = null,
    val order: Long = 0,
    val userStories: List<UserStory> = emptyList(),
    val totalPoints: Double? = null,
    val closedPoints: Double? = null,
)

/** `GET /milestones/{id}/stats`: a sprint's burndown. */
@Serializable
data class MilestoneStats(
    val name: String = "",
    val estimatedStart: String? = null,
    val estimatedFinish: String? = null,
    val totalUserstories: Int = 0,
    val completedUserstories: Int = 0,
    val totalTasks: Int = 0,
    val completedTasks: Int = 0,
    val iocaineDoses: Int = 0,
    val days: List<BurndownDay> = emptyList(),
) {
    /** The highest value on the chart's y axis. */
    val maxPoints: Double get() = days.maxOfOrNull { maxOf(it.openPoints ?: 0.0, it.optimalPoints ?: 0.0) } ?: 0.0
}

/** One day of the burndown: remaining points and the ideal line. */
@Serializable
data class BurndownDay(
    /** `YYYY-MM-DD` */
    val day: String = "",
    val openPoints: Double? = null,
    val optimalPoints: Double? = null,
)

/** `GET /{type}/custom-attributes-values/{id}`: attribute id (string key) → value. */
@Serializable
data class CustomAttributesValues(
    val attributesValues: Map<String, JsonElement> = emptyMap(),
    val version: Int = 0,
)
