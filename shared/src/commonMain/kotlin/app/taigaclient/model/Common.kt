package app.taigaclient.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.listSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Every model in this package mirrors a serializer in taiga-back (`taiga/.../serializers.py`).
 * Property names are camelCase; the JSON configuration in [app.taigaclient.api.TaigaJson]
 * maps them to the snake_case keys the API uses. Every property has a default so that older
 * or newer backends that add or drop a field still decode.
 */

/** `UserBasicInfoSerializer`: the `*_extra_info` user blocks embedded in most resources. */
@Serializable
data class UserBasicInfo(
    val id: Long? = null,
    val username: String? = null,
    val fullNameDisplay: String? = null,
    val photo: String? = null,
    val bigPhoto: String? = null,
    val gravatarId: String? = null,
    val isActive: Boolean = true,
) {
    val displayName: String get() = fullNameDisplay?.takeIf { it.isNotBlank() } ?: username.orEmpty()
}

/** `StatusExtraInfoSerializerMixin.status_extra_info`. */
@Serializable
data class StatusExtraInfo(
    val name: String = "",
    val color: String? = null,
    val isClosed: Boolean = false,
)

/** `ProjectExtraInfoSerializerMixin.project_extra_info`. */
@Serializable
data class ProjectExtraInfo(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    val logoSmallUrl: String? = null,
)

/**
 * A tag as Taiga returns it on stories, tasks, issues and epics: the JSON pair
 * `["name", "#hex" | null]` (`TaggedInProjectResourceSerializer`). The same shape is accepted
 * on write (`TagsAndTagsColorsField`).
 */
@Serializable(with = TagSerializer::class)
data class Tag(val name: String, val color: String? = null)

object TagSerializer : KSerializer<Tag> {
    override val descriptor: SerialDescriptor = listSerialDescriptor<String>()

    override fun deserialize(decoder: Decoder): Tag {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        return when (element) {
            is JsonArray -> Tag(
                name = (element.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty(),
                color = (element.getOrNull(1) as? JsonPrimitive)?.contentOrNull,
            )
            // Project-level `tags` and some older payloads send bare names.
            is JsonPrimitive -> Tag(element.content)
            else -> Tag("")
        }
    }

    override fun serialize(encoder: Encoder, value: Tag) {
        (encoder as JsonEncoder).encodeJsonElement(value.toJson())
    }
}

fun Tag.toJson(): JsonElement =
    JsonArray(listOf(JsonPrimitive(name), color?.let(::JsonPrimitive) ?: JsonNull))

/** `DueDateSerializerMixin.due_date_status`. */
enum class DueDateStatus(val wire: String) {
    NotSet("not_set"), Set("set"), DueSoon("due_soon"), PastDue("past_due"),
    NoLongerApplicable("no_longer_applicable");

    companion object {
        fun from(wire: String?): DueDateStatus = entries.firstOrNull { it.wire == wire } ?: NotSet
    }
}

/** `NeighborsSerializerMixin`: the previous/next item under the current list filters. */
@Serializable
data class Neighbors(val previous: Neighbor? = null, val next: Neighbor? = null)

@Serializable
data class Neighbor(val id: Long = 0, val ref: Int = 0, val subject: String = "")

/** A generic `{id, ref, subject}` pointer (`OriginItemSerializer`, generated stories, …). */
@Serializable
data class ItemRef(val id: Long = 0, val ref: Int = 0, val subject: String = "")
