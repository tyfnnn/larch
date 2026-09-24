package app.taigaclient.android

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.taigaclient.android.screens.ItemDetailScreen
import app.taigaclient.android.screens.LoginScreen
import app.taigaclient.android.screens.NewItemScreen
import app.taigaclient.android.screens.ProjectScreen
import app.taigaclient.android.screens.ProjectsScreen
import app.taigaclient.android.screens.SearchScreen
import app.taigaclient.android.screens.SprintScreen
import app.taigaclient.android.screens.WikiPageScreen
import app.taigaclient.android.ui.collect
import app.taigaclient.feature.SessionStore
import app.taigaclient.model.ItemType
import kotlinx.serialization.Serializable

// Type-safe navigation routes.
@Serializable object ProjectsRoute
@Serializable object AddAccountRoute
@Serializable data class ProjectRoute(val projectId: Long)
@Serializable data class ItemRoute(val projectId: Long, val type: String, val itemId: Long)
@Serializable data class SprintRoute(val projectId: Long, val milestoneId: Long)
@Serializable data class NewItemRoute(
    val projectId: Long,
    val type: String,
    val milestoneId: Long? = null,
    val userStoryId: Long? = null,
    val statusId: Long? = null,
)
@Serializable data class WikiRoute(val projectId: Long, val slug: String)
@Serializable data class SearchRoute(val projectId: Long)

@Composable
fun AppRoot(app: TaigaApplication) {
    val session = remember { app.taiga.sessionStore() }
    DisposableEffect(Unit) { onDispose { session.close() } }
    val state by session.collect()

    state.expiredAccount?.let { expired ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Session expired") },
            text = { Text("Your session for ${expired.username} on ${expired.instance.displayHost} has expired. Please sign in again.") },
            confirmButton = { TextButton(onClick = session::acknowledgeExpired) { Text("Sign in") } },
        )
    }

    val active = state.active
    if (active == null) {
        LoginScreen(app.taiga, onSignedIn = {}, onCancel = null)
        return
    }

    // A fresh navigation graph per account: switching accounts must not leave screens of the
    // previous server on the back stack.
    key(active.id) {
        val nav = rememberNavController()
        NavHost(nav, startDestination = ProjectsRoute) {
            composable<ProjectsRoute> {
                ProjectsScreen(
                    app = app,
                    session = session,
                    onOpenProject = { nav.navigate(ProjectRoute(it)) },
                    onAddAccount = { nav.navigate(AddAccountRoute) },
                )
            }
            composable<AddAccountRoute> {
                LoginScreen(app.taiga, onSignedIn = { nav.popBackStack() }, onCancel = { nav.popBackStack() })
            }
            composable<ProjectRoute> { entry ->
                val route = entry.toRoute<ProjectRoute>()
                ProjectScreen(
                    app = app,
                    projectId = route.projectId,
                    onBack = { nav.popBackStack() },
                    onOpenItem = { type, id -> nav.navigate(ItemRoute(route.projectId, type.name, id)) },
                    onOpenSprint = { nav.navigate(SprintRoute(route.projectId, it)) },
                    onNewItem = { type, milestone, status -> nav.navigate(NewItemRoute(route.projectId, type.name, milestoneId = milestone, statusId = status)) },
                    onOpenWiki = { nav.navigate(WikiRoute(route.projectId, it)) },
                    onSearch = { nav.navigate(SearchRoute(route.projectId)) },
                )
            }
            composable<ItemRoute> { entry ->
                val route = entry.toRoute<ItemRoute>()
                ItemDetailScreen(
                    app = app,
                    projectId = route.projectId,
                    type = ItemType.valueOf(route.type),
                    itemId = route.itemId,
                    onBack = { nav.popBackStack() },
                    onOpenItem = { type, id -> nav.navigate(ItemRoute(route.projectId, type.name, id)) },
                    onNewTask = { storyId, milestoneId ->
                        nav.navigate(NewItemRoute(route.projectId, ItemType.Task.name, milestoneId = milestoneId, userStoryId = storyId))
                    },
                )
            }
            composable<SprintRoute> { entry ->
                val route = entry.toRoute<SprintRoute>()
                SprintScreen(
                    app = app,
                    projectId = route.projectId,
                    milestoneId = route.milestoneId,
                    onBack = { nav.popBackStack() },
                    onOpenItem = { type, id -> nav.navigate(ItemRoute(route.projectId, type.name, id)) },
                    onNewTask = { nav.navigate(NewItemRoute(route.projectId, ItemType.Task.name, milestoneId = route.milestoneId)) },
                )
            }
            composable<NewItemRoute> { entry ->
                val route = entry.toRoute<NewItemRoute>()
                NewItemScreen(
                    app = app,
                    route = route,
                    onDone = { type, id ->
                        nav.popBackStack()
                        if (id != null) nav.navigate(ItemRoute(route.projectId, type.name, id))
                    },
                )
            }
            composable<WikiRoute> { entry ->
                val route = entry.toRoute<WikiRoute>()
                WikiPageScreen(app, route.projectId, route.slug, onBack = { nav.popBackStack() })
            }
            composable<SearchRoute> { entry ->
                val route = entry.toRoute<SearchRoute>()
                SearchScreen(
                    app, route.projectId,
                    onBack = { nav.popBackStack() },
                    onOpenItem = { type, id -> nav.navigate(ItemRoute(route.projectId, type.name, id)) },
                    onOpenWiki = { nav.navigate(WikiRoute(route.projectId, it)) },
                )
            }
        }
    }
}
