@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.Access
import app.spectra.system.Connection
import app.spectra.system.LinkState
import app.spectra.system.linkState

@Composable
internal fun ExpressiveHomeBar(link: Connection, access: () -> Unit, menu: @Composable RowScope.() -> Unit) {
    val state = link.linkState
    val method = when {
        !link.online || link.busy || link.local -> null
        link.method == Access.SHIZUKU && link.uid == 2000 -> "ADB"
        else -> link.activeName()
    }
    val status = when (state) {
        LinkState.CHECKING, LinkState.DEMO -> link.status()
        else -> s(state.label)
    }
    val label = if (method == null) status else "$method · $status"
    val type = MaterialTheme.typography.bodyMedium.copy(fontWeight=FontWeight.Medium)
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    // Measure the localized text with the actual font. Never trade logo width for a longer label.
    val single = measure.measure(label,type,softWrap=false).size
    val split = if (method == null) single else measure.measure("$method\n$status",type,softWrap=false).size
    val accent = state.accent()
    val motion = LocalOptions.current.motion
    BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets)
        .padding(start=16.dp,end=4.dp)) {
        val menuWidth = 48.dp
        val slot = maxWidth - wordmarkWidth - wordmarkGap - menuWidth
        // Two 9 dp insets, an 18 dp icon, a 4 dp gap and rounding room.
        val minimum = 42.dp
        val full = minimum + 20.dp
        val textWidth = with(density) { single.width.toDp() }
        val wraps = textWidth + minimum > slot
        val desired = if (wraps) split else single
        val below = with(density) { desired.width.toDp() + minimum > slot || desired.height.toDp() > 48.dp }
        val available = if (below) maxWidth - 12.dp else slot
        val twoLines = method != null && textWidth + minimum > available
        val chevron = with(density) { (if (twoLines) split.width else single.width).toDp() } + full <= available

        @Composable fun badge() {
            Surface(access,Modifier.widthIn(max=available).testTag("connectionBadge"),
                shape=CircleShape,color=cs.surfaceContainer) {
                Row(Modifier.heightIn(min=40.dp).padding(horizontal=9.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if (link.busy && motion) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    else Glyph(state.icon,tint=accent,modifier=Modifier.size(18.dp))
                    Text(if (twoLines) "$method\n$status" else label,
                        Modifier.weight(1f,false).testTag("connectionText"),style=type,color=cs.onSurface)
                    if (chevron) Glyph(R.drawable.ic_expand_more,tint=cs.onSurfaceVariant,modifier=Modifier.size(16.dp))
                }
            }
        }
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min=if (below) 52.dp else 64.dp),
                verticalAlignment=Alignment.CenterVertically) {
                SpectraWordmark()
                Spacer(Modifier.weight(1f))
                if (!below) badge()
                Row(Modifier.width(menuWidth),verticalAlignment=Alignment.CenterVertically,content=menu)
            }
            if (below) {
                badge()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
