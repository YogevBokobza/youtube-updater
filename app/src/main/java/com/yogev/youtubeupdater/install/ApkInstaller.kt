package com.yogev.youtubeupdater.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Installs an APK via the PackageInstaller session API and waits for the result,
 * which arrives through [InstallResultReceiver].
 *
 * From Android 12 the system may skip its confirmation dialog when we update an
 * app that we installed. It decides; when it wants the dialog we get a
 * confirmation request exactly as before.
 */
object ApkInstaller {

    const val EXTRA_LABEL = "extra_label"

    /** PackageInstaller reports 0.8 once an APK is handed over, more once it installs. */
    private const val PROGRESS_HANDED_OVER = 0.81f

    private var leftoversCleared = false

    /** Installs run one at a time (see [UpdateQueue]). Throws when the install fails. */
    suspend fun install(
        context: Context,
        apk: File,
        label: String,
        allowSilent: Boolean,
        onState: (UpdateState) -> Unit,
    ) {
        val installer = context.packageManager.packageInstaller
        clearLeftovers(installer)

        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        if (allowSilent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        val events = InstallEvents.open(sessionId)
        val progress = progressCallback(sessionId)
        installer.registerSessionCallback(progress, Handler(Looper.getMainLooper()))
        try {
            withContext(Dispatchers.IO) { writeAndCommit(context, installer, sessionId, apk, label) }
            for (event in events) {
                when (event) {
                    is InstallEvent.ConfirmationNeeded ->
                        onState(UpdateState.AwaitingConfirm(event.confirm))
                    InstallEvent.Progressing -> onState(UpdateState.Installing)
                    InstallEvent.Success -> return
                    is InstallEvent.Failure -> throw IOException(event.message)
                }
            }
        } catch (e: Exception) {
            // Cancelled or failed: free the staged copy. Throws if already final.
            runCatching { installer.abandonSession(sessionId) }
            throw e
        } finally {
            installer.unregisterSessionCallback(progress)
            InstallEvents.close(sessionId)
        }
    }

    private fun writeAndCommit(
        context: Context,
        installer: PackageInstaller,
        sessionId: Int,
        apk: File,
        label: String,
    ) {
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("package", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }

            val callback = Intent(context, InstallResultReceiver::class.java).apply {
                putExtra(EXTRA_LABEL, label)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
            session.commit(pending.intentSender)
        }
    }

    /** The only sign that the user approved the dialog and the install is running. */
    private fun progressCallback(ownSessionId: Int) = object : PackageInstaller.SessionCallback() {
        override fun onProgressChanged(sessionId: Int, progress: Float) {
            if (sessionId == ownSessionId && progress > PROGRESS_HANDED_OVER) {
                InstallEvents.post(sessionId, InstallEvent.Progressing)
            }
        }

        override fun onCreated(sessionId: Int) = Unit
        override fun onBadgingChanged(sessionId: Int) = Unit
        override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
        override fun onFinished(sessionId: Int, success: Boolean) = Unit
    }

    /**
     * Drops sessions a previous process left unanswered (the user walked away from
     * the dialog). Each one keeps a full copy of its APK on the device. Done on the
     * first install rather than at startup, when a dialog could still be open.
     */
    private fun clearLeftovers(installer: PackageInstaller) {
        if (leftoversCleared) return
        leftoversCleared = true
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
    }
}
