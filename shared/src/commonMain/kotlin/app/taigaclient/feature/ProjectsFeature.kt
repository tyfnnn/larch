package app.taigaclient.feature

import app.taigaclient.api.TaigaApi
import app.taigaclient.model.Project
import app.taigaclient.model.ProjectSummary

data class ProjectsState(
    val projects: List<ProjectSummary> = emptyList(),
    val query: String = "",
    val load: LoadState = LoadState.Idle,
    val error: String? = null,
) {
    val visible: List<ProjectSummary>
        get() = if (query.isBlank()) projects
        else projects.filter { it.name.contains(query.trim(), ignoreCase = true) || it.slug.contains(query.trim(), ignoreCase = true) }
}

/** The signed-in user's projects (`GET /projects?member=me`), in their Taiga sidebar order. */
class ProjectsStore(private val api: TaigaApi, private val userId: Long) : Store<ProjectsState>(ProjectsState()) {
    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.projects.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            val projects = api.myProjects(userId)
            update { it.copy(projects = projects, load = LoadState.Loaded) }
        }
    }

    fun setQuery(value: String) = update { it.copy(query = value) }
    fun dismissError() = update { it.copy(error = null) }
}

/** The sections a project can show, following its activated modules and the user's permissions. */
enum class ProjectSection { Epics, Backlog, Kanban, Issues, Wiki }

data class ProjectState(
    val project: Project? = null,
    val load: LoadState = LoadState.Idle,
    val error: String? = null,
) {
    val sections: List<ProjectSection>
        get() {
            val p = project ?: return emptyList()
            return buildList {
                if (p.isBacklogActivated && p.can("view_us")) add(ProjectSection.Backlog)
                if (p.isKanbanActivated && p.can("view_us")) add(ProjectSection.Kanban)
                if (p.isIssuesActivated && p.can("view_issues")) add(ProjectSection.Issues)
                if (p.isEpicsActivated && p.can("view_epics")) add(ProjectSection.Epics)
                if (p.isWikiActivated && p.can("view_wiki_pages")) add(ProjectSection.Wiki)
            }
        }
}

/**
 * Loads one project's full detail — statuses, types, points, roles, members, custom attributes —
 * which every screen inside the project needs to render and edit items.
 */
class ProjectStore(private val api: TaigaApi, private val projectId: Long) : Store<ProjectState>(ProjectState()) {
    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.project == null) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            val project = api.project(projectId)
            update { it.copy(project = project, load = LoadState.Loaded) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }
}
