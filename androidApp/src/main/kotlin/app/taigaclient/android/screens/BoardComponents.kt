package app.taigaclient.android.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.ui.Avatar
import app.taigaclient.android.ui.ColorDot
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.taigaColor
import app.taigaclient.feature.BoardFilter
import app.taigaclient.feature.FilterOptions
import app.taigaclient.feature.assignees
import app.taigaclient.model.HasDueDate
import app.taigaclient.model.Issue
import app.taigaclient.model.Project
import app.taigaclient.model.ProjectMember
import app.taigaclient.model.Status
import app.taigaclient.model.Tag
import app.taigaclient.model.Task
import app.taigaclient.model.UserStory
import app.taigaclient.model.WorkItem
import kotlinx.coroutines.launch

/** Board or list presentation of the same items, like the view tabs of GitHub Projects. */
enum class BoardView { Board, List }

/** Compact view toggle for the end of the filter row; shows the view it switches *to*. */
@Composable
fun BoardViewSwitch(view: BoardView, onChange: (BoardView) -> Unit) {
    val next = if (view == BoardView.Board) BoardView.List else BoardView.Board
    IconButton(onClick = { onChange(next) }) {
        Icon(
            if (next == BoardView.Board) Icons.Filled.ViewKanban else Icons.AutoMirrored.Filled.ViewList,
            "Show as ${next.name.lowercase()}",
        )
    }
}

// region Labels, avatars, state icons

/** A tag as a GitHub-style label: tinted pill with a coloured outline. */
@Composable
fun LabelChip(name: String, colorHex: String?) {
    val base = taigaColor(colorHex) ?: MaterialTheme.colorScheme.outline
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val text = if (dark) base.lighten() else base.darken()
    Text(
        name,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = text,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(base.copy(alpha = if (dark) 0.22f else 0.14f))
            .border(1.dp, base.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

private fun Color.darken() = if (luminance() > 0.4f) copy(red = red * 0.5f, green = green * 0.5f, blue = blue * 0.5f) else this
private fun Color.lighten() = if (luminance() < 0.3f) copy(red = red + (1 - red) * 0.5f, green = green + (1 - green) * 0.5f, blue = blue + (1 - blue) * 0.5f) else this

/** Overlapping avatars, "+2" beyond [max]. */
@Composable
fun AvatarStack(members: List<ProjectMember>, size: androidx.compose.ui.unit.Dp = 22.dp, max: Int = 3) {
    if (members.isEmpty()) return
    Row {
        members.take(max).forEachIndexed { i, m ->
            Box(
                Modifier.offset(x = (-6 * i).dp).clip(CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
            ) { Avatar(m.displayName, m.photo, size) }
        }
        if (members.size > max) {
            Text("+${members.size - max}", Modifier.offset(x = (-6 * max + 4).dp).align(Alignment.CenterVertically), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Open/closed state icon in the item's status colour — GitHub's green "open" / purple "closed". */
@Composable
fun StateIcon(item: WorkItem, size: androidx.compose.ui.unit.Dp = 16.dp) {
    val color = taigaColor(item.statusExtraInfo?.color) ?: MaterialTheme.colorScheme.primary
    Icon(
        if (item.isClosed) Icons.Outlined.CheckCircle else Icons.Outlined.Circle,
        if (item.isClosed) "Closed" else "Open",
        Modifier.size(size),
        tint = color,
    )
}

// endregion

// region Card

/**
 * A board card in the manner of GitHub Projects: state icon and number, title, labels, and a
 * footer with progress, due date, comments and the assignees' avatars.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BoardCard(
    item: WorkItem,
    project: Project,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showStatus: Boolean = false,
    parentLabel: String? = null,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clip(CardDefaultsShape).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = CardDefaultsShape,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(item, 14.dp)
                Text(
                    "  #${item.ref}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (parentLabel != null) {
                    Text(
                        "  ·  $parentLabel", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (item.isBlocked) Icon(Icons.Filled.Block, "Blocked", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.error)
            }
            Text(item.subject, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (showStatus) item.statusExtraInfo?.let { LabelChip(it.name, it.color) }
            val labels = item.tags.map { Tag(it.name, project.tagColor(it)) }
            if (labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    labels.take(6).forEach { LabelChip(it.name, it.color) }
                }
            }
            if (item is Issue) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    issueLabels(item, project).forEach { (name, color) -> LabelChip(name, color) }
                }
            }
            CardFooter(item, project)
        }
    }
}

private val CardDefaultsShape = RoundedCornerShape(12.dp)

@Composable
private fun CardFooter(item: WorkItem, project: Project) {
    val story = item as? UserStory
    val comments = when (item) {
        is UserStory -> item.totalComments
        is Issue -> item.totalComments
        is Task -> item.totalComments
        else -> 0
    }
    val assignees = project.assignees(item)
    val hasTasks = story != null && story.tasks.isNotEmpty()
    val hasMeta = hasTasks || (item as? HasDueDate)?.dueDate != null || comments > 0 || story?.totalPoints != null || assignees.isNotEmpty()
    if (!hasMeta) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (story != null && hasTasks) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.TaskAlt, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(
                    progress = { story.closedTaskCount.toFloat() / story.tasks.size },
                    modifier = Modifier.padding(horizontal = 4.dp).width(28.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                    drawStopIndicator = {},
                )
                Text("${story.closedTaskCount}/${story.tasks.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (story?.totalPoints != null) {
            Text(
                "${formatPoints(story.totalPoints)} pt", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        if (item is HasDueDate) DueBadge(item)
        if (comments > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(" $comments", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(1f))
        AvatarStack(assignees)
    }
}

// endregion

// region Filter bar

/**
 * GitHub Projects-style filter bar: a search field and chips for assignee, labels and blocked,
 * each opening a small multi-select menu. Options come from the loaded items.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterBar(
    filter: BoardFilter,
    options: FilterOptions,
    myUserId: Long?,
    placeholder: String,
    onChange: (BoardFilter) -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        TextField(
            value = filter.text,
            onValueChange = { onChange(filter.withText(it)) },
            placeholder = { Text(placeholder) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (filter.text.isNotEmpty()) ({ IconButton(onClick = { onChange(filter.withText("")) }) { Icon(Icons.Filled.Close, "Clear search") } }) else null,
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(52.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (myUserId != null && options.assignees.any { it.id == myUserId }) {
                item {
                    FilterChip(
                        selected = myUserId in filter.assigneeIds, onClick = { onChange(filter.toggleAssignee(myUserId)) },
                        label = { Text("Mine") },
                    )
                }
            }
            item {
                MenuChip(
                    label = when {
                        filter.assigneeIds.size + (if (filter.unassigned) 1 else 0) == 0 -> "Assignee"
                        filter.assigneeIds.size == 1 && !filter.unassigned -> options.assignees.firstOrNull { it.id in filter.assigneeIds }?.displayName ?: "Assignee"
                        else -> "Assignees (${filter.assigneeIds.size + if (filter.unassigned) 1 else 0})"
                    },
                    selected = filter.assigneeIds.isNotEmpty() || filter.unassigned,
                ) { close ->
                    if (options.hasUnassigned) {
                        CheckItem("No assignee", filter.unassigned) { onChange(filter.toggleUnassigned()) }
                    }
                    options.assignees.forEach { m ->
                        CheckItem(m.displayName, m.id in filter.assigneeIds, leading = { Avatar(m.displayName, m.photo, 24.dp) }) {
                            onChange(filter.toggleAssignee(m.id))
                        }
                    }
                    if (options.assignees.isEmpty() && !options.hasUnassigned) DropdownMenuItem(text = { Text("Nobody assigned") }, onClick = close, enabled = false)
                }
            }
            if (options.tags.isNotEmpty()) {
                item {
                    MenuChip(
                        label = if (filter.tags.isEmpty()) "Labels" else if (filter.tags.size == 1) filter.tags.first() else "Labels (${filter.tags.size})",
                        selected = filter.tags.isNotEmpty(),
                    ) { _ ->
                        options.tags.forEach { tag ->
                            CheckItem(tag.name, tag.name in filter.tags, leading = { ColorDot(tag.color, 12.dp) }) { onChange(filter.toggleTag(tag.name)) }
                        }
                    }
                }
            }
            if (options.hasBlocked || filter.blockedOnly) {
                item {
                    FilterChip(
                        selected = filter.blockedOnly, onClick = { onChange(filter.toggleBlocked()) },
                        label = { Text("Blocked") },
                        leadingIcon = { Icon(Icons.Filled.Block, null, Modifier.size(16.dp)) },
                    )
                }
            }
            if (filter.isActive) {
                item { TextButton(onClick = { onChange(filter.cleared()) }) { Text("Clear") } }
            }
        }
        trailing?.invoke()
        }
    }
}

@Composable
private fun MenuChip(label: String, selected: Boolean, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label, maxLines = 1) },
            trailingIcon = { Icon(Icons.Filled.ExpandMore, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, { open = false }) { content { open = false } }
    }
}

@Composable
private fun CheckItem(text: String, checked: Boolean, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = leading,
        trailingIcon = { if (checked) Icon(Icons.Filled.Check, "Selected") },
        onClick = onClick,
    )
}

// endregion

// region Column pager

/** One board column's data, independent of whether it holds stories or tasks. */
data class BoardColumnData<T : WorkItem>(
    val status: Status,
    val items: List<T>,
    /** Unfiltered count, for the WIP limit badge. */
    val totalCount: Int = items.size,
    val overLimit: Boolean = false,
)

/**
 * GitHub Mobile's project board: a strip of column chips on top, columns as swipeable pages with
 * the next column peeking in, and an inline "+ Add item" at the bottom of each.
 */
@Composable
fun <T : WorkItem> ColumnPager(
    columns: List<BoardColumnData<T>>,
    pagerState: PagerState,
    card: @Composable (T) -> Unit,
    canAdd: Boolean,
    isAdding: Boolean,
    addLabel: String,
    onAdd: (String, Status) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    Column(modifier) {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(columns, key = { _, c -> c.status.id }) { index, column ->
                FilterChip(
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    leadingIcon = { ColorDot(column.status.color, 8.dp) },
                    label = { Text("${column.status.name}  ${column.items.size}") },
                    colors = FilterChipDefaults.filterChipColors(),
                )
            }
        }
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(start = 12.dp, end = 40.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxSize(),
            key = { columns[it].status.id },
        ) { page ->
            val column = columns[page]
            BoardColumn(column, card, canAdd, isAdding, addLabel) { onAdd(it, column.status) }
        }
    }
}

@Composable
private fun <T : WorkItem> BoardColumn(
    column: BoardColumnData<T>,
    card: @Composable (T) -> Unit,
    canAdd: Boolean,
    isAdding: Boolean,
    addLabel: String,
    onAdd: (String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxHeight().padding(bottom = 12.dp),
    ) {
        Column {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ColorDot(column.status.color, 12.dp)
                Text(column.status.name, Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                val limit = column.status.wipLimit
                CountBadge(if (limit != null) "${column.totalCount} / $limit" else "${column.items.size}", highlight = column.overLimit)
            }
            if (column.overLimit) {
                Text(
                    "Over the WIP limit", Modifier.padding(start = 14.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(column.items, key = { it.id }) { card(it) }
                if (column.items.isEmpty()) {
                    item {
                        Text(
                            if (column.totalCount > 0) "No matching items" else "Nothing here yet",
                            Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
                if (canAdd) item { QuickAdd(addLabel, isAdding, onAdd) }
            }
        }
    }
}

@Composable
fun CountBadge(text: String, highlight: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (highlight) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (highlight) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** "+ Add item" that turns into an inline text field, like GitHub Projects. */
@Composable
fun QuickAdd(label: String, isAdding: Boolean, onAdd: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    if (!editing) {
        TextButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
            Text(" $label", modifier = Modifier.weight(1f))
        }
    } else {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            placeholder = { Text("Title") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (text.isNotBlank()) { onAdd(text); text = "" } else editing = false
            }),
            trailingIcon = {
                if (isAdding) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else IconButton(onClick = { if (text.isNotBlank()) { onAdd(text); text = "" } else editing = false }) {
                    Icon(if (text.isBlank()) Icons.Filled.Close else Icons.Filled.Add, if (text.isBlank()) "Cancel" else "Add")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// endregion

// region Grouped list

/** A collapsible group header for the list view — GitHub Projects' "group by". */
@Composable
fun GroupHeader(
    title: String,
    colorHex: String?,
    count: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val rotation by animateFloatAsState(if (expanded) 0f else -90f, label = "chevron")
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.ExpandMore, if (expanded) "Collapse" else "Expand", Modifier.rotate(rotation))
            if (colorHex != null) Box(Modifier.padding(start = 4.dp, end = 8.dp)) { ColorDot(colorHex, 10.dp) } else Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
            CountBadge(count)
        }
    }
}

// endregion
