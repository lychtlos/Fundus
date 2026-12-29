package de.lychtlos.fundustv.data

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import de.lychtlos.fundustv.R

/**
 * Reihen auf dem Startbildschirm (Android-TV-„Kanäle“). Google TV zeigt sie direkt,
 * Projectivy Launcher unter „Kanäle bearbeiten → Fundus“ (dort einmal sichtbar schalten).
 * Ein Klick auf eine Karte öffnet den Titel in Fundus (fundus://title/serie/1234).
 */
object HomeChannels {
    private class Ch(val key: String, val name: String)
    private val FAV = Ch("fav", "Fundus · Favoriten")
    private val TIPS = Ch("tips", "Fundus · Für Dich")
    private val WATCH = Ch("watch", "Fundus · Merkliste")

    fun sync(ctx: Context, favs: List<Title>, tips: List<Title>, watch: List<Title>) {
        runCatching {
            fill(ctx, FAV, favs, first = true)
            fill(ctx, TIPS, tips.take(25))
            fill(ctx, WATCH, watch.take(25))
        }.onFailure { Helper.log("Startbildschirm-Reihen: ${it.message}") }
    }

    private fun channelId(ctx: Context, c: Ch, first: Boolean): Long? {
        val prefs = ctx.getSharedPreferences("channels", Context.MODE_PRIVATE)
        val saved = prefs.getLong(c.key, -1L)
        if (saved > 0 && exists(ctx, saved)) return saved
        val ch = Channel.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName(c.name)
            .setInternalProviderId(c.key)
            .setAppLinkIntentUri(Uri.parse("fundus://tab/${c.key}"))
            .build()
        val uri = ctx.contentResolver.insert(TvContractCompat.Channels.CONTENT_URI, ch.toContentValues()) ?: return null
        val id = ContentUris.parseId(uri)
        runCatching { BitmapFactory.decodeResource(ctx.resources, R.mipmap.ic_launcher)?.let { ChannelLogoUtils.storeChannelLogo(ctx, id, it) } }
        // erster Kanal: auf Google TV direkt sichtbar (weitere schaltet man in den Einstellungen frei)
        if (first) runCatching { TvContractCompat.requestChannelBrowsable(ctx, id) }
        prefs.edit().putLong(c.key, id).apply()
        return id
    }

    private fun exists(ctx: Context, id: Long): Boolean = runCatching {
        ctx.contentResolver.query(TvContractCompat.buildChannelUri(id), null, null, null, null)?.use { it.moveToFirst() } == true
    }.getOrDefault(false)

    private fun fill(ctx: Context, c: Ch, list: List<Title>, first: Boolean = false) {
        val id = channelId(ctx, c, first) ?: return
        val sig = list.joinToString("|") { it.k + it.title + it.poster + it.why }.hashCode().toString() + ":" + id
        val prefs = ctx.getSharedPreferences("channels", Context.MODE_PRIVATE)
        if (prefs.getString("sig-" + c.key, null) == sig) return
        // Programme neu schreiben (einfach und robust; wenige Einträge)
        ctx.contentResolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(id), null, null)
        list.forEachIndexed { i, t ->
            val p = PreviewProgram.Builder()
                .setChannelId(id)
                .setType(if (t.m == "film") TvContractCompat.PreviewPrograms.TYPE_MOVIE else TvContractCompat.PreviewPrograms.TYPE_TV_SERIES)
                .setTitle(t.title)
                .setDescription(t.why ?: t.year)
                .setPosterArtUri(Uri.parse(t.poster ?: return@forEachIndexed))
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                .setIntentUri(Uri.parse("fundus://title/${t.m}/${t.id}"))
                .setInternalProviderId(t.k)
                .setWeight(1000 - i)
                .build()
            ctx.contentResolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, p.toContentValues())
        }
        prefs.edit().putString("sig-" + c.key, sig).apply()
    }
}
