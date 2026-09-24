package app.taigaclient.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.taigaclient.android.screens.ItemDetailScreen
import app.taigaclient.android.screens.ProjectScreen
import app.taigaclient.android.screens.SprintScreen
import app.taigaclient.android.ui.TaigaTheme
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.TaigaJson
import app.taigaclient.feature.TaigaApp
import app.taigaclient.model.ItemType
import app.taigaclient.session.Account
import app.taigaclient.session.SecureStore
import kotlinx.serialization.builtins.ListSerializer

/**
 * Debug-only: browse a public Taiga Cloud project anonymously.
 * `adb shell am start -n app.larch/app.taigaclient.android.DemoActivity --el project 123 --es tab kanban`
 */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as TaigaApplication
        val anonymous = Account(TaigaInstance.Cloud, userId = 0, username = "anonymous", displayName = "Anonymous", authToken = "")
        val store = object : SecureStore {
            val map = mutableMapOf(
                "taiga.accounts.v1" to TaigaJson.encodeToString(ListSerializer(Account.serializer()), listOf(anonymous)),
                "taiga.activeAccount.v1" to anonymous.id,
            )
            override fun read(key: String) = map[key]
            override fun write(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        }
        app.taiga = TaigaApp(store)
        val projectId = intent.getLongExtra("project", 0)
        val sprint = intent.getLongExtra("sprint", 0)
        setContent {
            TaigaTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = if (sprint != 0L) SprintRoute(projectId, sprint) else ProjectRoute(projectId)) {
                    composable<ProjectRoute> {
                        ProjectScreen(
                            app, projectId, onBack = ::finish,
                            onOpenItem = { t, id -> nav.navigate(ItemRoute(projectId, t.name, id)) },
                            onOpenSprint = { nav.navigate(SprintRoute(projectId, it)) },
                            onNewItem = { _, _, _ -> }, onOpenWiki = {}, onSearch = {},
                        )
                    }
                    composable<SprintRoute> { e ->
                        val r = e.toRoute<SprintRoute>()
                        SprintScreen(app, r.projectId, r.milestoneId, onBack = { nav.popBackStack() },
                            onOpenItem = { t, id -> nav.navigate(ItemRoute(projectId, t.name, id)) }, onNewTask = {})
                    }
                    composable<ItemRoute> { e ->
                        val r = e.toRoute<ItemRoute>()
                        ItemDetailScreen(app, r.projectId, ItemType.valueOf(r.type), r.itemId, onBack = { nav.popBackStack() },
                            onOpenItem = { t, id -> nav.navigate(ItemRoute(projectId, t.name, id)) }, onNewTask = { _, _ -> })
                    }
                }
            }
        }
    }
}
