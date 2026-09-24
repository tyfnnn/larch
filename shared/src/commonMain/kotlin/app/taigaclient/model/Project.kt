package app.taigaclient.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Fields shared by `ProjectSerializer` (list) and `ProjectDetailSerializer` (retrieve). The two
 * differ in the shape of `members`: a list of user ids in the list, full member objects in the
 * detail — hence two classes rather than one.
 */
interface ProjectCommon {
    val id: Long
    val name: String
    val slug: String
    val description: String
    val isPrivate: Boolean
    val isEpicsActivated: Boolean
    val isBacklogActivated: Boolean
    val isKanbanActivated: Boolean
    val isWikiActivated: Boolean
    val isIssuesActivated: Boolean
    val logoSmallUrl: String?
    val myPermissions: List<String>
    val iAmAdmin: Boolean
    val iAmMember: Boolean
    val blockedCode: String?
}

/** `GET /projects` item. */
@Serializable
data class ProjectSummary(
    override val id: Long = 0,
    override val name: String = "",
    override val slug: String = "",
    override val description: String = "",
    val createdDate: String? = null,
    val modifiedDate: String? = null,
    val owner: UserBasicInfo? = null,
    val members: List<Long> = emptyList(),
    val totalMilestones: Int? = null,
    val totalStoryPoints: Double? = null,
    override val isPrivate: Boolean = false,
    override val isEpicsActivated: Boolean = false,
    override val isBacklogActivated: Boolean = true,
    override val isKanbanActivated: Boolean = false,
    override val isWikiActivated: Boolean = false,
    override val isIssuesActivated: Boolean = true,
    override val logoSmallUrl: String? = null,
    override val myPermissions: List<String> = emptyList(),
    val iAmOwner: Boolean = false,
    override val iAmAdmin: Boolean = false,
    override val iAmMember: Boolean = false,
    val isWatcher: Boolean = false,
    val isFan: Boolean = false,
    val totalFans: Int = 0,
    val tags: List<String> = emptyList(),
    override val blockedCode: String? = null,
) : ProjectCommon

/** `GET /projects/{id}` and `GET /projects/by_slug?slug=`. */
@Serializable
data class Project(
    override val id: Long = 0,
    override val name: String = "",
    override val slug: String = "",
    override val description: String = "",
    val owner: UserBasicInfo? = null,
    val members: List<ProjectMember> = emptyList(),
    override val isPrivate: Boolean = false,
    override val isEpicsActivated: Boolean = false,
    override val isBacklogActivated: Boolean = true,
    override val isKanbanActivated: Boolean = false,
    override val isWikiActivated: Boolean = false,
    override val isIssuesActivated: Boolean = true,
    override val logoSmallUrl: String? = null,
    val logoBigUrl: String? = null,
    override val myPermissions: List<String> = emptyList(),
    val iAmOwner: Boolean = false,
    override val iAmAdmin: Boolean = false,
    override val iAmMember: Boolean = false,
    override val blockedCode: String? = null,
    val totalMilestones: Int? = null,
    val totalStoryPoints: Double? = null,
    val tagsColors: Map<String, String?> = emptyMap(),

    val defaultEpicStatus: Long? = null,
    val defaultPoints: Long? = null,
    val defaultUsStatus: Long? = null,
    val defaultTaskStatus: Long? = null,
    val defaultPriority: Long? = null,
    val defaultSeverity: Long? = null,
    val defaultIssueStatus: Long? = null,
    val defaultIssueType: Long? = null,
    val defaultSwimlane: Long? = null,

    val epicStatuses: List<Status> = emptyList(),
    val usStatuses: List<Status> = emptyList(),
    val taskStatuses: List<Status> = emptyList(),
    val issueStatuses: List<Status> = emptyList(),
    val issueTypes: List<Choice> = emptyList(),
    val priorities: List<Choice> = emptyList(),
    val severities: List<Choice> = emptyList(),
    val points: List<Points> = emptyList(),
    val roles: List<Role> = emptyList(),
    // Only on Taiga 6.6+; absent on older instances.
    val swimlanes: List<Swimlane> = emptyList(),

    val epicCustomAttributes: List<CustomAttribute> = emptyList(),
    val userstoryCustomAttributes: List<CustomAttribute> = emptyList(),
    val taskCustomAttributes: List<CustomAttribute> = emptyList(),
    val issueCustomAttributes: List<CustomAttribute> = emptyList(),
    val milestones: List<MilestoneSummary> = emptyList(),
) : ProjectCommon {
    fun can(permission: String): Boolean = permission in myPermissions

    fun member(userId: Long?): ProjectMember? = userId?.let { id -> members.firstOrNull { it.id == id } }

    /** A tag's colour: its own, else the project's colour for that tag name. */
    fun tagColor(tag: Tag): String? = tag.color ?: tagsColors[tag.name]

    /** Roles whose estimates count towards story points (`Role.computable`). */
    val computableRoles: List<Role> get() = roles.filter { it.computable }.sortedBy { it.order }
}

/** `MembershipDictSerializer`: `id` here is the *user* id, not the membership id. */
@Serializable
data class ProjectMember(
    val id: Long = 0,
    val username: String = "",
    val fullName: String? = null,
    val fullNameDisplay: String? = null,
    val role: Long? = null,
    val roleName: String? = null,
    val isActive: Boolean = true,
    val color: String? = null,
    val photo: String? = null,
    val gravatarId: String? = null,
) {
    val displayName: String get() = fullNameDisplay?.takeIf { it.isNotBlank() } ?: username
}

/**
 * Any of the status kinds (epic, user story, task, issue). Nested in the project detail these
 * come from `row_to_json`, so the project reference is `project_id`; from the standalone
 * `/{kind}-statuses` endpoints it is `project`. Neither is needed client-side.
 */
@Serializable
data class Status(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val order: Long = 0,
    val isClosed: Boolean = false,
    val isArchived: Boolean = false,
    val color: String? = null,
    val wipLimit: Int? = null,
)

/** Issue types, priorities and severities: `{id, name, order, color}`. */
@Serializable
data class Choice(
    val id: Long = 0,
    val name: String = "",
    val order: Long = 0,
    val color: String? = null,
)

/** `PointsSerializer`. `value` is null for the "?" estimate. */
@Serializable
data class Points(
    val id: Long = 0,
    val name: String = "",
    val order: Long = 0,
    val value: Double? = null,
)

@Serializable
data class Role(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val order: Long = 0,
    val computable: Boolean = false,
    val permissions: List<String> = emptyList(),
)

@Serializable
data class Swimlane(
    val id: Long = 0,
    val name: String = "",
    val order: Long = 0,
)

/**
 * A project-defined custom field. `type` is one of `text`, `multiline`, `richtext`, `date`,
 * `url`, `dropdown`, `checkbox`, `number`; `extra` holds dropdown options.
 */
@Serializable
data class CustomAttribute(
    val id: Long = 0,
    val name: String = "",
    val description: String? = null,
    val type: String = "text",
    val order: Long = 0,
    val extra: JsonElement? = null,
) {
    /** Dropdown options. `extra` is free-form JSON on the backend; only a string list is meaningful. */
    val options: List<String>
        get() = (extra as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
}

/** Milestones as embedded in the project detail (`milestones_attr`). */
@Serializable
data class MilestoneSummary(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val closed: Boolean = false,
)

/** Permission names from `taiga/permissions/choices.py` that the UI gates on. */
object Permissions {
    const val VIEW_US = "view_us"
    const val ADD_US = "add_us"
    const val MODIFY_US = "modify_us"
    const val COMMENT_US = "comment_us"
    const val VIEW_TASKS = "view_tasks"
    const val ADD_TASK = "add_task"
    const val MODIFY_TASK = "modify_task"
    const val COMMENT_TASK = "comment_task"
    const val VIEW_ISSUES = "view_issues"
    const val ADD_ISSUE = "add_issue"
    const val MODIFY_ISSUE = "modify_issue"
    const val COMMENT_ISSUE = "comment_issue"
    const val VIEW_EPICS = "view_epics"
    const val ADD_EPIC = "add_epic"
    const val MODIFY_EPIC = "modify_epic"
    const val COMMENT_EPIC = "comment_epic"
    const val VIEW_MILESTONES = "view_milestones"
    const val ADD_MILESTONE = "add_milestone"
    const val VIEW_WIKI_PAGES = "view_wiki_pages"
    const val ADD_WIKI_PAGE = "add_wiki_page"
    const val MODIFY_WIKI_PAGE = "modify_wiki_page"
}
