package com.yogev.youtubeupdater.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yogev.youtubeupdater.YouTubeUpdaterApp
import com.yogev.youtubeupdater.data.AppStatus
import com.yogev.youtubeupdater.data.Prefs
import com.yogev.youtubeupdater.data.Sources
import com.yogev.youtubeupdater.data.UpdateRepository
import com.yogev.youtubeupdater.install.UpdateRequest
import com.yogev.youtubeupdater.install.UpdateState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainViewModel(app: Application) : AndroidViewModel(app) {

    data class UiState(
        val items: List<AppStatus> = emptyList(),
        val loading: Boolean = false,
        /** Running and just-finished updates, by source key. */
        val updates: Map<String, UpdateState> = emptyMap(),
        val token: String = "",
        val includePrereleases: Boolean = false,
    ) {
        /** What the "update all" button would start now. */
        val updateAllItems: List<AppStatus>
            get() = items.filter { it.inUpdateAll && updates[it.source.key]?.isActive != true }
    }

    private val repo = UpdateRepository(app)
    private val prefs = Prefs(app)
    private val queue = (app as YouTubeUpdaterApp).updateQueue

    /** Packages to open the system uninstall prompt for. */
    val uninstallRequests: Flow<String> = queue.uninstallRequests

    private val _state = MutableStateFlow(
        UiState(
            token = prefs.token ?: "",
            includePrereleases = prefs.includePrereleases,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    // A refresh requested while one is running; replayed when it finishes.
    private var rerun = false
    private var rerunForce = false

    /** Errors of the last GitHub check, kept while only the device side is re-read. */
    private var fetchErrors: Map<String, String> = emptyMap()

    // Reads in order, so an older snapshot never replaces a newer one.
    private val readLock = Mutex()

    /**
     * The screen refreshes on resume, but the install dialog closes before the
     * package manager finishes installing, so that refresh still sees the old
     * version. Listening for the package broadcasts updates the card the moment
     * the install, update or uninstall actually lands.
     */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            viewModelScope.launch { readInstalled() }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        app.registerReceiver(packageReceiver, filter)

        viewModelScope.launch {
            queue.states.collect { updates -> _state.update { it.copy(updates = updates) } }
        }
        viewModelScope.launch {
            queue.states
                .map { all -> all.filterValues { it is UpdateState.Installed }.keys }
                .distinctUntilChanged()
                .collect { readInstalled() }
        }
        refresh()
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(packageReceiver)
    }

    /** [force] = true hits GitHub now (the refresh button); false uses the cache
     *  unless it is stale, so returning to the screen doesn't spend rate limit. */
    fun refresh(force: Boolean = false) {
        if (_state.value.loading) {
            rerun = true
            rerunForce = rerunForce || force
            return
        }
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            // Show the device's state first; GitHub can take seconds.
            readInstalled()
            fetchErrors = repo.fetchRemotes(force)
            readInstalled()
            _state.update { it.copy(loading = false) }
            if (rerun) {
                val again = rerunForce
                rerun = false
                rerunForce = false
                refresh(again)
            }
        }
    }

    /** Re-reads installed versions only, so the cards change without waiting for GitHub. */
    private suspend fun readInstalled() = readLock.withLock {
        val items = repo.installedStatuses(fetchErrors)
        _state.update { it.copy(items = items) }
    }

    /** Queue downloads and installs; apps already in the queue are left alone. */
    fun update(statuses: List<AppStatus>) {
        for (status in statuses) {
            queue.enqueue(
                UpdateRequest(
                    key = status.source.key,
                    label = status.source.displayName,
                    remote = status.remote ?: continue,
                    uninstallFirst = status.source.packageName.takeIf { status.signatureMismatch },
                    isSelf = status.source.key == Sources.SELF.key,
                )
            )
        }
    }

    fun cancel(key: String) = queue.cancel(key)

    fun setToken(value: String) {
        prefs.token = value
        _state.update { it.copy(token = value) }
    }

    fun setIncludePrereleases(value: Boolean) {
        prefs.includePrereleases = value
        _state.update { it.copy(includePrereleases = value) }
        refresh()
    }
}
