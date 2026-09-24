package app.taigaclient.api

import app.taigaclient.model.Attachment
import app.taigaclient.model.AuthResponse
import app.taigaclient.model.CustomAttributesValues
import app.taigaclient.model.Epic
import app.taigaclient.model.HistoryEntry
import app.taigaclient.model.Issue
import app.taigaclient.model.ItemType
import app.taigaclient.model.Milestone
import app.taigaclient.model.MilestoneStats
import app.taigaclient.model.Project
import app.taigaclient.model.ProjectSummary
import app.taigaclient.model.SearchResults
import app.taigaclient.model.Task
import app.taigaclient.model.User
import app.taigaclient.model.UserStory
import app.taigaclient.model.WikiLink
import app.taigaclient.model.WikiPage
import app.taigaclient.model.WorkItem
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Typed access to the Taiga REST API (`/api/v1`). Paths, parameters and payloads follow
 * taiga-back's viewsets; see https://docs.taiga.io/api.html.
 */
class TaigaApi(val http: TaigaHttp) {

    val instance: TaigaInstance get() = http.instance

    // region Auth (no credentials needed)

    companion object {
        /**
         * `POST /auth` with the server's password login type ([TaigaInstance.loginType]:
         * `normal`, or `ldap` with an LDAP plugin). `username` also accepts the e-mail address.
         */
        suspend fun login(client: HttpClient, instance: TaigaInstance, username: String, password: String): AuthResponse =
            loginWith(client, instance, buildJsonObject {
                put("type", instance.loginType)
                put("username", username)
                put("password", password)
            })

        /** `POST /auth` with any auth plugin's payload, e.g. an SSO authorization code. */
        suspend fun loginWith(client: HttpClient, instance: TaigaInstance, body: JsonObject): AuthResponse =
            TaigaHttp(instance, client, credentials = null).send(HttpMethod.Post, "auth", body, AuthResponse.serializer())

        /** The signed-in user for an access token obtained outside `POST /auth`. */
        suspend fun me(client: HttpClient, instance: TaigaInstance, authToken: String): User {
            val credentials = object : Credentials {
                override val authToken = authToken
                override val refreshToken: String? = null
                override suspend fun onRefreshed(authToken: String, refreshToken: String?) = Unit
                override suspend fun onExpired() = Unit
            }
            return TaigaHttp(instance, client, credentials).get("users/me", User.serializer())
        }

        /** `POST /auth/register` with `type: public` (only if the instance allows it). */
        suspend fun register(
            client: HttpClient,
            instance: TaigaInstance,
            username: String,
            fullName: String,
            email: String,
            password: String,
        ): AuthResponse {
            val http = TaigaHttp(instance, client, credentials = null)
            return http.send(
                HttpMethod.Post, "auth/register",
                buildJsonObject {
                    put("type", "public")
                    put("username", username)
                    put("full_name", fullName)
                    put("email", email)
                    put("password", password)
                    put("accepted_terms", true)
                },
                AuthResponse.serializer(),
            )
        }
    }

    // endregion

    // region Users & projects

    suspend fun me(): User = http.get("users/me", User.serializer())

    /** Projects the user is a member of, in the user's own sidebar order. */
    suspend fun myProjects(userId: Long): List<ProjectSummary> = http.list(
        "projects", ProjectSummary.serializer(),
        mapOf("member" to userId, "order_by" to "user_order"),
    )

    suspend fun project(id: Long): Project = http.get("projects/$id", Project.serializer())

    suspend fun projectBySlug(slug: String): Project =
        http.get("projects/by_slug", Project.serializer(), mapOf("slug" to slug))

    // endregion

    // region Work items: generic

    private fun serializerFor(type: ItemType): DeserializationStrategy<WorkItem> = when (type) {
        ItemType.Epic -> Epic.serializer()
        ItemType.UserStory -> UserStory.serializer()
        ItemType.Task -> Task.serializer()
        ItemType.Issue -> Issue.serializer()
    }

    suspend fun item(type: ItemType, id: Long): WorkItem = http.get("${type.path}/$id", serializerFor(type))

    /** `GET /{type}/by_ref?ref=&project=` — what `#123` links and web URLs resolve through. */
    suspend fun itemByRef(type: ItemType, projectId: Long, ref: Int): WorkItem =
        http.get("${type.path}/by_ref", serializerFor(type), mapOf("ref" to ref, "project" to projectId))

    /**
     * `PATCH /{type}/{id}`. [changes] holds only the edited fields; the item's current
     * [version] is added so the server can detect concurrent edits (OCC).
     */
    suspend fun patchItem(type: ItemType, id: Long, version: Int, changes: JsonObject): WorkItem =
        http.send(HttpMethod.Patch, "${type.path}/$id", versioned(version) { changes.forEach { (k, v) -> put(k, v) } }, serializerFor(type))

    /** Comments are written by PATCHing the item with a `comment` field (`HistoryResourceMixin`). */
    suspend fun comment(type: ItemType, id: Long, version: Int, text: String): WorkItem =
        patchItem(type, id, version, buildJsonObject { put("comment", text) })

    suspend fun createItem(type: ItemType, body: JsonObject): WorkItem =
        http.send(HttpMethod.Post, type.path, body, serializerFor(type))

    suspend fun deleteItem(type: ItemType, id: Long) = http.sendNoContent(HttpMethod.Delete, "${type.path}/$id")

    suspend fun watch(type: ItemType, id: Long) = http.sendNoContent(HttpMethod.Post, "${type.path}/$id/watch")
    suspend fun unwatch(type: ItemType, id: Long) = http.sendNoContent(HttpMethod.Post, "${type.path}/$id/unwatch")
    suspend fun upvote(type: ItemType, id: Long) = http.sendNoContent(HttpMethod.Post, "${type.path}/$id/upvote")
    suspend fun downvote(type: ItemType, id: Long) = http.sendNoContent(HttpMethod.Post, "${type.path}/$id/downvote")

    // endregion

    // region Lists

    /**
     * `GET /userstories`. Common filters: `milestone` (id, or `"null"` for the backlog),
     * `status`, `status__is_archived`, `epic`, `assigned_to`, `q`, `order_by`, `swimlane`.
     */
    suspend fun userStories(projectId: Long, filters: Map<String, Any?> = emptyMap()): List<UserStory> =
        http.list("userstories", UserStory.serializer(), mapOf("project" to projectId) + filters)

    suspend fun userStoriesPage(projectId: Long, page: Int, pageSize: Int, filters: Map<String, Any?> = emptyMap()): Page<UserStory> =
        http.page("userstories", UserStory.serializer(), page, pageSize, mapOf("project" to projectId) + filters)

    suspend fun tasks(projectId: Long, filters: Map<String, Any?> = emptyMap()): List<Task> =
        http.list("tasks", Task.serializer(), mapOf("project" to projectId) + filters)

    suspend fun issuesPage(projectId: Long, page: Int, pageSize: Int, filters: Map<String, Any?> = emptyMap()): Page<Issue> =
        http.page("issues", Issue.serializer(), page, pageSize, mapOf("project" to projectId) + filters)

    suspend fun epics(projectId: Long, filters: Map<String, Any?> = emptyMap()): List<Epic> =
        http.list("epics", Epic.serializer(), mapOf("project" to projectId) + filters)

    suspend fun milestones(projectId: Long, closed: Boolean?): List<Milestone> =
        http.list(
            "milestones", Milestone.serializer(),
            mapOf("project" to projectId, "closed" to closed?.toString()),
        )

    suspend fun milestone(id: Long): Milestone = http.get("milestones/$id", Milestone.serializer())

    suspend fun milestoneStats(id: Long): MilestoneStats = http.get("milestones/$id/stats", MilestoneStats.serializer())

    suspend fun createMilestone(projectId: Long, name: String, start: String, finish: String): Milestone =
        http.send(
            HttpMethod.Post, "milestones",
            buildJsonObject {
                put("project", projectId)
                put("name", name)
                put("estimated_start", start)
                put("estimated_finish", finish)
            },
            Milestone.serializer(),
        )

    /** `POST /epics/{id}/related_userstories`. */
    suspend fun linkStoryToEpic(epicId: Long, storyId: Long) = http.sendNoContent(
        HttpMethod.Post, "epics/$epicId/related_userstories",
        buildJsonObject {
            put("epic", epicId)
            put("user_story", storyId)
        },
    )

    suspend fun unlinkStoryFromEpic(epicId: Long, storyId: Long) =
        http.sendNoContent(HttpMethod.Delete, "epics/$epicId/related_userstories/$storyId")

    // endregion

    // region History, attachments, custom attributes

    /** `GET /history/{type}/{id}?type=comment|activity`, newest first. */
    suspend fun history(type: ItemType, id: Long, kind: HistoryKind): List<HistoryEntry> =
        http.list(
            "history/${type.historyKey}/$id", HistoryEntry.serializer(),
            mapOf("type" to kind.wire),
        )

    suspend fun editComment(type: ItemType, id: Long, entryId: String, text: String) = http.sendNoContent(
        HttpMethod.Post, "history/${type.historyKey}/$id/edit_comment",
        buildJsonObject { put("comment", text) },
        mapOf("id" to entryId),
    )

    suspend fun deleteComment(type: ItemType, id: Long, entryId: String) = http.sendNoContent(
        HttpMethod.Post, "history/${type.historyKey}/$id/delete_comment", params = mapOf("id" to entryId),
    )

    suspend fun attachments(type: ItemType, projectId: Long, objectId: Long): List<Attachment> =
        http.list(
            "${type.path}/attachments", Attachment.serializer(),
            mapOf("project" to projectId, "object_id" to objectId),
        )

    suspend fun uploadAttachment(
        type: ItemType,
        projectId: Long,
        objectId: Long,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
    ): Attachment = http.upload(
        "${type.path}/attachments",
        fields = mapOf("project" to projectId.toString(), "object_id" to objectId.toString()),
        fileField = "attached_file", fileName = fileName, bytes = bytes, mimeType = mimeType,
        deserializer = Attachment.serializer(),
    )

    suspend fun deleteAttachment(type: ItemType, attachmentId: Long) =
        http.sendNoContent(HttpMethod.Delete, "${type.path}/attachments/$attachmentId")

    suspend fun customAttributeValues(type: ItemType, id: Long): CustomAttributesValues =
        http.get("${type.path}/custom-attributes-values/$id", CustomAttributesValues.serializer())

    suspend fun patchCustomAttributeValues(type: ItemType, id: Long, version: Int, values: Map<String, JsonElement>): CustomAttributesValues =
        http.send(
            HttpMethod.Patch, "${type.path}/custom-attributes-values/$id",
            versioned(version) { put("attributes_values", JsonObject(values)) },
            CustomAttributesValues.serializer(),
        )

    // endregion

    // region Wiki & search

    suspend fun wikiPages(projectId: Long): List<WikiPage> =
        http.list("wiki", WikiPage.serializer(), mapOf("project" to projectId))

    suspend fun wikiLinks(projectId: Long): List<WikiLink> =
        http.list("wiki-links", WikiLink.serializer(), mapOf("project" to projectId))

    suspend fun wikiPage(projectId: Long, slug: String): WikiPage =
        http.get("wiki/by_slug", WikiPage.serializer(), mapOf("project" to projectId, "slug" to slug))

    suspend fun updateWikiPage(id: Long, version: Int, content: String): WikiPage =
        http.send(HttpMethod.Patch, "wiki/$id", versioned(version) { put("content", content) }, WikiPage.serializer())

    suspend fun createWikiPage(projectId: Long, slug: String, content: String): WikiPage =
        http.send(
            HttpMethod.Post, "wiki",
            buildJsonObject {
                put("project", projectId)
                put("slug", slug)
                put("content", content)
            },
            WikiPage.serializer(),
        )

    suspend fun search(projectId: Long, text: String): SearchResults =
        http.get("search", SearchResults.serializer(), mapOf("project" to projectId, "text" to text))

    // endregion
}

enum class HistoryKind(val wire: String) { Comments("comment"), Activity("activity") }
