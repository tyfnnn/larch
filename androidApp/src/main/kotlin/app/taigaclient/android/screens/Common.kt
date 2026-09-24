package app.taigaclient.android.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.font.FontWeight
import app.taigaclient.feature.assignees
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.Avatar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.RefText
import app.taigaclient.android.ui.StatusPill
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.android.ui.shortDate
import app.taigaclient.android.ui.taigaColor
import app.taigaclient.feature.LoadState
import app.taigaclient.feature.ProjectStore
import app.taigaclient.model.DueDateStatus
import app.taigaclient.model.HasDueDate
import app.taigaclient.model.Issue
import app.taigaclient.model.Project
import app.taigaclient.model.UserStory
import app.taigaclient.model.WorkItem

/**
 * Supplies the project detail to [content]: instantly from the app's cache when possible, while
 * a [ProjectStore] refreshes it in the background (or loads it after process death).
 */
@Composable
fun WithProject(app: TaigaApplication, projectId: Long, content: @Composable (Project, ProjectStore) -> Unit) {
    val store = rememberStore("project-$projectId") { ProjectStore(app.taiga.api(), projectId) }
    val state by store.collect()
    LaunchedEffect(state.project) { state.project?.let { app.projectCache[projectId] = it } }
    val project = state.project ?: app.projectCache[projectId]
    when {
        project != null -> content(project, store)
        state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the project.", store::refresh)
        else -> FullScreenLoading()
    }
}

/**
 * One row for any work item, shaped like a GitHub Mobile list row: state icon, title, a meta line
 * ("#12 · In progress · 3 pts · 2/5 tasks"), labels, and comments/assignees on the right.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkItemRow(
    item: WorkItem,
    project: Project,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val clickModifier = if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier.clickable(onClick = onClick)
    val story = item as? UserStory
    Row(modifier.fillMaxWidth().then(clickModifier).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.padding(top = 2.dp, end = 12.dp)) { StateIcon(item, 18.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                item.subject, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (item.isClosed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val meta = buildList {
                add("#${item.ref}")
                item.statusExtraInfo?.name?.let(::add)
                story?.totalPoints?.let { add("${formatPoints(it)} pts") }
                if (story != null && story.tasks.isNotEmpty()) add("${story.closedTaskCount}/${story.tasks.size} tasks")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.isBlocked) Icon(Icons.Filled.Block, "Blocked", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.error)
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (item is HasDueDate) DueBadge(item)
            }
            val labels = buildList {
                if (item is Issue) addAll(issueLabels(item, project))
                item.tags.forEach { add(it.name to project.tagColor(it)) }
            }
            if (labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    labels.take(8).forEach { (name, color) -> LabelChip(name, color) }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 8.dp)) {
            AvatarStack(project.assignees(item), size = 24.dp, max = 2)
            val comments = when (item) {
                is UserStory -> item.totalComments
                is Issue -> item.totalComments
                is app.taigaclient.model.Task -> item.totalComments
                else -> 0
            }
            if (comments > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(" $comments", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** An issue's type, priority and severity as labels, in GitHub's "priority: high" convention. */
fun issueLabels(issue: Issue, project: Project): List<Pair<String, String?>> = listOfNotNull(
    project.issueTypes.firstOrNull { it.id == issue.type }?.let { it.name to it.color },
    project.priorities.firstOrNull { it.id == issue.priority }?.let { "priority: ${it.name}" to it.color },
    project.severities.firstOrNull { it.id == issue.severity }?.let { "severity: ${it.name}" to it.color },
)

/** Issue type, priority and severity as three small coloured labels. */
@Composable
fun IssueChoices(issue: Issue, project: Project) {
    val type = project.issueTypes.firstOrNull { it.id == issue.type }
    val priority = project.priorities.firstOrNull { it.id == issue.priority }
    val severity = project.severities.firstOrNull { it.id == issue.severity }
    listOfNotNull(type, priority, severity).forEach { choice ->
        Text(choice.name, style = MaterialTheme.typography.labelMedium, color = taigaColor(choice.color) ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun DueBadge(item: HasDueDate) {
    val due = item.dueDate ?: return
    val color = when (item.dueState) {
        DueDateStatus.PastDue -> MaterialTheme.colorScheme.error
        DueDateStatus.DueSoon -> taigaColor("#E07A1F")!!
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Event, null, Modifier.size(13.dp), tint = color)
        Text(" ${shortDate(due)}", style = MaterialTheme.typography.labelMedium, color = color)
    }
}
