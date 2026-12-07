package uk.terry.terrytv.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What the update file on Google Drive says for this app (v0.5). */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkId: String,
    /** Current provider address, for family copies that talk to the provider directly. */
    val server: String?,
    /** One line about what is new, shown in the update offer. */
    val notes: String? = null,
)

/**
 * In-app updates from a private, unlisted Google Drive folder (v0.5). The app knows one file:
 * terrytv.json. It names the newest version of each app and the Drive file holding its APK.
 * The APKs carry no logins, so nothing private is in Drive.
 */
class Updater(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val isFamily: Boolean get() = context.packageName.endsWith(".family")

    private fun driveUrl(id: String) = "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"

    suspend fun fetch(): UpdateInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(driveUrl(MANIFEST_ID)).header("User-Agent", "TerryTV").build()
        val text = client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Update check failed (${r.code})")
            r.body?.string().orEmpty()
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw IOException("Update file could not be read")
        val app = (root["apps"] as? JsonObject)?.get(context.packageName) as? JsonObject
        fun str(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.contentOrNull
        UpdateInfo(
            versionCode = str(app, "versionCode")?.toIntOrNull() ?: 0,
            versionName = str(app, "versionName").orEmpty(),
            apkId = str(app, "apk").orEmpty(),
            server = str(root, "server")?.trim()?.trimEnd('/')?.takeIf { it.startsWith("http") },
            notes = str(app, "notes")?.takeIf { it.isNotBlank() },
        )
    }

    fun installedVersionCode(): Int {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }

    /** Fire TV must allow TerryTV to install apps once. */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Opens the "install unknown apps" switch for TerryTV, if this Fire TV has that screen. */
    fun openInstallPermission(): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /** Downloads the APK, reporting progress 0..1. */
    suspend fun download(info: UpdateInfo, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        if (info.apkId.isBlank()) throw IOException("No download set for this version")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "terrytv-update.apk")
        val req = Request.Builder().url(driveUrl(info.apkId)).header("User-Agent", "TerryTV").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Download failed (${r.code})")
            val body = r.body ?: throw IOException("Download failed")
            val total = body.contentLength()
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
        }
        // Drive sends a web page instead of the file when a link is wrong; an APK starts with "PK".
        val head = out.inputStream().use { ByteArray(2).also { b -> it.read(b) } }
        if (out.length() < 1_000_000 || head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) {
            out.delete()
            throw IOException("Drive did not send the app file - check the link in terrytv.json")
        }
        out
    }

    /** Hands the APK to Fire OS; it shows its own Install screen. */
    fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("terrytv", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, id, Intent(context, InstallResultReceiver::class.java), flags)
            session.commit(pending.intentSender)
        }
    }

    companion object {
        /** terrytv.json in the "TerryTV updates" Drive folder. Replace it with Manage versions so this never changes. */
        const val MANIFEST_ID = "1LTY38-ycG6EIu1CM1WPG9t1R45LWpMgA"
    }
}

/** Receives the installer's answer; when Fire OS needs the user to confirm, shows its screen. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            else -> Unit // success restarts the app; failures leave the current version running
        }
    }
}
