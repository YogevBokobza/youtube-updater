package com.yogev.youtubeupdater.data

/** A conflicting (non-RE) variant found installed on the device. */
data class ConflictPackage(
    val packageName: String,
    val label: String,
)

/** The app still installed under the package name its older versions used. */
data class PreviousInstall(
    val packageName: String,
    val version: String?,
    /** Nothing we manage needs it any more, so it is safe to offer removing it. */
    val removable: Boolean = false,
)

/** Combined installed + remote state for one monitored app. */
data class AppStatus(
    val source: UpdateSource,
    val installedVersion: String?,
    val remote: RemoteRelease?,
    val error: String? = null,
    val conflicts: List<ConflictPackage> = emptyList(),
    /** Installed build is signed differently than the official one — a plain
     *  update will fail silently; needs uninstall-then-install instead. */
    val signatureMismatch: Boolean = false,
    /** When the installed package was last installed/updated (epoch millis). */
    val installedAt: Long? = null,
    val previous: PreviousInstall? = null,
) {
    val isInstalled: Boolean get() = installedVersion != null

    /** Installed under its current or its previous package name. */
    val isOnDevice: Boolean get() = isInstalled || previous != null

    /**
     * Same app version, but the release was published after the installed copy
     * was put on the device: a rebuild with newer patches (j-hc keeps the
     * YouTube version and bumps only the patch bundle).
     */
    val newerBuild: Boolean
        get() {
            val r = remote ?: return false
            if (installedVersion == null || Versions.compare(r.version, installedVersion) != 0) return false
            val published = r.publishedMillis ?: return false
            val installed = installedAt ?: return false
            return published > installed
        }

    val updateAvailable: Boolean
        get() = remote != null && (Versions.isNewer(remote.version, installedVersion) || newerBuild)

    /** Known to be on the newest build; false when we have nothing to compare with. */
    val upToDate: Boolean get() = isInstalled && remote != null && !updateAvailable

    /** What "update all" covers. A wrongly-signed copy loses its data, so it stays manual. */
    val inUpdateAll: Boolean get() = isOnDevice && updateAvailable && !signatureMismatch

    companion object {
        /**
         * Marks a previous install as removable once its replacement is installed
         * and every installed app that signs in through MicroG is up to date.
         */
        fun markRemovable(statuses: List<AppStatus>): List<AppStatus> {
            val dependentsReady = statuses
                .filter { it.source.usesMicroG && it.isInstalled }
                .all { it.upToDate }
            return statuses.map {
                if (it.previous == null) it
                else it.copy(previous = it.previous.copy(removable = it.isInstalled && dependentsReady))
            }
        }
    }
}
