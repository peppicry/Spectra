@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.Theme

// Popups inherit the color family of the sheet that opened them, including
// nested selectors. Keep the Material components in charge of focus and insets.
internal val LocalFacet = compositionLocalOf<Facet?> { null }

@Composable
internal fun SpectraSheet(facet: Facet, onDismissRequest: () -> Unit, sheetState: SheetState,
                          content: @Composable ColumnScope.() -> Unit) {
    val styled = expressive
    val color = if (styled) lerp(cs.surfaceContainerLow,tones(facet).surface,.22f)
        else BottomSheetDefaults.ContainerColor
    ModalBottomSheet(onDismissRequest=onDismissRequest,sheetState=sheetState,
        containerColor=color,contentColor=if (styled) cs.onSurface else contentColorFor(color),
        shape=if (styled) RoundedCornerShape(topStart=32.dp,topEnd=32.dp) else BottomSheetDefaults.ExpandedShape,
        dragHandle={
            if (styled) BottomSheetDefaults.DragHandle(color=tones(facet).accent)
            else BottomSheetDefaults.DragHandle()
        }) {
        CompositionLocalProvider(LocalFacet provides facet) { content() }
    }
}

@Composable
internal fun ToneMark(icon: Int, facet: Facet, size: Int=36, formed: Boolean=true,
                      color: Color=tones(facet).accent) {
    Box(Modifier.size(size.dp).facetBackground(facet,color,formed),contentAlignment=Alignment.Center) {
        Glyph(icon,tint=ink(color),modifier=Modifier.size((size*.56f).dp))
    }
}

@Composable
internal fun ThemeMark(index: Int) {
    val theme=Theme.entries[index]
    val fill=when (theme) {
        Theme.SYSTEM -> cs.primary
        Theme.LIGHT -> Color.White
        Theme.DARK -> rgb(0x303136)
        Theme.AMOLED -> Color.Black
    }
    val outline=RoundedCornerShape(12.dp)
    Box(Modifier.size(32.dp).background(fill,outline).border(1.dp,cs.outline,outline),
        contentAlignment=Alignment.Center) {
        Glyph(if (theme == Theme.SYSTEM) R.drawable.ic_dynamic else R.drawable.ic_contrast,
            tint=ink(fill),modifier=Modifier.size(18.dp))
    }
}

@Composable
internal fun SpectraMenu(expanded: Boolean, onDismissRequest: () -> Unit,
                         facet: Facet=LocalFacet.current ?: Facet.GENERAL,
                         content: @Composable ColumnScope.() -> Unit) {
    if (!expressive) {
        DropdownMenu(expanded,onDismissRequest,content=content)
        return
    }
    DropdownMenu(expanded,onDismissRequest,shape=RoundedCornerShape(26.dp),
        containerColor=lerp(cs.surfaceContainerHigh,tones(facet).surface,.26f),shadowElevation=3.dp) {
        CompositionLocalProvider(LocalFacet provides facet) { content() }
    }
}

@Composable
internal fun SpectraItem(text: @Composable () -> Unit, onClick: () -> Unit,
                         modifier: Modifier=Modifier, leadingIcon: (@Composable () -> Unit)?=null,
                         trailingIcon: (@Composable () -> Unit)?=null, enabled: Boolean=true,
                         icon: Int?=null, facet: Facet=LocalFacet.current ?: Facet.GENERAL,
                         chosen: Boolean?=null, destructive: Boolean=false) {
    if (!expressive) {
        DropdownMenuItem(text,onClick,modifier,leadingIcon=leadingIcon,trailingIcon=trailingIcon,enabled=enabled)
        return
    }
    val t=tones(facet)
    val highlighted = chosen == true
    val surface = if (highlighted) t.surface else Color.Transparent
    val mark = if (destructive) cs.error else t.accent
    val color = if (highlighted) t.text else cs.onSurface
    DropdownMenuItem(text=text,onClick=onClick,enabled=enabled,
        modifier=modifier.padding(horizontal=7.dp,vertical=1.dp).clip(RoundedCornerShape(18.dp))
            .background(surface).heightIn(min=50.dp).semantics { if (chosen!=null) selected=chosen },
        contentPadding=PaddingValues(horizontal=11.dp,vertical=5.dp),
        colors=MenuDefaults.itemColors(textColor=color,trailingIconColor=t.accent),
        leadingIcon=leadingIcon ?: icon?.let { id ->
            { ToneMark(id,facet,32,color=if (enabled) mark else cs.outline) }
        },
        trailingIcon=trailingIcon ?: if (highlighted) ({ Glyph(R.drawable.ic_check,tint=t.accent) }) else null)
}

@Composable
internal fun SpectraDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit,
                           title: @Composable () -> Unit, text: @Composable () -> Unit,
                           dismissButton: (@Composable () -> Unit)?=null,
                           facet: Facet=LocalFacet.current ?: Facet.DIAGNOSTICS,
                           icon: Int=R.drawable.ic_info) {
    AlertDialog(onDismissRequest=onDismissRequest,confirmButton=confirmButton,dismissButton=dismissButton,
        containerColor=if (expressive) lerp(cs.surfaceContainerHigh,tones(facet).surface,.3f)
            else AlertDialogDefaults.containerColor,
        title={
            if (expressive) Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ToneMark(icon,facet,38)
                Box(Modifier.weight(1f)) { title() }
            } else title()
        },text=text)
}
