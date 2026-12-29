package de.lychtlos.fundustv.data

import android.net.Uri
import org.json.JSONObject

/** TMDB (This product uses the TMDB API but is not endorsed or certified by TMDB). */
object Tmdb {
    private const val DEFAULT_KEY = "c59452df2b5d2d720c1e7b4b1bafd42f" // derselbe wie in der Fundus-Web-App
    private const val IMG = "https://image.tmdb.org/t/p/"

    @Volatile var userKey: String = ""
    private val key get() = userKey.trim().ifEmpty { DEFAULT_KEY }

    /* Antworten bleiben im RAM (6 h) und auf dem Gerät (Ordner dir), damit Start und Wechsel schnell gehen. */
    private class Hit(val at: Long, val json: JSONObject, val len: Int)
    /** RAM-Speicher mit Obergrenze (rund 8 Mio. Zeichen JSON), am längsten Unbenutztes fliegt zuerst */
    private object Ram {
        private const val MAX = 8_000_000L
        private val map = LinkedHashMap<String, Hit>(64, 0.75f, true)
        private var sum = 0L
        @Synchronized fun get(k: String): Hit? = map[k]
        @Synchronized fun put(k: String, h: Hit) {
            map.put(k, h)?.let { sum -= it.len }
            sum += h.len
            val it = map.entries.iterator()
            while (sum > MAX && it.hasNext()) { val e = it.next(); if (e.key == k) break; sum -= e.value.len; it.remove() }
        }
    }
    private const val TTL = 6 * 3600 * 1000L
    @Volatile var dir: java.io.File? = null

    private fun file(url: String): java.io.File? = dir?.let {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        java.io.File(it, h)
    }
    /** gespeicherte Antwort mit ihrem echten Alter (sonst gälte sie nach jedem Start wieder als frisch) */
    private suspend fun diskGet(url: String, maxAge: Long): Hit? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val f = file(url) ?: return@withContext null
        val at = f.lastModified()
        if (at == 0L || System.currentTimeMillis() - at > maxAge) null
        else runCatching { f.readText().let { Hit(at, JSONObject(it), it.length) } }.getOrNull()
    }
    private suspend fun diskPut(url: String, text: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        file(url)?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(text) } }
    }
    /** alte Antworten vom Gerät löschen (älter als 30 Tage, höchstens 3000 Dateien) */
    fun trim() {
        val old = System.currentTimeMillis() - 30L * 24 * 3600_000L
        val l = dir?.listFiles().orEmpty().map { it to it.lastModified() }.sortedByDescending { it.second }
        l.forEachIndexed { i, (f, at) -> if (i >= 3000 || at < old) f.delete() }
    }

    private suspend fun call(path: String, params: Map<String, String?> = emptyMap(), ttl: Long = TTL): JSONObject {
        val b = Uri.parse("https://api.themoviedb.org/3$path").buildUpon()
        if (!params.containsKey("language")) b.appendQueryParameter("language", "de-DE")
        params.forEach { (k, v) -> if (!v.isNullOrEmpty()) b.appendQueryParameter(k, v) }
        val headers = mutableMapOf<String, String>()
        if (key.length > 40) headers["Authorization"] = "Bearer $key" else b.appendQueryParameter("api_key", key)
        val url = b.build().toString()
        Ram.get(url)?.let { if (System.currentTimeMillis() - it.at < ttl) return it.json }
        diskGet(url, ttl)?.let { Ram.put(url, it); return it.json }
        val text = try { Http.getText(url, headers) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            // offline oder Fehler: lieber alte Daten als nichts
            return diskGet(url, Long.MAX_VALUE)?.json ?: throw e
        }
        val j = Http.parse(text)
        Ram.put(url, Hit(System.currentTimeMillis(), j, text.length))
        diskPut(url, text)
        return j
    }

    fun img(path: String?, size: String = "w500"): String? = path?.takeIf { it.isNotEmpty() }?.let { IMG + size + it }

    private fun parse(m: String, r: JSONObject): Title? {
        val id = r.optInt("id").takeIf { it > 0 } ?: return null
        val date = (if (m == "film") r.str("release_date") else r.str("first_air_date")) ?: ""
        return Title(
            m = m, id = id,
            title = (if (m == "film") r.str("title") else r.str("name")) ?: return null,
            year = date.take(4),
            poster = img(r.str("poster_path"), "w342"),
            backdrop = img(r.str("backdrop_path"), "w780"),
            rating = r.optDouble("vote_average").takeIf { !it.isNaN() && it > 0 },
            gids = r.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).map { a.optInt(it) } }
                ?: r.optJSONArray("genres")?.objects()?.map { it.optInt("id") } ?: emptyList(),
            votes = r.optInt("vote_count"),
            lang = r.optString("original_language"),
        )
    }

    /** Vorschläge nur auf Deutsch oder Englisch (Anime nur über die Kategorie „Anime“) */
    const val LANGS = "de|en"
    fun langOk(t: Title) = t.lang.isEmpty() || t.lang == "de" || t.lang == "en"

    private fun mOf(type: String) = if (type == "movie") "film" else "serie"

    suspend fun discover(
        type: String,
        providers: List<Int>,
        includeFree: Boolean,
        sort: String = "popularity.desc",
        minVotes: Int = if (type == "movie") 150 else 60,
        extra: Map<String, String?> = emptyMap(),
    ): List<Title> {
        val p = mutableMapOf<String, String?>("sort_by" to sort, "vote_count.gte" to minVotes.toString())
        if (providers.isNotEmpty()) {
            p["with_watch_providers"] = providers.joinToString("|")
            p["watch_region"] = "DE"
            p["with_watch_monetization_types"] = if (includeFree) "flatrate|free|ads" else "flatrate"
        }
        p["with_original_language"] = LANGS
        p.putAll(extra)
        val d = call("/discover/$type", p)
        return d.optJSONArray("results")?.objects()?.mapNotNull { parse(mOf(type), it) } ?: emptyList()
    }

    /** offizieller Titel-Schriftzug (Logo): deutsch bevorzugt, sonst englisch, sonst sprachneutral; null = keins */
    private val logoCache = java.util.Collections.synchronizedMap(HashMap<String, String?>())
    suspend fun logo(t: Title): String? {
        logoCache[t.k]?.let { return it }
        if (logoCache.containsKey(t.k)) return null
        val r = runCatching { call("/${t.type}/${t.id}/images", mapOf("include_image_language" to "de,en,null", "language" to null), ttl = 7 * 24 * 3600_000L) }.getOrNull()
        val logos = r?.optJSONArray("logos")?.objects().orEmpty().filter { !it.optString("file_path").endsWith(".svg") }
        val pick = listOf("de", "en", "").firstNotNullOfOrNull { lang -> logos.firstOrNull { it.optString("iso_639_1").let { l -> if (lang.isEmpty()) l.isEmpty() || l == "null" else l == lang } } }
        val url = pick?.optString("file_path")?.ifEmpty { null }?.let { IMG + "w500" + it }
        if (r != null) logoCache[t.k] = url
        return url
    }

    /** einzelner Titel über die TMDB-ID */
    suspend fun byId(m: String, id: Int): Title? = runCatching { parse(m, call(if (m == "film") "/movie/$id" else "/tv/$id")) }.getOrNull()

    /* ---------- JustWatch: was bei einem Dienst in Deutschland gerade gefragt ist ---------- */
    private var jwShort: Map<Int, String>? = null
    private suspend fun jwPackages(): Map<Int, String> {
        jwShort?.let { return it }
        val r = Http.postJson("https://apis.justwatch.com/graphql", JSONObject().put("query", "{ packages(country: DE, platform: WEB) { packageId shortName } }"))
        jwErr(r, "Dienste")
        val m = r.optJSONObject("data")?.optJSONArray("packages")?.objects().orEmpty()
            .associate { it.optInt("packageId") to it.optString("shortName") }.filterValues { it.isNotEmpty() }
        if (m.isNotEmpty()) jwShort = m
        return m
    }
    private fun jwErr(r: JSONObject, what: String) {
        r.optJSONArray("errors")?.optJSONObject(0)?.optString("message")?.let { Helper.log("JustWatch $what: ${it.take(120)}") }
    }
    private val JW_POP = """
query P(${'$'}country: Country!, ${'$'}language: Language!, ${'$'}first: Int!, ${'$'}filter: TitleFilter, ${'$'}sortBy: PopularTitlesSorting!) {
  popularTitles(country: ${'$'}country, first: ${'$'}first, filter: ${'$'}filter, sortBy: ${'$'}sortBy) {
    edges { node { ... on MovieOrShow { content(country: ${'$'}country, language: ${'$'}language) { externalIds { tmdbId } } } } }
  }
}"""
    private val jwPopCache = HashMap<String, Pair<Long, List<Int>>>()

    /**
     * TMDB-IDs der Titel, die bei JustWatch für diesen Dienst in Deutschland gerade im Trend liegen
     * (Klicks der letzten Tage), ersatzweise „beliebt“. Leere Liste, wenn JustWatch nicht antwortet.
     */
    suspend fun jwPopular(providerId: Int, m: String, first: Int = 40): List<Int> {
        val ck = "$providerId|$m"
        jwPopCache[ck]?.let { (t, l) -> if (System.currentTimeMillis() - t < 3 * 3600_000L) return l }
        val short = runCatching { jwPackages()[providerId] }.onFailure { Helper.log("JustWatch Dienste: ${it.message}") }.getOrNull()
            ?: return emptyList<Int>().also { Helper.log("JustWatch: kein Kürzel für Dienst $providerId") }
        for (sort in listOf("TRENDING", "POPULAR")) {
            val vars = JSONObject().put("country", "DE").put("language", "de").put("first", first).put("sortBy", sort)
                .put("filter", JSONObject().put("objectTypes", org.json.JSONArray().put(if (m == "film") "MOVIE" else "SHOW")).put("packages", org.json.JSONArray().put(short)))
            val ids = runCatching {
                Http.postJson("https://apis.justwatch.com/graphql", JSONObject().put("query", JW_POP).put("variables", vars))
                    .also { jwErr(it, sort) }
                    .optJSONObject("data")?.optJSONObject("popularTitles")?.optJSONArray("edges")?.objects().orEmpty()
                    .mapNotNull { it.optJSONObject("node")?.optJSONObject("content")?.optJSONObject("externalIds")?.optString("tmdbId")?.toIntOrNull() }
            }.onFailure { Helper.log("JustWatch $sort: ${it.message}") }.getOrDefault(emptyList()).distinct()
            Helper.log("JustWatch $sort ($short, $m): ${ids.size} Titel")
            if (ids.size >= 5) { jwPopCache[ck] = System.currentTimeMillis() to ids; return ids }
        }
        return emptyList()
    }

    suspend fun trending(): List<Title> {
        val d = call("/trending/all/week")
        return d.optJSONArray("results")?.objects()?.mapNotNull {
            when (it.optString("media_type")) {
                "movie" -> parse("film", it)
                "tv" -> parse("serie", it)
                else -> null
            }
        }?.filter { langOk(it) } ?: emptyList()
    }

    suspend fun search(q: String, page: Int = 1): List<Title> {
        val d = call("/search/multi", mapOf("query" to q, "include_adult" to "false", "page" to page.toString()))
        return d.optJSONArray("results")?.objects()?.mapNotNull {
            when (it.optString("media_type")) {
                "movie" -> parse("film", it)
                "tv" -> parse("serie", it)
                else -> null
            }
        } ?: emptyList()
    }

    /** Person: (Kurzinfo, Serien, Filme) – ohne Auftritte als sie selbst, Talk- und Nachrichtensendungen; meistbewertete zuerst */
    suspend fun person(id: Int): Triple<String, List<Title>, List<Title>> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val d = call("/person/$id", mapOf("append_to_response" to "combined_credits"), ttl = 24 * 3600 * 1000L)
        val self = Regex("(?i)^(self|himself|herself|sich selbst|narrator|erzähler|host)")
        val cast = d.optJSONObject("combined_credits")?.optJSONArray("cast")?.objects().orEmpty()
            .filter { !self.containsMatchIn(it.optString("character")) }
            .sortedByDescending { it.optInt("vote_count") }
        fun list(type: String, m: String) = cast.filter { it.optString("media_type") == type }
            .filter { c -> m != "serie" || (0 until (c.optJSONArray("genre_ids")?.length() ?: 0)).none { c.getJSONArray("genre_ids").optInt(it) in setOf(10767, 10763) } }
            .mapNotNull { c -> parse(m, c)?.let { t -> c.str("character")?.let { r -> t.copy(why = "als $r") } ?: t } }
            .distinctBy { it.k }
        val born = d.str("birthday")?.split("-")?.let { if (it.size == 3) it[2] + "." + it[1] + "." + it[0] else null }
        val info = listOfNotNull(born?.let { "geb. $it" }, d.str("place_of_birth")).joinToString(" · ") +
            (d.str("biography")?.let { "\n" + it } ?: "")
        Triple(info, list("tv", "serie"), list("movie", "film"))
    }

    /** Folgen einer Staffel, deutsch; fehlende Inhaltsangaben englisch (markiert) */
    suspend fun season(id: Int, n: Int): List<Episode> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val d = call("/tv/$id/season/$n", ttl = 24 * 3600 * 1000L)
        val eps = d.optJSONArray("episodes")?.objects().orEmpty()
        val en = if (eps.any { it.str("overview") == null }) runCatching { call("/tv/$id/season/$n", mapOf("language" to "en-US"), ttl = 24 * 3600 * 1000L) }.getOrNull() else null
        val enOv = en?.optJSONArray("episodes")?.objects().orEmpty().associate { it.optInt("episode_number") to (it.str("overview") ?: "") }
        eps.map { e ->
            val de = e.str("overview")
            val num = e.optInt("episode_number")
            Episode(
                s = e.optInt("season_number"), e = num, name = e.str("name") ?: "Folge $num",
                overview = de ?: enOv[num].orEmpty(), english = de == null && !enOv[num].isNullOrEmpty(),
                runtime = e.optInt("runtime"), rating = e.optDouble("vote_average").takeIf { !it.isNaN() && it > 0 && e.optInt("vote_count") >= 3 },
                date = e.str("air_date") ?: "", still = img(e.str("still_path"), "w300"),
            )
        }
    }

    suspend fun recommendations(t: Title): List<Title> {
        val d = call("/${t.type}/${t.id}/recommendations")
        return d.optJSONArray("results")?.objects()?.mapNotNull { parse(t.m, it) }?.filter { langOk(it) || (t.lang.isNotEmpty() && it.lang == t.lang) } ?: emptyList()
    }

    suspend fun details(t: Title): Details = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { detailsImpl(t) }

    private suspend fun detailsImpl(t: Title): Details {
        val d = call("/${t.type}/${t.id}", mapOf(
            "append_to_response" to if (t.m == "film") "credits,videos,release_dates" else "aggregate_credits,credits,videos,content_ratings",
            "include_video_language" to "de,en,null",
        ), ttl = 24 * 3600 * 1000L)
        val base = parse(t.m, d) ?: t
        val runtime = if (t.m == "film") {
            d.optInt("runtime").takeIf { it > 0 }?.let { "${it / 60} h ${it % 60} min" } ?: ""
        } else {
            val s = d.optInt("number_of_seasons")
            if (s > 0) "$s Staffel" + (if (s == 1) "" else "n") else ""
        }
        val genres = d.optJSONArray("genres")?.objects()?.mapNotNull { it.str("name") } ?: emptyList()
        val cast = d.optJSONObject("credits")?.optJSONArray("cast")?.objects()?.take(6)?.mapNotNull { it.str("name") } ?: emptyList()
        // Besetzung mit Foto und Rolle (Serien: über alle Staffeln)
        val agg = d.optJSONObject("aggregate_credits")?.optJSONArray("cast")?.objects()
        val people = (agg?.take(20)?.mapNotNull { p ->
            val n = p.str("name") ?: return@mapNotNull null
            val role = p.optJSONArray("roles")?.objects()?.firstOrNull()?.str("character") ?: ""
            Person(n, role, img(p.str("profile_path"), "w185"), p.optInt("id"))
        } ?: d.optJSONObject("credits")?.optJSONArray("cast")?.objects()?.take(20)?.mapNotNull { p ->
            val n = p.str("name") ?: return@mapNotNull null
            Person(n, p.str("character") ?: "", img(p.str("profile_path"), "w185"), p.optInt("id"))
        })?.distinctBy { it.name } ?: emptyList()
        val vids = d.optJSONObject("videos")?.optJSONArray("results")?.objects().orEmpty()
            .filter { it.optString("site") == "YouTube" && it.optString("type") in setOf("Trailer", "Teaser") }
            .sortedWith(compareBy({ it.optString("iso_639_1") != "de" }, { it.optString("type") != "Trailer" }))
            .mapNotNull { v -> v.str("key")?.let { (v.str("name") ?: "Trailer") to it } }
            .distinctBy { it.second }.take(3)
        val cert = if (t.m == "film") {
            d.optJSONObject("release_dates")?.optJSONArray("results")?.objects()?.firstOrNull { it.optString("iso_3166_1") == "DE" }
                ?.optJSONArray("release_dates")?.objects()?.mapNotNull { it.str("certification") }?.firstOrNull() ?: ""
        } else {
            d.optJSONObject("content_ratings")?.optJSONArray("results")?.objects()?.firstOrNull { it.optString("iso_3166_1") == "DE" }?.str("rating") ?: ""
        }
        val status = when (d.optString("status")) {
            "Returning Series" -> "Läuft"; "Ended" -> "Beendet"; "Canceled" -> "Abgesetzt"; "In Production" -> "In Produktion"
            "Released" -> ""; "Post Production" -> "Bald im Kino"; "Planned" -> "Geplant"; else -> ""
        }
        val makers = if (t.m == "film") d.optJSONObject("credits")?.optJSONArray("crew")?.objects()?.filter { it.optString("job") == "Director" }?.mapNotNull { it.str("name") }.orEmpty()
            else d.optJSONArray("created_by")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
        val next = d.optJSONObject("next_episode_to_air")?.let { e ->
            val dt = e.str("air_date")?.split("-")?.let { p -> if (p.size == 3) p[2] + "." + p[1] + "." + p[0] else null } ?: return@let ""
            "S" + e.optInt("season_number").toString().padStart(2, '0') + "E" + e.optInt("episode_number").toString().padStart(2, '0') + " am " + dt
        } ?: ""
        // Release-Radar aus den ohnehin geladenen Daten
        val today = java.time.LocalDate.now()
        fun fmt(iso: String): String? = runCatching {
            val d0 = java.time.LocalDate.parse(iso.take(10))
            val n = java.time.temporal.ChronoUnit.DAYS.between(today, d0)
            val rel = when { n == 0L -> "heute"; n == 1L -> "morgen"; n > 1 -> "in $n Tagen"; n == -1L -> "gestern"; else -> "vor ${-n} Tagen" }
            "%02d.%02d.%d · %s".format(d0.dayOfMonth, d0.monthValue, d0.year, rel)
        }.getOrNull()
        fun days(iso: String) = runCatching { java.time.temporal.ChronoUnit.DAYS.between(today, java.time.LocalDate.parse(iso.take(10))) }.getOrDefault(-9999L)
        fun ep(e: JSONObject) = "S" + e.optInt("season_number").toString().padStart(2, '0') + "E" + e.optInt("episode_number").toString().padStart(2, '0')
        val radar = mutableListOf<String>()
        if (t.m == "serie") {
            d.optJSONObject("next_episode_to_air")?.let { e -> e.str("air_date")?.let { a -> fmt(a)?.let { f ->
                radar += (if (e.optInt("episode_number") == 1) "Neue Staffel startet" else "Nächste Folge") + " " + ep(e) + " · " + f } } }
            d.optJSONObject("last_episode_to_air")?.let { e -> e.str("air_date")?.let { a -> fmt(a)?.let { f ->
                radar += (if (days(a) < -45) "Zuletzt erschienen" else if (e.optInt("episode_number") == 1) "Neue Staffel gestartet" else "Neue Folge erschienen") + " " + ep(e) + " · " + f } } }
        } else {
            val de = d.optJSONObject("release_dates")?.optJSONArray("results")?.objects()?.firstOrNull { it.optString("iso_3166_1") == "DE" }
            val first = HashMap<Int, String>()
            de?.optJSONArray("release_dates")?.objects()?.forEach { r ->
                val ty = r.optInt("type").let { if (it == 2) 3 else it }
                val dt = r.optString("release_date").take(10)
                if (ty in setOf(3, 4) && dt.length == 10 && (first[ty] == null || dt < first[ty]!!)) first[ty] = dt
            }
            listOf(3 to "Kinostart", 4 to "Digital erhältlich").forEach { (ty, l) ->
                first[ty]?.let { dt -> if (days(dt) in -84..365) fmt(dt)?.let { radar += "$l · $it" } }
            }
        }
        return Details(
            radar = radar,
            title = base.copy(why = t.why, poster = base.poster ?: t.poster),
            overview = d.str("overview") ?: "",
            runtime = runtime,
            genres = genres,
            tagline = d.str("tagline") ?: "",
            cast = cast,
            people = people,
            trailers = vids,
            cert = cert,
            status = status,
            seasons = d.optInt("number_of_seasons"),
            seasonList = d.optJSONArray("seasons")?.objects().orEmpty().filter { it.optInt("episode_count") > 0 }
                .map { it.optInt("season_number") to it.optInt("episode_count") }.sortedWith(compareBy({ it.first == 0 }, { it.first })),
            lastSeason = d.optJSONObject("last_episode_to_air")?.optInt("season_number") ?: 1,
            episodes = d.optInt("number_of_episodes"),
            makers = makers.take(3),
            makersLabel = if (t.m == "film") "Regie" else "Idee",
            nextEpisode = next,
            networks = d.optJSONArray("networks")?.objects()?.mapNotNull { it.str("name") }.orEmpty().take(2),
        )
    }

    suspend fun availability(t: Title): Availability {
        val d = call("/${t.type}/${t.id}/watch/providers", mapOf("language" to ""))
        val de = d.optJSONObject("results")?.optJSONObject("DE") ?: return Launcher.jwAvailability(t) ?: mediathek(t)?.let { Availability(free = listOf(it)) } ?: Availability()
        fun list(k: String) = de.optJSONArray(k)?.objects()?.map {
            Provider(it.optInt("provider_id"), it.optString("provider_name"), img(it.str("logo_path"), "w154"))
        } ?: emptyList()
        val a = Availability(
            flat = list("flatrate"),
            free = (list("free") + list("ads")).distinctBy { it.id },
            rent = (list("rent") + list("buy")).distinctBy { it.id },
        )
        // TMDB kennt kein Abo-/Gratis-Angebot (oft bei Mediatheken): bei JustWatch nachsehen
        if (a.flat.isEmpty() && a.free.isEmpty()) {
            Launcher.jwAvailability(t)?.let { j -> if (j.flat.isNotEmpty() || j.free.isNotEmpty()) return a.copy(flat = j.flat, free = j.free) }
            mediathek(t)?.let { return a.copy(free = listOf(it)) }
        }
        return a
    }

    /**
     * Öffentlich-rechtliche Sendungen fehlen oft bei TMDB und JustWatch. Läuft eine Serie aktuell (oder bis vor einem Jahr)
     * bei ZDF/ARD/arte, ist sie in deren Mediathek – dann diese als Gratis-Angebot zeigen.
     */
    private suspend fun mediathek(t: Title): Provider? {
        if (t.m != "serie") return null
        val d = runCatching { call("/tv/${t.id}") }.getOrNull() ?: return null
        val last = d.optString("last_air_date").take(10)
        val recent = d.optBoolean("in_production") || (last.length == 10 && runCatching {
            java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(last), java.time.LocalDate.now()) <= 365
        }.getOrDefault(false))
        if (!recent) return null
        val nets = d.optJSONArray("networks")?.objects()?.map { it.optString("name").lowercase() }.orEmpty()
        val zdf = setOf("zdf", "zdfneo", "zdfinfo", "3sat")
        val ard = setOf("das erste", "ard", "one", "tagesschau24", "ndr", "wdr", "br", "br fernsehen", "swr", "mdr", "hr", "hr-fernsehen", "rbb", "sr", "radio bremen", "ard alpha", "funk")
        return when {
            nets.any { it in zdf } -> Provider(537, "ZDF", null)
            nets.any { it in ard } -> Provider(219, "ARD Mediathek", null)
            nets.any { it == "arte" } -> Provider(234, "Arte", null)
            else -> null
        }
    }

    /** Letzte und nächste Folge einer Serie: (Datum, Staffel, Folge, Name) */
    suspend fun episodes(id: Int): List<Triple<String, Pair<Int, Int>, String>> {
        val d = call("/tv/$id")
        return listOf("last_episode_to_air", "next_episode_to_air").mapNotNull { k ->
            val e = d.optJSONObject(k) ?: return@mapNotNull null
            val date = e.str("air_date") ?: return@mapNotNull null
            Triple(date, e.optInt("season_number") to e.optInt("episode_number"), e.str("name") ?: "")
        }
    }

    /** Kino- und Digitalstart in Deutschland: (Datum, "Kinostart"/"Digital") */
    suspend fun movieDates(id: Int): List<Pair<String, String>> {
        val d = call("/movie/$id/release_dates", mapOf("language" to ""))
        val de = d.optJSONArray("results")?.objects()?.firstOrNull { it.optString("iso_3166_1") == "DE" } ?: return emptyList()
        return de.optJSONArray("release_dates")?.objects()?.mapNotNull { r ->
            val date = r.str("release_date")?.take(10) ?: return@mapNotNull null
            when (r.optInt("type")) { 3 -> date to "Kinostart"; 4 -> date to "Digital"; else -> null }
        }?.distinctBy { it.second } ?: emptyList()
    }

    /** Streamingdienste in Deutschland (Filme + Serien), nach Bedeutung sortiert. */
    suspend fun providerList(): List<Provider> {
        val out = LinkedHashMap<Int, Pair<Int, Provider>>()
        for (type in listOf("movie", "tv")) {
            val d = call("/watch/providers/$type", mapOf("watch_region" to "DE", "language" to "de-DE"))
            d.optJSONArray("results")?.objects()?.forEach {
                val id = it.optInt("provider_id")
                val prio = it.optJSONObject("display_priorities")?.optInt("DE", 999) ?: it.optInt("display_priority", 999)
                val p = Provider(id, it.optString("provider_name"), img(it.str("logo_path"), "w154"))
                val cur = out[id]
                if (cur == null || prio < cur.first) out[id] = prio to p
            }
        }
        return out.values.sortedBy { it.first }.map { it.second }
    }
}
