package app.taigaclient.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** `HistoryEntrySerializer`: one entry from `GET /history/{type}/{id}`. */
@Serializable
data class HistoryEntry(
    val id: String = "",
    val user: HistoryUser = HistoryUser(),
    val createdAt: String? = null,
    /** 1 = change, 2 = create, 3 = delete (`HistoryType`). */
    val type: Int = 1,
    val key: String? = null,
    /** Field name → `[old, new]`, with ids already resolved to display values by the backend. */
    val valuesDiff: Map<String, JsonElement> = emptyMap(),
    val comment: String = "",
    val commentHtml: String = "",
    val deleteCommentDate: String? = null,
    val deleteCommentUser: HistoryUser? = null,
    val editCommentDate: String? = null,
    val isHidden: Boolean = false,
    val isSnapshot: Boolean = false,
) {
    val isComment: Boolean get() = comment.isNotEmpty() || deleteCommentDate != null
    val isDeletedComment: Boolean get() = deleteCommentDate != null

    /** Human-readable `field: old → new` lines for the fields a change touched. */
    fun changeSummaries(): List<FieldChange> = valuesDiff.mapNotNull { (field, diff) ->
        if (field in HIDDEN_DIFF_FIELDS) return@mapNotNull null
        val pair = diff as? JsonArray
        if (pair != null && pair.size == 2) {
            FieldChange(field, pair[0].displayText(), pair[1].displayText())
        } else {
            // Attachments, custom attributes and a few others use nested objects; name the field only.
            FieldChange(field, null, null)
        }
    }

    internal companion object {
        val HIDDEN_DIFF_FIELDS = setOf("description_diff", "blocked_note_diff", "content_diff")
    }
}

data class FieldChange(val field: String, val from: String?, val to: String?)

private fun JsonElement.displayText(): String? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> contentOrNull
    is JsonArray -> joinToString(", ") { it.displayText().orEmpty() }
    is JsonObject -> entries.joinToString(", ") { "${it.key}: ${it.value.displayText().orEmpty()}" }
}

/** The `user` block of a history entry. It uses `pk`, not `id`. */
@Serializable
data class HistoryUser(
    val pk: Long? = null,
    val username: String? = null,
    val name: String? = null,
    val photo: String? = null,
    val gravatarId: String? = null,
    val isActive: Boolean = false,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: username.orEmpty()
}

/** `AttachmentSerializer`. */
@Serializable
data class Attachment(
    val id: Long = 0,
    val project: Long = 0,
    val owner: Long? = null,
    val objectId: Long = 0,
    val name: String = "",
    val size: Long = 0,
    val url: String? = null,
    val thumbnailCardUrl: String? = null,
    val previewUrl: String? = null,
    val description: String = "",
    val isDeprecated: Boolean = false,
    val fromComment: Boolean = false,
    val createdDate: String? = null,
    val order: Long = 0,
)

/** `WikiPageSerializer`. */
@Serializable
data class WikiPage(
    val id: Long = 0,
    val project: Long = 0,
    val slug: String = "",
    val content: String = "",
    val html: String? = null,
    val owner: Long? = null,
    val lastModifier: Long? = null,
    val createdDate: String? = null,
    val modifiedDate: String? = null,
    val editions: Int = 0,
    val version: Int = 0,
    val isWatcher: Boolean = false,
    val totalWatchers: Int = 0,
)

/** `WikiLinkSerializer`: the entries of a project's wiki sidebar. */
@Serializable
data class WikiLink(
    val id: Long = 0,
    val project: Long = 0,
    val title: String = "",
    val href: String = "",
    val order: Long = 0,
)

/** `GET /search?project=&text=`. */
@Serializable
data class SearchResults(
    val epics: List<SearchHit> = emptyList(),
    val userstories: List<SearchHit> = emptyList(),
    val tasks: List<SearchHit> = emptyList(),
    val issues: List<SearchHit> = emptyList(),
    val wikipages: List<SearchHit> = emptyList(),
    val count: Int = 0,
)

@Serializable
data class SearchHit(
    val id: Long = 0,
    val ref: Int = 0,
    val subject: String = "",
    val slug: String = "",
    val statusExtraInfo: StatusExtraInfo? = null,
    val assignedToExtraInfo: UserBasicInfo? = null,
)
