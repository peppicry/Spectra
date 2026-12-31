@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import app.spectra.R
import app.spectra.system.Connection

enum class Page(val label: Int, val icon: Int) {
    HOME(R.string.home, R.drawable.ic_tune), PROFILES(R.string.profiles, R.drawable.ic_layers),
    APPS(R.string.apps, R.drawable.ic_apps), SETTINGS(R.string.settings, R.drawable.ic_settings)
}

internal val wordmarkWidth = 184.dp
internal val wordmarkGap = 8.dp

@Composable
internal fun SpectraWordmark() {
    val name = s(R.string.app_name)
    val prism = painterResource(R.drawable.prism)
    val letters = painterResource(R.drawable.spectra_wordmark)
    val ink = ColorFilter.tint(cs.onSurface)
    Canvas(Modifier.padding(end=wordmarkGap).width(wordmarkWidth).aspectRatio(616f / 122f)
        .testTag("spectraWordmark").semantics { contentDescription = name; heading() }) {
        val unit = size.width / 616f
        // Remove the transparent launcher margins. Keep the two shapes on one shared scale.
        translate(-67f * unit,-67f * unit) {
            with(prism) { draw(Size(268f * unit,268f * unit)) }
        }
        translate(155f * unit,19f * unit) {
            with(letters) { draw(Size(461f * unit,103f * unit),colorFilter=ink) }
        }
    }
}

@Composable
fun Navigation(current: Page, navigate: (Page) -> Unit, snackbar: SnackbarHostState,
               actions: @Composable RowScope.() -> Unit, connection: (@Composable () -> Connection)? = null,
               access: () -> Unit = {}, screen: @Composable (Page, Boolean) -> Unit) {
    val windows = currentWindowAdaptiveInfoV2()
    val wide = windows.windowSizeClass.isWidthAtLeastBreakpoint(600)
    val expanded = windows.windowSizeClass.isWidthAtLeastBreakpoint(840) ||
        wide && !windows.windowSizeClass.isHeightAtLeastBreakpoint(480)
    val short = !windows.windowSizeClass.isHeightAtLeastBreakpoint(480)
    val showLabels = windowWidthDp() >= 360 && LocalDensity.current.fontScale <= 1.05f
    val pulse = feedback()
    BackHandler(current != Page.HOME) { navigate(Page.HOME) }
    Row(Modifier.fillMaxSize()) {
        if (wide) NavigationRail(containerColor = cs.background) {
            Spacer(Modifier.weight(1f))
            Page.entries.forEach { p ->
                NavigationRailItem(p == current, { pulse(); navigate(p) },
                    { Glyph(p.icon, if (short) s(p.label) else null) },
                    modifier = Modifier.testTag("nav_${p.name}"),
                    label = if (short) null else ({ Text(s(p.label)) }),
                    colors = NavigationRailItemDefaults.colors(selectedIconColor = cs.onPrimary,
                        indicatorColor = cs.primary, selectedTextColor = cs.primary))
            }
            Spacer(Modifier.weight(1f))
        }
        // A fixed app bar never measures a collapse range. Attaching its
        // scroll connection would consume upward drags before the page.
        val scroll = if (current == Page.HOME || short) null
            else key(current) { TopAppBarDefaults.exitUntilCollapsedScrollBehavior() }
        val page = Modifier.weight(1f)
        Scaffold(modifier = if (scroll == null) page else page.nestedScroll(scroll.nestedScrollConnection),
            containerColor = cs.background, snackbarHost = { MessageHost(snackbar) },
            topBar = {
                val title = if (current == Page.HOME) R.string.app_name else current.label
                val colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background,
                    scrolledContainerColor = cs.surface)
                if (current == Page.HOME && expressive && connection != null) {
                    ExpressiveHomeBar(connection(),access,actions)
                } else if (scroll == null) {
                    TopAppBar(title = {
                        if (current == Page.HOME) SpectraWordmark()
                        else Text(s(title), style = MaterialTheme.typography.headlineSmall)
                    },
                        colors = colors, actions = {
                            if (current == Page.HOME && connection != null) {
                                if (inlineStatus()) ConnectionBadge(connection(),access)
                                else Action(R.drawable.ic_link,R.string.access_detail,onClick=access)
                            }
                            actions()
                        })
                } else {
                    LargeTopAppBar(title = { Text(s(title), style = MaterialTheme.typography.headlineMedium) },
                        expandedHeight = 114.dp, colors = colors, scrollBehavior = scroll, actions = actions)
                }
            },
            bottomBar = {
                if (!wide && expressive) {
                    FloatingNavigation(current) { pulse(); navigate(it) }
                } else if (!wide) NavigationBar(containerColor = cs.surface, tonalElevation = 0.dp) {
                    Page.entries.forEach { p ->
                        NavigationBarItem(selected = p == current, onClick = { pulse(); navigate(p) },
                            modifier = Modifier.testTag("nav_${p.name}"),
                            icon = { Glyph(p.icon, if (!showLabels && p != current) s(p.label) else null) },
                            label = { Text(s(p.label), style = MaterialTheme.typography.labelSmall,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                            alwaysShowLabel = showLabels,
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = cs.onPrimary,
                                indicatorColor = cs.primary, selectedTextColor = cs.primary))
                    }
                }
            }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                contentAlignment = Alignment.TopCenter) {
                PageHost(current,expanded,screen)
            }
        }
    }
}

internal val LocalPageActive = compositionLocalOf { true }

/** Reuse visited tabs while the activity is visible. A hidden tab has no layout,
 * input or accessibility surface. On stop keep only its saveable state. */
@Composable
internal fun PageHost(current: Page, expanded: Boolean, screen: @Composable (Page, Boolean) -> Unit) {
    val holder = rememberSaveableStateHolder()
    var visited by remember { mutableStateOf(setOf(current)) }
    val focus = LocalFocusManager.current
    val transition = updateTransition(current,label="navigation")
    val duration = if (LocalOptions.current.motion) 180 else 0
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { visited = setOf(current) }
    if (current !in visited) SideEffect { visited = visited + current }
    DisposableEffect(current) { onDispose { focus.clearFocus() } }

    Box(Modifier.widthIn(max=if (expanded) 1100.dp else 740.dp).fillMaxSize().clipToBounds()) {
        for (page in Page.entries) {
            val active = page == current
            if (!active && page !in visited) continue
            key(page) {
                val owner = rememberLifecycleOwner(
                    maxLifecycle = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                val opacity = transition.animateFloat(transitionSpec = {
                    tween(if (targetState == page) duration else duration / 2)
                },label=page.name) { if (it == page) 1f else 0f }
                val visible by remember(opacity) { derivedStateOf { opacity.value > 0f } }
                val slide = if (!active) 0f else if (page > transition.segment.initialState) 1f else -1f
                val layer = if (active) Modifier.zIndex(1f) else Modifier.clearAndSetSemantics {}
                Box(layer.layout { measurable, constraints ->
                    if (!active && !visible) {
                        layout(constraints.minWidth,constraints.minHeight) {}
                    } else {
                        val child = measurable.measure(constraints)
                        layout(child.width,child.height) {
                            child.placeWithLayer(0,0) {
                                alpha = opacity.value
                                translationX = slide * (1f - alpha) * size.width / 14f
                            }
                        }
                    }
                }.fillMaxSize()) {
                    CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalPageActive provides active) {
                        holder.SaveableStateProvider(page.name) { screen(page,expanded) }
                    }
                }
            }
        }
    }
}
