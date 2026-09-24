package app.taigaclient.feature

import app.taigaclient.model.Project
import app.taigaclient.model.ProjectMember
import app.taigaclient.model.Tag
import app.taigaclient.model.UserStory
import app.taigaclient.model.WorkItem

/**
 * Client-side filter for boards and lists, in the spirit of GitHub Projects' filter bar
 * (`assignee:@me label:bug is:blocked text`). It runs on already-loaded items, so it is instant.
 *
 * Every change returns a new filter, so both UIs update it the same way:
 * `store.setFilter(state.filter.toggleTag("bug"))`.
 */
data class BoardFilter(
    val text: String = "",
    val assigneeIds: Set<Long> = emptySet(),
    val unassigned: Boolean = false,
    val tags: Set<String> = emptySet(),
    val blockedOnly: Boolean = false,
) {
    val isActive: Boolean get() = activeCount > 0 || text.isNotBlank()

    /** Number of chip filters set (text search not counted). */
    val activeCount: Int
        get() = listOf(assigneeIds.isNotEmpty() || unassigned, tags.isNotEmpty(), blockedOnly).count { it }

    fun withText(value: String) = copy(text = value)
    fun toggleAssignee(userId: Long) = copy(assigneeIds = assigneeIds.toggle(userId))
    fun toggleUnassigned() = copy(unassigned = !unassigned)
    fun toggleTag(name: String) = copy(tags = tags.toggle(name))
    fun toggleBlocked() = copy(blockedOnly = !blockedOnly)
    fun cleared() = BoardFilter()

    fun matches(item: WorkItem): Boolean {
        if (blockedOnly && !item.isBlocked) return false
        if (tags.isNotEmpty() && item.tags.none { it.name in tags }) return false
        if (assigneeIds.isNotEmpty() || unassigned) {
            val ids = item.assigneeIds()
            val hit = (unassigned && ids.isEmpty()) || ids.any { it in assigneeIds }
            if (!hit) return false
        }
        val q = text.trim()
        if (q.isNotEmpty()) {
            val refQuery = q.removePrefix("#")
            if (!item.subject.contains(q, ignoreCase = true) && item.ref.toString() != refQuery &&
                item.tags.none { it.name.contains(q, ignoreCase = true) }
            ) return false
        }
        return true
    }

    private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value
}

/** Everyone an item is assigned to. Stories can have several (`assigned_users`). */
fun WorkItem.assigneeIds(): List<Long> {
    val ids = buildList {
        assignedTo?.let(::add)
        if (this@assigneeIds is UserStory) addAll(assignedUsers)
    }
    return ids.distinct()
}

/** Members assigned to [item], main assignee first — for the avatar stack on cards. */
fun Project.assignees(item: WorkItem): List<ProjectMember> = item.assigneeIds().mapNotNull { member(it) }

/** Filter options offered by the filter bar: only values that occur in the loaded items. */
data class FilterOptions(
    val assignees: List<ProjectMember> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val hasUnassigned: Boolean = false,
    val hasBlocked: Boolean = false,
) {
    companion object {
        fun from(project: Project, items: List<WorkItem>): FilterOptions {
            val ids = items.flatMap { it.assigneeIds() }.toSet()
            return FilterOptions(
                assignees = project.members.filter { it.id in ids }.sortedBy { it.displayName.lowercase() },
                tags = items.flatMap { it.tags }.distinctBy { it.name }
                    .map { Tag(it.name, project.tagColor(it)) }.sortedBy { it.name.lowercase() },
                hasUnassigned = items.any { it.assigneeIds().isEmpty() },
                hasBlocked = items.any { it.isBlocked },
            )
        }
    }
}
