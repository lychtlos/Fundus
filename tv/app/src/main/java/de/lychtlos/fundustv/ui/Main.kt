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
    val search = SearchMemory()
}

/** Rahmen für alle Seiten: Menü links (immer erreichbar), Inhalt rechts. */
@Composable
fun Shell(app: AppState, rail: Boolean, content: @Composable () -> Unit) {
    // Menü liegt über dem Inhalt: beim Aufklappen wird der Inhalt nicht neu angeordnet (flüssiger)
    val railReq = remember { androidx.compose.ui.focus.FocusRequester() }
    val contentReq = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        // Inhalt: Hoch/Runter verlassen den Inhalt nie (kein Sprung ins Menü), Links am Rand öffnet das Menü
        Box(
            Modifier.fillMaxSize().padding(start = if (rail) 84.dp else 0.dp)
                .focusRequester(contentReq)
                .focusProperties {
                    // zurück aus dem Menü: genau dort weiter, wo man den Inhalt verlassen hat
                    enter = { if (contentReq.restoreFocusedChild()) androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default }
                    exit = { d ->
                        when (d) {
                            androidx.compose.ui.focus.FocusDirection.Left -> if (rail) { contentReq.saveFocusedChild(); railReq } else androidx.compose.ui.focus.FocusRequester.Default
                            androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Down -> androidx.compose.ui.focus.FocusRequester.Cancel
                            else -> androidx.compose.ui.focus.FocusRequester.Default
                        }
                    }
                }
                .focusGroup(),
        ) { content() }
        if (rail) Rail(app, railReq, contentReq)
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
                Tab.News -> NewsScreen(app)
                Tab.Follow -> FollowScreen(app)
                Tab.Settings -> SettingsScreen(app)
            }
        }
    }
}

private fun iconOf(t: Tab): ImageVector = when (t) {
    Tab.Discover -> Icons.Filled.Home
    Tab.Search -> Icons.Filled.Search
    Tab.Watch -> Icons.Filled.Bookmark
    Tab.News -> Icons.Filled.Notifications
    Tab.Follow -> Icons.Filled.PlayCircle
    Tab.Settings -> Icons.Filled.Settings
}

@Composable
private fun Rail(app: AppState, railReq: androidx.compose.ui.focus.FocusRequester, contentReq: androidx.compose.ui.focus.FocusRequester) {
    var open by remember { mutableStateOf(false) }
    val w by animateDpAsState(if (open) 250.dp else 84.dp, androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)), label = "rail")
    Column(
        Modifier
            .width(w)
            .fillMaxHeight()
            .background(if (open) Brush.horizontalGradient(listOf(C.surface, C.surface, C.surface.copy(alpha = 0.92f))) else Brush.horizontalGradient(listOf(C.bg, C.bg)))
            .onFocusChanged { open = it.hasFocus }
            // Rechts (auch von den Dienst-Logos) führt zurück in den Inhalt; oben/unten bleibt im Menü
            .focusProperties {
                exit = { d ->
                    when (d) {
                        androidx.compose.ui.focus.FocusDirection.Right -> contentReq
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
        val main = listOf(Tab.Discover, Tab.Search, Tab.Watch, Tab.News, Tab.Follow)
        main.forEach { t -> RailItem(app, t, open, count(app, t), req = if (app.tab == t) railReq else null, contentReq = contentReq) }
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
                            row.forEachIndexed { i, p -> ProviderDot(app, p, sz.coerceAtLeast(20.dp), if (i == row.lastIndex) contentReq else null) }
                        }
                    }
                }
            }
        }
        RailItem(app, Tab.Settings, open, null, label = app.user?.name?.ifEmpty { null } ?: Tab.Settings.label, req = if (app.tab == Tab.Settings) railReq else null, contentReq = contentReq)
    }
}

/** „Netflix Standard with Ads“ → „netflix“, „Amazon Prime Video with Ads“ → „amazonprimevideo“ */
private fun providerKey(n: String) = n.lowercase()
    .replace(Regex("\\b(standard|basic)?\\s*with ads\\b|\\bmit werbung\\b|\\bamazon channel\\b"), "")
    .replace(Regex("[^a-z0-9+]"), "")

/** Pfeil rechts auf einem Menüeintrag am rechten Rand: direkt zurück in den Inhalt */
private fun Modifier.toContentOnRight(contentReq: androidx.compose.ui.focus.FocusRequester?): Modifier =
    if (contentReq == null) this else onPreviewKeyEvent { e ->
        if (e.key == androidx.compose.ui.input.key.Key.DirectionRight) {
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { contentReq.requestFocus() }
            true
        } else false
    }

private fun count(app: AppState, t: Tab): Int? = when (t) {
    Tab.Watch -> app.fundus.watchlist().size.takeIf { it > 0 }
    Tab.Follow -> app.fundus.followList().size.takeIf { it > 0 }
    else -> null
}

@Composable
private fun RailItem(app: AppState, t: Tab, open: Boolean, n: Int?, label: String = t.label, req: androidx.compose.ui.focus.FocusRequester? = null, contentReq: androidx.compose.ui.focus.FocusRequester? = null) {
    val sel = app.tab == t
    Surface(
        onClick = { app.toTab(t) },
        modifier = Modifier.fillMaxWidth().height(46.dp).let { if (req != null) it.focusRequester(req) else it }.toContentOnRight(contentReq),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (sel) C.accent.copy(alpha = 0.16f) else Color.Transparent,
            contentColor = if (sel) C.accent else C.ink2,
            focusedContainerColor = C.ink,
            focusedContentColor = C.bg,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(iconOf(t), contentDescription = t.label, modifier = Modifier.size(24.dp))
            AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(16.dp))
                    Text(label, fontSize = 17.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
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
private fun ProviderDot(app: AppState, p: de.lychtlos.fundustv.data.Provider, sz: androidx.compose.ui.unit.Dp, contentReq: androidx.compose.ui.focus.FocusRequester?) {
    Surface(
        onClick = { app.go(de.lychtlos.fundustv.Screen.Provider(p.id, p.name, p.logo)) },
        modifier = Modifier.size(sz).toContentOnRight(contentReq),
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
