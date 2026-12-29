package de.lychtlos.fundustv.data

/** Ein Film oder eine Serie. Schlüssel k wie in Fundus: "film:123" bzw. "serie:456". */
data class Title(
    val m: String,              // "film" oder "serie"
    val id: Int,
    val title: String,
    val year: String = "",
    val poster: String? = null,
    val backdrop: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    val why: String? = null,    // Begründung (KI-Tipp, Merkliste-Reihenfolge, „Weil Dir … gefällt“)
    val gids: List<Int> = emptyList(),
    val votes: Int = 0,
    val ai: Boolean = false,    // von Claude ausgesucht
    val lang: String = "",      // Originalsprache (ISO 639-1)
    val tag: String? = null,    // kurzer Hinweis auf der Karte (z. B. Termin „18.12.“)
) {
    val k: String get() = "$m:$id"
    val type: String get() = if (m == "film") "movie" else "tv"
}

data class Provider(val id: Int, val name: String, val logo: String?)

/** Varianten eines Dienstes zusammenfassen: „Netflix Standard with Ads“, „Paramount+ Amazon Channel“ → Grundname */
private val PROV_SUFFIX = Regex("(?i)\\s*(?:(?:standard|basic)\\s+)?with\\s+ads$|\\s+(?:amazon|apple\\s+tv|roku\\s+premium)\\s+channel$")
fun providerBase(name: String): String = name.replace(PROV_SUFFIX, "").trim()
fun providerKeyOf(name: String): String = providerBase(name).lowercase().replace(" plus", "+").replace(Regex("[^a-z0-9+]"), "")

data class Availability(
    val flat: List<Provider> = emptyList(),
    val free: List<Provider> = emptyList(),
    val rent: List<Provider> = emptyList(),
)

data class Details(
    val title: Title,
    val overview: String,
    val runtime: String,
    val genres: List<String>,
    val tagline: String,
    val cast: List<String>,
    val people: List<Person> = emptyList(),
    val trailers: List<Pair<String, String>> = emptyList(),   // (Name, YouTube-Schlüssel)
    val cert: String = "",                                     // FSK
    val status: String = "",
    val seasons: Int = 0,
    val episodes: Int = 0,
    val makers: List<String> = emptyList(),                    // Regie bzw. Idee
    val makersLabel: String = "",
    val nextEpisode: String = "",
    val seasonList: List<Pair<Int, Int>> = emptyList(),      // (Staffel, Folgen), Specials am Ende
    val lastSeason: Int = 1,
    val networks: List<String> = emptyList(),
    /** Release-Radar für die Detailseite (aus denselben Daten, keine Extra-Abfrage): z. B. „Neue Folge S02E03 · 18.12.2026 · in 3 Tagen“ */
    val radar: List<String> = emptyList(),
)

data class Episode(val s: Int, val e: Int, val name: String, val overview: String, val english: Boolean, val runtime: Int, val rating: Double?, val date: String, val still: String?)

data class Person(val name: String, val role: String, val photo: String?, val id: Int = 0)

/** Ausschnitt aus dem Fundus-Konto (artifacts/fundus/users/{uid}). */
data class FundusData(
    val items: Map<String, Map<String, Any?>> = emptyMap(),
    val providers: List<Int> = emptyList(),
    val includeFree: Boolean = true,
    val tmdbKey: String = "",
    val tips: List<Title> = emptyList(),
    /** Schlüssel aller bisher gezeigten KI-Tipps (für die Trefferquote) */
    val hist: List<String> = emptyList(),
    val order: Map<String, Pair<Int, String?>> = emptyMap(),
    val rules: Map<String, Rules> = emptyMap(),
) {
    fun rule(m: String) = rules[m] ?: Rules()

    /** wie passRules() in der Web-App */
    fun passes(t: Title): Boolean {
        val r = rule(t.m)
        val y = t.year.take(4).toIntOrNull()
        if (r.minYear > 0 && y != null && y < r.minYear) return false
        if (r.minR > 0 && t.rating != null && t.votes >= 20 && t.rating < r.minR) return false
        if (r.exGid.isNotEmpty() && t.gids.any { it in r.exGid }) return false
        return true
    }

    fun status(k: String): String? = items[k]?.get("status") as? String
    /** Favoriten (Flag fav): Titel, zu denen man immer wieder zurückkehrt */
    fun fav(k: String): Boolean = items[k]?.get("fav") == true
    fun favorites(): List<Title> = favs
    private val favs: List<Title> by lazy { items.values.filter { it["fav"] == true }.mapNotNull { itemToTitle(it) }
        .sortedByDescending { (items[it.k]?.get("favTs") as? Number)?.toLong() ?: 0L } }
    /** Trefferquote der KI-Tipps: gemerkt/gut bewertet gegen abgelehnt. „Kenne ich schon“ zählt nicht als Fehlschlag. */
    class Hits(val label: String, val good: Int, val bad: Int) { val total get() = good + bad; val pct get() = if (total == 0) 0 else Math.round(100f * good / total) }
    private fun verdict(o: Map<String, Any?>): Boolean? = when {
        o["status"] in setOf("watch", "like", "love") || o["fol"] == true || o["fav"] == true -> true
        o["status"] in setOf("dislike", "hide") -> if (o["nr"] == "Kenne ich schon") null else false
        else -> null
    }
    fun hitRates(): Pair<Hits, List<Hits>> {
        val rated = hist.distinct().mapNotNull { k -> items[k]?.let { o -> verdict(o)?.let { v -> o to v } } }
        val all = Hits("Alle Bereiche", rated.count { it.second }, rated.count { !it.second })
        val by = rated.filter { it.first["m"] == "film" || it.first["m"] == "serie" }
            .flatMap { (o, v) -> (o["genres"] as? List<*>).orEmpty().mapNotNull { g -> (g as? String)?.let { it to v } }.distinct() }
            .groupBy({ it.first }, { it.second }).map { (g, l) -> Hits(g, l.count { it }, l.count { !it }) }
            .filter { it.total >= 2 }.sortedWith(compareByDescending<Hits> { it.total }.thenBy { it.label })
        return all to by
    }
    fun followed(k: String): Boolean = items[k]?.get("fol") == true || items[k]?.get("status") == "follow"

    /** Verfolgte Serien, neueste zuerst. */
    fun followList(): List<Title> = fols
    private val fols: List<Title> by lazy { items.values
        .filter { it["m"] == "serie" && (it["fol"] == true || it["status"] == "follow") }
        .sortedByDescending { (it["ts"] as? Number)?.toLong() ?: 0L }
        .mapNotNull { itemToTitle(it) } }

    /** Merkliste (nur Filme und Serien), sortiert wie in Fundus: Claude-Reihenfolge, sonst neueste zuerst. */
    fun watchlist(): List<Title> = watch
    private val watch: List<Title> by lazy { items.values
        .filter { it["status"] == "watch" && (it["m"] == "film" || it["m"] == "serie") }
        .mapNotNull { itemToTitle(it) }
        .sortedWith(compareBy<Title> { order[it.k]?.first ?: 999 }.thenByDescending { (items[it.k]?.get("ts") as? Number)?.toLong() ?: 0L })
        .map { t -> order[t.k]?.second?.let { t.copy(why = it) } ?: t } }

    companion object {
        fun itemToTitle(o: Map<String, Any?>): Title? {
            val m = o["m"] as? String ?: return null
            val id = when (val v = o["id"]) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull()
                else -> null
            } ?: return null
            val img = (o["img"] as? String)
            return Title(
                m = m, id = id,
                title = o["title"] as? String ?: "?",
                year = (o["year"] as? String) ?: "",
                poster = img,
                rating = (o["rating"] as? Number)?.toDouble(),
                genres = (o["genres"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                why = o["why"] as? String,
                gids = (o["gids"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList(),
                votes = (o["votes"] as? Number)?.toInt() ?: 0,
            )
        }
    }
}

data class Rules(val minYear: Int = 0, val minR: Double = 0.0, val exGid: List<Int> = emptyList())

/** Eintrag unter „Neuerscheinungen“. date: JJJJ-MM-TT */
data class Release(
    val id: String,
    val title: Title,
    val date: String,
    val label: String,
    val text: String,
    val followed: Boolean,
) {
    val days: Long get() = runCatching { java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), java.time.LocalDate.parse(date)) }.getOrDefault(0L)
    val upcoming: Boolean get() = days > 0
}
