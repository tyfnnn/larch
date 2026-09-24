package app.taigaclient.android.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.taigaclient.android.NewItemRoute
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.ColorDot
import app.taigaclient.android.ui.EmptyState
import app.taigaclient.android.ui.ErrorSnackbar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.RefText
import app.taigaclient.android.ui.StatusPill
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.android.ui.relativeTime
import app.taigaclient.android.ui.shortDate
import app.taigaclient.feature.ItemEditorStore
import app.taigaclient.feature.LoadState
import app.taigaclient.feature.SearchStore
import app.taigaclient.feature.TaskboardStore
import app.taigaclient.feature.WikiPageStore
import app.taigaclient.model.ItemType
import app.taigaclient.model.SearchHit
import app.taigaclient.model.Task

// region New item

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewItemScreen(app: TaigaApplication, route: NewItemRoute, onDone: (ItemType, Long?) -> Unit) {
    val type = ItemType.valueOf(route.type)
    WithProject(app, route.projectId) { project, _ ->
        val store = rememberStore("new-${route.hashCode()}") {
            ItemEditorStore(app.taiga.api(), project, type, route.milestoneId, route.userStoryId, route.statusId)
        }
        val state by store.collect()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(state.createdId) { state.createdId?.let { onDone(type, it) } }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("New ${type.label.lowercase()}") },
                    navigationIcon = { IconButton(onClick = { onDone(type, null) }) { Icon(Icons.Filled.Close, "Cancel") } },
                    actions = {
                        TextButton(onClick = store::save, enabled = state.canSave) {
                            if (state.isSaving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Create")
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val d = state.draft
                OutlinedTextField(
                    d.subject, { v -> store.edit { it.copy(subject = v) } }, label = { Text("Subject") },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                OutlinedTextField(
                    d.description, { v -> store.edit { it.copy(description = v) } }, label = { Text("Description") },
                    minLines = 5, modifier = Modifier.fillMaxWidth(), supportingText = { Text("Markdown is supported") },
                )
                Dropdown("Status", store.statuses.map { Triple(it.id, it.name, it.color) }, d.statusId) { id -> store.edit { it.copy(statusId = id) } }
                Dropdown(
                    "Assigned to",
                    listOf(Triple<Long?, String, String?>(null, "Unassigned", null)) + project.members.filter { it.isActive }.sortedBy { it.displayName.lowercase() }.map { Triple(it.id, it.displayName, null) },
                    d.assigneeId,
                ) { id -> store.edit { it.copy(assigneeId = id) } }
                if (type == ItemType.Issue) {
                    Dropdown("Type", store.issueTypes.map { Triple(it.id, it.name, it.color) }, d.typeId) { id -> store.edit { it.copy(typeId = id) } }
                    Dropdown("Priority", store.priorities.map { Triple(it.id, it.name, it.color) }, d.priorityId) { id -> store.edit { it.copy(priorityId = id) } }
                    Dropdown("Severity", store.severities.map { Triple(it.id, it.name, it.color) }, d.severityId) { id -> store.edit { it.copy(severityId = id) } }
                }
                if (type == ItemType.UserStory || type == ItemType.Issue) {
                    Dropdown(
                        "Sprint",
                        listOf(Triple<Long?, String, String?>(null, "None (backlog)", null)) + project.milestones.filterNot { it.closed }.map { Triple(it.id, it.name, null) },
                        d.milestoneId,
                    ) { id -> store.edit { it.copy(milestoneId = id) } }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dropdown(label: String, options: List<Triple<Long?, String, String?>>, selected: Long?, onSelect: (Long?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }
    ExposedDropdownMenuBox(expanded, { expanded = it }) {
        OutlinedTextField(
            value = current?.second ?: "–", onValueChange = {}, readOnly = true, label = { Text(label) },
            leadingIcon = current?.third?.let { { ColorDot(it, 12.dp) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded, { expanded = false }) {
            options.forEach { (id, name, color) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = color?.let { { ColorDot(it, 12.dp) } },
                    onClick = { onSelect(id); expanded = false },
                )
            }
        }
    }
}

// endregion

// region Wiki page

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WikiPageScreen(app: TaigaApplication, projectId: Long, slug: String, onBack: () -> Unit) {
    WithProject(app, projectId) { project, _ ->
        val store = rememberStore("wiki-$projectId-$slug") { WikiPageStore(app.taiga.api(), project, slug) }
        val state by store.collect()
        val snackbar = remember { SnackbarHostState() }
        ErrorSnackbar(state.error.takeIf { state.load != LoadState.Failed }, snackbar, store::dismissError)
        val title = slug.replace('-', ' ').replaceFirstChar { it.uppercase() }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (state.isEditing) IconButton(onClick = store::cancelEditing) { Icon(Icons.Filled.Close, "Cancel") }
                        else IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    },
                    actions = {
                        when {
                            state.isEditing -> TextButton(onClick = store::save, enabled = !state.isSaving) { Text("Save") }
                            store.canEdit && state.load == LoadState.Loaded -> IconButton(onClick = store::startEditing) { Icon(Icons.Filled.Edit, "Edit") }
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when {
                    state.load == LoadState.Loading -> FullScreenLoading()
                    state.load == LoadState.Failed -> FullScreenError(state.error ?: "Couldn't load the page.", store::refresh)
                    state.isEditing -> TextField(
                        value = state.draft.orEmpty(), onValueChange = store::setDraft,
                        modifier = Modifier.fillMaxSize().imePadding(), placeholder = { Text("Write in Markdown…") },
                    )
                    state.isNew -> EmptyState("This page doesn't exist yet", if (store.canEdit) "Tap the pencil to write it." else null)
                    else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                        RichText(state.page?.html, state.page?.content.orEmpty())
                        state.page?.modifiedDate?.let {
                            Text(
                                "Last edited ${relativeTime(it)}",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

// endregion

// region Search

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    app: TaigaApplication,
    projectId: Long,
    onBack: () -> Unit,
    onOpenItem: (ItemType, Long) -> Unit,
    onOpenWiki: (String) -> Unit,
) {
    WithProject(app, projectId) { project, _ ->
        val store = rememberStore("search-$projectId") { SearchStore(app.taiga.api(), project) }
        val state by store.collect()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        TextField(
                            value = state.text, onValueChange = store::setText, placeholder = { Text("Search ${project.name}") },
                            singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                        )
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                )
            },
        ) { padding ->
            val results = state.results
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                if (state.isSearching) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (results != null && results.count == 0 && !state.isSearching) item { EmptyState("No results", "Nothing matches \"${state.text}\".") }
                if (results != null) {
                    fun group(title: String, hits: List<SearchHit>, type: ItemType) {
                        if (hits.isEmpty()) return
                        item(key = title) {
                            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
                        }
                        items(hits, key = { "$title${it.id}" }) { hit ->
                            ListItem(
                                headlineContent = { Row(verticalAlignment = Alignment.CenterVertically) { RefText(hit.ref); Text("  ${hit.subject}") } },
                                trailingContent = hit.statusExtraInfo?.let { { StatusPill(it.name, it.color) } },
                                modifier = Modifier.clickable { onOpenItem(type, hit.id) },
                            )
                        }
                    }
                    group("Epics", results.epics, ItemType.Epic)
                    group("User stories", results.userstories, ItemType.UserStory)
                    group("Tasks", results.tasks, ItemType.Task)
                    group("Issues", results.issues, ItemType.Issue)
                    if (results.wikipages.isNotEmpty()) {
                        item { Text("Wiki", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) }
                        items(results.wikipages, key = { "w${it.id}" }) { hit ->
                            ListItem(headlineContent = { Text(hit.slug) }, modifier = Modifier.clickable { onOpenWiki(hit.slug) })
                        }
                    }
                }
            }
        }
    }
}

// endregion
