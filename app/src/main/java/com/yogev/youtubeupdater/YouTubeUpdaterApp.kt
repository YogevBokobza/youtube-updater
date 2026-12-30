package com.yogev.youtubeupdater

import android.app.Application
import com.yogev.youtubeupdater.data.InstalledApps
import com.yogev.youtubeupdater.install.ApkInstaller
import com.yogev.youtubeupdater.install.Downloader
import com.yogev.youtubeupdater.install.UpdateQueue
import com.yogev.youtubeupdater.notify.Notifications
import com.yogev.youtubeupdater.work.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay

class YouTubeUpdaterApp : Application() {

    val updateQueue: UpdateQueue by lazy {
        val downloader = Downloader(this)
        UpdateQueue(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            download = { remote, onProgress -> downloader.download(remote, onProgress) },
            awaitUninstalled = { pkg ->
                while (InstalledApps.get(this, pkg) != null) delay(500)
            },
            install = { request, apk, onState ->
                ApkInstaller.install(
                    context = this,
                    apk = apk,
                    label = request.label,
                    // Our own update closes the app, so let the user see it coming.
                    allowSilent = !request.isSelf,
                    onState = onState,
                )
            },
        )
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannel(this)
        WorkScheduler.schedule(this)
    }
}
