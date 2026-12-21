package de.lychtlos.fundustv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Release
import de.lychtlos.fundustv.data.Title

private fun day(d: String) = d.split("-").let { if (it.size == 3) it[2] + "." + it[1] + "." else d }

private fun whenText(r: Release) = when {
    r.days == 0L -> "Heute"
    r.days == 1L -> "Morgen"
    r.days > 1 -> "In ${r.days} Tagen"
    r.days == -1L -> "Gestern"
    else -> "Vor ${-r.days} Tagen"
}

/** ein Eintrag je Titel: mehrere Folgen desselben Titels stehen in einer Zeile, das Datum als Schild auf der Karte */
private fun cards(list: List<Release>): List<Title> = list.groupBy { it.title.k }.values.map { l ->
    val r = l.first()
    r.title.copy(
        tag = day(r.date),
        why = whenText(r) + " · " + r.label + " · " + r.text + (if (l.size > 1) "  (+${l.size - 1} weitere)" else ""),
    )
}

/** Neuerscheinungen: Kommend und Erschienen (12 Wochen), verfolgte Serien als eigene Reihe zuerst. */
@Composable
fun NewsScreen(app: AppState, mem: HomeMemory) {
    val list = app.releases
    val groups = remember(list) {
        val l = list.orEmpty()
        val up = l.filter { it.upcoming }
        listOf(Group(null, null, listOf(
            Shelf("n-fol", "Kommend: verfolgte Serien", cards(up.filter { it.followed }), null, null),
            Shelf("n-up", "Kommend", cards(up.filter { !it.followed }), null, null),
            Shelf("n-past", "Erschienen", cards(l.filter { !it.upcoming }), null, "letzte 12 Wochen"),
        )))
    }
    Browse(
        app = app, mem = mem, groups = groups, header = null, onOpen = open(app),
        empty = when {
            app.user == null -> "Erst mit Fundus verbinden"
            list == null || (app.releasesLoading && list.isEmpty()) -> "Prüfe …"
            else -> "Nichts Neues zu Deinen Einträgen."
        },
    )
}

/** Verfolgte Serien, geordnet nach nächster Folge. */
@Composable
fun FollowScreen(app: AppState, mem: HomeMemory) {
    val fol = app.fundus.followList()
    val rel = app.releases
    val groups = remember(fol.map { it.k }, rel, app.releasesLoading) {
        val all = fol.map { t ->
            val mine = rel.orEmpty().filter { it.title.k == t.k || it.title.title == t.title }
            Triple(t, mine.filter { it.upcoming }.minByOrNull { it.date }, mine.filter { !it.upcoming }.maxByOrNull { it.date })
        }
        fun card(t: Title, r: Release) = t.copy(tag = day(r.date), why = whenText(r) + " · " + r.label + " · " + r.text)
        val rest = if (rel == null || app.releasesLoading) "Prüfe Termine …" else "Kein Termin bekannt"
        listOf(Group(null, null, listOf(
            Shelf("f-next", "Nächste Folge", all.filter { it.second != null }.sortedBy { it.second!!.date }.map { card(it.first, it.second!!) }, "serie", null),
            Shelf("f-last", "Zuletzt erschienen", all.filter { it.second == null && it.third != null }.sortedByDescending { it.third!!.date }.map { card(it.first, it.third!!) }, "serie", "kein neuer Termin bekannt"),
            Shelf("f-none", rest, all.filter { it.second == null && it.third == null }.map { it.first }, "serie", null),
        )))
    }
    Browse(
        app = app, mem = mem, groups = groups, header = null, onOpen = open(app),
        empty = if (app.user == null) "Erst mit Fundus verbinden" else "Noch keine Serie verfolgt. Auf der Detailseite „Verfolgen“ wählen.",
    )
}

/** Einträge ohne TMDB-Nummer (nur bei TVmaze bekannt) haben keine Detailseite */
private fun open(app: AppState): (Title) -> Unit = { if (it.id > 0) app.go(Screen.Detail(it)) else app.say("Keine Details verfügbar") }
