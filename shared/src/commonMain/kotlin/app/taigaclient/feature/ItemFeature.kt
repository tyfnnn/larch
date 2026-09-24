package app.taigaclient.feature

import app.taigaclient.api.HistoryKind
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.VersionConflictException
import app.taigaclient.model.Attachment
import app.taigaclient.model.Choice
import app.taigaclient.model.CustomAttribute
import app.taigaclient.model.CustomAttributesValues
import app.taigaclient.model.Epic
import app.taigaclient.model.HistoryEntry
import app.taigaclient.model.Issue
import app.taigaclient.model.ItemType
import app.taigaclient.model.Project
import app.taigaclient.model.Status
import app.taigaclient.model.Tag
import app.taigaclient.model.Task
import app.taigaclient.model.UserStory
import app.taigaclient.model.WorkItem
import app.taigaclient.model.toJson
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Permission names per item type, so the UI can gate edits without knowing the scheme. */
private fun ItemType.modifyPermission() = when (this) {
    ItemType.Epic -> "modify_epic"; ItemType.UserStory -> "modify_us"
    ItemType.Task -> "modify_task"; ItemType.Issue -> "modify_issue"
}

private fun ItemType.commentPermission() = when (this) {
    ItemType.Epic -> "comment_epic"; ItemType.UserStory -> "comment_us"
    ItemType.Task -> "comment_task"; ItemType.Issue -> "comment_issue"
}

private fun ItemType.deletePermission() = when (this) {
    ItemType.Epic -> "delete_epic"; ItemType.UserStory -> "delete_us"
    ItemType.Task -> "delete_task"; ItemType.Issue -> "delete_issue"
}

fun Project.statusesFor(type: ItemType): List<Status> = when (type) {
    ItemType.Epic -> epicStatuses
    ItemType.UserStory -> usStatuses
    ItemType.Task -> taskStatuses
    ItemType.Issue -> issueStatuses
}.sortedBy { it.order }

fun Project.customAttributesFor(type: ItemType): List<CustomAttribute> = when (type) {
    ItemType.Epic -> epicCustomAttributes
    ItemType.UserStory -> userstoryCustomAttributes
    ItemType.Task -> taskCustomAttributes
    ItemType.Issue -> issueCustomAttributes
}.sortedBy { it.order }

/** One custom field with its current value, flattened for display. */
data class CustomField(val attribute: CustomAttribute, val value: String?) {
    val isCheckbox: Boolean get() = attribute.type == "checkbox"
    val checked: Boolean get() = value == "true"
}

data class ItemDetailState(
    val type: ItemType,
    val item: WorkItem? = null,
    val comments: List<HistoryEntry> = emptyList(),
    val activity: List<HistoryEntry> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val customFields: List<CustomField> = emptyList(),
    /** Tasks of a story, or stories of an epic. */
    val children: List<WorkItem> = emptyList(),
    val load: LoadState = LoadState.Idle,
    val isSaving: Boolean = false,
    val deleted: Boolean = false,
    val error: String? = null,
) {
    val story: UserStory? get() = item as? UserStory
    val task: Task? get() = item as? Task
    val issue: Issue? get() = item as? Issue
    val epic: Epic? get() = item as? Epic
}

/**
 * Detail screen of any work item: loads the item, its comments, activity, attachments, custom
 * fields and children in parallel, and performs every edit as a minimal PATCH carrying the
 * item's `version`. On a version conflict the item is reloaded and the error explains why.
 */
class ItemDetailStore(
    private val api: TaigaApi,
    val project: Project,
    val type: ItemType,
    private val itemId: Long,
) : Store<ItemDetailState>(ItemDetailState(type = type)) {

    private var customValues = CustomAttributesValues()

    val canEdit: Boolean get() = project.can(type.modifyPermission())
    val canComment: Boolean get() = project.can(type.commentPermission())
    val canDelete: Boolean get() = project.can(type.deletePermission())
    val statuses: List<Status> get() = project.statusesFor(type)

    init {
        refresh()
    }

    fun refresh() {
        update { it.copy(load = if (it.item == null) LoadState.Loading else LoadState.Refreshing, error = null) }
        launch(onError = { msg -> update { it.copy(load = if (it.item == null) LoadState.Failed else LoadState.Loaded, error = msg) } }) {
            coroutineScope {
                val item = async { api.item(type, itemId) }
                val comments = async { api.history(type, itemId, HistoryKind.Comments) }
                val activity = async { api.history(type, itemId, HistoryKind.Activity) }
                val attachments = async { runCatching { api.attachments(type, project.id, itemId) }.getOrDefault(emptyList()) }
                val custom = async {
                    if (project.customAttributesFor(type).isEmpty()) null
                    else runCatching { api.customAttributeValues(type, itemId) }.getOrNull()
                }
                val children = async {
                    when (type) {
                        ItemType.UserStory -> api.tasks(project.id, mapOf("user_story" to itemId, "order_by" to "us_order"))
                        ItemType.Epic -> api.storiesOfEpic(project.id, itemId)
                        else -> emptyList()
                    }
                }
                customValues = custom.await() ?: CustomAttributesValues()
                val loadedItem = item.await()
                val loadedComments = comments.await().filterNot(HistoryEntry::isHidden)
                val loadedActivity = activity.await().filter { e -> e.valuesDiff.isNotEmpty() }
                val loadedAttachments = attachments.await().filterNot(Attachment::isDeprecated)
                val loadedChildren = children.await()
                update {
                    it.copy(
                        item = loadedItem,
                        comments = loadedComments,
                        activity = loadedActivity,
                        attachments = loadedAttachments,
                        customFields = customFields(),
                        children = loadedChildren,
                        load = LoadState.Loaded,
                    )
                }
            }
        }
    }

    // region Edits

    fun setSubject(subject: String) {
        if (subject.isBlank()) return
        patch { put("subject", subject.trim()) }
    }

    fun setDescription(description: String) = patch { put("description", description) }
    fun setStatus(statusId: Long) = patch { put("status", statusId) }
    fun setAssignee(userId: Long?) = patch { putNullable("assigned_to", userId) }
    fun setDueDate(isoDate: String?) = patch { putNullable("due_date", isoDate) }

    fun setBlocked(blocked: Boolean, note: String = "") = patch {
        put("is_blocked", blocked)
        put("blocked_note", if (blocked) note else "")
    }

    fun setTags(tags: List<Tag>) = patch { put("tags", JsonArray(tags.map { it.toJson() })) }

    fun setMilestone(milestoneId: Long?) = patch { putNullable("milestone", milestoneId) }

    /** Issues only. */
    fun setIssueType(id: Long) = patch { put("type", id) }
    fun setPriority(id: Long) = patch { put("priority", id) }
    fun setSeverity(id: Long) = patch { put("severity", id) }

    /** Stories only: the estimate of one role. The full role→points map is sent, as the web client does. */
    fun setPoints(roleId: Long, pointsId: Long) {
        val story = current.story ?: return
        val points = story.points.toMutableMap().apply { put(roleId.toString(), pointsId) }
        patch { put("points", JsonObject(points.mapValues { (_, v) -> v?.let(::JsonPrimitive) ?: JsonNull })) }
    }

    /** Epics only: the colour swatch, as `#rrggbb`. */
    fun setColor(hex: String) = patch { put("color", hex) }

    fun addComment(text: String) {
        val item = current.item ?: return
        if (text.isBlank()) return
        update { it.copy(isSaving = true, error = null) }
        launch(onError = ::saveFailed) {
            val updated = retryOnConflict { version -> api.comment(type, itemId, version, text.trim()) }
            val comments = api.history(type, itemId, HistoryKind.Comments)
            update { it.copy(item = updated, comments = comments.filterNot(HistoryEntry::isHidden), isSaving = false) }
        }
    }

    fun deleteComment(entry: HistoryEntry) {
        launch(onError = ::saveFailed) {
            api.deleteComment(type, itemId, entry.id)
            val comments = api.history(type, itemId, HistoryKind.Comments)
            update { it.copy(comments = comments.filterNot(HistoryEntry::isHidden)) }
        }
    }

    fun toggleWatch() {
        val item = current.item ?: return
        launch(onError = ::saveFailed) {
            if (item.isWatcher) api.unwatch(type, itemId) else api.watch(type, itemId)
            val fresh = api.item(type, itemId)
            update { it.copy(item = fresh) }
        }
    }

    fun toggleVote() {
        val item = current.item ?: return
        launch(onError = ::saveFailed) {
            if (item.isVoter) api.downvote(type, itemId) else api.upvote(type, itemId)
            val fresh = api.item(type, itemId)
            update { it.copy(item = fresh) }
        }
    }

    fun setCustomField(attributeId: Long, value: String?) {
        val attr = project.customAttributesFor(type).firstOrNull { it.id == attributeId } ?: return
        val json: JsonElement = when {
            value == null -> JsonNull
            attr.type == "checkbox" -> JsonPrimitive(value == "true")
            attr.type == "number" -> value.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull
            else -> JsonPrimitive(value)
        }
        update { it.copy(isSaving = true, error = null) }
        launch(onError = ::saveFailed) {
            val values = customValues.attributesValues + (attributeId.toString() to json)
            customValues = try {
                api.patchCustomAttributeValues(type, itemId, customValues.version, values)
            } catch (e: VersionConflictException) {
                val fresh = api.customAttributeValues(type, itemId)
                api.patchCustomAttributeValues(type, itemId, fresh.version, fresh.attributesValues + (attributeId.toString() to json))
            }
            update { it.copy(customFields = customFields(), isSaving = false) }
        }
    }

    fun uploadAttachment(fileName: String, bytes: ByteArray, mimeType: String) {
        update { it.copy(isSaving = true, error = null) }
        launch(onError = ::saveFailed) {
            val attachment = api.uploadAttachment(type, project.id, itemId, fileName, bytes, mimeType)
            update { it.copy(attachments = it.attachments + attachment, isSaving = false) }
        }
    }

    fun deleteAttachment(attachment: Attachment) {
        launch(onError = ::saveFailed) {
            api.deleteAttachment(type, attachment.id)
            update { it.copy(attachments = it.attachments.filterNot { a -> a.id == attachment.id }) }
        }
    }

    fun delete() {
        update { it.copy(isSaving = true, error = null) }
        launch(onError = ::saveFailed) {
            api.deleteItem(type, itemId)
            update { it.copy(isSaving = false, deleted = true) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }

    // endregion

    private fun patch(fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        val item = current.item ?: return
        val changes = buildJsonObject(fields)
        update { it.copy(isSaving = true, error = null) }
        launch(onError = ::saveFailed) {
            try {
                val updated = api.patchItem(type, itemId, item.version, changes)
                update { it.copy(item = updated, isSaving = false) }
                // The activity log changed; refresh it quietly.
                val activity = api.history(type, itemId, HistoryKind.Activity)
                update { it.copy(activity = activity.filter { e -> e.valuesDiff.isNotEmpty() }) }
            } catch (e: VersionConflictException) {
                val fresh = api.item(type, itemId)
                update { it.copy(item = fresh) }
                throw e
            }
        }
    }

    /** Comments never conflict semantically, so a stale version is retried once with the fresh one. */
    private suspend fun retryOnConflict(block: suspend (Int) -> WorkItem): WorkItem {
        val version = current.item?.version ?: 0
        return try {
            block(version)
        } catch (e: VersionConflictException) {
            block(api.item(type, itemId).version)
        }
    }

    private fun saveFailed(msg: String) = update { it.copy(isSaving = false, error = msg) }

    private fun customFields(): List<CustomField> = project.customAttributesFor(type).map { attr ->
        val raw = customValues.attributesValues[attr.id.toString()]
        CustomField(attr, (raw as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() })
    }
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putNullable(key: String, value: Long?) {
    if (value == null) put(key, JsonNull) else put(key, value)
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putNullable(key: String, value: String?) {
    if (value == null) put(key, JsonNull) else put(key, value)
}

// region Create

data class ItemDraft(
    val type: ItemType,
    val subject: String = "",
    val description: String = "",
    val statusId: Long? = null,
    val assigneeId: Long? = null,
    val milestoneId: Long? = null,
    val userStoryId: Long? = null,
    val typeId: Long? = null,
    val priorityId: Long? = null,
    val severityId: Long? = null,
    val tags: List<Tag> = emptyList(),
)

data class ItemEditorState(
    val draft: ItemDraft,
    val isSaving: Boolean = false,
    val createdId: Long? = null,
    val createdRef: Int? = null,
    val error: String? = null,
) {
    val canSave: Boolean get() = !isSaving && draft.subject.isNotBlank()
}

/**
 * The "new item" form. Defaults come from the project (default status, type, priority,
 * severity), exactly as the web client pre-fills them.
 */
class ItemEditorStore(
    private val api: TaigaApi,
    val project: Project,
    type: ItemType,
    milestoneId: Long? = null,
    userStoryId: Long? = null,
    statusId: Long? = null,
) : Store<ItemEditorState>(
    ItemEditorState(
        ItemDraft(
            type = type,
            // Project defaults may be null (e.g. after the default status was deleted); the
            // server would then pick one arbitrarily, so use the first in order instead.
            statusId = statusId ?: when (type) {
                ItemType.Epic -> project.defaultEpicStatus
                ItemType.UserStory -> project.defaultUsStatus
                ItemType.Task -> project.defaultTaskStatus
                ItemType.Issue -> project.defaultIssueStatus
            } ?: project.statusesFor(type).firstOrNull()?.id,
            milestoneId = milestoneId,
            userStoryId = userStoryId,
            typeId = project.defaultIssueType ?: project.issueTypes.minByOrNull { it.order }?.id,
            priorityId = project.defaultPriority ?: project.priorities.minByOrNull { it.order }?.id,
            severityId = project.defaultSeverity ?: project.severities.minByOrNull { it.order }?.id,
        )
    )
) {
    val statuses: List<Status> get() = project.statusesFor(current.draft.type)
    val issueTypes: List<Choice> get() = project.issueTypes.sortedBy { it.order }
    val priorities: List<Choice> get() = project.priorities.sortedBy { it.order }
    val severities: List<Choice> get() = project.severities.sortedBy { it.order }

    fun edit(transform: (ItemDraft) -> ItemDraft) = update { it.copy(draft = transform(it.draft), error = null) }

    // Field setters for Swift, which can't call `copy` with named arguments.
    fun setSubject(value: String) = edit { it.copy(subject = value) }
    fun setDescription(value: String) = edit { it.copy(description = value) }
    fun setStatus(id: Long?) = edit { it.copy(statusId = id) }
    fun setAssignee(id: Long?) = edit { it.copy(assigneeId = id) }
    fun setMilestone(id: Long?) = edit { it.copy(milestoneId = id) }
    fun setIssueType(id: Long?) = edit { it.copy(typeId = id) }
    fun setPriority(id: Long?) = edit { it.copy(priorityId = id) }
    fun setSeverity(id: Long?) = edit { it.copy(severityId = id) }

    fun save() {
        val d = current.draft
        if (!current.canSave) return
        update { it.copy(isSaving = true, error = null) }
        launch(onError = { msg -> update { it.copy(isSaving = false, error = msg) } }) {
            val body = buildJsonObject {
                put("project", project.id)
                put("subject", d.subject.trim())
                if (d.description.isNotBlank()) put("description", d.description)
                d.statusId?.let { put("status", it) }
                d.assigneeId?.let { put("assigned_to", it) }
                if (d.tags.isNotEmpty()) put("tags", JsonArray(d.tags.map { it.toJson() }))
                when (d.type) {
                    ItemType.UserStory -> d.milestoneId?.let { put("milestone", it) }
                    ItemType.Task -> {
                        d.milestoneId?.let { put("milestone", it) }
                        d.userStoryId?.let { put("user_story", it) }
                    }
                    ItemType.Issue -> {
                        d.typeId?.let { put("type", it) }
                        d.priorityId?.let { put("priority", it) }
                        d.severityId?.let { put("severity", it) }
                        d.milestoneId?.let { put("milestone", it) }
                    }
                    ItemType.Epic -> Unit
                }
            }
            val created = api.createItem(d.type, body)
            update { it.copy(isSaving = false, createdId = created.id, createdRef = created.ref) }
        }
    }

    fun dismissError() = update { it.copy(error = null) }
}

// endregion
