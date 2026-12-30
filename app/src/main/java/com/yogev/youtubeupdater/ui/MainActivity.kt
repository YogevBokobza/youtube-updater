package com.yogev.youtubeupdater.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogev.youtubeupdater.data.AppStatus
import com.yogev.youtubeupdater.install.UpdateState
import com.yogev.youtubeupdater.notify.Notifications

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifications.ensureChannel(this)
        setContent {
            MaterialTheme {
                UpdaterScreen(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdaterScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<AppStatus>>(emptyList()) }

    val installPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val target = pending
        pending = emptyList()
        if (context.packageManager.canRequestPackageInstalls()) {
            viewModel.update(target)
        }
    }

    fun startUpdate(statuses: List<AppStatus>) {
        if (context.packageManager.canRequestPackageInstalls()) {
            viewModel.update(statuses)
        } else {
            pending = statuses
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )
            installPermissionLauncher.launch(intent)
        }
    }

    fun uninstall(packageName: String) {
        val uri = Uri.fromParts("package", packageName, null)
        // Prefer the direct uninstall confirmation; fall back to the App Info
        // screen (always present on every Android device/OEM) if it doesn't
        // resolve to anything on this device.
        val candidates = listOf(
            Intent(Intent.ACTION_DELETE, uri),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri),
        )
        val pm = context.packageManager
        val intent = candidates.firstOrNull { it.resolveActivity(pm) != null } ?: candidates.last()
        try {
            context.startActivity(intent)
            if (intent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
                android.widget.Toast.makeText(
                    context,
                    "פתחתי את פרטי האפליקציה — לחץ \"הסר התקנה\" שם",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                context,
                "לא ניתן לפתוח מסך הסרה עבור $packageName: ${e.message}",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // A signature-mismatch replace has downloaded the new build and needs the
    // old (wrongly-signed) one removed first.
    LaunchedEffect(Unit) {
        viewModel.uninstallRequests.collect { uninstall(it) }
    }

    // Refresh installed/available state whenever the screen returns to foreground
    // (e.g. after an install or uninstall completes).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = androidx.compose.ui.res.stringResource(com.yogev.youtubeupdater.R.string.app_name)) },
                actions = {
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "רענן")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "הגדרות")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            if (state.loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            val updateAll = state.updateAllItems
            if (updateAll.size > 1) {
                Button(onClick = { startUpdate(updateAll) }, modifier = Modifier.fillMaxWidth()) {
                    Text("עדכן הכל (${updateAll.size})")
                }
                Spacer(Modifier.height(8.dp))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.items, key = { it.source.key }) { status ->
                    AppCard(
                        status = status,
                        update = state.updates[status.source.key],
                        onUpdate = { startUpdate(listOf(status)) },
                        onCancel = { viewModel.cancel(status.source.key) },
                        onConfirm = { context.startActivity(it) },
                        onUninstall = { uninstall(it) },
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            token = state.token,
            includePrereleases = state.includePrereleases,
            onToken = viewModel::setToken,
            onPrerelease = viewModel::setIncludePrereleases,
            onOpenPlayProtect = {
                if (!com.yogev.youtubeupdater.install.PlayProtect.openSettings(context)) {
                    android.widget.Toast.makeText(
                        context,
                        "לא נמצאו הגדרות Play Protect במכשיר",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun AppCard(
    status: AppStatus,
    update: UpdateState?,
    onUpdate: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: (Intent) -> Unit,
    onUninstall: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(status.source.displayName, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "מותקן: " + (
                    status.installedVersion
                        ?: status.previous?.let { "${it.version} (חבילה ישנה)" }
                        ?: "לא מותקן"
                    ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "זמין: " + (status.remote?.version ?: "—") +
                    (status.remote?.patchesVersion?.let { " · patches $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (status.newerBuild) {
                Text(
                    "בילד חדש לאותה גרסה (עדכון patches)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            status.error?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            // The old package name stays installed next to the new one.
            status.previous?.let { previous ->
                val name = "${status.source.displayName} ${previous.version}"
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        previous.removable -> "$name עדיין מותקן ואין בו צורך יותר."
                        status.isInstalled ->
                            "$name עדיין מותקן. עדכן קודם את YouTube ו-YouTube Music, ואז אפשר להסיר אותו."
                        else -> "הגרסה החדשה מותקנת כאפליקציה נפרדת, לצד $name."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                if (previous.removable) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { onUninstall(previous.packageName) }) {
                        Text("הסר $name")
                    }
                }
            }

            // Warn about a non-RE variant and offer to remove it before installing.
            status.conflicts.forEach { conflict ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "מותקנת גרסה אחרת: ${conflict.label}. מומלץ להסיר לפני התקנת RE.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = { onUninstall(conflict.packageName) }) {
                    Text("הסר ${conflict.label}")
                }
            }

            Spacer(Modifier.height(12.dp))

            if (update != null && update.isActive) {
                UpdateProgress(update, onCancel, onConfirm, onUninstall)
            } else {
                if (update is UpdateState.Failed) {
                    Text(
                        update.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                if (status.signatureMismatch && status.remote != null) {
                    Text(
                        "הגרסה המותקנת חתומה אחרת מהבילד הרשמי — נדרשת מחיקה והתקנה מחדש.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        status.signatureMismatch && status.remote != null ->
                            Button(onClick = onUpdate) { Text("מחק והתקן") }
                        status.updateAvailable -> Button(onClick = onUpdate) {
                            Text(if (status.isOnDevice) "עדכן" else "התקן")
                        }
                        status.isInstalled -> Text(
                            if (update is UpdateState.Installed) "הותקן, מעודכן ✓" else "מעודכן",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        else -> Button(onClick = onUpdate, enabled = status.remote != null) {
                            Text("התקן")
                        }
                    }
                }
            }
        }
    }
}

/** What a running update is doing, with the one action that can move it along. */
@Composable
private fun UpdateProgress(
    update: UpdateState,
    onCancel: () -> Unit,
    onConfirm: (Intent) -> Unit,
    onUninstall: (String) -> Unit,
) {
    val text = when (update) {
        UpdateState.Queued -> "ממתין בתור להורדה…"
        is UpdateState.Downloading -> "מוריד… ${(update.progress * 100).toInt()}%"
        UpdateState.WaitingToInstall -> "ההורדה הושלמה. ממתין לתורו להתקנה…"
        is UpdateState.AwaitingUninstall ->
            "ההורדה הושלמה. אשר את מחיקת הגרסה הישנה, וההתקנה תמשיך לבד."
        is UpdateState.AwaitingConfirm -> "ממתין לאישור שלך בחלון ההתקנה…"
        UpdateState.Installing -> "מתקין… אם נפתח חלון של Play Protect, צריך לענות בו."
        UpdateState.Installed, is UpdateState.Failed -> return
    }
    when (update) {
        is UpdateState.Downloading -> LinearProgressIndicator(
            progress = { update.progress },
            modifier = Modifier.fillMaxWidth(),
        )
        UpdateState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> Unit
    }
    Spacer(Modifier.height(4.dp))
    Text(text, style = MaterialTheme.typography.bodySmall)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel) {
            // An install the system already started may finish anyway.
            Text(if (update is UpdateState.Installing) "הפסק להמתין" else "ביטול")
        }
        when (update) {
            is UpdateState.AwaitingConfirm ->
                Button(onClick = { onConfirm(update.confirm) }) { Text("פתח חלון אישור") }
            is UpdateState.AwaitingUninstall ->
                Button(onClick = { onUninstall(update.packageName) }) { Text("מחק את הגרסה הישנה") }
            else -> Unit
        }
    }
}
