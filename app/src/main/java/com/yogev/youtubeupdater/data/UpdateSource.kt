package com.yogev.youtubeupdater.data

import android.os.Build

/**
 * A monitored app: where its releases live on GitHub, how to recognise the right
 * APK asset, and which installed package it maps to on the device.
 */
data class UpdateSource(
    val key: String,
    val displayName: String,
    val packageName: String,
    /** Package name older versions used. Android treats it as a separate app. */
    val previousPackageName: String? = null,
    /** Signs in through MicroG, so an outdated copy may need the previous MicroG. */
    val usesMicroG: Boolean = false,
    val owner: String,
    val repo: String,
    val assetPattern: Regex,
    /** Used for a release that has no asset matching [assetPattern]. */
    val fallbackAssetPattern: Regex? = null,
    val mode: Mode,
    /** How many release pages to scan (SCAN mode only). */
    val scanPages: Int = 1,
    val perPage: Int = 30,
    /** Other (non-RE) variants of this app to offer removing before install. */
    val conflictingPackages: List<String> = emptyList(),
    /**
     * SHA-256 of the official build's signing certificate. When the installed
     * app at [packageName] is signed differently (e.g. a pre-RE legacy build
     * that happens to share the same package name), a plain update would fail
     * silently — we detect it and require uninstall-then-install instead.
     */
    val expectedSignerSha256: String? = null,
    /** Patch bundle repo named in the release notes, used to show its version. */
    val patchesRepo: String? = null,
) {
    enum class Mode { LATEST, SCAN }
}

object Sources {

    /** Null under JVM unit tests, where there is no device. */
    private val deviceAbis: List<String> = Build.SUPPORTED_ABIS.orEmpty().toList()

    private const val MORPHE_PATCHES = "MorpheApp/morphe-patches"

    /**
     * YouTube Morphe (patched YouTube). Built by j-hc's CI, where each release
     * carries only a subset of apps, so the youtube-morphe APK is rarely in
     * `releases/latest` — we scan the recent releases instead.
     *
     * Package name confirmed from the Morphe-patched APK manifest.
     */
    val YOUTUBE = UpdateSource(
        key = "youtube",
        displayName = "YouTube Morphe",
        packageName = "app.morphe.android.youtube",
        usesMicroG = true,
        owner = "j-hc",
        repo = "revanced-magisk-module",
        assetPattern = Regex("""^youtube-morphe-v(.+)-all\.apk$"""),
        mode = UpdateSource.Mode.SCAN,
        scanPages = 3,
        perPage = 30,
        expectedSignerSha256 = "637c226c67aec0cdbc6f49cd476d5247f999122606286273e16233a913a088b4",
        patchesRepo = MORPHE_PATCHES,
    )

    /**
     * YouTube Music Morphe. Same rotating-release repo as YouTube Morphe, but
     * this app ships one APK per CPU architecture (no universal "-all" build) —
     * pick the variant matching the device.
     */
    private val musicAbiToken: String =
        if ("arm64-v8a" in deviceAbis) "arm64-v8a" else "arm-v7a"

    val MUSIC = UpdateSource(
        key = "music",
        displayName = "YouTube Music Morphe",
        packageName = "app.morphe.android.apps.youtube.music",
        usesMicroG = true,
        owner = "j-hc",
        repo = "revanced-magisk-module",
        assetPattern = Regex("""^music-morphe-v(.+)-$musicAbiToken\.apk$"""),
        mode = UpdateSource.Mode.SCAN,
        scanPages = 3,
        perPage = 30,
        expectedSignerSha256 = "637c226c67aec0cdbc6f49cd476d5247f999122606286273e16233a913a088b4",
        patchesRepo = MORPHE_PATCHES,
    )

    /**
     * Gboard patched with jasonwu1994/Gboard-patches. That project ships only
     * the patch bundle, so our own builder repo (a j-hc builder fork) patches
     * Gboard in CI and releases the APK. Its default "Package Rename" patch
     * gives it its own package, so it installs next to the stock Gboard.
     * Builds are arm64-v8a only: the patches support no other ABI.
     */
    val GBOARD = UpdateSource(
        key = "gboard",
        displayName = "Gboard Patches",
        packageName = "dev.jason.com.google.android.inputmethod.latin",
        owner = "YogevBokobza",
        repo = "gboard-morphe-builder",
        assetPattern = Regex("""^gboard-patches-v(.+)-arm64-v8a\.apk$"""),
        mode = UpdateSource.Mode.LATEST,
        // The builder signs with the same j-hc key as the Morphe builds.
        expectedSignerSha256 = "637c226c67aec0cdbc6f49cd476d5247f999122606286273e16233a913a088b4",
        patchesRepo = "jasonwu1994/Gboard-patches",
    )

    /** ABI part of the MicroG asset name, or null when only the universal APK fits. */
    private val microgAbiToken: String? =
        listOf("arm64-v8a", "armeabi-v7a").firstOrNull { it in deviceAbis }

    private val microgUniversal = Regex("""^microg-([0-9][0-9.]*)\.apk$""")

    /**
     * MicroG RE — clean tag-per-version releases. The per-ABI APK is under half
     * the size of the universal one.
     *
     * 8.0 changed the package name, so it installs next to 7.x instead of
     * replacing it. Apps patched with Morphe patches older than 2.8.0 still use 7.x.
     */
    val MICROG = UpdateSource(
        key = "microg",
        displayName = "MicroG RE",
        packageName = "app.morphe.android.gms",
        previousPackageName = "app.revanced.android.gms",
        owner = "MorpheApp",
        repo = "MicroG-RE",
        assetPattern = microgAbiToken
            ?.let { Regex("""^microg-([0-9][0-9.]*)-icon-$it\.apk$""") }
            ?: microgUniversal,
        fallbackAssetPattern = microgUniversal,
        mode = UpdateSource.Mode.LATEST,
        conflictingPackages = listOf(
            "com.mgoogle.android.gms", // Vanced microG
            "org.microg.gms",          // standard microG
        ),
        expectedSignerSha256 = "0b6c9515afb195fac59601696ba0a7907a0b217ccf720b43148427ccf64343e7",
    )

    /** The updater itself — enables in-app self-update from its own releases. */
    val SELF = UpdateSource(
        key = "self",
        displayName = "מעדכן YouTube (האפליקציה)",
        packageName = "com.yogev.youtubeupdater",
        owner = "YogevBokobza",
        repo = "youtube-updater",
        assetPattern = Regex("""^youtube-updater-v(.+)\.apk$"""),
        mode = UpdateSource.Mode.LATEST,
    )

    val ALL = listOf(YOUTUBE, MUSIC, MICROG, GBOARD, SELF)

    fun byKey(key: String): UpdateSource? = ALL.firstOrNull { it.key == key }
}
