package com.yogev.youtubeupdater.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Coordinates GitHub lookups with the device's installed versions. */
class UpdateRepository(private val context: Context) {

    private val prefs = Prefs(context)

    /** Only the user's own token from Settings — nothing is embedded in the build. */
    private fun client(): GitHubClient = GitHubClient(Http.api(context), prefs.token)

    /** Loads statuses, first refreshing the known releases when [fetchRemotes] finds it due. */
    suspend fun loadStatuses(force: Boolean): List<AppStatus> {
        val errors = fetchRemotes(force)
        // Read the device after the network, which can take seconds: an install
        // that finished meanwhile must not be reported as still pending.
        return installedStatuses(errors)
    }

    /** What is installed right now against the last known releases. No network. */
    suspend fun installedStatuses(errors: Map<String, String> = emptyMap()): List<AppStatus> =
        withContext(Dispatchers.IO) {
            AppStatus.markRemovable(Sources.ALL.map { status(it, errors[it.key]) })
        }

    /**
     * Refreshes the cached releases and returns an error per failed source key.
     * Network is hit only when [force] is set or the cache is older than
     * [MIN_FETCH_INTERVAL_MS] — this keeps us well under GitHub's unauthenticated
     * rate limit (60/h) despite frequent screen resumes: one cycle is about 5 requests.
     */
    suspend fun fetchRemotes(force: Boolean): Map<String, String> {
        val stale = System.currentTimeMillis() - prefs.lastFetch > MIN_FETCH_INTERVAL_MS
        val fetch = force || stale
        if (fetch) prefs.lastFetch = System.currentTimeMillis()
        // One client for the whole cycle so its page cache is shared across
        // sources; YouTube and YouTube Music scan the same j-hc release pages.
        val client = client()
        val errors = mutableMapOf<String, String>()
        for (source in Sources.ALL) {
            val cached = prefs.cachedRemote(source.key)
            // A source with nothing cached (just added, or never resolved) is fetched
            // even inside the interval, so a new card doesn't sit empty for up to
            // 15 minutes. Once per process, so a source with no matching asset
            // doesn't spend a request on every screen resume.
            val firstLook = cached == null && triedUncached.add(source.key)
            if (!fetch && !firstLook) continue
            try {
                val remote = client.resolve(source, prefs.includePrereleases)
                if (remote != null) {
                    prefs.setCachedRemote(source.key, remote)
                } else if (cached == null) {
                    // Say so instead of showing a bare "—": no release (or 404), or
                    // no asset matching the source's pattern.
                    errors[source.key] = "לא נמצא APK מתאים ב-${source.owner}/${source.repo}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The last known remote version stays on screen, with a friendly error.
                errors[source.key] = friendlyError(e)
            }
        }
        return errors
    }

    private fun status(source: UpdateSource, error: String?): AppStatus {
        val installed = InstalledApps.get(context, source.packageName)
        val conflicts = source.conflictingPackages.mapNotNull { pkg ->
            InstalledApps.label(context, pkg)?.let { ConflictPackage(pkg, it) }
        }
        val mismatch = installed != null &&
            source.expectedSignerSha256 != null &&
            run {
                val installedHashes = SignatureCheck.installedSignerHashes(context, source.packageName)
                installedHashes != null && source.expectedSignerSha256.lowercase() !in installedHashes
            }
        val previous = source.previousPackageName?.let { pkg ->
            InstalledApps.get(context, pkg)?.let { PreviousInstall(pkg, it.versionName) }
        }
        return AppStatus(
            source = source,
            installedVersion = installed?.versionName,
            remote = prefs.cachedRemote(source.key),
            error = error,
            conflicts = conflicts,
            signatureMismatch = mismatch,
            installedAt = installed?.lastUpdateTime,
            previous = previous,
        )
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message ?: "שגיאה"
        return if ("403" in msg || "429" in msg) {
            "מגבלת בקשות ל-GitHub. המתן כשעה, או הוסף GitHub Token בהגדרות."
        } else {
            msg
        }
    }

    companion object {
        /** Sources already fetched once in this process while uncached. */
        private val triedUncached: MutableSet<String> =
            java.util.Collections.synchronizedSet(mutableSetOf())

        private const val MIN_FETCH_INTERVAL_MS = 15 * 60 * 1000L // 15 minutes
    }
}
