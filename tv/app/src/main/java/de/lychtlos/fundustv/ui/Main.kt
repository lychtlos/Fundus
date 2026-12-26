@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.lychtlos.fundustv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Tab

/** Merker der einzelnen Seiten (Fokus, Scrollposition), bleiben beim Wechsel erhalten. */
class Memories {
    val discover = HomeMemory()
    val watch = HomeMemory()
    val favs = HomeMemory()
    val search = SearchMemory()
    val news = HomeMemory()
    val follow = HomeMemory()
}

/**
 * Rahmen für alle Seiten: Menü links (immer erreichbar), rechts die Hauptseite und darüber die Unterseiten.
 * Die Hauptseite bleibt beim Öffnen einer Unterseite bestehen (nichts wird neu aufgebaut): Unterseiten
 * gleiten darüber und beim Zurück wieder weg, die Hauptseite ist sofort da, mit derselben Position.
 */
@Composable
fun Shell(app: AppState, mem: Memories) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rail = app.screen != de.lychtlos.fundustv.Screen.Login
    val railReq = remember { FocusRequester() }
    val baseReq = remember { FocusRequester() }
    val overReq = remember { FocusRequester() }
    val overlay = app.stack.size > 1
    val Cancel = FocusRequester.Cancel
    /**
     * Fokus in den Inhalt der obersten Ebene, mit Prüfung, ob er wirklich ankam. Seiten mit Reihen haben eine feste
     * Steuerfläche; sonst zuletzt markiertes Element, sonst erstes Element. (Die gemerkte Position allein konnte nach
     * schnellem Hin und Her ins Leere zeigen: dann hing der Fokus im Menü fest.)
     */
    fun arrived() = !app.railFocused && (if (app.stack.size > 1) app.overHas else app.baseHas)
    fun tryContent(step: Int): Boolean {
        val lvl = app.stack.size
        val r = if (lvl > 1) overReq else baseReq
        val rows = app.rowsAt[lvl]
        val ways = listOf<() -> Unit>(
            { if (rows != null) rows.requestFocus() else r.restoreFocusedChild() },
            { app.entry?.requestFocus() },
            { r.requestFocus() },
        )
        for (i in ways.indices) { runCatching { ways[(i + step) % ways.size]() }; if (arrived()) return true }
        return false
    }
    val job = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val enterContent: () -> Unit = {
        job[0]?.cancel()
        if (!tryContent(0)) job[0] = scope.launch {
            for (n in 1..8) { kotlinx.coroutines.delay(60); if (arrived() || tryContent(n)) break }
        }
    }
    // nach jedem Tastendruck im Inhalt die aktuelle Position merken (Taste losgelassen = Fokus steht schon)
    fun Modifier.track(r: FocusRequester) = onPreviewKeyEvent { e ->
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) runCatching { r.saveFocusedChild() }
        false
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        app.onLeaveBase = { runCatching { baseReq.saveFocusedChild() } }
        app.recoverFocus = enterContent
        // nach Klick im Menü: Menü schließen, Fokus auf das erste Element der neuen Seite
        app.afterNav = {
            kotlinx.coroutines.CoroutineScope(scope.coroutineContext).launch {
                kotlinx.coroutines.delay(220)
                val e = app.entry
                runCatching { e?.requestFocus() }
                if (!arrived()) enterContent()
            }
        }
        app.openRail = { runCatching { railReq.requestFocus() } }
        onDispose { app.onLeaveBase = null; app.recoverFocus = null; app.afterNav = null; app.openRail = null }
    }
    // zurück auf der Hauptseite: Fokus an die alte Stelle (außer das Menü hat ihn)
    // Beim Schließen der Unterseite springt der Fokus sonst manchmal auf den ersten Menüpunkt (vom Bedientest gefunden).
    LaunchedEffect(overlay) {
        if (overlay || app.backFromRail) { app.backFromRail = false; return@LaunchedEffect }
        repeat(6) { i ->
            if (app.stack.size > 1) return@LaunchedEffect
            tryContent(i / 3)
            kotlinx.coroutines.delay(60)
            if (arrived()) return@LaunchedEffect
        }
    }
    // Hauptseite unter einer fertig eingeblendeten Unterseite nicht zeichnen (spart GPU-Arbeit)
    var covered by remember { mutableStateOf(false) }
    LaunchedEffect(overlay) { if (overlay) { kotlinx.coroutines.delay(420); covered = true } else covered = false }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.fillMaxSize().padding(start = if (rail) 84.dp else 0.dp)) {
            // Hauptseite
            Box(
                Modifier.fillMaxSize()
                    .drawWithContent { if (!covered) drawContent() }
                    .track(baseReq)
                    .onFocusChanged { app.baseHas = it.hasFocus }
                    .focusRequester(baseReq)
                    .focusProperties {
                        enter = { if (app.stack.size > 1) Cancel else FocusRequester.Default }
                        // nur Pfeiltasten begrenzen; Sprünge per Code (neue Seite öffnet) nie blockieren
                        exit = { d ->
                            when (d) {
                                FocusDirection.Left -> if (rail) { baseReq.saveFocusedChild(); railReq } else Cancel
                                FocusDirection.Up, FocusDirection.Down, FocusDirection.Right -> Cancel
                                else -> FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup(),
            ) { androidx.compose.runtime.CompositionLocalProvider(LocalMayFocus provides { app.stack.size == 1 }, LocalLevel provides 1) { MainScreen(app, mem) } }

            // Unterseiten: vorwärts gleitet die neue Seite von rechts herein, zurück gleitet die obere weg
            Box(
                Modifier.fillMaxSize()
                    .track(overReq)
                    .onFocusChanged { app.overHas = it.hasFocus }
                    .focusRequester(overReq)
                    .focusProperties {
                        enter = { FocusRequester.Default }
                        exit = { d ->
                            when (d) {
                                FocusDirection.Left -> if (rail) { overReq.saveFocusedChild(); railReq } else Cancel
                                FocusDirection.Up, FocusDirection.Down, FocusDirection.Right -> Cancel
                                else -> FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup(),
            ) {
                val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
                androidx.compose.animation.AnimatedContent(
                    targetState = if (overlay) app.screen to app.stack.size else null,
                    transitionSpec = {
                        val from = initialState?.second ?: 1
                        val to = targetState?.second ?: 1
                        val inT = androidx.compose.animation.core.tween<Float>(260, easing = ease)
                        val inS = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(300, easing = ease)
                        val outT = androidx.compose.animation.core.tween<Float>(200, easing = androidx.compose.animation.core.FastOutLinearInEasing)
                        val outS = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(240, easing = androidx.compose.animation.core.FastOutLinearInEasing)
                        if (to > from) {
                            (androidx.compose.animation.fadeIn(inT) + androidx.compose.animation.slideInHorizontally(inS) { w -> w / 12 })
                                .togetherWith(androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished)
                                .apply { targetContentZIndex = to.toFloat() }
                        } else {
                            androidx.compose.animation.EnterTransition.None
                                .togetherWith(androidx.compose.animation.fadeOut(outT) + androidx.compose.animation.slideOutHorizontally(outS) { w -> w / 12 })
                                .apply { targetContentZIndex = -to.toFloat() }
                        }
                    },
                    contentKey = { st -> st?.let { (s, d) -> when (s) { is de.lychtlos.fundustv.Screen.Detail -> "d" + s.title.k + d; is de.lychtlos.fundustv.Screen.Provider -> "pv" + s.id + d; is de.lychtlos.fundustv.Screen.Person -> "p" + s.id + d; else -> s.toString() + d } } ?: "none" },
                    label = "screen",
                ) { st ->
                    if (st != null) {
                        val (s, d) = st
                        // jede neue Unterseite holt sich den Fokus (sonst bliebe er unsichtbar auf der Seite darunter)
                        val pageReq = remember { FocusRequester() }
                        var pageHas by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            repeat(15) {
                                kotlinx.coroutines.delay(70)
                                if (pageHas || app.railFocused) return@LaunchedEffect
                                runCatching { pageReq.requestFocus() }
                            }
                        }
                        val openedAt = remember { System.currentTimeMillis() }
                        Box(
                            Modifier.fillMaxSize().background(C.bg)
                                .onPreviewKeyEvent { e ->
                                    val ok = e.key == androidx.compose.ui.input.key.Key.DirectionCenter || e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                                    ok && System.currentTimeMillis() - openedAt < 1200
                                }
                                .onFocusChanged { pageHas = it.hasFocus }.focusRequester(pageReq).focusGroup(),
                        ) { androidx.compose.runtime.CompositionLocalProvider(LocalLevel provides d) {
                            when (s) {
                                de.lychtlos.fundustv.Screen.Main -> Unit
                                de.lychtlos.fundustv.Screen.Login -> LoginScreen(app)
                                is de.lychtlos.fundustv.Screen.Detail -> androidx.compose.runtime.key(s.title.k, d) { DetailScreen(app, s.title) }
                                is de.lychtlos.fundustv.Screen.Provider -> androidx.compose.runtime.key("pv" + s.id, d) { ProviderScreen(app, s) }
                                is de.lychtlos.fundustv.Screen.Person -> androidx.compose.runtime.key("p" + s.id, d) { PersonScreen(app, s) }
                                de.lychtlos.fundustv.Screen.Planner -> PlannerScreen(app)
                                de.lychtlos.fundustv.Screen.Tonight -> TonightScreen(app)
                            } }
                        }
                    }
                }
            }
        }
        if (rail) Rail(app, railReq, enterContent) { app.railFocused = it }
    }
}

/** Hauptbildschirm: Inhalt des gewählten Menüpunkts. */
@Composable
fun MainScreen(app: AppState, mem: Memories) {
    // Menüwechsel: neue Seite steigt leicht auf und blendet ein, die alte bleibt darunter (kein Flackern)
    androidx.compose.animation.AnimatedContent(
        targetState = app.tab,
        transitionSpec = {
            val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
            val down = targetState.ordinal > initialState.ordinal
            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240, easing = ease)) +
                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(300, easing = ease)) { h -> if (down) h / 28 else -h / 28 })
                .togetherWith(androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished)
                .apply { targetContentZIndex = 1f }
        },
        label = "tab",
    ) { t ->
        Box(Modifier.fillMaxSize().background(C.bg)) {
            when (t) {
                Tab.Discover -> DiscoverScreen(app, mem.discover)
                Tab.Search -> SearchScreen(app, mem.search)
                Tab.Watch -> WatchScreen(app, mem.watch)
                Tab.News -> NewsScreen(app, mem.news)
                Tab.Follow -> FollowScreen(app, mem.follow)
                Tab.Favs -> FavScreen(app, mem.favs)
                Tab.Settings -> SettingsScreen(app)
            }
        }
    }
}

private fun iconOf(t: Tab): ImageVector = when (t) {
    Tab.Discover -> Icons.Filled.Home
    Tab.Search -> Icons.Filled.Search
    Tab.Favs -> Icons.Filled.Star
    Tab.Watch -> Icons.Filled.Bookmark
    Tab.News -> Icons.Filled.Notifications
    Tab.Follow -> Icons.Filled.PlayCircle
    Tab.Settings -> Icons.Filled.Settings
}

@Composable
private fun Rail(app: AppState, railReq: FocusRequester, enterContent: () -> Unit, onFocus: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val w by animateDpAsState(if (open) 250.dp else 84.dp, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)), label = "rail")
    Column(
        Modifier
            .width(w)
            .fillMaxHeight()
            .background(if (open) Brush.horizontalGradient(listOf(C.surface, C.surface, C.surface.copy(alpha = 0.92f))) else Brush.horizontalGradient(listOf(C.bg, C.bg)))
            .onFocusChanged { open = it.hasFocus; onFocus(it.hasFocus) }
            // Rechts (auch von den Dienst-Logos) führt zurück in den Inhalt; oben/unten bleibt im Menü
            .focusProperties {
                exit = { d ->
                    when (d) {
                        androidx.compose.ui.focus.FocusDirection.Right -> { enterContent(); androidx.compose.ui.focus.FocusRequester.Cancel }
                        androidx.compose.ui.focus.FocusDirection.Left, androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Down -> androidx.compose.ui.focus.FocusRequester.Cancel
                        else -> androidx.compose.ui.focus.FocusRequester.Default
                    }
                }
            }
            .focusGroup()
            .padding(vertical = 28.dp, horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.height(48.dp).padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (open) Brand(24) else Text("F.", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = C.accent)
        }
        Spacer(Modifier.height(4.dp))
        val main = listOf(Tab.Discover, Tab.Search, Tab.Favs, Tab.Watch, Tab.News, Tab.Follow)
        main.forEach { t -> RailItem(app, t, open, count(app, t), req = if (app.tab == t) railReq else null, toContent = enterContent) }
        // eigene Dienste: Logos, zwei pro Reihe über die ganze Breite; Varianten („with Ads“) nur einmal.
        // Klick öffnet den Katalog des Dienstes. Bereich scrollt, wenn der Platz nicht reicht.
        val mine = remember(app.providers, app.allProviders) {
            app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }
                .groupBy { providerKey(it.name) }.values.map { g -> g.minBy { it.name.length } }
        }
        // Dienste nur im aufgeklappten Menü (zugeklappt wären sie zu klein zum Erkennen).
        // Spaltenzahl (2–4) so gewählt, dass die Logos ohne Scrollen möglichst groß werden.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val gap = 10.dp
            val inner = 250.dp - 28.dp - 8.dp
            val H = maxHeight - 16.dp
            val n = mine.size.coerceAtLeast(1)
            val (cols, sz) = (2..4).map { c ->
                val rows = (n + c - 1) / c
                c to minOf((inner - gap * (c - 1)) / c, (H - gap * (rows - 1)) / rows, 72.dp)
            }.maxBy { it.second.value }
            val alpha by androidx.compose.animation.core.animateFloatAsState(if (open) 1f else 0f, androidx.compose.animation.core.tween(if (open) 220 else 120, if (open) 80 else 0), label = "logos")
            if (open || alpha > 0f) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
                    mine.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEachIndexed { i, p -> ProviderDot(app, p, sz.coerceAtLeast(20.dp), if (i == row.lastIndex) enterContent else null, first = i == 0) }
                        }
                    }
                }
            }
        }
        RailItem(app, Tab.Settings, open, null, label = Tab.Settings.label, req = if (app.tab == Tab.Settings) railReq else null, toContent = enterContent)
    }
}

/** „Netflix Standard with Ads“ → „netflix“, „Amazon Prime Video with Ads“ → „amazonprimevideo“ */
private fun providerKey(n: String) = n.lowercase()
    .replace(Regex("\\b(standard|basic)?\\s*with ads\\b|\\bmit werbung\\b|\\bamazon channel\\b"), "")
    .replace(Regex("[^a-z0-9+]"), "")

/**
 * Pfeil links am linken Rand des Menüs: nichts tun. Ohne diese Sperre sprang der Fokus bei einem Druck zu viel auf die
 * Logos der Dienste (sie liegen etwas weiter links), und „rechts“ lief erst durch die Logos statt zurück in den Inhalt.
 */
private fun Modifier.stopLeft(): Modifier = onPreviewKeyEvent { e -> e.key == androidx.compose.ui.input.key.Key.DirectionLeft }

/** Pfeil rechts auf einem Menüeintrag am rechten Rand: direkt zurück in den Inhalt */
private fun Modifier.toContentOnRight(toContent: (() -> Unit)?): Modifier =
    if (toContent == null) this else onPreviewKeyEvent { e ->
        if (e.key == androidx.compose.ui.input.key.Key.DirectionRight) {
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) toContent()
            true
        } else false
    }

private fun count(app: AppState, t: Tab): Int? = when (t) {
    Tab.Watch -> app.fundus.watchlist().size.takeIf { it > 0 }
    Tab.Follow -> app.fundus.followList().size.takeIf { it > 0 }
    else -> null
}

@Composable
private fun RailItem(app: AppState, t: Tab, open: Boolean, n: Int?, label: String = t.label, req: androidx.compose.ui.focus.FocusRequester? = null, toContent: (() -> Unit)? = null) {
    val sel = app.tab == t
    Surface(
        onClick = { app.toTab(t); app.afterNav?.invoke() },
        modifier = Modifier.fillMaxWidth().height(46.dp).let { if (req != null) it.focusRequester(req) else it }.stopLeft().toContentOnRight(toContent),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (sel) C.accent.copy(alpha = 0.16f) else Color.Transparent,
            contentColor = if (sel) C.accent else C.ink2,
            focusedContainerColor = C.ink,
            focusedContentColor = C.bg,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(iconOf(t), contentDescription = t.label, modifier = Modifier.size(24.dp))
            AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(16.dp))
                    Text(label, fontSize = 16.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
                    if (n != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(n.toString(), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderDot(app: AppState, p: de.lychtlos.fundustv.data.Provider, sz: androidx.compose.ui.unit.Dp, toContent: (() -> Unit)?, first: Boolean = false) {
    Surface(
        onClick = { app.go(de.lychtlos.fundustv.Screen.Provider(p.id, p.name, p.logo)); app.afterNav?.invoke() },
        modifier = Modifier.size(sz).let { if (first) it.stopLeft() else it }.toContentOnRight(toContent),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(sz / 6)),
        colors = ClickableSurfaceDefaults.colors(containerColor = C.surface, focusedContainerColor = C.ink),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        // aktives Logo: deutlicher Rahmen in Akzentfarbe
        border = ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, C.accent), inset = 0.dp, shape = RoundedCornerShape(sz / 6)),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = androidx.tv.material3.Glow(C.accent.copy(alpha = 0.6f), 10.dp)),
    ) {
        if (p.logo != null) coil.compose.AsyncImage(p.logo, p.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(p.name.take(1), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    }
}
