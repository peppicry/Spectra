package app.spectra.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.spectra.R

@Composable
fun SaturationControl(value: Int, select: (Int) -> Unit, finish: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(false) }
    val shown by animateIntAsState(value,
        if (LocalOptions.current.motion) tween(90) else snap(), label = "value")
    val title = s(R.string.manual)
    val label = s(R.string.saturation)
    val pulse = feedback()
    Column(Modifier.padding(horizontal = 18.dp).padding(top = 14.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalIconButton({ pulse(); select(value - 1); finish() }, enabled = value > 0) {
                Glyph(R.drawable.ic_remove, s(R.string.decrement))
            }
            Row(Modifier.weight(1f, fill = false).testTag("manual").clickable(onClickLabel = title) { input = true }
                .padding(horizontal = 4.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(factor(shown), color = cs.primary, style = MaterialTheme.typography.displaySmall.copy(
                    fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f, false))
                Spacer(Modifier.width(6.dp))
                Glyph(R.drawable.ic_edit, title, cs.onSurfaceVariant, Modifier.size(16.dp))
            }
            FilledTonalIconButton({ pulse(); select(value + 1); finish() }, enabled = value < 200) {
                Glyph(R.drawable.ic_add, s(R.string.increment))
            }
        }
        FactorSlider(label,value,cs.primary,Modifier.fillMaxWidth(),finish = finish,change = select)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(factor(0), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(s(R.string.neutral) + " · " + factor(100), color = if (value == 100) cs.primary else cs.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
            Text(factor(200), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
    }
    if (input) PreciseDialog(label,value,Scale.FACTOR,{ input = false }) {
        select(it)
        finish()
    }
}
