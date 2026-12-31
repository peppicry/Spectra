@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.BuildConfig
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private const val EMPTY = "—"
private data class Detail(val label: String, val value: String, val explanation: Int? = null)

// Only read the public version property. Do not query the device serial or dump system properties.
private suspend fun oneUi(): String? = withContext(Dispatchers.IO) {
    safely {
        val args = arrayOf("/system/bin/getprop","ro.build.version.oneui")
        oneUiVersion(localOutput(ProcessBuilder(*args),args,false,1200).trim())
    }
}

@Composable
private fun InfoCard(title: String, icon: Int, background: Color = cs.surfaceContainer,
                     expandable: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val pulse = feedback()
    Card(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,
        colors=CardDefaults.cardColors(containerColor=background,contentColor=cs.onSurface)) {
        Row(Modifier.fillMaxWidth().then(if (expandable) Modifier.clickable { pulse(); open = !open }
            else Modifier).padding(horizontal=18.dp,vertical=16.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if (expressive) FacetIcon(icon,when (icon) {
                R.drawable.ic_link -> Facet.ACCESS
                R.drawable.ic_shield -> Facet.GENERAL
                R.drawable.ic_contrast -> Facet.PALETTE
                R.drawable.ic_settings -> Facet.LAB
                else -> Facet.DATA
            },!expandable || open)
            else Glyph(icon,tint=cs.primary,modifier=Modifier.size(21.dp))
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            if (expandable) Glyph(R.drawable.ic_expand_more,
                label=s(if (open) R.string.section_open else R.string.section_closed),
                modifier=Modifier.rotate(expansionAngle(open)))
        }
        val body: @Composable ColumnScope.() -> Unit = {
            Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=16.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
        }
        if (expandable) Reveal(open,body) else body()
    }
}

@Composable
private fun Fact(detail: Detail, explain: (Detail) -> Unit = {}) {
    val action = detail.explanation != null
    Row(Modifier.fillMaxWidth().heightIn(min=if (action) 48.dp else 30.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(detail.label,Modifier.weight(1f),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
        Text(detail.value,Modifier.weight(1f),textAlign=TextAlign.End,
            style=MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings="tnum"))
        if (action) IconButton({ explain(detail) }) {
            Glyph(R.drawable.ic_info,detail.label,cs.onSurfaceVariant,Modifier.size(19.dp))
        }
    }
}

@Composable
private fun EventItem(event: DisplayEvent, clock: DateFormat) {
    val category = when (event.kind) {
        EventKind.AUTOMATION -> R.string.automation
        EventKind.REQUESTED,EventKind.CONFIRMED,EventKind.WRITE_FAILED,EventKind.READ_FAILED,
        EventKind.READ_RETRY,EventKind.READ_RECOVERED -> R.string.saturation
        else -> R.string.access_detail
    }
    val description = when (event.kind) {
        EventKind.CONNECTED -> s(R.string.diage_connected)
        EventKind.LOST -> s(R.string.diage_lost)
        EventKind.OFFLINE -> s(R.string.diage_offline)
        EventKind.DEMO -> s(R.string.diage_demo)
        EventKind.RECONNECT -> s(R.string.diage_reconnect)
        EventKind.SESSION_RENEWED -> s(R.string.session_renewed)
        EventKind.SESSION_EXPIRED -> s(R.string.session_expired)
        EventKind.SESSION_TIMEOUT -> s(R.string.session_timeout)
        EventKind.REQUESTED -> s(R.string.diage_requested,factor(requireNotNull(event.value)))
        EventKind.CONFIRMED -> s(R.string.diage_confirmed,factor(requireNotNull(event.value)))
        EventKind.WRITE_FAILED -> s(R.string.diage_failed,factor(requireNotNull(event.value)))
        EventKind.READ_FAILED -> s(R.string.diage_read)
        EventKind.READ_RETRY -> s(R.string.diage_retry)
        EventKind.READ_RECOVERED -> s(R.string.diage_recovered,factor(requireNotNull(event.value)))
        EventKind.AUTOMATION -> s(R.string.diage_automation)
    }
    Column(Modifier.padding(vertical=4.dp)) {
        Text(clock.format(Date(event.time))+" · "+s(category),color=cs.onSurfaceVariant,style=MaterialTheme.typography.labelMedium)
        Text(description,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun DiagnosticsScreen(model: MainModel, records: Records, back: () -> Unit) {
    BackHandler(onBack=back)
    val context = LocalContext.current
    val pulse = feedback()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val display by model.display.collectAsStateWithLifecycle()
    val events by model.app.controller.events.collectAsStateWithLifecycle()
    val focus by FocusService.connected.collectAsStateWithLifecycle()
    val decision by model.app.lastRule.collectAsStateWithLifecycle()
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    val c = display.connection
    val busy = c.busy || display.inspecting
    val adjusting = display.applying || display.trialSeconds > 0
    val checks = display.capabilities(focus)
    val locale = LocalConfiguration.current.locales[0]
    val clock = remember(locale) { DateFormat.getTimeInstance(DateFormat.MEDIUM,locale) }
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.MEDIUM,locale) }
    val updated = display.checkedAt?.let { date.format(Date(it)) } ?: EMPTY
    val one by produceState<String?>(null) { value = oneUi() }
    var explanation by remember { mutableStateOf<Detail?>(null) }
    LaunchedEffect(model) {
        if (!busy && !adjusting) model.inspect().join()
    }

    val title = s(R.string.diagnostics)
    val linkTitle = s(R.string.access_detail)
    val capabilityTitle = s(R.string.diag_compatibility)
    val levelsTitle = s(R.string.saturation)
    val techTitle = s(R.string.diag_technical)
    val activeMethod = Detail(s(R.string.access_active),c.activeName())
    val uid = Detail(s(R.string.uid),c.uid?.takeIf { c.online }?.toString() ?: EMPTY)
    val service = Detail(s(R.string.access_service),s(checks.service.label))
    val link = listOf(Detail(s(R.string.access_status),s(c.linkState.label)),
        Detail(s(R.string.access_configured),s(records.prefs.access.label)),activeMethod,uid,service)
    val capabilities = listOf(
        s(R.string.diag_service) to checks.service, s(R.string.diag_permission) to checks.permission,
        s(R.string.diag_read) to checks.read, s(R.string.write) to checks.write,
        s(R.string.diag_restore) to checks.restore, s(R.string.automation) to checks.automation)
    fun number(value: Int?) = value?.let { decimal(it,locale) } ?: EMPTY
    val actual = Detail(s(R.string.diag_saturation),number(display.identified),R.string.diag_actual_info)
    val levels = listOf(
        Detail(s(R.string.requested),number(display.requested.takeUnless { c.local }),R.string.diag_requested_info),
        Detail(s(R.string.confirmed),number(display.confirmed.takeUnless { c.local }),R.string.diag_confirmed_info),
        Detail(s(R.string.previous),number(display.previous.takeUnless { c.local }),R.string.diag_previous_info),
        Detail(s(R.string.original),number(records.original),R.string.diag_original_info))
    val backend = when {
        c.method == Access.ROOT -> s(R.string.root_access)
        c.method == Access.SHIZUKU || c.method == Access.SYSTEM || c.canRequest ||
            c.problem in listOf(Problem.NO_SERVICE,Problem.WRONG_UID,Problem.LOST,
                Problem.SESSION_EXPIRED,Problem.SESSION_TIMEOUT) -> s(R.string.shizuku)
        else -> null
    }
    val panel = androidx.compose.ui.platform.LocalView.current.display
    @Suppress("NewApi")
    val ratio = remember(panel,display.checkedAt) {
        runCatching { panel?.takeIf { it.isHdrSdrRatioAvailable }?.hdrSdrRatio?.takeIf { it.isFinite() && it >= 1f } }.getOrNull()
    }
    val technical = listOfNotNull(
        ratio?.let { Detail(s(R.string.hdr_ratio),String.format(locale,"%.2f×",it)) },
        Detail(s(R.string.diag_model),Build.MODEL),Detail(s(R.string.diag_manufacturer),Build.MANUFACTURER),
        Detail("Android",Build.VERSION.RELEASE),Detail(s(R.string.diag_api),Build.VERSION.SDK_INT.toString()),
        one?.let { Detail("One UI",it) },
        Detail(s(R.string.diag_version),BuildConfig.VERSION_NAME),Detail(s(R.string.diag_build),BuildConfig.VERSION_CODE.toString()),
        activeMethod,uid,backend?.let { Detail(it,service.value) },
        c.colors.shellMax?.let { Detail(s(R.string.shell_base),number(it)) },
        Detail("SurfaceFlinger",s(when {
            busy -> R.string.access_check
            c.online && display.identified != null -> R.string.access_available
            c.online -> checks.read.label
            else -> R.string.unknown
        })),
        Detail(s(R.string.diag_focus),s(if (focus) R.string.access_connected else R.string.access_offline)),
        Detail(s(R.string.diag_updated),updated))

    Scaffold(topBar={
        TopAppBar(title={ Text(title) },navigationIcon={
            Action(R.drawable.ic_arrow_back,R.string.diag_back,onClick=back)
        },actions={
            IconButton({ pulse(); model.inspect() },enabled=!busy && !adjusting,modifier=Modifier.testTag("diagnosticsRefresh")) {
                if (busy) CircularProgressIndicator(Modifier.size(21.dp),strokeWidth=2.dp)
                else Glyph(R.drawable.ic_refresh,s(R.string.diag_refresh))
            }
        },colors=TopAppBarDefaults.topAppBarColors(containerColor=cs.background))
    },containerColor=cs.background,snackbarHost={ MessageHost(snackbar) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=720.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal=16.dp).padding(bottom=24.dp).testTag("diagnosticsScreen"),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(s(R.string.diag_updated)+" · "+updated,Modifier.padding(horizontal=4.dp),
                    color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                Reveal(busy) { LoadingBar() }
                InfoCard(linkTitle,R.drawable.ic_link,cs.surfaceContainerHigh) {
                    ConnectionSummary(c)
                    Fact(link[1])
                    Fact(service)
                    if (c.problem != Problem.NONE) Text(s(c.problem.label),style=MaterialTheme.typography.bodySmall,
                        color=cs.onSurfaceVariant)
                }
                InfoCard(capabilityTitle,R.drawable.ic_shield) {
                    capabilities.forEach { (label,check) ->
                        Row(Modifier.fillMaxWidth().heightIn(min=36.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) { CheckLabel(check) }
                        }
                    }
                    if (c.readAttempt > 0) Text(c.retryHint(),style=MaterialTheme.typography.bodySmall,
                        color=cs.onSurfaceVariant)
                    val hints = listOfNotNull(
                        R.string.diag_write_hint.takeIf { checks.write == Check.UNTESTED },
                        R.string.filter.takeIf { checks.read == Check.INCONCLUSIVE },
                        R.string.unreadable.takeIf { checks.read == Check.FAILED },
                        R.string.shell_hint.takeIf { c.colors.relative },
                        R.string.automation_held.takeIf { paused },
                        R.string.diag_auto_off.takeIf { !records.prefs.automation },
                        R.string.service_required.takeIf { records.prefs.automation && !focus })
                    hints.forEach { Text(s(it),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant) }
                }
                InfoCard(levelsTitle,R.drawable.ic_contrast,cs.surfaceContainerHigh) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(actual.label,style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                            Text(actual.value,Modifier.testTag("diagnosticReading"),color=cs.primary,
                                style=MaterialTheme.typography.displaySmall.copy(fontFeatureSettings="tnum"))
                        }
                        Action(R.drawable.ic_info, R.string.diag_saturation) { explanation=actual }
                    }
                    levels.forEach { item -> Fact(item) { explanation=it } }
                }
                InfoCard(techTitle,R.drawable.ic_settings,expandable=true) {
                    technical.forEach { Fact(it) }
                }
                InfoCard(s(R.string.diag_recent),R.drawable.ic_restart_alt,expandable=true) {
                    Text(s(R.string.diag_events_note),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    decision?.let { last ->
                        val note = when (last.result) {
                            RuleResult.LIMIT -> s(R.string.rule_over_limit,number(last.limit))
                            RuleResult.UNAVAILABLE -> s(R.string.decision_access)
                            RuleResult.UNCONFIRMED -> s(R.string.decision_unconfirmed)
                            RuleResult.UNSAFE -> s(R.string.rule_unsafe)
                            RuleResult.PAUSED -> s(R.string.rule_paused)
                            RuleResult.APPLIED -> s(R.string.decision_applied)
                            RuleResult.MATCHED -> s(R.string.decision_matched)
                            RuleResult.FAILED -> s(R.string.decision_failed)
                        }
                        Text(s(R.string.decision_last,number(last.reading)),style=MaterialTheme.typography.titleSmall)
                        Text(note,style=detailStyle,color=cs.onSurfaceVariant)
                    }
                    if (events.isEmpty() && decision == null) Text(s(R.string.diag_empty))
                    events.forEach { EventItem(it,clock) }
                }
                val reportTitle = "Spectra — $title"
                val copied = s(R.string.diag_copied)
                val failed = s(R.string.diag_copy_failed)
                val capabilityRows = capabilities.map { Detail(it.first,s(it.second.label)) }
                FilledTonalButton({
                    pulse()
                    // Use the same labels and values as the cards. Never export logs or app identifiers.
                    val report = buildString {
                        appendLine(reportTitle)
                        fun section(heading: String, items: List<Detail>) {
                            appendLine()
                            appendLine(heading)
                            items.forEach { appendLine(it.label+" · "+it.value) }
                        }
                        section(linkTitle,link)
                        section(capabilityTitle,capabilityRows)
                        section(levelsTitle,listOf(actual)+levels)
                        section(techTitle,technical.filterNot { it == activeMethod || it == uid })
                    }
                    val success = runCatching {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                            ClipData.newPlainText(reportTitle,report))
                    }.isSuccess
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(if (success) copied else failed)
                    }
                },Modifier.fillMaxWidth().heightIn(min=50.dp).testTag("copyDiagnostics"),enabled=!busy) {
                    Glyph(R.drawable.ic_copy,modifier=Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s(R.string.diag_copy))
                }
            }
        }
    }
    explanation?.let { item ->
        SpectraDialog(facet=Facet.DIAGNOSTICS,icon=R.drawable.ic_info,
        onDismissRequest={ explanation=null },title={ Text(item.label) },
            text={ Text(s(requireNotNull(item.explanation))) },
            confirmButton={ TextButton({ explanation=null }) { Text(s(R.string.ok)) } })
    }
}
