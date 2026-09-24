package app.taigaclient.model

import kotlinx.serialization.Serializable

/**
 * `UserAdminSerializer`, returned by `GET /users/me` and — with [AuthResponse]'s two token
 * fields added — by `POST /auth`.
 */
@Serializable
data class User(
    val id: Long = 0,
    val username: String = "",
    val fullName: String = "",
    val fullNameDisplay: String = "",
    val email: String? = null,
    val color: String? = null,
    val bio: String? = null,
    val lang: String? = null,
    val theme: String? = null,
    val timezone: String? = null,
    val isActive: Boolean = true,
    val photo: String? = null,
    val bigPhoto: String? = null,
    val gravatarId: String? = null,
    val roles: List<String> = emptyList(),
    val uuid: String? = null,
    val dateJoined: String? = null,
    val verifiedEmail: Boolean? = null,
    val totalPrivateProjects: Int? = null,
    val totalPublicProjects: Int? = null,
    val maxPrivateProjects: Int? = null,
    val maxPublicProjects: Int? = null,
) {
    val displayName: String get() = fullNameDisplay.ifBlank { fullName.ifBlank { username } }
}

/**
 * `POST /auth` response: the user plus `auth_token` (short-lived access JWT) and `refresh`.
 * Both are always present on current backends; `refresh` is optional so that pre-6.x instances
 * (which issued a single long-lived token) still log in.
 */
@Serializable
data class AuthResponse(
    val id: Long = 0,
    val username: String = "",
    val fullNameDisplay: String = "",
    val email: String? = null,
    val photo: String? = null,
    val authToken: String,
    val refresh: String? = null,
)

/**
 * `POST /auth/refresh` response. `refresh` is only present when the instance rotates refresh
 * tokens (`ROTATE_REFRESH_TOKENS`); otherwise the old refresh token stays valid.
 */
@Serializable
data class RefreshResponse(val authToken: String, val refresh: String? = null)
