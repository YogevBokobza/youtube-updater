package com.yogev.youtubeupdater.install

import android.content.Intent

/** Where one app's update currently is. An app with no entry has nothing going on. */
sealed interface UpdateState {
    /** Waiting for a free download slot. */
    data object Queued : UpdateState

    data class Downloading(val progress: Float) : UpdateState

    /** Downloaded; another app is being installed first. */
    data object WaitingToInstall : UpdateState

    /** The wrongly-signed installed copy has to be removed before we can install. */
    data class AwaitingUninstall(val packageName: String) : UpdateState

    /** The system wants the user to approve; [confirm] reopens that dialog. */
    data class AwaitingConfirm(val confirm: Intent) : UpdateState

    /** Also covers a Play Protect question, which Android doesn't report to us. */
    data object Installing : UpdateState

    data object Installed : UpdateState

    data class Failed(val message: String) : UpdateState

    val isActive: Boolean get() = this !is Installed && this !is Failed
}
