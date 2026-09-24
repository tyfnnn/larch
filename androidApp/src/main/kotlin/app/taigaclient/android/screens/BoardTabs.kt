package app.taigaclient.android.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.Avatar
import app.taigaclient.android.ui.ColorDot
import app.taigaclient.android.ui.EmptyState
import app.taigaclient.android.ui.ErrorSnackbar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.android.ui.shortDate
import app.taigaclient.android.ui.taigaColor
import app.taigaclient.feature.BacklogStore
import app.taigaclient.feature.IssueOrder
import app.taigaclient.feature.IssuesStore
import app.taigaclient.feature.KanbanStore
import app.taigaclient.feature.LoadState
import app.taigaclient.feature.SprintSummary
import app.taigaclient.feature.TaskboardStore
import app.taigaclient.model.Choice
import app.taigaclient.model.ItemType
import app.taigaclient.model.MilestoneStats
import app.taigaclient.model.Project
import app.taigaclient.model.Task
import app.taigaclient.model.UserStory
import kotlinx.coroutines.launch
import java.time.LocalDate

// region Kanban

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KanbanTab(app: TaigaApplication, project: Project, snackbar: SnackbarHostState, onOpenItem: (ItemType, Long) -> Unit) {
    val store = rememberStore("kanban-${project.id}") { KanbanStore(app.taiga.api(), project) }
    val state by store.collect()
    var view by rememberSaveable { mutableStateOf(BoardView.Board) }
    var moving by remember { mutableStateOf<UserStory?>(null) }
    val collapsed = remember { mutableStateOf(setOf<Long>()) }
    val myId = app.taiga.accounts.active?.userId
    ErrorSnackbar(state.error.takeIf { state.load != LoadState.Failed }, snackbar, store::dismissError)

    when {
        state.load == LoadState.Loading -> FullScreenLoading()
        state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the board.", store::refresh)
        else -> Column(Modifier.fillMaxSize()) {
            FilterBar(state.filter, state.filterOptions, myId, "Filter by title, #ref or label", store::setFilter,
                trailing = { BoardViewSwitch(view) { view = it } })
            if (project.swimlanes.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 12.dp)) { SwimlaneMenu(project, state.swimlaneId, store::selectSwimlane) }
            }
            PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh, Modifier.weight(1f)) {
                val columns = state.columns.map { BoardColumnData(it.status, it.stories, it.totalCount, it.isOverWipLimit) }
                when (view) {
                    BoardView.Board -> {
                        val pager = rememberPagerState { columns.size }
                        ColumnPager(
                            columns, pager,
                            card = { story ->
                                BoardCard(story, project, onClick = { onOpenItem(ItemType.UserStory, story.id) },
                                    onLongClick = if (project.can("modify_us")) ({ moving = story }) else null)
                            },
                            canAdd = project.can("add_us"), isAdding = state.isAdding, addLabel = "Add story",
                            onAdd = { subject, status -> store.quickAdd(subject, status.id) },
                        )
                    }
                    BoardView.List -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                        columns.forEach { column ->
                            val expanded = column.status.id !in collapsed.value
                            item(key = "h${column.status.id}") {
                                GroupHeader(column.status.name, column.status.color, "${column.items.size}", expanded, onToggle = {
                                    collapsed.value = if (expanded) collapsed.value + column.status.id else collapsed.value - column.status.id
                                })
                            }
                            if (expanded) {
                                items(column.items, key = { it.id }) { story ->
                                    WorkItemRow(story, project, onLongClick = if (project.can("modify_us")) ({ moving = story }) else null) {
                                        onOpenItem(ItemType.UserStory, story.id)
                                    }
                                    HorizontalDivider(Modifier.padding(start = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    moving?.let { story ->
        MoveSheet("Move #${story.ref}", state.columns.map { it.status }, story.status, onDismiss = { moving = null }) {
            store.move(story, it)
            moving = null
        }
    }
}

@Composable
private fun SwimlaneMenu(project: Project, selected: Long?, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null, onClick = { open = true },
            label = { Text(project.swimlanes.firstOrNull { it.id == selected }?.name ?: "All swimlanes") },
        )
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("All swimlanes") }, onClick = { onSelect(null); open = false })
            project.swimlanes.sortedBy { it.order }.forEach { lane ->
                DropdownMenuItem(text = { Text(lane.name) }, onClick = { onSelect(lane.id); open = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveSheet(title: String, statuses: List<app.taigaclient.model.Status>, current: Long?, onDismiss: () -> Unit, onMove: (Long) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        statuses.forEach { status ->
            ListItem(
                leadingContent = { ColorDot(status.color, 12.dp) },
                headlineContent = { Text(status.name, fontWeight = if (status.id == current) FontWeight.Bold else null) },
                supportingContent = if (status.id == current) ({ Text("Current column") }) else null,
                modifier = Modifier.clickable(enabled = status.id != current) { onMove(status.id) },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

// endregion

// region Backlog (Scrum)

/**
 * The Scrum overview, shaped like GitHub Projects' iterations: the current sprint as a hero card,
 * sprints as collapsible groups, and the backlog. Swipe a backlog story right to pull it into the
 * current sprint; swipe a sprint story left to send it back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BacklogTab(
    app: TaigaApplication,
    project: Project,
    snackbar: SnackbarHostState,
    onOpenItem: (ItemType, Long) -> Unit,
    onOpenSprint: (Long) -> Unit,
) {
    val store = rememberStore("backlog-${project.id}") { BacklogStore(app.taiga.api(), project) }
    val state by store.collect()
    var moving by remember { mutableStateOf<UserStory?>(null) }
    var creatingSprint by remember { mutableStateOf(false) }
    val expanded = rememberSaveable { mutableStateOf(setOf<Long>()) }
    val listState = rememberLazyListState()
    val canModify = project.can("modify_us")
    ErrorSnackbar(state.error.takeIf { state.load != LoadState.Failed }, snackbar, store::dismissError)

    val nearEnd by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 5 } ?: false } }
    LaunchedEffect(nearEnd) { if (nearEnd) store.loadMore() }

    when {
        state.load == LoadState.Loading -> FullScreenLoading()
        state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the backlog.", store::refresh)
        else -> Column(Modifier.fillMaxSize()) {
            FilterBar(state.filter, state.filterOptions, app.taiga.accounts.active?.userId, "Filter stories", store::setFilter)
            PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh, Modifier.weight(1f)) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    val current = state.currentSprint
                    if (current != null) {
                        item(key = "hero") { CurrentSprintCard(current) { onOpenSprint(current.milestone.id) } }
                    } else {
                        item(key = "no-sprint") {
                            ElevatedCard(Modifier.fillMaxWidth().padding(12.dp)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("No sprint running", style = MaterialTheme.typography.titleMedium)
                                    Text("Plan one to start moving stories out of the backlog.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (project.can("add_milestone")) FilledTonalButton(onClick = { creatingSprint = true }, modifier = Modifier.padding(top = 8.dp)) { Text("New sprint") }
                                }
                            }
                        }
                    }

                    state.sprints.forEach { sprint ->
                        val id = sprint.milestone.id
                        val isOpen = id in expanded.value
                        item(key = "s$id") {
                            GroupHeader(
                                title = if (sprint === current) "${sprint.milestone.name}  ·  ${if (sprint.isCurrent) "Current" else if (sprint.isOverdue) "Overdue" else "Next"}" else sprint.milestone.name,
                                colorHex = null,
                                count = "${sprint.stories.size}",
                                expanded = isOpen,
                                onToggle = { expanded.value = if (isOpen) expanded.value - id else expanded.value + id },
                                subtitle = "${shortDate(sprint.milestone.estimatedStart)} – ${shortDate(sprint.milestone.estimatedFinish)} · ${sprint.timing} · ${formatPoints(sprint.points)} pts",
                                trailing = {
                                    TextButton(onClick = { onOpenSprint(id) }) { Text("Board") }
                                },
                            )
                        }
                        if (isOpen) {
                            if (sprint.stories.isEmpty()) item(key = "se$id") { EmptyLine("No stories in this sprint") }
                            items(sprint.stories, key = { "s$id-${it.id}" }) { story ->
                                SwipeRow(
                                    enabled = canModify,
                                    endToStart = SwipeAction("Backlog", Icons.AutoMirrored.Filled.Undo) { store.moveToSprint(story, null) },
                                ) {
                                    WorkItemRow(story, project, onLongClick = if (canModify) ({ moving = story }) else null) { onOpenItem(ItemType.UserStory, story.id) }
                                }
                                HorizontalDivider(Modifier.padding(start = 16.dp))
                            }
                        }
                    }

                    item(key = "backlog-header") {
                        GroupHeader(
                            title = "Backlog",
                            colorHex = null,
                            count = "${state.backlogTotal ?: state.backlog.size}",
                            expanded = true,
                            onToggle = {},
                            subtitle = "${formatPoints(state.backlogPoints)} pts estimated" + if (current != null && canModify) " · swipe → to plan into ${current.milestone.name}" else "",
                            trailing = {
                                if (project.can("add_milestone")) TextButton(onClick = { creatingSprint = true }) { Text("New sprint") }
                            },
                        )
                    }
                    if (project.can("add_us")) {
                        item(key = "quick-add") {
                            Box(Modifier.padding(horizontal = 8.dp)) { QuickAdd("Add story to backlog", state.isAdding) { store.quickAdd(it, null) } }
                        }
                    }
                    if (state.backlog.isEmpty()) item(key = "be") { EmptyLine(if (state.filter.isActive) "No matching stories" else "The backlog is empty") }
                    items(state.backlog, key = { it.id }) { story ->
                        SwipeRow(
                            enabled = canModify && current != null,
                            startToEnd = current?.let { SwipeAction(it.milestone.name, Icons.Filled.Flag) { store.moveToCurrentSprint(story) } },
                        ) {
                            WorkItemRow(story, project, onLongClick = if (canModify) ({ moving = story }) else null) { onOpenItem(ItemType.UserStory, story.id) }
                        }
                        HorizontalDivider(Modifier.padding(start = 16.dp))
                    }
                    if (state.loadingMore) {
                        item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) } }
                    }
                }
            }
        }
    }

    moving?.let { story ->
        ModalBottomSheet(onDismissRequest = { moving = null }) {
            Text("Plan #${story.ref} into…", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            state.sprints.forEach { sprint ->
                ListItem(
                    headlineContent = { Text(sprint.milestone.name, fontWeight = if (sprint.milestone.id == story.milestone) FontWeight.Bold else null) },
                    supportingContent = { Text("${sprint.timing} · ${sprint.storyCount} stories") },
                    modifier = Modifier.clickable { store.moveToSprint(story, sprint.milestone.id); moving = null },
                )
            }
            if (story.milestone != null) {
                ListItem(headlineContent = { Text("Back to backlog") }, modifier = Modifier.clickable { store.moveToSprint(story, null); moving = null })
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (creatingSprint) {
        NewSprintDialog(
            sprintNumber = (project.totalMilestones ?: state.sprints.size) + 1,
            onDismiss = { creatingSprint = false },
            onCreate = { name, start, end -> store.createSprint(name, start, end); creatingSprint = false },
        )
    }
}

/** The current iteration, GitHub Projects style: name, time left, and progress at a glance. */
@Composable
private fun CurrentSprintCard(sprint: SprintSummary, onOpen: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().padding(12.dp).clickable(onClick = onOpen)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (sprint.isCurrent) "CURRENT SPRINT" else if (sprint.isOverdue) "OVERDUE SPRINT" else "NEXT SPRINT",
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = if (sprint.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Outlined.Timer, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(" ${sprint.timing}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(sprint.milestone.name, style = MaterialTheme.typography.titleLarge)
            Text("${shortDate(sprint.milestone.estimatedStart)} – ${shortDate(sprint.milestone.estimatedFinish)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(progress = { sprint.progress.toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), drawStopIndicator = {})
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Stat("${(sprint.progress * 100).toInt()}%", if (sprint.points > 0) "of points" else "of stories")
                Stat("${formatPoints(sprint.closedPoints)}/${formatPoints(sprint.points)}", "points")
                Stat("${sprint.closedStoryCount}/${sprint.storyCount}", "stories")
            }
            FilledTonalButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Open sprint board") }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

class SwipeAction(val label: String, val icon: ImageVector, val action: () -> Unit)

/** A list row with GitHub-Mobile-style swipe actions that snap back after triggering. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    enabled: Boolean,
    startToEnd: SwipeAction? = null,
    endToStart: SwipeAction? = null,
    content: @Composable () -> Unit,
) {
    if (!enabled || (startToEnd == null && endToStart == null)) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = startToEnd != null,
        enableDismissFromEndToStart = endToStart != null,
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> startToEnd?.action?.invoke()
                SwipeToDismissBoxValue.EndToStart -> endToStart?.action?.invoke()
                else -> Unit
            }
            scope.launch { state.reset() }
        },
        backgroundContent = {
            val toEnd = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (toEnd) startToEnd else endToStart
            if (action != null) {
                Row(
                    Modifier.fillMaxSize().background(if (toEnd) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (toEnd) Arrangement.Start else Arrangement.End,
                ) {
                    Icon(action.icon, null)
                    Text("  ${action.label}", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
    ) {
        Surface { content() }
    }
}

@Composable
internal fun NewSprintDialog(sprintNumber: Int, onDismiss: () -> Unit, onCreate: (String, String, String) -> Unit) {
    val today = remember { LocalDate.now() }
    var name by remember { mutableStateOf("Sprint $sprintNumber") }
    var start by remember { mutableStateOf(today.toString()) }
    var end by remember { mutableStateOf(today.plusDays(13).toString()) }
    val valid = name.isNotBlank() && runCatching { LocalDate.parse(start) <= LocalDate.parse(end) }.getOrDefault(false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New sprint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(start, { start = it }, label = { Text("Start (YYYY-MM-DD)") }, singleLine = true)
                OutlinedTextField(end, { end = it }, label = { Text("End (YYYY-MM-DD)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { weeks ->
                        FilterChip(
                            selected = runCatching { LocalDate.parse(end) == LocalDate.parse(start).plusWeeks(weeks.toLong()).minusDays(1) }.getOrDefault(false),
                            onClick = { runCatching { end = LocalDate.parse(start).plusWeeks(weeks.toLong()).minusDays(1).toString() } },
                            label = { Text("${weeks}w") },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name, start, end) }, enabled = valid) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// endregion

// region Sprint (taskboard + insights)

private enum class SprintTab(val label: String) { Board("Board"), Stories("Stories"), Insights("Insights") }

/**
 * A sprint in three views, like a GitHub Project: a board of task columns, the stories with their
 * task progress, and insights (burndown).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SprintScreen(
    app: TaigaApplication,
    projectId: Long,
    milestoneId: Long,
    onBack: () -> Unit,
    onOpenItem: (ItemType, Long) -> Unit,
    onNewTask: () -> Unit,
) {
    WithProject(app, projectId) { project, _ ->
        val store = rememberStore("sprint-$milestoneId") { TaskboardStore(app.taiga.api(), project, milestoneId) }
        val state by store.collect()
        val snackbar = remember { SnackbarHostState() }
        var tab by rememberSaveable { mutableStateOf(SprintTab.Board) }
        var moving by remember { mutableStateOf<Task?>(null) }
        val collapsed = remember { mutableStateOf(setOf<Long>()) }
        ErrorSnackbar(state.error.takeIf { state.milestone != null }, snackbar, store::dismissError)

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(state.milestone?.name ?: "Sprint")
                                state.summary?.let {
                                    Text("${it.timing} · ${(it.progress * 100).toInt()}% done", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    )
                    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                        SprintTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) }) }
                    }
                }
            },
            floatingActionButton = {
                if (project.can("add_task") && tab != SprintTab.Insights) FloatingActionButton(onClick = onNewTask) { Icon(Icons.Filled.Add, "New task") }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when {
                    state.load == LoadState.Loading -> FullScreenLoading()
                    state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the sprint.", store::refresh)
                    else -> Column(Modifier.fillMaxSize()) {
                        if (tab != SprintTab.Insights) {
                            FilterBar(state.filter, state.filterOptions, app.taiga.accounts.active?.userId, "Filter tasks", store::setFilter)
                        }
                        PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh, Modifier.weight(1f)) {
                            when (tab) {
                                SprintTab.Board -> {
                                    val columns = state.columns.map { BoardColumnData(it.status, it.tasks) }
                                    val pager = rememberPagerState { columns.size }
                                    val stories = state.milestone?.userStories.orEmpty().associateBy { it.id }
                                    ColumnPager(
                                        columns, pager,
                                        card = { task ->
                                            BoardCard(
                                                task, project,
                                                onClick = { onOpenItem(ItemType.Task, task.id) },
                                                onLongClick = if (project.can("modify_task")) ({ moving = task }) else null,
                                                parentLabel = task.userStory?.let { stories[it] }?.let { "#${it.ref} ${it.subject}" },
                                            )
                                        },
                                        canAdd = project.can("add_task"), isAdding = state.isAdding, addLabel = "Add task",
                                        onAdd = { subject, status -> store.quickAdd(subject, status.id, null) },
                                    )
                                }
                                SprintTab.Stories -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                                    state.rows.forEach { row ->
                                        val key = row.story?.id ?: 0L
                                        val open = key !in collapsed.value
                                        item(key = "r$key") {
                                            StoryProgressHeader(row.story, row.closedTasks, row.totalTasks, open,
                                                onToggle = { collapsed.value = if (open) collapsed.value + key else collapsed.value - key },
                                                onOpen = { row.story?.let { onOpenItem(ItemType.UserStory, it.id) } })
                                        }
                                        if (open) {
                                            val tasks = state.statuses.flatMap { row.cells[it.id].orEmpty() }
                                            items(tasks, key = { "t${it.id}" }) { task ->
                                                WorkItemRow(task, project, onLongClick = if (project.can("modify_task")) ({ moving = task }) else null) {
                                                    onOpenItem(ItemType.Task, task.id)
                                                }
                                            }
                                            if (project.can("add_task")) {
                                                item(key = "qa$key") {
                                                    Box(Modifier.padding(horizontal = 8.dp)) {
                                                        QuickAdd("Add task", state.isAdding) { s ->
                                                            state.statuses.firstOrNull()?.let { store.quickAdd(s, it.id, row.story?.id) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (state.rows.isEmpty()) item { EmptyState("No stories in this sprint") }
                                }
                                SprintTab.Insights -> SprintInsights(state.summary, state.stats)
                            }
                        }
                    }
                }
            }
        }

        moving?.let { task ->
            MoveSheet("Move task #${task.ref}", state.statuses, task.status, onDismiss = { moving = null }) {
                store.move(task, it)
                moving = null
            }
        }
    }
}

@Composable
private fun StoryProgressHeader(story: UserStory?, closed: Int, total: Int, expanded: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    GroupHeader(
        title = story?.let { "#${it.ref} ${it.subject}" } ?: "Tasks without a story",
        colorHex = story?.statusExtraInfo?.color,
        count = "$closed/$total",
        expanded = expanded,
        onToggle = onToggle,
        subtitle = story?.let { s -> listOfNotNull(s.statusExtraInfo?.name, s.totalPoints?.let { "${formatPoints(it)} pts" }).joinToString(" · ") },
        trailing = {
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { closed.toFloat() / total },
                    modifier = Modifier.width(48.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).padding(end = 0.dp),
                    drawStopIndicator = {},
                )
                Spacer(Modifier.width(8.dp))
            }
            if (story != null) TextButton(onClick = onOpen) { Text("Open") }
        },
    )
}

@Composable
private fun SprintInsights(summary: SprintSummary?, stats: MilestoneStats?) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (summary != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InsightTile("${(summary.progress * 100).toInt()}%", "complete", Modifier.weight(1f))
                    InsightTile(summary.timing.ifEmpty { "–" }, "timing", Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InsightTile("${formatPoints(summary.closedPoints)} / ${formatPoints(summary.points)}", "points closed", Modifier.weight(1f))
                    InsightTile("${summary.closedStoryCount} / ${summary.storyCount}", "stories closed", Modifier.weight(1f))
                }
            }
        }
        if (stats != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InsightTile("${stats.completedTasks} / ${stats.totalTasks}", "tasks closed", Modifier.weight(1f))
                    InsightTile("${stats.iocaineDoses}", "iocaine doses", Modifier.weight(1f))
                }
            }
            item {
                ElevatedCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("Burndown", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            LegendSwatch(MaterialTheme.colorScheme.primary, "Remaining")
                            Spacer(Modifier.width(16.dp))
                            LegendSwatch(MaterialTheme.colorScheme.outline, "Ideal")
                        }
                        if (stats.days.size < 2 || stats.maxPoints <= 0.0) {
                            Text("Not enough data yet. Estimate the stories in this sprint to see a burndown.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            BurndownChart(stats, Modifier.fillMaxWidth().height(220.dp))
                            Row {
                                Text(shortDate(stats.days.first().day), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.weight(1f))
                                Text(shortDate(stats.days.last().day), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        } else {
            item { Text("The server didn't provide sprint statistics.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun InsightTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp)) {
            Text(
                value, fontWeight = FontWeight.SemiBold, maxLines = 2,
                style = if (value.length > 10) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            )
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegendSwatch(color: androidx.compose.ui.graphics.Color, label: String) {
    Box(Modifier.size(width = 14.dp, height = 3.dp).background(color))
    Text("  $label", style = MaterialTheme.typography.labelSmall)
}

/** Remaining points against the ideal line; the remaining line stops at today. */
@Composable
private fun BurndownChart(stats: MilestoneStats, modifier: Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val ideal = MaterialTheme.colorScheme.outline
    val grid = MaterialTheme.colorScheme.outlineVariant
    val today = remember { LocalDate.now().toString() }
    Canvas(modifier.padding(vertical = 8.dp)) {
        val max = stats.maxPoints
        val n = stats.days.size - 1
        fun x(i: Int) = size.width * i / n
        fun y(v: Double) = (size.height * (1 - v / max)).toFloat()
        for (g in 0..4) {
            val gy = size.height * g / 4
            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
        }
        stats.days.zipWithNext().forEachIndexed { i, (a, b) ->
            if (a.optimalPoints != null && b.optimalPoints != null) {
                drawLine(ideal, Offset(x(i), y(a.optimalPoints!!)), Offset(x(i + 1), y(b.optimalPoints!!)), strokeWidth = 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
            if (a.openPoints != null && b.openPoints != null && b.day <= today) {
                drawLine(primary, Offset(x(i), y(a.openPoints!!)), Offset(x(i + 1), y(b.openPoints!!)), strokeWidth = 6f, cap = StrokeCap.Round)
            }
        }
    }
}

// endregion

// region Issues

/**
 * Issues in the manner of GitHub Mobile: a chip per filter dimension, each opening its own
 * picker, over a list of issues with state icons and labels.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IssuesTab(app: TaigaApplication, project: Project, snackbar: SnackbarHostState, onOpenItem: (ItemType, Long) -> Unit) {
    val userId = app.taiga.accounts.active?.userId ?: 0
    val store = rememberStore("issues-${project.id}") { IssuesStore(app.taiga.api(), project, userId) }
    val state by store.collect()
    var picker by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    ErrorSnackbar(state.error.takeIf { state.load != LoadState.Failed }, snackbar, store::dismissError)

    val nearEnd by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 5 } ?: false } }
    LaunchedEffect(nearEnd) { if (nearEnd) store.loadMore() }
    val f = state.filters

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = f.text, onValueChange = store::setText,
            placeholder = { Text("Search issues") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(f.hideClosed, store::toggleHideClosed, { Text(if (f.hideClosed) "Open" else "Open & closed") })
            FilterChip(f.assignedToMe, store::toggleAssignedToMe, { Text("Assigned to me") })
            DimensionChip("Status", f.statusIds.size) { picker = "Status" }
            DimensionChip("Type", f.typeIds.size) { picker = "Type" }
            DimensionChip("Priority", f.priorityIds.size) { picker = "Priority" }
            DimensionChip("Severity", f.severityIds.size) { picker = "Severity" }
            FilterChip(false, { picker = "Sort" }, { Text("Sort: ${f.order.label}") }, leadingIcon = { Icon(Icons.Filled.FilterList, null, Modifier.size(16.dp)) })
            if (f.activeCount > 0) TextButton(onClick = store::resetFilters) { Text("Clear") }
        }
        state.total?.let {
            Text("$it issues", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            state.load == LoadState.Loading -> FullScreenLoading()
            state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load issues.", store::refresh)
            state.issues.isEmpty() -> EmptyState("No issues", "Nothing matches the current filters.")
            else -> PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(state.issues, key = { it.id }) { issue ->
                        IssueRow(issue, project) { onOpenItem(ItemType.Issue, issue.id) }
                        HorizontalDivider(Modifier.padding(start = 44.dp))
                    }
                    if (state.loadingMore) {
                        item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) } }
                    }
                }
            }
        }
    }

    picker?.let { which ->
        ModalBottomSheet(onDismissRequest = { picker = null }) {
            Text(which, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                if (which == "Sort") {
                    items(IssueOrder.entries) { order ->
                        ListItem(
                            headlineContent = { Text(order.label, fontWeight = if (order == f.order) FontWeight.Bold else null) },
                            modifier = Modifier.clickable { store.setOrder(order); picker = null },
                        )
                    }
                } else {
                    val (choices, selected, toggle) = when (which) {
                        "Status" -> Triple(project.issueStatuses.sortedBy { it.order }.map { Choice(it.id, it.name, it.order, it.color) }, f.statusIds, store::toggleStatus)
                        "Type" -> Triple(project.issueTypes.sortedBy { it.order }, f.typeIds, store::toggleType)
                        "Priority" -> Triple(project.priorities.sortedBy { it.order }, f.priorityIds, store::togglePriority)
                        else -> Triple(project.severities.sortedBy { it.order }, f.severityIds, store::toggleSeverity)
                    }
                    items(choices, key = { it.id }) { c ->
                        ListItem(
                            leadingContent = { Checkbox(c.id in selected, { toggle(c.id) }) },
                            headlineContent = { Row(verticalAlignment = Alignment.CenterVertically) { ColorDot(c.color); Text("  ${c.name}") } },
                            modifier = Modifier.clickable { toggle(c.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DimensionChip(label: String, count: Int, onClick: () -> Unit) {
    FilterChip(
        selected = count > 0, onClick = onClick,
        label = { Text(if (count > 0) "$label ($count)" else label) },
        trailingIcon = { Icon(Icons.Filled.ExpandMore, null, Modifier.size(18.dp)) },
    )
}

/** GitHub Mobile's issue row: state icon, title, "#12 opened 3d ago by X", labels, comments. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun IssueRow(issue: app.taigaclient.model.Issue, project: Project, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Box(Modifier.padding(top = 2.dp, end = 12.dp)) { StateIcon(issue, 18.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(issue.subject, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "#${issue.ref} · ${issue.statusExtraInfo?.name ?: ""} · ${app.taigaclient.android.ui.relativeTime(issue.modifiedDate)}" +
                    (issue.ownerExtraInfo?.let { " · by ${it.displayName}" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                issueLabels(issue, project).forEach { (name, color) -> LabelChip(name, color) }
                issue.tags.forEach { LabelChip(it.name, project.tagColor(it)) }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            issue.assignedToExtraInfo?.let { Avatar(it.displayName, it.photo, 24.dp) }
            if (issue.totalComments > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(" ${issue.totalComments}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

internal val IssueOrder.label get() = when (this) {
    IssueOrder.Newest -> "Newest"; IssueOrder.RecentlyModified -> "Recently updated"; IssueOrder.Priority -> "Priority"
    IssueOrder.Severity -> "Severity"; IssueOrder.Status -> "Status"; IssueOrder.Subject -> "Title"
}

@Composable
internal fun SheetHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

// endregion
