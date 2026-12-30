package com.yogev.youtubeupdater.install

import com.yogev.youtubeupdater.data.RemoteRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class UpdateRequest(
    val key: String,
    val label: String,
    val remote: RemoteRelease,
    /** Installed package that must be removed first (signed with another key). */
    val uninstallFirst: String? = null,
    /** The updater itself: installing it kills this process, so it goes last. */
    val isSelf: Boolean = false,
)

/**
 * Runs any number of updates: downloads overlap (up to [maxDownloads]), installs
 * go one at a time because Android shows one confirmation dialog at a time.
 *
 * Lives in the Application, so rotating or leaving the screen doesn't lose a
 * running update. Call [enqueue] and [cancel] from the main thread.
 */
class UpdateQueue(
    private val scope: CoroutineScope,
    private val download: suspend (RemoteRelease, (Float) -> Unit) -> File,
    private val awaitUninstalled: suspend (String) -> Unit,
    /** Returns once installed; throws when the install fails. */
    private val install: suspend (UpdateRequest, File, (UpdateState) -> Unit) -> Unit,
    maxDownloads: Int = 2,
) {
    private val _states = MutableStateFlow<Map<String, UpdateState>>(emptyMap())
    val states: StateFlow<Map<String, UpdateState>> = _states.asStateFlow()

    private val uninstallChannel = Channel<String>(Channel.CONFLATED)

    /** Packages the screen should open the system uninstall prompt for, once each. */
    val uninstallRequests: Flow<String> = uninstallChannel.receiveAsFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val downloadSlots = Semaphore(maxDownloads)
    private val installLock = Mutex()

    /** Adds an update. Does nothing when that app already has one running. */
    fun enqueue(request: UpdateRequest) {
        val key = request.key
        if (jobs[key]?.isActive == true) return
        lateinit var job: Job
        // A cancelled job may still be unwinding when the same app is queued
        // again; only the current job may touch the app's state.
        fun set(state: UpdateState) {
            if (jobs[key] === job) _states.update { it + (key to state) }
        }
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                run(request, ::set)
                set(UpdateState.Installed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                set(UpdateState.Failed(e.message ?: "שגיאה לא ידועה"))
            }
        }
        jobs[key] = job
        set(UpdateState.Queued)
        job.start()
    }

    /**
     * Stops an update at any stage, so a system window the user walked away from
     * can't hold up the rest of the queue. An install the system has already
     * started may still finish; the card then shows the new version.
     */
    fun cancel(key: String) {
        if (_states.value[key]?.isActive != true) return
        val job = jobs.remove(key)
        _states.update { it - key }
        job?.cancel()
    }

    private suspend fun run(request: UpdateRequest, set: (UpdateState) -> Unit) {
        val apk = downloadSlots.withPermit {
            set(UpdateState.Downloading(0f))
            download(request.remote) { set(UpdateState.Downloading(it)) }
        }
        set(UpdateState.WaitingToInstall)
        if (request.isSelf) {
            _states.first { all -> all.none { (key, state) -> key != request.key && state.isActive } }
        }
        installLock.withLock {
            request.uninstallFirst?.let { pkg ->
                set(UpdateState.AwaitingUninstall(pkg))
                uninstallChannel.trySend(pkg)
                awaitUninstalled(pkg)
            }
            set(UpdateState.Installing)
            install(request, apk, set)
        }
    }
}
