package com.yogev.youtubeupdater.install

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.yogev.youtubeupdater.notify.Notifications

/** Receives PackageInstaller results and launches the system confirm dialog. */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val label = intent.getStringExtra(ApkInstaller.EXTRA_LABEL) ?: "אפליקציה"

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                } ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                InstallEvents.post(sessionId, InstallEvent.ConfirmationNeeded(confirm))
                if (isInForeground()) {
                    context.startActivity(confirm)
                } else {
                    // Android blocks activity starts from the background.
                    Notifications.confirmInstall(context, label, confirm)
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallEvents.post(sessionId, InstallEvent.Success)
                Notifications.installResult(context, label, success = true, message = null)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED ->
                // The user cancelled: the card says so, no notification needed.
                InstallEvents.post(sessionId, InstallEvent.Failure("ההתקנה בוטלה"))

            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                // Blocked by Play Protect (or a device policy) — guide the user to the setting.
                InstallEvents.post(
                    sessionId,
                    InstallEvent.Failure("נחסם ע\"י Play Protect. אפשר לפתוח את ההגדרה שלו מתוך ההגדרות כאן."),
                )
                Notifications.playProtectBlocked(context, label)
            }

            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                InstallEvents.post(
                    sessionId,
                    InstallEvent.Failure("ההתקנה נכשלה" + (message?.let { ": $it" } ?: "")),
                )
                Notifications.installResult(context, label, success = false, message = message)
            }
        }
    }

    private fun isInForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }
}
