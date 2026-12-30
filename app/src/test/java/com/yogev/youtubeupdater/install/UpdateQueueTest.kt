package com.yogev.youtubeupdater.install

import com.yogev.youtubeupdater.data.RemoteRelease
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateQueueTest {

    /** Downloads and installs that finish only when the test says so. */
    private class Fake(scope: TestScope) {
        val downloads = mutableMapOf<String, CompletableDeferred<File>>()
        val installs = mutableMapOf<String, CompletableDeferred<Unit>>()
        val uninstalls = mutableMapOf<String, CompletableDeferred<Unit>>()

        val queue = UpdateQueue(
            scope = scope.backgroundScope,
            download = { remote, _ ->
                CompletableDeferred<File>().also { downloads[remote.assetName] = it }.await()
            },
            awaitUninstalled = { pkg ->
                CompletableDeferred<Unit>().also { uninstalls[pkg] = it }.await()
            },
            install = { request, _, _ ->
                CompletableDeferred<Unit>().also { installs[request.key] = it }.await()
            },
        )

        fun add(key: String, uninstallFirst: String? = null, isSelf: Boolean = false) =
            queue.enqueue(UpdateRequest(key, key, release(key), uninstallFirst, isSelf))

        fun downloaded(key: String) = downloads.getValue(key).complete(File(key))
        fun state(key: String) = queue.states.value[key]
    }

    @Test
    fun `downloads two at a time and queues the rest`() = runTest {
        val fake = Fake(this)
        listOf("a", "b", "c").forEach { fake.add(it) }
        runCurrent()
        assertEquals(setOf("a", "b"), fake.downloads.keys)
        assertEquals(UpdateState.Queued, fake.state("c"))

        fake.downloaded("a")
        runCurrent()
        assertEquals(setOf("a", "b", "c"), fake.downloads.keys)
    }

    @Test
    fun `installs one at a time`() = runTest {
        val fake = Fake(this)
        listOf("a", "b").forEach { fake.add(it) }
        runCurrent()
        fake.downloaded("a")
        fake.downloaded("b")
        runCurrent()
        assertEquals(setOf("a"), fake.installs.keys)
        assertEquals(UpdateState.WaitingToInstall, fake.state("b"))

        fake.installs.getValue("a").complete(Unit)
        runCurrent()
        assertEquals(UpdateState.Installed, fake.state("a"))
        assertEquals(UpdateState.Installing, fake.state("b"))
    }

    @Test
    fun `a failed install does not stop the next one`() = runTest {
        val fake = Fake(this)
        listOf("a", "b").forEach { fake.add(it) }
        runCurrent()
        fake.downloaded("a")
        fake.downloaded("b")
        runCurrent()
        fake.installs.getValue("a").completeExceptionally(IOException("no space"))
        runCurrent()
        assertEquals(UpdateState.Failed("no space"), fake.state("a"))
        assertEquals(UpdateState.Installing, fake.state("b"))
    }

    @Test
    fun `the updater itself installs last`() = runTest {
        val fake = Fake(this)
        fake.add("self", isSelf = true)
        fake.add("a")
        runCurrent()
        fake.downloaded("self")
        runCurrent()
        assertTrue(fake.installs.isEmpty())

        fake.downloaded("a")
        runCurrent()
        assertEquals(setOf("a"), fake.installs.keys)
        fake.installs.getValue("a").complete(Unit)
        runCurrent()
        assertEquals(setOf("a", "self"), fake.installs.keys)
    }

    @Test
    fun `cancel frees the slot and the app can be queued again`() = runTest {
        val fake = Fake(this)
        listOf("a", "b", "c").forEach { fake.add(it) }
        runCurrent()
        fake.queue.cancel("a")
        fake.add("a")
        runCurrent()
        assertEquals(setOf("a", "b", "c"), fake.downloads.keys)
        assertEquals(UpdateState.Queued, fake.state("a"))
    }

    @Test
    fun `cancelling a stuck uninstall lets the next app install`() = runTest {
        val fake = Fake(this)
        fake.add("a", uninstallFirst = "pkg")
        fake.add("b")
        runCurrent()
        fake.downloaded("a")
        fake.downloaded("b")
        runCurrent()
        assertEquals(UpdateState.AwaitingUninstall("pkg"), fake.state("a"))

        fake.queue.cancel("a")
        runCurrent()
        assertEquals(null, fake.state("a"))
        assertEquals(setOf("b"), fake.installs.keys)
    }

    @Test
    fun `cancelling a stuck install lets the next app install`() = runTest {
        val fake = Fake(this)
        listOf("a", "b").forEach { fake.add(it) }
        runCurrent()
        fake.downloaded("a")
        fake.downloaded("b")
        runCurrent()
        assertEquals(UpdateState.Installing, fake.state("a"))

        fake.queue.cancel("a")
        runCurrent()
        assertEquals(null, fake.state("a"))
        assertEquals(UpdateState.Installing, fake.state("b"))
    }

    @Test
    fun `a second tap on a running update is ignored`() = runTest {
        val fake = Fake(this)
        fake.add("a")
        runCurrent()
        val first = fake.downloads.getValue("a")
        fake.add("a")
        runCurrent()
        assertTrue(first === fake.downloads.getValue("a"))
    }

    private companion object {
        fun release(name: String) = RemoteRelease(
            version = "1.0",
            assetName = name,
            downloadUrl = "",
            sizeBytes = 0,
            sha256 = null,
            notes = null,
            htmlUrl = null,
        )
    }
}
