package de.lychtlos.fundustv.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import de.lychtlos.fundustv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Selbst-Update über die Paket-Sitzung (wie ein App-Store). So installierte Versionen gelten
 * nicht als „von Hand installiert“, die Bedienungshilfe bleibt ohne ADB-Befehl erlaubt.
 */
object Updater {
    private const val API = "https://api.github.com/repos/lychtlos/Fundus/releases/tags/tv-latest"
    private const val APK = "https://github.com/lychtlos/Fundus/releases/download/tv-latest/fundus-tv.apk"
    val current: Int get() = BuildConfig.VERSION_CODE

    /** neueste Build-Nummer auf GitHub, null bei Fehler */
    suspend fun latest(): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(API).openConnection() as HttpURLConnection
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.connectTimeout = 8000; c.readTimeout = 8000
            val name = JSONObject(c.inputStream.bufferedReader().readText()).optString("name")
            Regex("Build (\\d+)").find(name)?.groupValues?.get(1)?.toInt()
        }.getOrNull()
    }

    fun mayInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    /** lädt die neueste APK und übergibt sie dem Paket-Installer; Rückgabe: Fehlermeldung oder null */
    suspend fun install(ctx: Context, progress: (Int) -> Unit): String? = withContext(Dispatchers.IO) {
        if (!mayInstall(ctx)) return@withContext "Bitte zuerst „Unbekannte Apps installieren“ für Fundus erlauben"
        runCatching {
            val c = URL(APK).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 10000; c.readTimeout = 20000
            val len = c.contentLengthLong
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("fundus-tv.apk", 0, if (len > 0) len else -1).use { out ->
                    c.inputStream.use { inp ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (len > 0) { val p = (done * 100 / len).toInt(); if (p != last) { last = p; progress(p) } }
                        }
                    }
                    s.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pend = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setPackage(ctx.packageName), flags)
                s.commit(pend.intentSender)
            }
            null
        }.getOrElse { "Update fehlgeschlagen: ${it.message ?: it.javaClass.simpleName}" }
    }
}

/** Rückmeldung des Installers: Bestätigung anzeigen oder Fehler melden */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val i = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unbekannter Fehler"
                Helper.log("Update fehlgeschlagen: $m")
                Toast.makeText(ctx, "Update fehlgeschlagen: $m", Toast.LENGTH_LONG).show()
            }
        }
    }
}
