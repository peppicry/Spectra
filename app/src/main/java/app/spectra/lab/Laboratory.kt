@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.Catalog
import app.spectra.ui.*
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable fun Laboratory(catalog: Catalog, global: Int?, close: () -> Unit) {
    var values by rememberSaveable { mutableStateOf(listOf(100,100,100,100)) }
    var cells by rememberSaveable { mutableStateOf(identity.map { it.toInt().toString() }) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val coefficient = cells.map { it.replace(',','.').toFloatOrNull()?.takeIf { n -> n in -2f..2f } }
    val valid = coefficient.none { it == null }
    val matrix = remember(values,cells,custom) {
        ColorMatrix(transform(values.first()/100f,values.drop(1).map { it/100f },
            if (custom && valid) coefficient.filterNotNull() else identity))
    }
    val scope = rememberCoroutineScope()
    val saturation = remember { Animatable(100f) }
    ModalBottomSheet(onDismissRequest = close,sheetState = fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s(R.string.lab),style = MaterialTheme.typography.headlineSmall)
            Text(s(R.string.local_only),style = MaterialTheme.typography.bodyMedium)
            Preview(saturation.value.roundToInt(),global,extra = matrix,compact = true)
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState())) {
                val titles = listOf(R.string.contrast,R.string.red,R.string.green,R.string.blue)
                titles.forEachIndexed { index, id ->
                    if (index == 1) Section(R.string.rgb)
                    val title = s(id)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title,Modifier.weight(.35f))
                        Slider(controlledSlider(values[index].toFloat(),200f), { n -> values = values.toMutableList().apply {
                            set(index,n.roundToInt()) } },Modifier.weight(.5f).semantics { contentDescription = title })
                        Text(factor(values[index]),Modifier.padding(start = 10.dp))
                    }
                }
                Toggle(R.string.matrix,custom) { custom = it }
                if (custom) {
                    Text(s(R.string.rgb_hint),style = MaterialTheme.typography.bodySmall)
                    repeat(3) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(3) { col ->
                                val index = row * 3 + col
                                val label = s(R.string.coefficient,row+1,col+1)
                                OutlinedTextField(cells[index], { v ->
                                    if (v.length <= 6) cells = cells.toMutableList().apply { set(index,v) }
                                },Modifier.weight(1f).semantics { contentDescription = label },
                                    isError = coefficient[index] == null, singleLine = true)
                            }
                        }
                    }
                }
                if (catalog.profiles.isNotEmpty() && LocalOptions.current.motion) {
                    Section(R.string.transition)
                    val index = selected.coerceIn(catalog.profiles.indices)
                    Pick(R.string.choose,catalog.profiles.map { it.title() },index) { selected = it }
                    FilledTonalButton({ scope.launch {
                        saturation.animateTo(catalog.profiles[index].value.toFloat(),tween(950))
                    } }) { Text(s(R.string.simulate)) }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({
                    values = List(4) { 100 }
                    cells = identity.map { it.toInt().toString() }
                    scope.launch { saturation.snapTo(100f) }
                }) { Text(s(R.string.restore)) }
                Button(close) { Text(s(R.string.close)) }
            }
        }
    }
}
