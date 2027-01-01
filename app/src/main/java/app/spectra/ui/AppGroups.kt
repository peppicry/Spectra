@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import java.util.UUID
import kotlinx.coroutines.launch

@Composable internal fun GroupSheet(model: MainModel, book: Catalog, apps: List<Installed>,
                                   icons: LruCache<String, ImageBitmap>, reload: Int, close: () -> Unit) {
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    val g=book.groups.find { it.id==edit }
    var remove by remember { mutableStateOf(false) }
    fun back() { if (edit==null) close() else edit=null }
    SpectraSheet(Facet.AUTOMATION,::back,fullSheetState()) {
        BackHandler(edit!=null) { back() }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.95f).padding(horizontal=16.dp).imePadding().padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(edit!=null) Action(R.drawable.ic_arrow_back,R.string.cancel){ back() }
                SheetTitle(Tool.GROUPS.title,Tool.GROUPS.icon,Tool.GROUPS.facet,Modifier.weight(1f))
                Action(R.drawable.ic_close,R.string.close,onClick=close)
            }
            if(edit==null) {
                Text(s(R.string.group_priority),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
                Button({edit=""},Modifier.fillMaxWidth(),enabled=book.groups.size<64) {
                    Glyph(R.drawable.ic_add)
                    Spacer(Modifier.width(6.dp))
                    Text(s(R.string.new_group))
                }
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(book.groups,key={_,group->group.id}) { i,group ->
                        val profile=book.find(group.profile)
                        val facet=Facet.entries[i%Facet.entries.size]
                        Surface(onClick={edit=group.id},shape=RoundedCornerShape(24.dp),
                            color=if(expressive) tones(facet).surface else cs.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                ToneMark(R.drawable.ic_apps,facet)
                                Column(Modifier.weight(1f)) {
                                    Text(group.name,style=MaterialTheme.typography.titleMedium)
                                    Text((profile?.title() ?: s(R.string.none))+" · "+group.members.size,
                                        style=MaterialTheme.typography.bodyMedium)
                                }
                                SpectraSwitch(group.enabled,{ on ->
                                    model.profiles { c -> c.copy(groups=c.groups.map {
                                        if(it.id==group.id) it.copy(enabled=on) else it
                                    }) }
                                },enabled=profile!=null)
                            }
                        }
                    }
                }
            } else key(edit) {
                var name by rememberSaveable { mutableStateOf(g?.name.orEmpty()) }
                var ref by rememberSaveable { mutableStateOf(g?.profile) }
                var members by rememberSaveable { mutableStateOf<List<String>>(ArrayList(g?.members.orEmpty())) }
                var search by rememberSaveable { mutableStateOf("") }
                var error by remember { mutableStateOf(false) }
                var pending by remember { mutableStateOf(false) }
                val occupied=remember(book.groups,edit) { book.groups.filter { it.id!=edit }.flatMap {it.members}.toSet() }
                val rows=remember(apps,search,occupied,g) {
                    val saved=g?.members.orEmpty().minus(apps.map {it.pkg}.toSet()).map { Installed(it,it,false) }
                    (apps+saved).filter { it.pkg !in occupied && (it.name.contains(search,true) || it.pkg.contains(search,true)) }
                        .sortedByDescending { it.pkg in g?.members.orEmpty() }
                }
                val collision=book.groups.any { it.id!=edit && it.name.equals(name.trim(),true) }
                val choices=listOf(s(R.string.none))+book.profiles.map { it.title() }
                val position=book.profiles.indexOfFirst { it.id==ref }+1
                val label=s(R.string.group_members,members.size)
                val chosen=remember(members){ members.toSet() }
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    item {
                        OutlinedTextField(name,{ if(it.length<=48) name=it },Modifier.fillMaxWidth(),
                            label={ Text(s(R.string.group_name)) },isError=collision,singleLine=true,
                            keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences))
                        Pick(R.string.profiles,choices,position) { ref=book.profiles.getOrNull(it-1)?.id }
                        OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,
                            leadingIcon={ Glyph(R.drawable.ic_search) },label={ Text(label) },shape=CircleShape)
                    }
                    if(rows.isEmpty()) item { EmptyNotice(R.string.no_apps,R.drawable.ic_search) }
                    items(rows,key={it.pkg}) { app ->
                        val marked=app.pkg in chosen
                        val shape = if (expressive) RoundedCornerShape(20.dp) else MaterialTheme.shapes.medium
                        Row(Modifier.fillMaxWidth().heightIn(min=60.dp).clip(shape)
                            .background(if (marked) cs.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .testTag("groupMember").toggleable(marked,role=Role.Checkbox) {
                            members=ArrayList(if(it) members+app.pkg else members-app.pkg)
                        }.padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            val icon = installedIcon(app.pkg,icons,reload)
                            if (icon != null) Image(icon,null,Modifier.size(36.dp))
                            else Box(Modifier.size(36.dp),contentAlignment=Alignment.Center) { Glyph(R.drawable.ic_apps) }
                            Column(Modifier.weight(1f)) {
                                Text(app.name,style=MaterialTheme.typography.titleSmall,
                                    color=if(marked) cs.onPrimaryContainer else cs.onSurface)
                                Text(if(app.pkg in book.links) s(R.string.own_rule) else app.pkg,
                                    style=MaterialTheme.typography.bodySmall,
                                    color=if(marked) cs.onPrimaryContainer else cs.onSurfaceVariant)
                            }
                            Checkbox(marked,null)
                        }
                    }
                    if(g!=null) item {
                        TextButton({remove=true},Modifier.fillMaxWidth()) { Text(s(R.string.delete_item),color=cs.error) }
                    }
                }
                if(error) Text(s(R.string.error_data),color=cs.error)
                if(remove && g!=null) Confirm(g.name,s(R.string.delete_group),R.string.delete_item,{remove=false}) {
                    model.profiles { c-> c.copy(groups=c.groups.filterNot { it.id==g.id }) }
                    remove=false
                    edit=null
                }
                val scope=rememberCoroutineScope()
                FooterActions(R.string.cancel,R.string.save,::back,{
                    pending=true
                    val next=AppGroup(g?.id ?: UUID.randomUUID().toString(),name.trim(),ref,chosen,
                        g?.muted.orEmpty().intersect(chosen),g?.enabled ?: true)
                    scope.launch {
                        try {
                            model.app.repo.catalog { c ->
                                check(g==null || c.groups.find {it.id==g.id}==g)
                                c.putGroup(next)
                            }
                            edit=null
                        } catch(e: kotlinx.coroutines.CancellationException) { throw e }
                        catch(_:Exception){error=true}
                        finally {pending=false}
                    }
                },primaryEnabled=!pending && position>0 && name.isNotBlank() && !collision && members.isNotEmpty())
            }
        }
    }
}
