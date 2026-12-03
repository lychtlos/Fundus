@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Availability
import de.lychtlos.fundustv.data.Details
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import de.lychtlos.fundustv.data.providerBase
import de.lychtlos.fundustv.data.providerKeyOf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Hintergrund im Fokus-Layout: fast schwarzer Ton der Fundus-Farbe */
val FOCUS_BG = Color(0xFF050B0A)
private val BOX = Color.Black.copy(alpha = 0.62f)

private class FRow(val g: Group, val s: Shelf)

/**
 * Fokus-Layout: eine Reihe aktiv in der Bildmitte, die markierte Karte steht immer an derselben Stelle
 * (Mitte), die Reihe läuft darunter durch. Über und unter der Karte je eine Textbox mit den Infos.
 * Nachbarreihen klein und gedimmt. Steuerung selbst gebaut: hoch/runter = Reihe darüber/darunter,
 * links/rechts = Titel davor/danach, ganz oben geht es zum Filter, ganz links ins Menü.
 */
@Composable
fun FocusBrowse(app: AppState, mem: HomeMemory, groups: List<Group>, header: @Composable () -> Unit, empty: String) {
    val rows = groups.flatMap { g -> g.shelves.filter { it.items.isNotEmpty() }.map { FRow(g, it) } }
    val ri = mem.fRow.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    val cur = rows.getOrNull(ri)
    val idx = cur?.let { (mem.fSel[it.s.id] ?: 0).coerceIn(0, it.s.items.lastIndex) } ?: 0
    val t = cur?.s?.items?.getOrNull(idx)
    var showFilter by remember { mutableStateOf(app.stack.size > 1) }
    val ctrl = remember { FocusRequester() }
    var ctrlFocused by remember { mutableStateOf(false) }
    val may = LocalMayFocus.current
    LaunchedEffect(rows.isNotEmpty()) { if (rows.isNotEmpty()) { delay(150); if (may()) runCatching { ctrl.requestFocus() } } }

    // Details + Verfügbarkeit des markierten Titels (kurz warten: schnelles Durchblättern lädt nicht alles)
    var det by remember { mutableStateOf<Details?>(null) }
    var av by remember { mutableStateOf<Availability?>(null) }
    LaunchedEffect(t?.k) {
        det = null; av = null
        if (t == null) return@LaunchedEffect
        mem.hero = t
        delay(200)
        coroutineScope {
            val a = async { runCatching { Tmdb.availability(t) }.getOrNull() }
            det = runCatching { Tmdb.details(t) }.getOrNull()
            av = a.await()
        }
    }
    val mineKeys = remember(app.providers, app.allProviders) {
        app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map { providerKeyOf(it.name) }.toSet()
    }

    Column(Modifier.fillMaxSize().background(FOCUS_BG)) {
        // Kopfzeile: Bereich, Filter-Knopf, Position
        Row(Modifier.padding(start = 40.dp, top = 16.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app.stack.size == 1) Text(app.tab.label, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = C.ink)
            Spacer(Modifier.width(16.dp))
            FChip(selected = showFilter, onClick = { showFilter = !showFilter }) { Text(if (showFilter) "Filter ▴" else "Filter ▾", fontSize = 14.sp) }
            Spacer(Modifier.width(16.dp))
            if (cur != null) Text(
                listOfNotNull(cur.g.title, cur.s.label).joinToString("  ›  ") + "   ·   ${idx + 1} / ${cur.s.items.size}",
                fontSize = 13.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(showFilter, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Box(Modifier.padding(start = 32.dp)) { header() }
        }
        if (rows.isEmpty()) { Message(empty); return@Column }

        val col = mem.fCol
        LaunchedEffect(ri) { runCatching { col.animateScrollToItem(ri) } }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth()
                .onFocusChanged { ctrlFocused = it.isFocused }
                .focusRequester(ctrl)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val c = rows.getOrNull(ri) ?: return@onPreviewKeyEvent false
                    val n = c.s.items.size
                    when (e.key) {
                        Key.DirectionRight -> { if (idx < n - 1) mem.fSel[c.s.id] = idx + 1; true }
                        Key.DirectionLeft -> if (idx > 0) { mem.fSel[c.s.id] = idx - 1; true } else false
                        Key.DirectionDown -> { if (ri < rows.size - 1) mem.fRow = ri + 1; true }
                        Key.DirectionUp -> if (ri > 0) { mem.fRow = ri - 1; true } else false
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            c.s.items.getOrNull(idx)?.let { mem.focusKey = c.s.id + "|" + it.k; app.go(Screen.Detail(it)) }; true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            val w = maxWidth
            LazyColumn(
                state = col,
                userScrollEnabled = false,
                contentPadding = PaddingValues(top = 12.dp, bottom = 400.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(rows, key = { _, r -> r.s.id }) { i, r ->
                    val sel = (mem.fSel[r.s.id] ?: 0).coerceIn(0, r.s.items.lastIndex)
                    val state = mem.rows.getOrPut(r.s.id) { LazyListState() }
                    if (i == ri) ActiveRow(r, sel, state, w, ctrlFocused, det, av, mineKeys)
                    else SmallRow(r, sel, state, w)
                }
            }
        }
    }
}

private val H = 210.dp            // Höhe aller Karten der aktiven Reihe
private val POSTER = H / 1.5f     // Hochformat
private val WIDE = H * 16f / 9f   // markierte Karte: Querformat (Szenenbild)
private val SMALL_H = 130.dp
private val START = 28.dp

/**
 * Aktive Reihe wie bei Netflix: Reihen beginnen links, die markierte Karte steht immer an erster Stelle,
 * wird zum großen Szenenbild mit Titel; Infos darunter linksbündig.
 */
@Composable
private fun ActiveRow(r: FRow, sel: Int, state: LazyListState, @Suppress("UNUSED_PARAMETER") w: Dp, focused: Boolean, det: Details?, av: Availability?, mine: Set<String>) {
    val t = r.s.items[sel]
    Column(Modifier.fillMaxWidth()) {
        Text(
            listOfNotNull(r.g.title, r.s.label).joinToString("  ›  ") + (r.s.hint?.let { "  ·  $it" } ?: ""),
            fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.ink, maxLines = 1,
            modifier = Modifier.padding(start = START + 4.dp, bottom = 8.dp),
        )
        SlideRow(r.s.items, sel, focused)
        // Infos unter der Reihe, linksbündig an der markierten Karte
        Column(Modifier.padding(start = START + 4.dp, top = 8.dp).width(720.dp).height(118.dp)) {
            val genres = det?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null }
            val extent = when {
                det == null -> null
                t.m == "serie" && det.seasons > 0 -> "${det.seasons} Staffel${if (det.seasons == 1) "" else "n"}" + (if (det.episodes > 0) " · ${det.episodes} Folgen" else "")
                else -> det.runtime.ifEmpty { null }
            }
            Text(
                listOfNotNull(medLabel(t.m), genres, t.year.ifEmpty { null }, extent, t.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) }, det?.cert?.ifEmpty { null }?.let { "FSK $it" })
                    .joinToString("  ·  "),
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val services = av?.let { a ->
                val l = (a.flat + a.free).groupBy { providerKeyOf(it.name) }.map { (k, g) -> (if (k in mine) "✓ " else "") + providerBase(g.minBy { it.name.length }.name) to (k in mine) }
                    .sortedByDescending { it.second }.map { it.first }
                if (l.isEmpty()) "Bei keinem Dienst im Abo" else l.joinToString("  ·  ")
            } ?: " "
            Text(services, fontSize = 13.sp, color = C.accent, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!t.why.isNullOrEmpty()) Text(
                (if (t.ai) "✦ " else "↳ ") + t.why, fontSize = 14.sp, lineHeight = 18.sp, color = C.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                det?.overview ?: "", fontSize = 14.sp, lineHeight = 19.sp, color = C.ink2,
                maxLines = if (t.why.isNullOrEmpty()) 3 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SmallRow(r: FRow, sel: Int, state: LazyListState, @Suppress("UNUSED_PARAMETER") w: Dp) {
    LaunchedEffect(sel) { runCatching { state.scrollToItem(sel) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).graphicsLayer { alpha = 0.6f }) {
        Text(listOfNotNull(r.g.title, r.s.label).joinToString("  ›  "), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.ink2, maxLines = 1, modifier = Modifier.padding(start = START + 4.dp, bottom = 6.dp))
        LazyRow(
            state = state,
            userScrollEnabled = false,
            contentPadding = PaddingValues(start = START, end = 200.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(r.s.items, key = { _, it -> it.k }) { _, it ->
                Box(Modifier.size(SMALL_H / 1.5f, SMALL_H).clip(RoundedCornerShape(8.dp)).background(C.surface)) {
                    if (it.poster != null) AsyncImage(it.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/**
 * Reihe mit flüssigem Übergang: eine einzige animierte Position p (Kommazahl) steuert Breite, Lage,
 * Helligkeit und Überblendung aller Karten. Alles passiert in den Phasen Layout/Zeichnen (kein Neuaufbau
 * pro Bild), Bilder haben feste Größen (kein Neuladen beim Aufziehen) → gleichmäßige 60 FPS.
 */
@Composable
private fun SlideRow(items: List<Title>, sel: Int, focused: Boolean) {
    val pState = androidx.compose.animation.core.animateFloatAsState(
        sel.toFloat(), tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "p",
    )
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Szenenbilder der nächsten Titel vorladen, damit sie beim Weiterblättern sofort da sind
    LaunchedEffect(sel) {
        val loader = coil.Coil.imageLoader(ctx)
        for (i in sel - 1..sel + 3) items.getOrNull(i)?.backdrop?.let { loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(it).build()) }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val posterPx = with(density) { POSTER.toPx() }
    val widePx = with(density) { WIDE.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    val startPx = with(density) { START.toPx() }
    fun open(i: Int, p: Float) = (1f - kotlin.math.abs(i - p)).coerceIn(0f, 1f)
    fun w(i: Int, p: Float) = posterPx + (widePx - posterPx) * open(i, p)
    fun x(i: Int, p: Float): Float {
        val k = kotlin.math.floor(p).toInt()
        val f = p - k
        var xk = startPx - f * (w(k, p) + gapPx)
        if (i >= k) { for (j in k until i) xk += w(j, p) + gapPx } else { for (j in i until k) xk -= w(j, p) + gapPx }
        return xk
    }
    val lo = (sel - 2).coerceAtLeast(0)
    val hi = (sel + 8).coerceAtMost(items.lastIndex)
    Box(Modifier.fillMaxWidth().height(H + 8.dp).clipToBounds()) {
        for (i in lo..hi) androidx.compose.runtime.key(items[i].k) {
            val t = items[i]
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .graphicsLayer {
                        val p = pState.value
                        translationX = x(i, p)
                        translationY = 4.dp.toPx()
                        val o = open(i, p)
                        alpha = if (i < p) 0.35f + 0.65f * o else 0.8f + 0.2f * o
                    }
                    .layout { m, _ ->
                        val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(w(i, pState.value).toInt(), H.roundToPx()))
                        layout(pl.width, pl.height) { pl.place(0, 0) }
                    }
                    .clip(shape)
                    .background(C.surface),
            ) {
                // Poster (Hochformat, feste Größe, mittig) – wird beim Aufziehen seitlich freigelegt
                if (t.poster != null) AsyncImage(
                    t.poster, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.Center).requiredSize(POSTER, H),
                )
                else Text(t.title, fontSize = 12.sp, color = C.ink, modifier = Modifier.padding(8.dp))
                // Szenenbild (Querformat, feste Größe) blendet über, solange die Karte (fast) markiert ist
                if (kotlin.math.abs(i - sel) <= 1) Box(
                    Modifier.align(Alignment.CenterStart).requiredSize(WIDE, H)
                        .graphicsLayer { alpha = open(i, pState.value) },
                ) {
                    AsyncImage(t.backdrop ?: t.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)), startY = 200f)))
                    Text(
                        t.title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 10.dp).width(WIDE - 28.dp),
                    )
                }
                // Rahmen der markierten Karte, blendet mit
                Box(Modifier.fillMaxSize().drawWithContent {
                    val o = open(i, pState.value)
                    if (o > 0.01f) drawRoundRect(
                        color = (if (focused) Color.White else C.ink2).copy(alpha = o),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()),
                    )
                })
            }
        }
    }
}
