package app.taigaclient.feature

import app.taigaclient.api.TaigaException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Screen state holder shared by both apps. The native UI renders [state] and calls the store's
 * methods; stores never know about the UI toolkit.
 *
 * - Android collects [state] as a Compose state and calls [close] from `ViewModel.onCleared`.
 * - iOS subscribes with [watch] (Swift can't collect a Flow directly) and calls [close] on deinit.
 */
abstract class Store<S : Any>(initial: S) {
    protected val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(initial)
    val state: StateFlow<S> = _state.asStateFlow()
    val current: S get() = _state.value

    protected fun update(transform: (S) -> S) = _state.update(transform)

    /** Calls [onChange] with the current state and every change after it, on the main thread. */
    fun watch(onChange: (S) -> Unit): Subscription {
        val job = state.onEach(onChange).launchIn(scope)
        return Subscription { job.cancel() }
    }

    open fun close() = scope.cancel()

    /**
     * Runs [block], routing failures to [onError] as a user-facing message. Cancellation is
     * passed through untouched.
     */
    protected fun launch(onError: (String) -> Unit, block: suspend CoroutineScope.() -> Unit): Job =
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.userMessage())
            }
        }
}

fun interface Subscription {
    fun cancel()
}

fun Throwable.userMessage(): String = when (this) {
    is TaigaException -> message ?: "Something went wrong."
    else -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
}

/** Loading state shared by list screens. */
enum class LoadState { Idle, Loading, Refreshing, Loaded, Failed }
