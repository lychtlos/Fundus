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
import kotlinx.coroutines.ensureActive

/** Ebene der Seite: 1 = Hauptseite, ab 2 Unterseiten */
val LocalLevel = androidx.compose.runtime.staticCompositionLocalOf { 1 }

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
fun FocusBrowse(app: AppState, mem: HomeMemory, groups0: List<Group>, header: (@Composable () -> Unit)?, empty: String, actions: (@Composable () -> Unit)? = null, kinds: Boolean = false,
                /** fest unter der Kopfzeile (z. B. Suchfeld) */ top: (@Composable () -> Unit)? = null,
                /** Einstieg der Seite, falls nicht die Reihen (z. B. Suchfeld) */ startAt: FocusRequester? = null,
                /** Markierung nahe am Reihenende: weitere Titel nachladen */ onNearEnd: ((Shelf) -> Unit)? = null,
                onOpen: (Title) -> Unit = { app.go(Screen.Detail(it)) }) {
    // nur neu aufteilen, wenn sich die Reihen ändern, nicht bei jedem Tastendruck
    val rows = remember(groups0, if (kinds) mem.kind else null) {
        (if (kinds) splitKinds(groups0, mem.kind) else groups0).flatMap { g -> g.shelves.filter { it.items.isNotEmpty() }.map { FRow(g, it) } }
    }
    val ri = mem.rowIn(rows.size) { rows[it].s.id }
    val cur = rows.getOrNull(ri)
    val idx = cur?.let { (mem.fSel[it.s.id] ?: 0).coerceIn(0, it.s.items.lastIndex) } ?: 0
    val t = cur?.s?.items?.getOrNull(idx)
    var showFilter by remember { mutableStateOf(app.stack.size > 1) }
    val ctrl = remember { FocusRequester() }
    var ctrlFocused by remember { mutableStateOf(false) }
    val may = LocalMayFocus.current
    val level = LocalLevel.current
    androidx.compose.runtime.DisposableEffect(ctrl) {
        val entry = startAt ?: ctrl
        app.entry = entry
        app.rowsAt[level] = ctrl
        if (app.freshTab && app.stack.size == 1) { mem.fRow = 0; mem.fSel.clear(); app.freshTab = false }
        onDispose { if (app.entry === entry) app.entry = null; if (app.rowsAt[level] === ctrl) app.rowsAt.remove(level) }
    }
    // Fokus auf die Steuerfläche, sobald die Seite steht (nur wenn er nicht schon im Filter/Menü ist)
    LaunchedEffect(Unit) { delay(150); if (may() && !app.railFocused) runCatching { (startAt ?: ctrl).requestFocus() } }
    androidx.compose.runtime.SideEffect { app.marked = t?.let { "${cur.s.id}|$ri|$idx|${it.title}" } ?: "" }
    LaunchedEffect(cur?.s?.id, idx, cur?.s?.items?.size) { if (cur != null && onNearEnd != null && idx >= cur.s.items.size - 6) onNearEnd(cur.s) }

    // Details + Verfügbarkeit des markierten Titels (kurz warten: schnelles Durchblättern lädt nicht alles)
    var det by remember { mutableStateOf<Details?>(null) }
    var av by remember { mutableStateOf<Availability?>(null) }
    if (de.lychtlos.fundustv.BuildConfig.TEST) LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { det != null && av != null }.collect { app.infoOk = it } }
    LaunchedEffect(t?.k) {
        det = null; av = null
        if (t == null) return@LaunchedEffect
        mem.hero = t
        delay(200)
        // Beim Weiterblättern bricht dieser Block ab. Danach darf er nichts mehr setzen, sonst löscht er
        // die schon geladenen Infos des nächsten Titels.
        coroutineScope {
            val a = async { runCatching { Tmdb.availability(t) }.getOrNull() }
            val d = runCatching { Tmdb.details(t) }.getOrNull()
            ensureActive(); det = d
            val v = a.await()
            ensureActive(); av = v
        }
    }
    val mineKeys = remember(app.providers, app.allProviders) {
        app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map { providerKeyOf(it.name) }.toSet()
    }

    Column(Modifier.fillMaxSize().background(FOCUS_BG)) {
        // Kopfzeile: Bereich, Filter-Knopf, Position
        Row(Modifier.padding(start = 40.dp, top = 14.dp, end = 40.dp).height(46.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app.stack.size == 1) Text(app.tab.label, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = C.ink)
            Spacer(Modifier.width(16.dp))
            // Art: Alle · Serien · Filme · Doku (immer sichtbar)
            if (kinds) {
                listOf("alle" to "Alle", "serie" to "Serien", "film" to "Filme", "doku" to "Doku").forEach { (k, l) ->
                    FChip(selected = mem.kind == k, onClick = { mem.kind = k; mem.fRow = 0; mem.fSel.clear() }) { Text(l, fontSize = 14.sp) }
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.width(8.dp))
            }
            if (header != null) FChip(selected = showFilter, onClick = { showFilter = !showFilter }) { Text(if (showFilter) "Filter ▴" else "Filter ▾", fontSize = 14.sp) }
            if (actions != null) { Spacer(Modifier.width(10.dp)); actions() }
            Spacer(Modifier.width(16.dp))
            if (cur != null) Text(
                "${idx + 1} / ${cur.s.items.size}",
                fontSize = 13.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (top != null) top()
        if (header != null) AnimatedVisibility(showFilter, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Box(Modifier.padding(start = 32.dp)) { header() }
        }

        val qState = androidx.compose.animation.core.animateFloatAsState(
            ri.toFloat(), tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "q",
        )
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .onFocusChanged { ctrlFocused = it.isFocused; app.ctrlHas = it.isFocused }
                .focusRequester(ctrl)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val c = rows.getOrNull(ri) ?: return@onPreviewKeyEvent false
                    val n = c.s.items.size
                    when (e.key) {
                        Key.DirectionRight -> { if (idx < n - 1) mem.fSel[c.s.id] = idx + 1; true }
                        Key.DirectionLeft -> if (idx > 0) { mem.fSel[c.s.id] = idx - 1; true } else false
                        Key.DirectionDown -> { if (ri < rows.size - 1) mem.goRow(ri + 1, rows[ri + 1].s.id); true }
                        Key.DirectionUp -> if (ri > 0) { mem.goRow(ri - 1, rows[ri - 1].s.id); true } else false
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            c.s.items.getOrNull(idx)?.let { mem.focusKey = c.s.id + "|" + it.k; onOpen(it) }; true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            // Steuerfläche bleibt immer bestehen (auch während Laden/leer): sonst ginge der Fokus verloren
            if (rows.isEmpty()) { Message(empty); return@BoxWithConstraints }
            val d = androidx.compose.ui.platform.LocalDensity.current
            val g = remember(d) { Geo(d) }
            // sichtbar: die Reihe darüber (fährt hinaus) bis drei darunter
            for (i in (ri - 1).coerceAtLeast(0)..(ri + 3).coerceAtMost(rows.lastIndex)) androidx.compose.runtime.key(rows[i].s.id) {
                val r = rows[i]
                val sel = (mem.fSel[r.s.id] ?: 0).coerceIn(0, r.s.items.lastIndex)
                Column(
                    // ModulateAlpha: Durchsichtigkeit direkt beim Zeichnen, ohne Zwischenpuffer in der GPU
                    Modifier.fillMaxWidth().graphicsLayer {
                        val q = qState.value
                        translationY = g.y(i, q)
                        alpha = 0.55f + 0.45f * g.act(i, q)
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                    },
                ) {
                    Text(
                        listOfNotNull(r.g.title, r.s.label).joinToString("  ›  ") + (if (i == ri) r.s.hint?.let { "  ·  $it" } ?: "" else ""),
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.ink, maxLines = 1,
                        modifier = Modifier.height(LABEL).padding(start = START + 4.dp),
                    )
                    SlideRow(r.s.items, sel, ctrlFocused && i == ri, kotlin.math.abs(i - ri) <= 1, g) { g.act(i, qState.value) }
                }
            }
            // Infos des markierten Titels: hängen unter der Karte der aktiven Reihe und wachsen mit ihr ein
            if (t != null) Info(
                t, det, av, mineKeys,
                Modifier.graphicsLayer {
                    val q = qState.value
                    translationY = g.y(ri, q) + g.labelPx + g.hPx * g.scale(g.act(ri, q)) + g.cardPadPx
                    alpha = g.act(ri, q)
                },
            )
        }
    }
}

private val H = 210.dp            // Höhe der Karten der aktiven Reihe
private val POSTER = H / 1.5f     // Hochformat
private val WIDE = H * 16f / 9f   // markierte Karte: Querformat (Szenenbild)
private val SMALL_H = 128.dp      // Kartenhöhe der übrigen Reihen
private val START = 28.dp
private val LABEL = 30.dp
private val INFO = 124.dp
private val ROWGAP = 12.dp

/** Maße und Positionen der Reihen, alles aus einer animierten Kommazahl q (aktive Reihe) berechnet */
private class Geo(d: androidx.compose.ui.unit.Density) {
    val hPx = with(d) { H.toPx() }
    val labelPx = with(d) { LABEL.toPx() }
    val infoPx = with(d) { INFO.toPx() }
    val gapPx = with(d) { ROWGAP.toPx() }
    val cardPadPx = with(d) { 8.dp.toPx() }
    val topPx = with(d) { 6.dp.toPx() }
    val small = SMALL_H / H
    fun act(i: Int, q: Float) = (1f - kotlin.math.abs(i - q)).coerceIn(0f, 1f)
    fun scale(a: Float) = small + (1f - small) * a
    fun h(i: Int, q: Float): Float { val a = act(i, q); return labelPx + hPx * scale(a) + cardPadPx + infoPx * a + gapPx }
    fun y(i: Int, q: Float): Float {
        val k = kotlin.math.floor(q).toInt()
        val f = q - k
        var yk = topPx - f * h(k, q)
        if (i >= k) { for (j in k until i) yk += h(j, q) } else { for (j in i until k) yk -= h(j, q) }
        return yk
    }
}

@Composable
private fun Info(t: Title, det: Details?, av: Availability?, mine: Set<String>, modifier: Modifier) {
    Column(modifier.padding(start = START + 4.dp).width(720.dp).height(INFO)) {
        val genres = det?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null }
        val extent = when {
            det == null -> null
            t.m == "serie" && det.seasons > 0 -> "${det.seasons} Staffel${if (det.seasons == 1) "" else "n"}" + (if (det.episodes > 0) " · ${det.episodes} Folgen" else "")
            else -> det.runtime.ifEmpty { null }
        }
        Text(
            listOfNotNull(t.title, medLabel(t.m), genres, t.year.ifEmpty { null }, extent, t.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) }, det?.cert?.ifEmpty { null }?.let { "FSK $it" })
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
            (if (t.ai) "✦ " else if (t.tag != null) "" else "↳ ") + t.why, fontSize = 14.sp, lineHeight = 18.sp, color = C.accent,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            det?.overview ?: "", fontSize = 14.sp, lineHeight = 19.sp, color = C.ink2,
            maxLines = if (t.why.isNullOrEmpty()) 3 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
    }
}


/**
 * Reihe mit flüssigem Übergang: eine animierte Position p (Kommazahl) steuert Breite, Lage, Helligkeit
 * und Überblendung aller Karten; act (0…1, aktive Reihe) steuert die Größe der ganzen Reihe.
 * Alles passiert in Layout/Zeichnen (kein Neuaufbau pro Bild), Bilder haben feste Größen → gleichmäßige 60 FPS.
 */
@Composable
private fun SlideRow(items: List<Title>, sel: Int, focused: Boolean, wideOk: Boolean, g: Geo, act: () -> Float) {
    val pState = androidx.compose.animation.core.animateFloatAsState(
        sel.toFloat(), tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "p",
    )
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val (widePx0, hPx0) = with(androidx.compose.ui.platform.LocalDensity.current) { WIDE.roundToPx() to H.roundToPx() }
    // Szenenbilder der nächsten Titel vorladen, damit sie beim Weiterblättern sofort da sind
    LaunchedEffect(sel, wideOk) {
        if (!wideOk) return@LaunchedEffect
        val loader = coil.Coil.imageLoader(ctx)
        for (i in sel - 1..sel + 3) items.getOrNull(i)?.backdrop?.let { loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(it).size(widePx0, hPx0).build()) }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val posterPx = with(density) { POSTER.toPx() }
    val widePx = with(density) { WIDE.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    val startPx = with(density) { START.toPx() }
    fun open(i: Int, p: Float) = (1f - kotlin.math.abs(i - p)).coerceIn(0f, 1f) * act()
    fun w(i: Int, p: Float) = posterPx + (widePx - posterPx) * open(i, p)
    fun x(i: Int, p: Float, s: Float): Float {
        val k = kotlin.math.floor(p).toInt()
        val f = p - k
        var xk = startPx - f * (w(k, p) * s + gapPx)
        if (i >= k) { for (j in k until i) xk += w(j, p) * s + gapPx } else { for (j in i until k) xk -= w(j, p) * s + gapPx }
        return xk
    }
    val lo = (sel - 2).coerceAtLeast(0)
    val hi = (sel + 9).coerceAtMost(items.lastIndex)
    Box(
        Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
            val pl = m.measure(c)
            layout(c.maxWidth, (g.hPx * g.scale(act()) + g.cardPadPx).toInt()) { pl.place(0, 0) }
        },
    ) {
        for (i in lo..hi) androidx.compose.runtime.key(items[i].k) {
            val t = items[i]
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .graphicsLayer {
                        val p = pState.value
                        val sc = g.scale(act())
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        scaleX = sc; scaleY = sc
                        translationX = x(i, p, sc)
                        translationY = 4.dp.toPx() * sc
                        val o = open(i, p)
                        alpha = if (i < p) 0.35f + 0.65f * o else 0.8f + 0.2f * o
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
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
                // Szenenbild (Querformat, feste Größe) mit Titel-Schriftzug blendet über
                if (wideOk && kotlin.math.abs(i - sel) <= 1) Box(
                    Modifier.align(Alignment.CenterStart).requiredSize(WIDE, H)
                        .graphicsLayer { alpha = open(i, pState.value) },
                ) {
                    // Titel aus dem Konto bringen kein Szenenbild mit: bei TMDB nachsehen (Zwischenspeicher)
                    val bd by androidx.compose.runtime.produceState(t.backdrop, t.k) { if (value == null && t.id > 0) value = runCatching { Tmdb.byId(t.m, t.id) }.getOrNull()?.backdrop }
                    AsyncImage(bd ?: t.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)), startY = 180f)))
                    TitleLogo(t, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
                if (t.tag != null) Text(
                    t.tag, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.accentInk, maxLines = 1,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(C.accent, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
                // Rahmen der markierten Karte, blendet mit
                Box(Modifier.fillMaxSize().drawWithContent {
                    val p = pState.value
                    val o = open(i, p)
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

/** Offizieller Schriftzug des Titels (TMDB-Logo), sonst der Titel als Text */
@Composable
private fun TitleLogo(t: Title, modifier: Modifier) {
    val logo by androidx.compose.runtime.produceState<String?>(initialValue = "", t.k) { value = runCatching { Tmdb.logo(t) }.getOrNull() }
    Box(modifier.width(WIDE * 0.55f).height(64.dp), contentAlignment = Alignment.BottomStart) {
        when (val l = logo) {
            "" -> Unit // lädt noch: nichts zeigen (kein Springen von Text zu Logo)
            null -> Text(t.title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            else -> AsyncImage(l, t.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.fillMaxSize())
        }
    }
}
