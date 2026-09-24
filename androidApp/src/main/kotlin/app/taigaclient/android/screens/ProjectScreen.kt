package app.taigaclient.android.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewKanban
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.ColorDot
import app.taigaclient.android.ui.EmptyState
import app.taigaclient.android.ui.ErrorSnackbar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.RefText
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.android.ui.shortDate
import app.taigaclient.android.ui.taigaColor
import app.taigaclient.feature.BacklogStore
import app.taigaclient.feature.EpicsStore
import app.taigaclient.feature.IssueFilters
import app.taigaclient.feature.IssueOrder
import app.taigaclient.feature.IssuesStore
import app.taigaclient.feature.KanbanStore
import app.taigaclient.feature.LoadState
import app.taigaclient.feature.ProjectSection
import app.taigaclient.feature.ProjectState
import app.taigaclient.feature.WikiStore
import app.taigaclient.model.Choice
import app.taigaclient.model.ItemType
import app.taigaclient.model.Milestone
import app.taigaclient.model.Project
import app.taigaclient.model.UserStory
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(
    app: TaigaApplication,
    projectId: Long,
    onBack: () -> Unit,
    onOpenItem: (ItemType, Long) -> Unit,
    onOpenSprint: (Long) -> Unit,
    onNewItem: (ItemType, Long?, Long?) -> Unit,
    onOpenWiki: (String) -> Unit,
    onSearch: () -> Unit,
) {
    WithProject(app, projectId) { project, projectStore ->
        val projectState by projectStore.collect()
        val sections = projectState.sections.ifEmpty {
            // While the cached copy is shown, derive sections from it.
            ProjectState(project = project).sections
        }
        var selected by rememberSaveable { mutableStateOf(sections.firstOrNull()) }
        val section = selected?.takeIf { it in sections } ?: sections.firstOrNull()
        val snackbar = remember { SnackbarHostState() }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = { IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Search") } },
                )
            },
            bottomBar = {
                if (sections.size > 1) {
                    NavigationBar {
                        sections.forEach { s ->
                            NavigationBarItem(
                                selected = s == section,
                                onClick = { selected = s },
                                icon = { Icon(s.icon, null) },
                                label = { Text(s.label) },
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                val canAdd = when (section) {
                    ProjectSection.Backlog, ProjectSection.Kanban -> project.can("add_us")
                    ProjectSection.Issues -> project.can("add_issue")
                    ProjectSection.Epics -> project.can("add_epic")
                    else -> false
                }
                if (canAdd) {
                    FloatingActionButton(onClick = {
                        when (section) {
                            ProjectSection.Issues -> onNewItem(ItemType.Issue, null, null)
                            ProjectSection.Epics -> onNewItem(ItemType.Epic, null, null)
                            else -> onNewItem(ItemType.UserStory, null, null)
                        }
                    }) { Icon(Icons.Filled.Add, "New") }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (section) {
                    ProjectSection.Backlog -> BacklogTab(app, project, snackbar, onOpenItem, onOpenSprint)
                    ProjectSection.Kanban -> KanbanTab(app, project, snackbar, onOpenItem)
                    ProjectSection.Issues -> IssuesTab(app, project, snackbar, onOpenItem)
                    ProjectSection.Epics -> EpicsTab(app, project, onOpenItem)
                    ProjectSection.Wiki -> WikiTab(app, project, onOpenWiki)
                    null -> EmptyState("Nothing to show", "This project has no modules enabled that you can access.")
                }
            }
        }
    }
}

private val ProjectSection.label get() = when (this) {
    ProjectSection.Backlog -> "Backlog"; ProjectSection.Kanban -> "Kanban"; ProjectSection.Issues -> "Issues"
    ProjectSection.Epics -> "Epics"; ProjectSection.Wiki -> "Wiki"
}

private val ProjectSection.icon: ImageVector get() = when (this) {
    ProjectSection.Backlog -> Icons.AutoMirrored.Filled.ViewList; ProjectSection.Kanban -> Icons.Filled.ViewKanban
    ProjectSection.Issues -> Icons.Filled.BugReport; ProjectSection.Epics -> Icons.Filled.Workspaces
    ProjectSection.Wiki -> Icons.AutoMirrored.Filled.MenuBook
}


// region Epics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpicsTab(app: TaigaApplication, project: Project, onOpenItem: (ItemType, Long) -> Unit) {
    val store = rememberStore("epics-${project.id}") { EpicsStore(app.taiga.api(), project) }
    val state by store.collect()
    when {
        state.load == LoadState.Loading -> FullScreenLoading()
        state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load epics.", store::refresh)
        else -> PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        FilterChip(state.hideClosed, { store.setHideClosed(!state.hideClosed) }, { Text("Open only") })
                    }
                }
                if (state.visible.isEmpty()) item { EmptyState("No epics") }
                items(state.visible, key = { it.id }) { epic ->
                    Row(Modifier.fillMaxWidth().clickable { onOpenItem(ItemType.Epic, epic.id) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Box(Modifier.width(4.dp).height(44.dp).clip(RoundedCornerShape(2.dp)).background(taigaColor(epic.color) ?: MaterialTheme.colorScheme.outline))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RefText(epic.ref)
                                Text(" ${epic.subject}", style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            val counts = epic.userStoriesCounts
                            if (counts != null && counts.total > 0) {
                                LinearProgressIndicator(progress = { counts.fraction.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                                Text("${counts.total} stories", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 32.dp))
                }
            }
        }
    }
}

// endregion

// region Wiki

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WikiTab(app: TaigaApplication, project: Project, onOpenWiki: (String) -> Unit) {
    val store = rememberStore("wiki-${project.id}") { WikiStore(app.taiga.api(), project) }
    val state by store.collect()
    when {
        state.load == LoadState.Loading -> FullScreenLoading()
        state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the wiki.", store::refresh)
        else -> PullToRefreshBox(state.load == LoadState.Refreshing, store::refresh) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (state.links.isEmpty() && state.pages.isEmpty()) {
                    item {
                        Column {
                            EmptyState("The wiki is empty")
                            if (project.can("add_wiki_page")) TextButton(onClick = { onOpenWiki("home") }, Modifier.padding(16.dp)) { Text("Create home page") }
                        }
                    }
                }
                if (state.links.isNotEmpty()) item { SheetHeader("Bookmarks") }
                items(state.links, key = { "l${it.id}" }) { link ->
                    ListItem(
                        leadingContent = { Icon(Icons.AutoMirrored.Outlined.Article, null) },
                        headlineContent = { Text(link.title) },
                        modifier = Modifier.clickable { onOpenWiki(link.href) },
                    )
                }
                if (state.unlinkedPages.isNotEmpty()) item { SheetHeader(if (state.links.isEmpty()) "Pages" else "Other pages") }
                items(state.unlinkedPages, key = { "p${it.id}" }) { page ->
                    ListItem(
                        leadingContent = { Icon(Icons.AutoMirrored.Outlined.Article, null) },
                        headlineContent = { Text(page.slug.replace('-', ' ').replaceFirstChar { it.uppercase() }) },
                        modifier = Modifier.clickable { onOpenWiki(page.slug) },
                    )
                }
            }
        }
    }
}

// endregion
