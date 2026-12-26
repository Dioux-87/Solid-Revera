package com.music.spotui.ui.navigation

import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppShade

import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.music.spotui.ui.components.MiniPlayer
import app.myspoti.engine.R

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding

/**
 * What re-tapping the tab you are already on does in the official app: Home and Library
 * scroll their list back to the top without reloading anything, Search focuses its field.
 * The bar only sees the tap; the list state and the text field live inside the screens,
 * so the tap is published here and each screen collects its own event.
 */
object TabReselect {
    // replay = 0 + a one-slot buffer: a tap is never held back, and a tap that lands while
    // the screen is not composed is simply dropped rather than replayed on the next visit.
    private val _home = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    private val _library = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    private val _search = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )

    val home: kotlinx.coroutines.flow.SharedFlow<Unit> = _home
    val library: kotlinx.coroutines.flow.SharedFlow<Unit> = _library
    val search: kotlinx.coroutines.flow.SharedFlow<Unit> = _search

    fun emit(route: String) {
        when (route) {
            Routes.Home.route -> _home.tryEmit(Unit)
            Routes.Library.route -> _library.tryEmit(Unit)
            Routes.Search.route -> _search.tryEmit(Unit)
        }
    }
}

@Composable
fun MainBottomNavigation(navController: NavHostController) {

    // Visibility follows the screen actually shown (not flags each screen sets,
    // which raced during transitions and left the mini player over the full one).
    val shownRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val fullScreen = shownRoute == Routes.Player.route || shownRoute == Routes.Queue.route
    val hasTrack = com.music.spotui.di.Graph.currentSongState.title.value.isNotBlank()
    // No motion of its own: the bar sits above the pages, so sliding it while the
    // player rises (or collapses behind it) made one gesture look like two.
    AnimatedVisibility(
        visible = !fullScreen,
        enter = androidx.compose.animation.EnterTransition.None,
        exit = androidx.compose.animation.ExitTransition.None,
        content = {
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    // Settings, Display: the fade over the list (the default), or solid black (from #15).
                    // The Expressive look wears Material's solid tonal surface instead.
                    .then(
                        // Expressive: no full-width surface — the mini player and the tab bar
                        // float as their own pills over the content.
                        if (expressiveLook()) Modifier
                        else if (com.music.spotui.data.preferences.SolidNavBar.on) Modifier.background(AppShade)
                        // Like the official bar: clear above the mini player, near-opaque by the tab icons,
                        // so covers scrolling underneath never compete with the labels.
                        else Modifier.background(Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.3f to AppShade.copy(alpha = 0.7f),
                            0.6f to AppShade.copy(alpha = 0.92f),
                            1f to AppShade,
                        ))
                    )
            ) {

                Column(
                    modifier = Modifier.navigationBarsPadding()
                        .then(if (expressiveLook()) Modifier.padding(bottom = 12.dp) else Modifier),
                ) {

                    AnimatedVisibility(
                        visible = hasTrack,
                        enter = slideInVertically(initialOffsetY = { it }),
                        exit = slideOutVertically(targetOffsetY = { it }),
                        content = {
                            // Beside the rail (large windows, a phone on its side): a capped, centred
                            // capsule, not a bar across a desktop window.
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Box(if (com.music.spotui.ui.components.windowSize().navigationRail) Modifier.widthIn(max = com.music.spotui.ui.components.WindowSize.MaxMiniPlayerWidth) else Modifier) {
                                    MiniPlayer()
                                }
                            }
                        }
                    )



                    Spacer(modifier = Modifier.height(if (expressiveLook()) 10.dp else 4.dp))
                    val tabs = rememberTabNavigation(navController)
                    // Large windows and a phone on its side: the tabs are in the rail at the side (MainNavigationRail).
                    if (!com.music.spotui.ui.components.windowSize().navigationRail) {
                    // Official bar proportions: a 58 dp strip (the gesture inset is added by
                    // navigationBarsPadding above), equal shares edge to edge, so the
                    // tabs spread over the full width instead of clustering in the middle.
                    // Expressive: the bar is a floating pill (Echo Fluid) floating over the
                    // content; its tabs are wide pills when selected, icon-only otherwise.
                    val expressiveBar = expressiveLook()
                    val items = TabItems
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (expressiveBar) Modifier.padding(horizontal = 16.dp).height(66.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                else Modifier.height(NavBarHeight),
                            ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEach { item ->
                                NavBarTab(
                                    iconRes = item.icon,
                                    label = if (expressiveBar && item.route == Routes.Library.route) stringResource(R.string.nav_bar_library_short)
                                        else if (item.labelRes != 0) stringResource(item.labelRes) else item.label,
                                    selected = tabs.selected == item.route,
                                    onClick = { tabs.open(item) },
                                    withPill = !expressiveBar,
                                    onSlotTop = null,
                                )
                            }
                        }
                    }
                    }



                }



            }
        }
    )
}

// Friend activity opens from Home's header (as in Spotify), not from a tab.
/** The tabs, in the order an extension's look sets (`ui.order.nav`) or the app's own. */
private val TabItems: List<Routes>
    get() {
        val tabs = mapOf("home" to Routes.Home, "search" to Routes.Search, "library" to Routes.Library)
        return com.music.spotui.extensions.ExtensionLook.navOrder?.mapNotNull { tabs[it] }?.takeIf { it.size == tabs.size }
            ?: listOf(Routes.Home, Routes.Search, Routes.Library)
    }

/** The tab shown (also on its sub-pages) and what a tap on a tab does; shared by the bar and the rail. */
private class TabNavigation(private val navController: NavHostController, private val state: androidx.compose.runtime.MutableState<String>, private val currentRoute: String?) {
    val selected: String get() = state.value

    fun open(item: Routes) {
        // Standard bottom-tab navigation: each tab keeps its
        // state (no reload, scroll kept) when you come back.
        if (item.route == state.value) {
            if (currentRoute == item.route) {
                // Already on the tab's own page: nothing to reload, only
                // the re-tap shortcut (scroll to top, or focus search).
                TabReselect.emit(item.route)
            } else if (!navController.popBackStack(item.route, inclusive = false)) {
                // On one of its sub-pages: back to its root page first.
                navController.navigate(item.route) { launchSingleTop = true }
            }
        } else {
            state.value = item.route
            navController.navigate(item.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                // Home always opens Home itself (its scroll kept), not the
                // page last left open from it (a playlist, an artist…).
                restoreState = item.route != Routes.Home.route
            }
        }
    }
}

@Composable
private fun rememberTabNavigation(navController: NavHostController): TabNavigation {
    val navStack by navController.currentBackStackEntryAsState()
    val currentRoute = navStack?.destination?.route
    // The tab the user is in, even on one of its sub-pages (album, artist…).
    val selectedTab = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(Routes.Home.route) }
    if (currentRoute in TabItems.map { it.route }) selectedTab.value = currentRoute!!
    return TabNavigation(navController, selectedTab, currentRoute)
}

/**
 * Large windows (tablets, foldables, DeX) and a phone on its side: the three tabs in a rail down
 * the left side instead of a phone bar stretched across the window (or, in landscape, eating a
 * third of its height). Hidden with the bar on the full-screen routes.
 */
@Composable
fun MainNavigationRail(navController: NavHostController) {
    val shownRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    if (shownRoute == Routes.Player.route || shownRoute == Routes.Queue.route) return
    val tabs = rememberTabNavigation(navController)
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(88.dp)
            .background(if (expressiveLook()) MaterialTheme.colorScheme.surfaceContainer else AppShade)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TabItems.forEach { item ->
            Row(Modifier.fillMaxWidth().height(72.dp)) {
                NavBarTab(
                    iconRes = item.icon,
                    label = if (item.labelRes != 0) stringResource(item.labelRes) else item.label,
                    selected = tabs.selected == item.route,
                    onClick = { tabs.open(item) },
                )
            }
        }
    }
}

/** The Expressive look (Settings > Display): the bar then wears the M3 surface and pill. */
@Composable
private fun expressiveLook(): Boolean =
    com.music.spotui.ui.look.LocalLook.current == com.music.spotui.data.preferences.Look.EXPRESSIVE

/**
 * The Expressive bar's indicator: one 64x32 pill that springs between the tabs, centred on
 * each tab's share, at the icon slot's height ([topPx], reported by the tabs in window
 * coordinates minus the bar's own). Drawn behind the tab row; the first placement snaps, the
 * travel springs (ExpressiveMotion.pill).
 */
@Composable
private fun SlidingPill(tabCount: Int, selectedIndex: Int, barWidthPx: Int, topPx: Float, measured: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val pillX = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pillWidthPx = with(density) { 64.dp.toPx() }
    LaunchedEffect(selectedIndex, barWidthPx) {
        if (barWidthPx <= 0) return@LaunchedEffect
        val share = barWidthPx.toFloat() / tabCount
        val target = share * selectedIndex + (share - pillWidthPx) / 2f
        if (!placed) {
            pillX.snapTo(target)
            placed = true
        } else {
            pillX.animateTo(target, com.music.spotui.ui.theme.ExpressiveMotion.pill())
        }
    }
    if (!measured || !placed) return
    Box(
        Modifier
            .offset { androidx.compose.ui.unit.IntOffset(pillX.value.toInt(), topPx.toInt()) }
            .size(width = 64.dp, height = 32.dp)
            .background(scheme.secondaryContainer, RoundedCornerShape(50)),
    )
}

// Official app metrics. Material3's NavigationBarItem measures its icon slot at a
// fixed 24 dp, so a 28 dp Icon there was clipped back down: the bar is drawn by hand.
private val NavBarHeight = 58.dp
private val NavIconSize = 28.dp

/**
 * One tab of the bottom bar: a 28 dp glyph above an 11 sp medium label, the two
 * centred as a single block inside an equal third of the bar's width.
 */
@Composable
private fun RowScope.NavBarTab(
    iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    // The Expressive look only: draw this tab's own pill (the rail), or leave it to the
    // bar's sliding pill and report the slot's top instead (the bottom bar).
    withPill: Boolean = true,
    onSlotTop: ((Float) -> Unit)? = null,
) {
    // Spotify's idle grey, lighter than Color.Gray which read as "disabled". In the Expressive
    // look: Material's bar — a tonal pill behind the selected icon, onSecondaryContainer on it,
    // the labels onSurface / onSurfaceVariant.
    val expressive = expressiveLook()
    val scheme = MaterialTheme.colorScheme
    val tint = if (expressive) {
        if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    } else if (selected) AppText else AppMuted
    val labelTint = if (expressive) {
        if (selected) scheme.onSurface else scheme.onSurfaceVariant
    } else tint
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            // No ripple: the bar is a plain strip of tabs, and the tint is the feedback.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (expressive && !withPill) {
            // Echo Fluid's bottom bar: the selected tab is a wide pill with icon + label,
            // the others are icon-only.
            if (selected) {
                Row(
                    // Unbounded: the pill may be wider than its tab's share (a long label);
                    // clipped text was the bug ("La" of "La tua libreria").
                    Modifier.wrapContentWidth(unbounded = true).clip(CircleShape).background(scheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = null,
                        tint = scheme.onSecondaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = label,
                        color = scheme.onSecondaryContainer,
                        fontSize = 15.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            } else {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp),
                )
            }
        } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (expressive) {
                // Material's active indicator: a 64x32 pill centred on the icon slot.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(width = 64.dp, height = 32.dp)
                        .then(if (onSlotTop != null) Modifier.onGloballyPositioned { onSlotTop(it.positionInWindow().y) } else Modifier),
                ) {
                    if (withPill && selected) {
                        Box(
                            Modifier
                                .size(width = 64.dp, height = 32.dp)
                                .background(scheme.secondaryContainer, RoundedCornerShape(50)),
                        )
                    }
                    Icon(
                        painter = painterResource(id = iconRes),
                        // The label right below already names the tab for TalkBack.
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(NavIconSize),
                    )
                }
            } else {
                Icon(
                    painter = painterResource(id = iconRes),
                    // The label right below already names the tab for TalkBack.
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(NavIconSize),
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                color = labelTint,
                fontSize = 11.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                // Four tabs: a long label (Bibliothèque, with large text) shrinks a little instead of being cut.
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
            )
        }
        }
    }
}
