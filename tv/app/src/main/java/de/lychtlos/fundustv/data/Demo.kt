package de.lychtlos.fundustv.data

import java.time.LocalDate

/**
 * Beispielkonto für die automatischen Tests (nur im Debug-Build, Start mit „--ez demo true“).
 * Liest echte TMDB-Daten, schreibt aber nie in ein Fundus-Konto.
 */
object Demo {
    @Volatile var on = false
    val user = Auth.User("demo", "Demo", "")

    private class D(val m: String, val id: Int, val status: String? = null, val fol: Boolean = false, val fav: Boolean = false, val tip: String? = null, val nr: String? = null)
    private val list = listOf(
        D("serie", 70523, "love"), D("serie", 1396, "like"), D("serie", 87108, "love"),
        D("serie", 125988, "watch", fol = true), D("serie", 95396, "watch", fol = true), D("serie", 100088, fol = true),
        D("serie", 60059, "watch"), D("serie", 42009, "watch"), D("serie", 1044, "watch"),
        D("serie", 2316, fav = true), D("serie", 1399, "like", fav = true), D("serie", 1418, "dislike", nr = "Nicht mein Genre"),
        D("film", 603, "watch"), D("film", 550, "watch"), D("film", 329865, "like"), D("film", 515042, "watch"), D("film", 27205, "love"), D("film", 19995, "hide", nr = "Zu bekannt"),
        D("serie", 66732, tip = "Wie Dark: eine Kleinstadt, verschwundene Kinder und ein Riss in der Wirklichkeit."),
        D("serie", 46648, tip = "Wie Chernobyl: dicht, düster und ohne einfache Antworten."),
        D("serie", 60574, tip = "Härte und Zeitkolorit, getragen von starken Figuren."),
        D("film", 335984, tip = "Wie Arrival vom selben Regisseur: ruhige, große Science-Fiction."),
        D("film", 146233, tip = "Beklemmender Krimi über Schuld, der lange nachwirkt."),
    )

    suspend fun load(): FundusData {
        val now = System.currentTimeMillis()
        val items = LinkedHashMap<String, Map<String, Any?>>()
        val tips = mutableListOf<Title>()
        list.forEachIndexed { i, d ->
            val t = Tmdb.byId(d.m, d.id) ?: Title(d.m, d.id, "${d.m} ${d.id}")
            if (d.tip != null) { tips += t.copy(why = d.tip, ai = true); return@forEachIndexed }
            items[t.k] = mapOf(
                "k" to t.k, "m" to t.m, "id" to t.id, "title" to t.title, "year" to t.year, "img" to t.poster, "rating" to t.rating,
                "gids" to t.gids, "genres" to (if (99 in t.gids) listOf("Dokumentarfilm") else listOf("Drama")),
                "status" to d.status, "fol" to (if (d.fol) true else null), "fav" to (if (d.fav) true else null), "nr" to d.nr, "ts" to now - i * 86_400_000L,
            ).filterValues { it != null }
        }
        return FundusData(items = items, providers = listOf(8, 9, 337), tips = tips, hist = items.keys.toList())
    }

    /** kommende und erschienene Termine, damit „Neuerscheinungen“ und „Verfolgt“ immer gefüllt sind */
    fun releases(f: FundusData): List<Release> {
        val ts = f.items.values.filter { it["m"] == "serie" }.mapNotNull { FundusData.itemToTitle(it) }
        val d = LocalDate.now()
        return ts.take(7).mapIndexed { i, t ->
            val day = if (i < 4) d.plusDays(2L + i * 5) else d.minusDays(3L + i * 4)
            Release(t.k + ":$i", t, day.toString(), if (i % 2 == 0) "Neue Folge" else "Neue Staffel", "S02E0${i + 1} · Folge ${i + 1}", f.followed(t.k))
        }
    }
}
