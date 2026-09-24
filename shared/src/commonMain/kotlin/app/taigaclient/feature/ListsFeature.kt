package app.taigaclient.feature

import app.taigaclient.api.TaigaApi
import app.taigaclient.model.Epic
import app.taigaclient.model.Issue
import app.taigaclient.model.Project
import app.taigaclient.model.SearchResults
import app.taigaclient.model.UserStory
import app.taigaclient.model.WikiLink
import app.taigaclient.model.WikiPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

// region Issues

/** Sort orders offered for issues; values are Taiga `order_by` fields. */
enum class IssueOrder(val wire: String) {
    Newest("-created_date"), RecentlyModified("-modified_date"), Priority("-priority"),
    Severity("-severity"), Status("status"), Subject("subject"),
}

data class IssueFilters(
    val text: String = "",
    val hideClosed: Boolean = true,
    val assignedToMe: Boolean = false,
    val typeIds: Set<Long> = emptySet(),
    val priorityIds: Set<Long> = emptySet(),
    val severityIds: Set<Long> = emptySet(),
    val statusIds: Set<Long> = emptySet(),
    val order: IssueOrder = IssueOrder.RecentlyModified,
) {
    val activeCount: Int
        get() = listOf(assignedToMe, typeIds.isNotEmpty(), priorityIds.isNotEmpty(), severityIds.isNotEmpty(), statusIds.isNotEmpty()).count { it }

    /** Query parameters as the Issues viewset's filter backends read them (comma-separated ids). */
    fun params(myUserId: Long): Map<String, Any?> = buildMap {
        if (text.isNotBlank()) put("q", text.trim())
        if (hideClosed && statusIds.isEmpty()) put("status__is_closed", "false")
        if (assignedToMe) put("assigned_to", myUserId)
        if (typeIds.isNotEmpty()) put("type", typeIds.joinToString(","))
        if (priorityIds.isNotEmpty()) put("priority", priorityIds.joinToString(","))
        if (severityIds.isNotEmpty()) put("severity", severityIds.joinToString(","))
        if (statusIds.isNotEmpty()) put("status", statusIds.joinToString(","))
        put("order_by", order.wire)
    }
}

data class IssuesState(
    val issues: List<Issue> = emptyList(),
    val filters: IssueFilters = IssueFilters(),
    val total: Int? = null,
    val hasMore: Boolean = false,
    val load: LoadState = LoadState.Idle,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

class IssuesStore(
    private val api: TaigaApi,
    private val project: Project,
    private val myUserId: Long,
) : Store<IssuesState>(IssuesState()) {
    private var page = 1
    private var searchJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        searchJob?.cancel()
        update { it.copy(load = if (it.issues.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        searchJob = launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            val p = api.issuesPage(project.id, 1, PAGE_SIZE, current.filters.params(myUserId))
            page = 1
            update { it.copy(issues = p.items, total = p.total, hasMore = p.hasNext, load = LoadState.Loaded) }
        }
    }

    fun loadMore() {
        if (!current.hasMore || current.loadingMore) return
        update { it.copy(loadingMore = true) }
        launch(onError = { msg -> update { it.copy(loadingMore = false, error = msg) } }) {
            val next = api.issuesPage(project.id, page + 1, PAGE_SIZE, current.filters.params(myUserId))
            page = next.page
            update { s ->
                val known = s.issues.map { it.id }.toSet()
                s.copy(issues = s.issues + next.items.filterNot { it.id in known }, hasMore = next.hasNext, loadingMore = false)
            }
        }
    }

    /** Text search is debounced; every other filter applies immediately. */
    fun setText(text: String) {
        update { it.copy(filters = it.filters.copy(text = text)) }
        searchJob?.cancel()
        searchJob = launch(onError = { msg -> update { it.copy(error = msg) } }) {
            delay(350)
            val p = api.issuesPage(project.id, 1, PAGE_SIZE, current.filters.params(myUserId))
            page = 1
            update { it.copy(issues = p.items, total = p.total, hasMore = p.hasNext, load = LoadState.Loaded) }
        }
    }

    fun setFilters(filters: IssueFilters) {
        update { it.copy(filters = filters) }
        refresh()
    }

    // Single-field filter changes, for Swift (no named-argument `copy` there).
    fun toggleHideClosed() = setFilters(current.filters.let { it.copy(hideClosed = !it.hideClosed) })
    fun toggleAssignedToMe() = setFilters(current.filters.let { it.copy(assignedToMe = !it.assignedToMe) })
    fun setOrder(order: IssueOrder) = setFilters(current.filters.copy(order = order))
    fun toggleType(id: Long) = setFilters(current.filters.let { it.copy(typeIds = it.typeIds.toggle(id)) })
    fun togglePriority(id: Long) = setFilters(current.filters.let { it.copy(priorityIds = it.priorityIds.toggle(id)) })
    fun toggleSeverity(id: Long) = setFilters(current.filters.let { it.copy(severityIds = it.severityIds.toggle(id)) })
    fun toggleStatus(id: Long) = setFilters(current.filters.let { it.copy(statusIds = it.statusIds.toggle(id)) })
    fun resetFilters() = setFilters(IssueFilters(text = current.filters.text))

    private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

    fun dismissError() = update { it.copy(error = null) }

    private companion object {
        const val PAGE_SIZE = 50
    }
}

// endregion

// region Epics

data class EpicsState(
    val epics: List<Epic> = emptyList(),
    val hideClosed: Boolean = true,
    val load: LoadState = LoadState.Idle,
    val error: String? = null,
) {
    val visible: List<Epic> get() = if (hideClosed) epics.filterNot { it.isClosed } else epics
}

class EpicsStore(private val api: TaigaApi, private val project: Project) : Store<EpicsState>(EpicsState()) {
    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.epics.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            val epics = api.epics(project.id, mapOf("order_by" to "epics_order"))
            update { it.copy(epics = epics.sortedBy(Epic::epicsOrder), load = LoadState.Loaded) }
        }
    }

    fun setHideClosed(value: Boolean) = update { it.copy(hideClosed = value) }
    fun dismissError() = update { it.copy(error = null) }
}

// endregion

// region Search

data class SearchState(
    val text: String = "",
    val results: SearchResults? = null,
    val isSearching: Boolean = false,
    val error: String? = null,
)

/** Project-wide search (`GET /search`) across epics, stories, tasks, issues and wiki pages. */
class SearchStore(private val api: TaigaApi, private val project: Project) : Store<SearchState>(SearchState()) {
    private var job: Job? = null

    fun setText(text: String) {
        update { it.copy(text = text) }
        job?.cancel()
        if (text.isBlank()) {
            update { it.copy(results = null, isSearching = false) }
            return
        }
        update { it.copy(isSearching = true, error = null) }
        job = launch(onError = { msg -> update { it.copy(isSearching = false, error = msg) } }) {
            delay(300)
            val results = api.search(project.id, text.trim())
            update { it.copy(results = results, isSearching = false) }
        }
    }
}

// endregion

// region Wiki

data class WikiState(
    val links: List<WikiLink> = emptyList(),
    val pages: List<WikiPage> = emptyList(),
    val load: LoadState = LoadState.Idle,
    val error: String? = null,
) {
    /** Pages that are not in the sidebar links, so nothing is unreachable. */
    val unlinkedPages: List<WikiPage>
        get() {
            val linked = links.map { it.href }.toSet()
            return pages.filterNot { it.slug in linked }.sortedBy { it.slug }
        }
}

class WikiStore(private val api: TaigaApi, private val project: Project) : Store<WikiState>(WikiState()) {
    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.pages.isEmpty()) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            coroutineScope {
                val links = async { api.wikiLinks(project.id) }
                val pages = async { api.wikiPages(project.id) }
                val loadedLinks = links.await().sortedBy(WikiLink::order)
                val loadedPages = pages.await()
                update { it.copy(links = loadedLinks, pages = loadedPages, load = LoadState.Loaded) }
            }
        }
    }

    fun dismissError() = update { it.copy(error = null) }
}

data class WikiPageState(
    val slug: String,
    val page: WikiPage? = null,
    /** True when the page doesn't exist yet (a sidebar link to an unwritten page). */
    val isNew: Boolean = false,
    val draft: String? = null,
    val isSaving: Boolean = false,
    val load: LoadState = LoadState.Idle,
    val error: String? = null,
) {
    val isEditing: Boolean get() = draft != null
}

class WikiPageStore(
    private val api: TaigaApi,
    private val project: Project,
    slug: String,
) : Store<WikiPageState>(WikiPageState(slug = slug)) {
    val canEdit: Boolean get() = project.can("modify_wiki_page")

    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = LoadState.Loading, error = null) }
        launch(onError = { msg -> update { it.copy(load = LoadState.Failed, error = msg) } }) {
            try {
                val page = api.wikiPage(project.id, current.slug)
                update { it.copy(page = page, isNew = false, load = LoadState.Loaded) }
            } catch (e: app.taigaclient.api.ApiException) {
                if (e.status != 404) throw e
                update { it.copy(page = null, isNew = true, load = LoadState.Loaded) }
            }
        }
    }

    fun startEditing() = update { it.copy(draft = it.page?.content.orEmpty()) }
    fun setDraft(text: String) = update { it.copy(draft = text) }
    fun cancelEditing() = update { it.copy(draft = null) }

    fun save() {
        val s = current
        val draft = s.draft ?: return
        update { it.copy(isSaving = true, error = null) }
        launch(onError = { msg -> update { it.copy(isSaving = false, error = msg) } }) {
            val saved = s.page?.let { api.updateWikiPage(it.id, it.version, draft) }
                ?: api.createWikiPage(project.id, s.slug, draft)
            update { it.copy(page = saved, isNew = false, draft = null, isSaving = false) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }
}

// endregion

/** The stories of an epic (`GET /userstories?epic=`), shown on its detail screen. */
internal suspend fun TaigaApi.storiesOfEpic(projectId: Long, epicId: Long): List<UserStory> =
    userStories(projectId, mapOf("epic" to epicId, "order_by" to "epic_order"))
