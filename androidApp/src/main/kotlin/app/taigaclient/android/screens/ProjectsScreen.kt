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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.Avatar
import app.taigaclient.android.ui.EmptyState
import app.taigaclient.android.ui.ErrorSnackbar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.feature.LoadState
import app.taigaclient.feature.ProjectsStore
import app.taigaclient.feature.SessionStore
import app.taigaclient.model.ProjectSummary
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    app: TaigaApplication,
    session: SessionStore,
    onOpenProject: (Long) -> Unit,
    onAddAccount: () -> Unit,
) {
    val sessionState by session.collect()
    val account = sessionState.active ?: return
    val store = rememberStore("projects-${account.id}") { ProjectsStore(app.taiga.api(), account.userId) }
    val state by store.collect()
    val snackbar = remember { SnackbarHostState() }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var accountMenu by remember { mutableStateOf(false) }

    ErrorSnackbar(state.error.takeIf { state.projects.isNotEmpty() }, snackbar, store::dismissError)

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("Projects")
                        Text(
                            "${account.username} · ${account.instance.displayHost}",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { accountMenu = true }) { Avatar(account.displayName, account.photo, 32.dp) }
                        DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                            sessionState.accounts.forEach { other ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(other.displayName)
                                            Text("${other.username} · ${other.instance.displayHost}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    },
                                    leadingIcon = { Avatar(other.displayName, other.photo, 28.dp) },
                                    trailingIcon = { if (other.id == account.id) Icon(Icons.Filled.Check, "Active") },
                                    onClick = {
                                        accountMenu = false
                                        session.switchTo(other.id)
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Add account") },
                                leadingIcon = { Icon(Icons.Filled.Add, null) },
                                onClick = { accountMenu = false; onAddAccount() },
                            )
                            DropdownMenuItem(
                                text = { Text("Sign out ${account.username}") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                                onClick = { accountMenu = false; session.signOut(account.id) },
                            )
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        when {
            state.load == LoadState.Loading -> Box(Modifier.padding(padding)) { FullScreenLoading() }
            state.load == LoadState.Failed && state.projects.isEmpty() ->
                Box(Modifier.padding(padding)) { FullScreenError(state.error ?: "Couldn't load projects.", store::refresh) }
            else -> PullToRefreshBox(
                isRefreshing = state.load == LoadState.Refreshing,
                onRefresh = store::refresh,
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.projects.size > 6) {
                        item {
                            OutlinedTextField(
                                value = state.query, onValueChange = store::setQuery,
                                leadingIcon = { Icon(Icons.Filled.Search, null) },
                                placeholder = { Text("Filter projects") },
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (state.visible.isEmpty() && state.load == LoadState.Loaded) {
                        item {
                            EmptyState(
                                if (state.query.isBlank()) "No projects yet" else "No matching projects",
                                if (state.query.isBlank()) "Projects you're a member of on ${account.instance.displayHost} show up here." else null,
                            )
                        }
                    }
                    items(state.visible, key = { it.id }) { project ->
                        ProjectCard(project) { onOpenProject(project.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(project: ProjectSummary, onClick: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            if (project.logoSmallUrl != null) {
                AsyncImage(project.logoSmallUrl, null, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
            } else {
                Avatar(project.name, null, 44.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (project.isPrivate) Icon(Icons.Filled.Lock, "Private", Modifier.padding(start = 6.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (project.description.isNotBlank()) {
                    Text(
                        project.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                val modules = buildList {
                    if (project.isBacklogActivated) add("Scrum")
                    if (project.isKanbanActivated) add("Kanban")
                    if (project.isIssuesActivated) add("Issues")
                    if (project.isEpicsActivated) add("Epics")
                    if (project.isWikiActivated) add("Wiki")
                }
                Text(
                    modules.joinToString(" · ") + " · ${project.members.size} members",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (project.blockedCode != null) {
                    Text("Blocked", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
