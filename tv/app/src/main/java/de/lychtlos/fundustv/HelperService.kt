package de.lychtlos.fundustv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import de.lychtlos.fundustv.data.Helper

/**
 * Fundus-Helfer (Bedienungshilfe, muss in den Einstellungen eingeschaltet werden):
 * 1. Öffnet Fundus einen Titel in einer Streaming-App und zeigt diese zuerst die Profilauswahl,
 *    wird der Titel-Link nach der Auswahl noch einmal geschickt.
 * 2. Startet Fundus TiviMate mit einem Suchbegriff, sucht der Helfer dort das Suchfeld und trägt den Begriff ein.
 * Arbeitet nur, solange ein Auftrag von Fundus vorliegt (höchstens 2 Minuten bzw. 40 Sekunden).
 */
class HelperService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var lastScan = 0L

    private val PROFILE = Regex("(?i)(wer schaut|who.?s watching|profil (wählen|auswählen)|profile (wählen|auswählen)|choose (a |your )?profile|select (a |your )?profile|welches profil)")
    private val SEARCH = Regex("(?i)^(suche|suchen|search)$")

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val pkg = e?.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        Helper.resend?.let { r ->
            if (now - r.at > 120_000) Helper.resend = null
            else if (pkg == r.pkg) resend(r, now)
        }
        Helper.search?.let { s ->
            if (now - s.at > 40_000) { Helper.search = null; Helper.note = "Suchfeld nicht gefunden"; Helper.log("Abbruch: kein Suchfeld nach 40 s") }
            else if (pkg == s.pkg) search(s, now)
        }
    }

    override fun onInterrupt() {}

    /* ---------- TiviMate: Serie → Staffel → Folge ---------- */
    private class Pick(val title: String, val ep: Helper.Ep, val at: Long)
    @Volatile private var pick: Pick? = null
    private fun norm(s: CharSequence?) = s?.toString()?.lowercase()?.replace(Regex("\\[.*?\\]|\\(.*?\\)"), "")?.replace(Regex("[^a-z0-9äöüß]"), "") ?: ""
    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription ?: "").toString().trim()
    private fun clickUp(n: AccessibilityNodeInfo): Boolean {
        var c: AccessibilityNodeInfo? = n
        while (c != null && !c.isClickable && !c.isFocusable) c = c.parent
        val t = c ?: n
        t.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return t.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
    private fun tivi(): AccessibilityNodeInfo? = rootInActiveWindow?.takeIf { it.packageName?.toString() == Helper.TIVIMATE }

    private fun findAll(x: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, d: Int = 0, pred: (AccessibilityNodeInfo) -> Boolean) {
        if (x == null || d > 30) return
        if (pred(x)) out.add(x)
        for (i in 0 until x.childCount) findAll(x.getChild(i), out, d + 1, pred)
    }
    /** sichtbare Beschriftungen (für das Protokoll, zur Fehlersuche) */
    private fun labels(root: AccessibilityNodeInfo, max: Int = 14): String {
        val l = mutableListOf<AccessibilityNodeInfo>()
        findAll(root, l) { it.isVisibleToUser && label(it).isNotEmpty() }
        return l.map { label(it).replace('\n', ' ').take(28) }.distinct().take(max).joinToString(" | ")
    }
    private fun key(a: Int) = performGlobalAction(a)

    /** 1. Suchergebnis der Serie anwählen (Name enthält den Titel; nicht Suchfeld, Suchverlauf bevorzugt meiden) */
    private fun pickResult(p: Pick, n: Int) {
        if (pick !== p) return
        val root = tivi() ?: return run { Helper.log("Folge: TiviMate nicht mehr vorne"); pick = null }
        val want = norm(p.title)
        val hits = mutableListOf<AccessibilityNodeInfo>()
        findAll(root, hits) { x -> !x.isEditable && x.isVisibleToUser && norm(label(x)).let { it.isNotEmpty() && it.contains(want) } }
        val hit = hits.firstOrNull { !label(it).equals(p.title, true) } ?: hits.firstOrNull()
        if (hit != null && clickUp(hit)) { Helper.log("Serie „${label(hit).take(40)}“ geöffnet"); main.postDelayed({ pickRows(p, 0) }, 2500L); return }
        if (n < 6) { main.postDelayed({ pickResult(p, n + 1) }, 800L); return }
        Helper.log("Serie nicht per Text gefunden. Sichtbar: ${labels(root)}")
        Helper.log("→ erstes Ergebnis per Taste")
        key(GLOBAL_ACTION_BACK)
        main.postDelayed({ if (pick === p) key(GLOBAL_ACTION_DPAD_DOWN) }, 600L)
        main.postDelayed({ if (pick === p) key(GLOBAL_ACTION_DPAD_CENTER) }, 1000L)
        main.postDelayed({ pickRows(p, 0) }, 3500L)
    }

    /**
     * 2./3. Serienseite in TiviMate: oben die Knöpfe (Abspielen …), darunter je Staffel eine Reihe
     * („Staffel 1“, „Staffel 2“ …), Folgen nach rechts. Also: N× runter (Staffel N), (E−1)× rechts, OK.
     */
    private fun pickRows(p: Pick, n: Int) {
        if (pick !== p) return
        val root = tivi() ?: return run { Helper.log("Folge: TiviMate nicht mehr vorne"); pick = null }
        val rowRe = Regex("^(staffel|season)\\s*\\d+$|^specials$", RegexOption.IGNORE_CASE)
        val rows = mutableListOf<AccessibilityNodeInfo>()
        findAll(root, rows) { x -> x.isVisibleToUser && rowRe.matches(label(x)) }
        if (rows.isEmpty() && n < 5) { main.postDelayed({ pickRows(p, n + 1) }, 700L); return }
        if (rows.isEmpty()) Helper.log("Keine Staffel-Reihe erkannt, versuche trotzdem. Sichtbar: ${labels(root)}")
        // gibt es eine Reihe „Staffel 0“/„Specials“ vor Staffel 1, ist ein Schritt mehr nötig
        val zero = rows.any { label(it).let { l -> l.equals("specials", true) || Regex("\\D0+$").containsMatchIn(l) } }
        val downs = p.ep.season + if (zero) 1 else 0
        val rights = (p.ep.episode - 1).coerceAtLeast(0)
        Helper.log("Serienseite: ${downs}× runter, ${rights}× rechts, OK")
        var t = 0L
        repeat(downs) { t += 450L; main.postDelayed({ if (pick === p) key(GLOBAL_ACTION_DPAD_DOWN) }, t) }
        t += 300L
        repeat(rights) { t += 280L; main.postDelayed({ if (pick === p) key(GLOBAL_ACTION_DPAD_RIGHT) }, t) }
        t += 600L
        main.postDelayed({
            if (pick !== p) return@postDelayed
            val f = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            Helper.log("Fokus vor OK: ${f?.let { label(it).take(40).ifEmpty { it.className?.toString()?.substringAfterLast('.') } } ?: "–"}")
            key(GLOBAL_ACTION_DPAD_CENTER)
            pick = null
            Helper.log("S${p.ep.season} E${p.ep.episode} gestartet")
            Helper.note = "S${p.ep.season} E${p.ep.episode} gestartet"
        }, t)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Helper.log("Helfer verbunden")
        de.lychtlos.fundustv.data.HelperServiceBridge.starter = { main.post { begin() } }
    }

    override fun onDestroy() {
        de.lychtlos.fundustv.data.HelperServiceBridge.starter = null
        super.onDestroy()
    }

    /** Auftrag sofort zeitgesteuert abarbeiten (manche Apps senden kaum Ereignisse) */
    private fun begin() {
        val s = Helper.search ?: return
        if (s.pkg == Helper.TIVIMATE) navigateTiviMate(s)
        else listOf(2500L, 4000L, 5500L, 7500L, 10000L).forEach { d -> main.postDelayed({ if (Helper.search === s) { s.last = 0; search(s, System.currentTimeMillis()) } }, d) }
    }

    private fun resend(r: Helper.Resend, now: Long) {
        if (now - lastScan < 350) return
        lastScan = now
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != r.pkg) return
        val text = collect(root)
        if (PROFILE.containsMatchIn(text)) { if (!r.sawProfile) Helper.log("Profilauswahl erkannt"); r.sawProfile = true; return }
        if (r.sawProfile) {
            Helper.resend = null
            Helper.log("Profil gewählt → Titel nachgereicht")
            // kurz warten, bis die App nach der Auswahl bereit ist
            main.postDelayed({ runCatching { startActivity(Intent(r.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, 1500)
        }
    }

    /**
     * TiviMate: Seitenmenü links öffnen, ganz nach oben (Suche), auswählen.
     * Tastendrücke per Bedienungshilfe gibt es ab Android 13 (Google TV Streamer: Android 14).
     */
    /**
     * TiviMate: egal, wo die App gerade steht (Startseite, Serie, Film, Suche):
     * Suchfeld da → Text ersetzen. „Suchen“ im Seitenmenü sichtbar → antippen.
     * Sonst „Zurück“ (höchstens 4×) und neu prüfen.
     */
    private fun navigateTiviMate(s: Helper.Search) {
        if (s.navPlanned) return
        s.navPlanned = true
        main.postDelayed({ tiviStep(s, 0) }, 3000L)
    }

    private fun tiviStep(s: Helper.Search, backs: Int) {
        if (Helper.search !== s) return
        val root = rootInActiveWindow
        val fg = root?.packageName?.toString()
        if (fg != s.pkg) {
            if (backs > 0) { Helper.log("TiviMate nicht mehr vorne (${fg ?: "?"}) – Abbruch"); Helper.search = null }
            else main.postDelayed({ tiviStep(s, 0) }, 700L)   // App startet noch
            return
        }
        // 1. Suchfeld sichtbar → eintragen (ersetzt vorherigen Text)
        if (find(root) { it.isEditable && it.isVisibleToUser } != null) { s.last = 0; search(s, System.currentTimeMillis()); return }
        // 2. „Suchen“ im Menü sichtbar → antippen
        val item = find(root) { n -> n.isVisibleToUser && SEARCH.matches((n.text ?: n.contentDescription ?: "").toString().trim()) }
        var c: AccessibilityNodeInfo? = item
        while (c != null && !c.isClickable) c = c.parent
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            Helper.log("„Suchen“ gewählt")
            listOf(900L, 1800L, 3000L, 4500L).forEach { d -> main.postDelayed({ if (Helper.search === s) { s.last = 0; search(s, System.currentTimeMillis()) } }, d) }
            return
        }
        // 3. eine Ebene zurück
        if (backs >= 4) { Helper.log("„Suchen“ nach 4× Zurück nicht gefunden"); Helper.search = null; Helper.note = "TiviMate: Suche nicht gefunden"; return }
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        Helper.log("Zurück" + if (ok) "" else " FEHLGESCHLAGEN")
        main.postDelayed({ tiviStep(s, backs + 1) }, 800L)
    }

    private fun search(s: Helper.Search, now: Long) {
        if (now - s.last < 700) return
        s.last = now
        if (s.pkg == Helper.TIVIMATE) navigateTiviMate(s)
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != s.pkg) return
        val edit = find(root) { it.isEditable }
        if (edit != null) {
            edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            edit.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val b = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s.query) }
            val ok = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
            if (ok && Build.VERSION.SDK_INT >= 30) edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            Helper.search = null
            if (ok && s.ep != null) { val st = Pick(s.query, s.ep, System.currentTimeMillis()); pick = st; main.postDelayed({ pickResult(st, 0) }, 1800L) }
            Helper.log(if (ok) "Suchfeld gefunden, „${s.query}“ eingetragen" else "Suchfeld gefunden, Eintragen fehlgeschlagen")
            Helper.note = if (ok) "„${s.query}“ eingetragen" else "Suchfeld gefunden, Eintragen fehlgeschlagen"
            return
        }
        // TiviMate wird über das Seitenmenü angesteuert; bei anderen Apps nach „Suche“ suchen
        if (s.pkg == Helper.TIVIMATE) return
        if (s.clicks >= 5) return
        val btn = find(root) { n ->
            val l = (n.text ?: n.contentDescription ?: "").toString().trim()
            SEARCH.matches(l) || (n.viewIdResourceName?.contains("search", true) == true && n.isVisibleToUser)
        } ?: return
        var c: AccessibilityNodeInfo? = btn
        while (c != null && !c.isClickable) c = c.parent
        val ok = (c ?: btn).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Helper.log("„Suche“ angetippt" + if (ok) "" else " (fehlgeschlagen)")
        s.clicks++
    }

    /** sichtbare Texte und Beschreibungen sammeln (begrenzt) */
    private fun collect(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder(); var n = 0
        fun walk(x: AccessibilityNodeInfo?, d: Int) {
            if (x == null || d > 25 || n > 400) return
            n++
            x.text?.let { sb.append(it).append(' ') }
            x.contentDescription?.let { sb.append(it).append(' ') }
            for (i in 0 until x.childCount) walk(x.getChild(i), d + 1)
        }
        walk(root, 0)
        return sb.toString()
    }

    private fun find(x: AccessibilityNodeInfo?, d: Int = 0, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (x == null || d > 30) return null
        if (pred(x)) return x
        for (i in 0 until x.childCount) find(x.getChild(i), d + 1, pred)?.let { return it }
        return null
    }
}
