package app.taigaclient.feature

import app.taigaclient.api.InstanceResolver
import app.taigaclient.api.SsoProvider
import app.taigaclient.api.TaigaException
import app.taigaclient.api.WebLoginFlow
import app.taigaclient.api.WebLoginOutcome
import app.taigaclient.api.TaigaApi
import app.taigaclient.api.TaigaInstance
import app.taigaclient.api.forTaiga
import app.taigaclient.platform.deviceLanguage
import app.taigaclient.platform.platformHttpClient
import app.taigaclient.session.Account
import app.taigaclient.session.AccountManager
import app.taigaclient.session.SecureStore
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * The shared entry point both apps create once at launch. Everything else hangs off it.
 */
class TaigaApp(secureStore: SecureStore, httpClient: HttpClient) {
    /** For Swift, which can't use Kotlin default arguments. */
    constructor(secureStore: SecureStore) : this(secureStore, platformHttpClient())

    private val http = httpClient.forTaiga()
    val accounts = AccountManager(secureStore, http, ::deviceLanguage)
    internal val resolver = InstanceResolver(http)

    fun sessionStore() = SessionStore(accounts)
    fun loginStore() = LoginStore(accounts, resolver)

    /** The API for the active account. Screens behind the login gate may assume one exists. */
    fun api(): TaigaApi = accounts.activeApi() ?: error("No signed-in account")
}

data class SessionState(
    val accounts: List<Account> = emptyList(),
    val active: Account? = null,
    /** Set when the active account's session could not be refreshed. */
    val expiredAccount: Account? = null,
) {
    val isSignedIn: Boolean get() = active != null
}

/** Top-level gate: signed in or not, which account, and account switching. */
class SessionStore(private val manager: AccountManager) : Store<SessionState>(SessionState()) {
    init {
        combine(manager.accounts, manager.activeId) { accounts, activeId ->
            accounts to accounts.firstOrNull { it.id == activeId }
        }.onEach { (accounts, active) ->
            update { it.copy(accounts = accounts, active = active) }
        }.launchIn(scope)

        manager.expired.onEach { account ->
            update { it.copy(expiredAccount = account) }
        }.launchIn(scope)
    }

    fun switchTo(accountId: String) = manager.switchTo(accountId)

    fun signOut(accountId: String) {
        manager.signOut(accountId)
        update { if (it.expiredAccount?.id == accountId) it.copy(expiredAccount = null) else it }
    }

    /** The user acknowledged the expiry prompt: drop the dead account so login shows again. */
    fun acknowledgeExpired() {
        current.expiredAccount?.let { manager.signOut(it.id) }
        update { it.copy(expiredAccount = null) }
    }
}

enum class ServerChoice { Cloud, SelfHosted }

/** What the platform UI needs to show the in-app browser for an SSO sign-in. */
data class WebLoginRequest(val url: String, val title: String)

data class LoginState(
    val server: ServerChoice = ServerChoice.Cloud,
    val serverAddress: String = "",
    val username: String = "",
    val password: String = "",
    val isWorking: Boolean = false,
    /** Taiga Cloud with its current sign-in options; resolved when the screen opens. */
    val cloudInstance: TaigaInstance? = null,
    /** Set once the self-hosted address has been verified. */
    val resolvedInstance: TaigaInstance? = null,
    /** Non-null while the in-app browser sign-in is showing. */
    val webLogin: WebLoginRequest? = null,
    val error: String? = null,
    val signedIn: Boolean = false,
) {
    /** The server the current choice points at, once known. */
    val instance: TaigaInstance?
        get() = if (server == ServerChoice.Cloud) cloudInstance ?: TaigaInstance.Cloud else resolvedInstance

    val ssoProviders: List<SsoProvider> get() = instance?.ssoProviders.orEmpty()

    /** Web sign-in needs a known front-end; for self-hosted, that means a verified address. */
    val canUseWebLogin: Boolean get() = !isWorking && instance != null

    val usernameLabel: String get() = if (instance?.isLdap == true) "LDAP username" else "Username or e-mail"

    val canSubmit: Boolean
        get() = !isWorking && username.isNotBlank() && password.isNotEmpty() &&
            (server == ServerChoice.Cloud || serverAddress.isNotBlank())
}

class LoginStore(
    private val manager: AccountManager,
    private val resolver: InstanceResolver,
) : Store<LoginState>(LoginState()) {

    private var webFlow: WebLoginFlow? = null

    init {
        // Pick up Taiga Cloud's current SSO options; the offline fallback works without them.
        launch(onError = {}) {
            val cloud = resolver.resolveCloud()
            update { it.copy(cloudInstance = cloud) }
        }
    }

    fun setServer(choice: ServerChoice) = update { it.copy(server = choice, error = null) }
    fun setServerAddress(value: String) = update { it.copy(serverAddress = value, resolvedInstance = null, error = null) }
    fun setUsername(value: String) = update { it.copy(username = value, error = null) }
    fun setPassword(value: String) = update { it.copy(password = value, error = null) }
    fun dismissError() = update { it.copy(error = null) }

    /** Verifies the server address and loads its sign-in options, without signing in. */
    fun checkServer() {
        val address = current.serverAddress
        if (address.isBlank() || current.resolvedInstance != null) return
        update { it.copy(isWorking = true, error = null) }
        launch(onError = { msg -> update { it.copy(isWorking = false, error = msg) } }) {
            val instance = resolver.resolve(address)
            update { it.copy(isWorking = false, resolvedInstance = instance) }
        }
    }

    fun signIn() {
        val s = current
        if (!s.canSubmit) return
        update { it.copy(isWorking = true, error = null) }
        launch(onError = { msg -> update { it.copy(isWorking = false, error = msg) } }) {
            val instance = instanceFor(s)
            manager.login(instance, s.username, s.password)
            update { it.copy(isWorking = false, password = "", signedIn = true) }
        }
    }

    // region In-app browser sign-in (SSO)

    /**
     * Opens the in-app browser for [provider], or — with null — at the server's own login page,
     * which covers any sign-in method the server offers, including ones this app doesn't know.
     */
    fun startWebLogin(provider: SsoProvider?) {
        val instance = current.instance ?: return
        val flow = WebLoginFlow(instance, provider)
        webFlow = flow
        update { it.copy(webLogin = WebLoginRequest(flow.startUrl, flow.title), error = null) }
    }

    /**
     * Report every navigation of the in-app browser (including redirects). Returns true when the
     * navigation must be cancelled because it carries the sign-in result.
     */
    fun onWebNavigation(url: String): Boolean {
        val flow = webFlow ?: return false
        val outcome = flow.interpret(url) ?: return false
        finishWebLogin(flow, outcome)
        return true
    }

    /** Whether the browser currently shows the Taiga front-end, so its session may be read. */
    fun shouldReadWebStorage(url: String): Boolean = webFlow?.isFrontEnd(url) == true && !current.isWorking

    /** Report the result of evaluating [WebLoginFlow.STORAGE_SCRIPT] in the page. */
    fun onWebStorage(result: String?) {
        val flow = webFlow ?: return
        if (current.isWorking) return
        flow.fromStorage(result)?.let { finishWebLogin(flow, it) }
    }

    fun cancelWebLogin() {
        webFlow = null
        update { it.copy(webLogin = null) }
    }

    private fun finishWebLogin(flow: WebLoginFlow, outcome: WebLoginOutcome) {
        webFlow = null
        update { it.copy(webLogin = null, isWorking = outcome !is WebLoginOutcome.Failed) }
        launch(onError = { msg -> update { it.copy(isWorking = false, error = msg) } }) {
            when (outcome) {
                is WebLoginOutcome.Code -> manager.loginWithCode(flow.instance, outcome.body)
                is WebLoginOutcome.Tokens -> manager.loginWithTokens(flow.instance, outcome.authToken, outcome.refreshToken)
                is WebLoginOutcome.Failed -> throw TaigaException(outcome.message)
            }
            update { it.copy(isWorking = false, signedIn = true) }
        }
    }

    // endregion

    private suspend fun instanceFor(s: LoginState): TaigaInstance = when (s.server) {
        ServerChoice.Cloud -> s.cloudInstance ?: TaigaInstance.Cloud
        ServerChoice.SelfHosted -> s.resolvedInstance ?: resolver.resolve(s.serverAddress).also { inst ->
            update { it.copy(resolvedInstance = inst) }
        }
    }
}
