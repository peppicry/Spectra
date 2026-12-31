@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import java.util.Calendar

@Composable
internal fun ReviewProfiles(review: ProfileImport, catalog: Catalog, finish: (Map<Int,String?>?) -> Unit) {
    val context = LocalContext.current
    if (review.schedule.isEmpty()) {
        // Confirm only after the actual backup has been read.
        SpectraDialog(facet=Facet.DATA,icon=R.drawable.ic_file_download,
            onDismissRequest={ finish(null) },title={ Text(s(R.string.import_profiles)) },
            text={ Text(s(R.string.import_warning)) },
            confirmButton={ Button({ finish(emptyMap()) }) { Text(s(R.string.ok)) } },
            dismissButton={ TextButton({ finish(null) }) { Text(s(R.string.cancel)) } })
        return
    }
    val incoming = review.incoming.profiles
    val choices = listOf(s(R.string.import_choose),s(R.string.time_remove)) +
        remember(incoming,context) { incoming.map { it.title(context) } }
    var selected by rememberSaveable(review) { mutableStateOf(IntArray(review.missing.size)) }
    val formatter = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    SpectraSheet(Facet.DATA,{ finish(null) },fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
            SheetTitle(R.string.import_profiles,R.drawable.ic_file_download,Facet.DATA)
            LazyColumn(Modifier.weight(1f,false),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    Text(s(R.string.import_schedule_warning),style=detailStyle)
                    Text(s(R.string.import_kept,review.kept),Modifier.padding(vertical=8.dp),style=controlTitle)
                }
                items(review.missing.size,key={ review.missing[it].minute }) { index ->
                    val slot = review.missing[index]
                    val time = formatter.format(Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY,slot.minute / 60)
                        set(Calendar.MINUTE,slot.minute % 60)
                    }.time)
                    Panel {
                        Text(time + " · " + (catalog.find(slot.profile)?.title() ?: "—"),
                            Modifier.padding(start=16.dp,top=12.dp,end=16.dp),style=controlTitle)
                        Pick(R.string.import_replace,choices,selected[index]) { next ->
                            selected = selected.copyOf().apply { set(index,next) }
                        }
                    }
                }
            }
            FooterActions(R.string.cancel,R.string.import_profiles,{ finish(null) },{
                finish(review.missing.mapIndexed { i,slot ->
                    slot.minute to incoming.getOrNull(selected[i]-2)?.id
                }.toMap())
            },primaryEnabled=selected.none { it == 0 })
        }
    }
}
