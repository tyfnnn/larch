package app.taigaclient.session

import app.taigaclient.api.Credentials
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaHttp
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.TaigaJson
import app.taigaclient.model.AuthResponse
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject

/**
 * Encrypted key–value storage, implemented natively: Keychain on iOS (Swift), Keystore-backed
 * encryption on Android. Tokens never touch plain preferences.
 */
interface SecureStore {
    fun read(key: String): String?
    fun write(key: String, value: String?)
}

/** A signed-in user on one Taiga server. Several can coexist, across servers. */
@Serializable
data class Account(
    val instance: TaigaInstance,
    val userId: Long,
    val username: String,
    val displayName: String,
    val email: String? = null,
    val photo: String? = null,
    val authToken: String,
    val refreshToken: String? = null,
) {
    /** Unique per server and user. */
    val id: String get() = "${instance.apiUrl}#$userId"
}

/**
 * Owns the list of signed-in accounts and which one is active, persists them in [SecureStore],
 * and hands out a [TaigaApi] bound to an account whose refreshed tokens are written back.
 */
class AccountManager(
    private val store: SecureStore,
    private val httpClient: HttpClient,
    private val language: () -> String?,
) {
    private val _accounts = MutableStateFlow(load())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _activeId = MutableStateFlow(store.read(KEY_ACTIVE)?.takeIf { id -> _accounts.value.any { it.id == id } }
        ?: _accounts.value.firstOrNull()?.id)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    private val _expired = MutableSharedFlow<Account>(extraBufferCapacity = 4)
    /** Emits when an account's refresh token is rejected; the UI should ask to sign in again. */
    val expired: SharedFlow<Account> = _expired.asSharedFlow()

    val active: Account? get() = _activeId.value?.let { id -> _accounts.value.firstOrNull { it.id == id } }

    fun api(account: Account): TaigaApi =
        TaigaApi(TaigaHttp(account.instance, httpClient, AccountCredentials(account.id), language))

    fun activeApi(): TaigaApi? = active?.let(::api)

    suspend fun login(instance: TaigaInstance, username: String, password: String): Account {
        val auth = TaigaApi.login(httpClient, instance, username.trim(), password)
        return add(instance, auth)
    }

    suspend fun register(instance: TaigaInstance, username: String, fullName: String, email: String, password: String): Account {
        val auth = TaigaApi.register(httpClient, instance, username.trim(), fullName.trim(), email.trim(), password)
        return add(instance, auth)
    }

    /** Completes an SSO sign-in whose authorization code the in-app browser captured. */
    suspend fun loginWithCode(instance: TaigaInstance, body: JsonObject): Account =
        add(instance, TaigaApi.loginWith(httpClient, instance, body))

    /** Completes a sign-in that already produced tokens (backend-driven OIDC, web page session). */
    suspend fun loginWithTokens(instance: TaigaInstance, authToken: String, refreshToken: String?): Account {
        val user = TaigaApi.me(httpClient, instance, authToken)
        return add(
            instance,
            AuthResponse(
                id = user.id, username = user.username, fullNameDisplay = user.displayName,
                email = user.email, photo = user.photo, authToken = authToken, refresh = refreshToken,
            ),
        )
    }

    private fun add(instance: TaigaInstance, auth: AuthResponse): Account {
        val account = Account(
            instance = instance,
            userId = auth.id,
            username = auth.username,
            displayName = auth.fullNameDisplay.ifBlank { auth.username },
            email = auth.email,
            photo = auth.photo,
            authToken = auth.authToken,
            refreshToken = auth.refresh,
        )
        _accounts.update { list -> list.filterNot { it.id == account.id } + account }
        _activeId.value = account.id
        persist()
        return account
    }

    fun switchTo(accountId: String) {
        if (_accounts.value.any { it.id == accountId }) {
            _activeId.value = accountId
            persist()
        }
    }

    /**
     * Forgets the account locally. Taiga's JWTs cannot be revoked by the client (the denylist
     * endpoint is admin-only), so this is all "sign out" can do; the refresh token expires on
     * its own.
     */
    fun signOut(accountId: String) {
        _accounts.update { list -> list.filterNot { it.id == accountId } }
        if (_activeId.value == accountId) _activeId.value = _accounts.value.firstOrNull()?.id
        persist()
    }

    private inner class AccountCredentials(private val accountId: String) : Credentials {
        private val account get() = _accounts.value.firstOrNull { it.id == accountId }

        override val authToken: String get() = account?.authToken.orEmpty()
        override val refreshToken: String? get() = account?.refreshToken

        override suspend fun onRefreshed(authToken: String, refreshToken: String?) {
            _accounts.update { list ->
                list.map { if (it.id == accountId) it.copy(authToken = authToken, refreshToken = refreshToken) else it }
            }
            persist()
        }

        override suspend fun onExpired() {
            val expiredAccount = account ?: return
            _expired.tryEmit(expiredAccount)
        }
    }

    private fun load(): List<Account> = store.read(KEY_ACCOUNTS)?.let { raw ->
        runCatching { TaigaJson.decodeFromString(ListSerializer(Account.serializer()), raw) }.getOrNull()
    }.orEmpty()

    private fun persist() {
        store.write(KEY_ACCOUNTS, TaigaJson.encodeToString(ListSerializer(Account.serializer()), _accounts.value))
        store.write(KEY_ACTIVE, _activeId.value)
    }

    private companion object {
        const val KEY_ACCOUNTS = "taiga.accounts.v1"
        const val KEY_ACTIVE = "taiga.activeAccount.v1"
    }
}
