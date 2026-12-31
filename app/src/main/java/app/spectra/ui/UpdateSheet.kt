@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.BuildConfig
import app.spectra.MainModel
import app.spectra.R
import app.spectra.updates.*
import java.text.DateFormat
import java.util.Date

@Composable
private fun statusLabel(state: UpdateState, beta: Boolean): String = when (state.stage) {
    Stage.CHECKING -> s(R.string.update_checking)
    Stage.DOWNLOADING -> s(R.string.update_loading,state.progress)
    Stage.READY -> s(R.string.update_ready)
    Stage.CONFIRM -> s(R.string.update_confirm)
    Stage.NO_ACCESS -> s(R.string.update_permission)
    Stage.INSTALLING -> s(R.string.update_installing)
    Stage.WIFI -> s(R.string.update_wifi_wait)
    Stage.STORAGE -> s(R.string.update_storage_wait)
    Stage.PENDING_ASSET -> s(R.string.update_not_ready)
    Stage.INVALID -> s(R.string.update_invalid)
    Stage.INSTALL_ERROR -> s(R.string.update_install_error)
    Stage.RATE_LIMIT -> s(R.string.update_rate_limit)
    Stage.NETWORK_ERROR -> s(R.string.update_error)
    Stage.IDLE -> s(when {
        state.offer != null -> R.string.update_available
        state.checked == 0L -> R.string.update_check_none
        !beta && state.history.none { !it.beta } -> R.string.update_stable_only
        else -> R.string.update_current
    })
}

@Composable
fun UpdateSheet(model: MainModel, options: UpdateOptions, dismiss: () -> Unit) {
    val context = LocalContext.current
    val updater = model.app.updates
    val state by updater.state.collectAsStateWithLifecycle()
    var confirmAuto by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var canInstall by remember { mutableStateOf(context.mayInstall()) }
    var notified by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        notified = allowed
        askedNotifications = true
    }
    fun set(transform: (UpdateOptions) -> UpdateOptions) {
        model.save { it.copy(updates = transform(it.updates)) }
    }
    fun launch(block: () -> Unit) {
        runCatching { block() }.onFailure {
            Toast.makeText(context,R.string.settings_missing,Toast.LENGTH_SHORT).show()
        }
    }
    fun authorize() = launch { context.openInstallSettings() }
    fun history(link: String) = launch { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) }
    LifecycleResumeEffect(Unit) {
        canInstall = context.mayInstall()
        notified = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    LaunchedEffect(requested,state.stage,state.confirmation) {
        val intent = state.confirmation
        if (intent != null && requested) {
            requested = false
            updater.confirmationOpened(intent)
            launch { context.startActivity(intent) }
        } else if (state.stage == Stage.INSTALL_ERROR || state.stage == Stage.INVALID) requested = false
    }
    SpectraSheet(Facet.UPDATES, onDismissRequest = dismiss, sheetState = fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SheetTitle(R.string.updates,R.drawable.ic_file_download,Facet.UPDATES,Modifier.weight(1f))
                Action(R.drawable.ic_close,R.string.close,onClick = dismiss)
            }
            LazyColumn(Modifier.fillMaxWidth(),contentPadding = PaddingValues(top = 8.dp,bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Panel {
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val offer = state.offer
                            Text(s(R.string.update_version_installed,BuildConfig.VERSION_NAME),color = cs.onSurfaceVariant,
                                style=if (expressive) detailStyle else LocalTextStyle.current)
                            if (offer != null) Text(s(R.string.update_version,offer.name),
                                color = cs.primary,style = MaterialTheme.typography.headlineSmall)
                            Text(statusLabel(state,options.beta), style = MaterialTheme.typography.titleMedium,
                                color = if (state.stage in listOf(Stage.INVALID,Stage.NETWORK_ERROR,Stage.INSTALL_ERROR))
                                    cs.error else cs.onSurface)
                            if (state.busy) {
                                if (state.stage == Stage.DOWNLOADING)
                                    LinearProgressIndicator({state.progress/100f},Modifier.fillMaxWidth())
                                else LoadingBar()
                            }
                            if (state.checked > 0) Text(s(R.string.update_check_time,
                                DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(state.checked))),
                                color = cs.onSurfaceVariant, style = detailStyle)
                            if (state.scheduleFailed) Text(s(R.string.update_schedule_error),color = cs.error)
                            if (offer != null && !state.busy && offer.asset != null && state.stage != Stage.INVALID) {
                                Button({
                                    when {
                                        !state.downloaded -> updater.download()
                                        !canInstall -> authorize()
                                        state.confirmation != null -> requested = true
                                        else -> { requested = true; updater.install() }
                                    }
                                }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(s(when {
                                        !state.downloaded -> R.string.update_download
                                        !canInstall -> R.string.update_authorize
                                        else -> R.string.update_install
                                    }))
                                }
                            }
                            FilledTonalButton({ updater.refresh() },Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                enabled = !state.busy && state.confirmation == null) { Text(s(R.string.update_now)) }
                        }
                    }
                }
                item { Section(R.string.update_options) }
                item {
                    Panel {
                        Toggle(R.string.update_auto,options.automatic,s(R.string.update_auto_note)) { v ->
                            set { it.copy(automatic = v) }
                        }
                        Toggle(R.string.update_fetch,options.download,enabled = options.automatic) { v ->
                            set { it.copy(download = v) }
                        }
                        Toggle(R.string.update_wifi,options.wifiOnly) { v -> set { it.copy(wifiOnly = v) } }
                        val active = options.automatic && options.download
                        Toggle(R.string.update_install_auto,options.install,s(R.string.update_install_note),
                            enabled = active) { v ->
                            if (v) confirmAuto = true else set { it.copy(install = false) }
                        }
                        if (active && options.install && !canInstall) {
                            Text(s(R.string.update_permission),Modifier.padding(horizontal = 16.dp),
                                color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            TextButton(::authorize,Modifier.padding(horizontal = 8.dp)) { Text(s(R.string.update_authorize)) }
                        }
                        Toggle(R.string.update_beta,options.beta) { v ->
                            set { it.copy(beta = v) }
                        }
                        if (!notified && options.automatic) {
                            HorizontalDivider(color = cs.outlineVariant)
                            Text(s(R.string.update_alert_hint),Modifier.padding(start=16.dp,end=16.dp,top=12.dp),
                                color = cs.onSurfaceVariant,style = MaterialTheme.typography.bodyMedium)
                            TextButton({
                                val permission = Manifest.permission.POST_NOTIFICATIONS
                                if (!askedNotifications && runCatching {
                                        context.packageManager.getPermissionInfo(permission,0)
                                    }.isSuccess) notifications.launch(permission)
                                else launch { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)) }
                            },Modifier.padding(horizontal = 8.dp)) { Text(s(R.string.update_notify)) }
                        }
                    }
                }
                item {
                    Section(R.string.update_history)
                    TextButton({ history("$REPOSITORY/releases") }) { Text(s(R.string.update_release_page)) }
                }
                items(state.history,key = { it.tag }) { release ->
                    Panel {
                        Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(release.name,style = MaterialTheme.typography.titleMedium,color = cs.primary)
                            if (release.beta) Text(s(R.string.update_label_beta),color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium)
                            if (release.notes.isNotBlank()) Text(release.notes,style = MaterialTheme.typography.bodyMedium)
                            TextButton({ history(release.link) }) { Text(s(R.string.update_release_page)) }
                        }
                    }
                }
            }
        }
    }
    if (confirmAuto) Confirm(s(R.string.update_install_auto),s(R.string.update_install_choice),R.string.ok,
        { confirmAuto = false }) { set { it.copy(install = true) } }
}
