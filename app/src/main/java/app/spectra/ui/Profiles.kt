@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.R
import app.spectra.MainModel
import app.spectra.domain.*
import app.spectra.lab.label
import java.util.UUID
import kotlinx.coroutines.launch

@Composable fun Profiles(model: MainModel, catalog: Catalog, snack: SnackbarHostState,
                         assign: (String) -> Unit) {
    fun canAdd(): Boolean {
        if (catalog.profiles.size < app.spectra.data.Json.MAX_PROFILES) return true
        model.notices.tryEmit(R.string.profile_full)
        return false
    }
    val counts = remember(catalog.links) { catalog.links.values.groupingBy { it.profile }.eachCount() }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val display by model.display.collectAsStateWithLifecycle()
    val ctx = LocalResources.current
    val scope = rememberCoroutineScope()
    val pulse = feedback()
    val motion = LocalOptions.current.motion
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    var sharing by rememberSaveable { mutableStateOf<String?>(null) }
    var comparing by rememberSaveable { mutableStateOf<String?>(null) }
    var ambient by rememberSaveable { mutableStateOf(false) }
    val importCopy = rememberProfileImport(model,catalog.find(sharing)) { sharing=null }
    if (ambient) AmbientSuggestion(catalog.profiles,{ ambient=false }) { ambient=false; comparing=it }
    comparing?.let { id ->
        app.spectra.lab.ComparisonSheet(model,catalog,id) { comparing=null }
    }
    LazyVerticalGrid(GridCells.Adaptive(310.dp), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                    FilledTonalButton({ if (canAdd()) editing = "" }, Modifier.heightIn(min = 48.dp)) {
                        Glyph(R.drawable.ic_add); Spacer(Modifier.width(6.dp)); Text(s(R.string.new_profile))
                    }
                    OutlinedButton({ comparing="" },Modifier.heightIn(min=48.dp)) {
                        Glyph(R.drawable.ic_compare)
                        Spacer(Modifier.width(6.dp))
                        Text(s(R.string.compare_profiles))
                    }
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    TextButton({ ambient=true },enabled=catalog.profiles.isNotEmpty()) { Text(s(R.string.ambient_title)) }
                    TextButton(importCopy) { Text(s(R.string.profile_import)) }
                }
                if (catalog.profiles.isEmpty()) EmptyNotice(R.string.empty_profiles,R.drawable.ic_layers,Modifier.padding(top=16.dp))
            }
        }
        items(catalog.profiles, key = { it.id }) { p ->
            val selected = display.active == p.id && display.current == display.colors.snap(p.value)
            val surface by animateColorAsState(if (expressive) lerp(cs.surfaceContainer,profileTones(rgb(p.color)).surface,if (selected) 1f else .72f)
                else if (selected) cs.primaryContainer else cs.surfaceContainer,
                if (motion) tween(180) else snap(), label = "profile")
            val title = p.title()
            val count = counts[p.id] ?: 0
            var menu by remember { mutableStateOf(false) }
            val interaction = remember { MutableInteractionSource() }
            Card(onClick = { pulse(); if (paused) comparing=p.id else model.apply(p.value,p.id) },
                modifier=Modifier.pressMotion(interaction),interactionSource=interaction,
                shape = RoundedCornerShape(if (expressive) 28.dp else 22.dp),
                border=if (expressive && selected) BorderStroke(1.dp,legible(rgb(p.color),surface,3f)) else null,
                colors = CardDefaults.cardColors(containerColor = surface)) {
                Box {
                    if (expressive) CornerMark(p.symbol.facet,profileTones(rgb(p.color)).accent,90)
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val badge = if (expressive) Modifier.size(48.dp).facetBackground(
                            p.symbol.facet,rgb(p.color),!selected)
                            else Modifier.size(44.dp).background(rgb(p.color),CircleShape)
                        Box(badge, contentAlignment = Alignment.Center) {
                            Glyph(p.symbol.icon, tint = ink(rgb(p.color)))
                            androidx.compose.animation.AnimatedVisibility(selected,Modifier.align(Alignment.BottomEnd),
                                enter = scaleIn(if (motion) tween(180) else snap()),
                                exit = scaleOut(if (motion) tween(100) else snap())) {
                                Box(Modifier.size(18.dp).background(cs.primary,CircleShape)
                                    .border(1.dp,surface,CircleShape),contentAlignment = Alignment.Center) {
                                    Glyph(R.drawable.ic_check,tint = cs.onPrimary,modifier=Modifier.size(14.dp))
                                }
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                            Text(listOfNotNull(factor(p.value), if (selected) s(R.string.active) else null,
                                if (catalog.standard == p.id) s(R.string.default_label) else null,
                                if (p.tuning != null) s(R.string.screen_colors) else null,
                                if (count > 0) pluralStringResource(R.plurals.app_count, count, count) else null)
                                .joinToString(" · "), style = (if (expressive) detailStyle else MaterialTheme.typography.bodyMedium)
                                    .copy(fontFeatureSettings = "tnum"),
                                color = legible(cs.onSurfaceVariant,surface))
                        }
                        Action(if (p.favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
                            if (p.favorite) R.string.unfavorite else R.string.favorite,
                            if (p.favorite) legible(cs.primary,surface) else cs.onSurfaceVariant) {
                            pulse()
                            model.profiles { c -> c.copy(profiles = c.profiles.map {
                                if (it.id == p.id) it.copy(favorite = !it.favorite) else it }) }
                        }
                        Box {
                            Action(R.drawable.ic_more_vert, R.string.more) { menu = true }
                            SpectraMenu(menu, { menu = false }) {
                                fun close() { menu = false }
                                SpectraItem(text={ Text(s(R.string.apply)) },icon=R.drawable.ic_check,facet=Facet.PALETTE,onClick={ close(); model.apply(p.value,p.id) },
                                    enabled = display.connection.usable && !paused)
                                SpectraItem(text={ Text(s(R.string.compare_profiles)) },icon=R.drawable.ic_compare,facet=Facet.LAB,onClick={ close(); comparing=p.id })
                                SpectraItem(text={ Text(s(R.string.profile_share)) },icon=R.drawable.ic_file_upload,facet=Facet.DATA,onClick={ close(); sharing=p.id })
                                SpectraItem(text={ Text(s(R.string.edit)) },icon=R.drawable.ic_edit,facet=Facet.GENERAL,onClick={ close(); editing = p.id })
                                SpectraItem(text={ Text(s(R.string.duplicate)) },icon=R.drawable.ic_copy,facet=Facet.DIAGNOSTICS,onClick={
                                    close()
                                    if (!canAdd()) return@SpectraItem
                                    val copy = p.copy(id = UUID.randomUUID().toString(),
                                        name = ctx.getString(R.string.copy_name, title.take(48)), favorite = false)
                                    model.profiles { it.copy(profiles = it.profiles + copy) }
                                })
                                SpectraItem(text={ Text(s(if (p.id == catalog.standard) R.string.standard else R.string.make_default)) },icon=R.drawable.ic_pin,facet=Facet.UPDATES,onClick={
                                    close(); model.profiles { it.copy(standard = p.id) }
                                },enabled = p.id != catalog.standard, trailingIcon = if (p.id == catalog.standard)
                                    ({ Glyph(R.drawable.ic_pin,tint=cs.primary,modifier=Modifier.size(18.dp)) }) else null)
                                SpectraItem(text={ Text(s(R.string.assign)) },icon=R.drawable.ic_apps,facet=Facet.AUTOMATION,onClick={ close(); assign(p.id) })
                                SpectraItem(text={ Text(s(R.string.delete_item), color = cs.error) },icon=R.drawable.ic_remove,facet=Facet.ACCESS,destructive=true,onClick={
                                    close(); deleting = p.id
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { id ->
        val original = catalog.find(id)
        ProfileEditor(original, display.current.takeUnless { display.connection.local }, display.colors.tuning,
            { editing = null }) { updated ->
            model.profiles { c ->
                c.copy(profiles = if (original == null) c.profiles + updated
                    else c.profiles.map { if (it.id == id) updated else it })
            }
            editing = null
        }
    }
    catalog.find(deleting)?.let { p ->
        val bound = catalog.links.any { it.value.profile == p.id && !it.value.copy(profile=null).empty }
        val records by model.data.collectAsStateWithLifecycle()
        val affected = records.schedule.count { it.profile == p.id }
        val message = buildString {
            append(s(R.string.delete_question,p.title()))
            if (bound) append(" " + s(R.string.rule_detach))
            if (affected > 0) append(" " + s(R.string.removed_schedule_count,affected))
        }
        Confirm(s(R.string.delete_item),message,R.string.delete_item,{ deleting = null }) {
            deleting=null
            model.app.launchIO {
                val removal = model.app.repo.deleteProfile(p.id)
                scope.launch {
                    if (snack.showSnackbar(ctx.getString(R.string.deleted), ctx.getString(R.string.undo),
                            duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                        model.app.launchIO { model.app.repo.undoRemoval(removal) }
                    }
                }
            }
        }
    }
}

@Composable private fun ProfileEditor(original: Profile?, global: Int?, current: Tuning,
    close: () -> Unit, save: (Profile) -> Unit) {
    val labels = listOf(R.string.preset0,R.string.preset1,R.string.preset2,R.string.preset3,R.string.preset4,R.string.preset5,R.string.icon_natural)
    val existing = original?.title().orEmpty()
    var name by rememberSaveable { mutableStateOf(existing) }
    var chosenIcon by rememberSaveable { mutableStateOf(original?.symbol) }
    val symbol = chosenIcon ?: if (name.trim().equals("Natural",ignoreCase=true)) Symbol.NATURAL else Symbol.ORIGINAL
    var color by rememberSaveable { mutableIntStateOf(original?.color ?: ACID) }
    var value by rememberSaveable { mutableIntStateOf(original?.value ?: 100) }
    var favorite by rememberSaveable { mutableStateOf(original?.favorite ?: false) }
    var include by rememberSaveable { mutableStateOf(original?.tuning != null) }
    var useCurrent by rememberSaveable { mutableStateOf(original?.tuning == null) }
    val colors = if (useCurrent) current else original?.tuning ?: current
    SpectraSheet(Facet.GENERAL, onDismissRequest = close, sheetState = fullSheetState()) {
        Column(Modifier.padding(horizontal = 16.dp).imePadding().padding(bottom = 14.dp)) {
            SheetTitle(if (original == null) R.string.new_profile else R.string.edit_profile,
                R.drawable.ic_layers,Facet.GENERAL)
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { if (it.length <= 60 && it.none(Char::isISOControl)) name = it },
                    Modifier.fillMaxWidth(), label = { Text(s(R.string.name)) }, singleLine = true)
                Preview(value,global,compact = true)
                Panel { FactorControl(value,{ value = it },{}); Spacer(Modifier.height(16.dp)) }
                Panel {
                    Toggle(R.string.screen_profile,include,s(R.string.current_screen)) {
                        include = it
                        if (it) useCurrent = true
                    }
                    if (include) Text(s(R.string.screen_summary,*colors.levels.map { factor(it) }.toTypedArray()) +
                        colors.edits.takeUnless { it.neutral }?.let { edits ->
                            "\n" + listOfNotNull(s(R.string.edit_color).takeIf { edits.hasColor },
                                s(R.string.edit_light).takeIf { edits.hasLight },
                                s(edits.effect.label).takeIf { edits.effect != Effect.NONE }).joinToString(" · ")
                        }.orEmpty(),
                        Modifier.padding(horizontal=16.dp).padding(bottom=12.dp),
                        color = cs.onSurfaceVariant,style = MaterialTheme.typography.bodyMedium)
                }
                Section(R.string.icon)
                FlowRow {
                    Symbol.entries.forEach { icon ->
                        FilledTonalIconToggleButton(symbol == icon, { chosenIcon = icon }) {
                            Glyph(icon.icon, s(labels[icon.ordinal]))
                        }
                    }
                }
                Section(R.string.color)
                Swatches((swatches + LocalOptions.current.colors + 0xA1A1AA).distinct(), color) { color = it }
                Toggle(R.string.favorite_label,favorite) { favorite = it }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(close) { Text(s(R.string.cancel)) }
                Button({
                    val storedName = if (original != null && name.trim() == existing) original.name else name.trim()
                    save(Profile(original?.id ?: UUID.randomUUID().toString(),storedName,value,symbol,color,favorite,
                        colors.takeIf { include }))
                }, enabled = name.isNotBlank()) { Text(s(R.string.save)) }
            }
        }
    }
}
