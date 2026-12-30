package com.yogev.youtubeupdater.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStatusTest {

    private val oldMicroG = PreviousInstall("app.revanced.android.gms", "7.6.2")

    @Test
    fun `only the old MicroG package installed is offered as an update`() {
        val status = microg(installed = null, previous = oldMicroG)
        assertFalse(status.isInstalled)
        assertTrue(status.isOnDevice)
        assertTrue(status.inUpdateAll)
    }

    @Test
    fun `new MicroG next to the old one is up to date`() {
        val status = microg(installed = "8.0.2", previous = oldMicroG)
        assertTrue(status.upToDate)
        assertFalse(status.inUpdateAll)
    }

    @Test
    fun `an app that was never installed is not part of update all`() {
        val status = youtube(installed = null)
        assertTrue(status.updateAvailable)
        assertFalse(status.inUpdateAll)
    }

    @Test
    fun `old MicroG is removable once the new one and YouTube are current`() {
        assertTrue(removable(microg("8.0.2", oldMicroG), youtube("21.35")))
    }

    @Test
    fun `old MicroG stays while YouTube is outdated or unknown`() {
        assertFalse(removable(microg("8.0.2", oldMicroG), youtube("21.30")))
        assertFalse(removable(microg("8.0.2", oldMicroG), youtube("21.35").copy(remote = null)))
    }

    @Test
    fun `old MicroG stays while the new one is missing`() {
        assertFalse(removable(microg(null, oldMicroG), youtube("21.35")))
    }

    @Test
    fun `MicroG asset patterns tell the variants apart`() {
        val universal = Sources.MICROG.fallbackAssetPattern!!
        assertEquals("8.0.2", universal.matchEntire("microg-8.0.2.apk")?.groupValues?.get(1))
        assertFalse(universal.matches("microg-8.0.2-noicon.apk"))
        assertFalse(universal.matches("microg-8.0.2-icon-arm64-v8a.apk"))
        assertFalse(universal.matches("microg-8.0.2-dev.11.apk"))
    }

    private fun removable(vararg statuses: AppStatus): Boolean =
        AppStatus.markRemovable(statuses.toList()).firstNotNullOf { it.previous }.removable

    private fun microg(installed: String?, previous: PreviousInstall?) =
        AppStatus(Sources.MICROG, installed, release("8.0.2"), previous = previous)

    private fun youtube(installed: String?) =
        AppStatus(Sources.YOUTUBE, installed, release("21.35"))

    private fun release(version: String) = RemoteRelease(
        version = version,
        assetName = "x.apk",
        downloadUrl = "",
        sizeBytes = 0,
        sha256 = null,
        notes = null,
        htmlUrl = null,
    )
}
