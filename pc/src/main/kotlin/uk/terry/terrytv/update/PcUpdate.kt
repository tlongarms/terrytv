package uk.terry.terrytv.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkId: String, val server: String?, val notes: String? = null)

/** The PC app is updated by running a newer installer, so the TV's Drive updates are switched off here. */
class Updater(@Suppress("UNUSED_PARAMETER") context: Context) {
    val isFamily = false
    fun fetch() = UpdateInfo(0, "", "", null)
    fun installedVersionCode() = 1
    fun canInstall() = false
    fun openInstallPermission() = false
    fun download(info: UpdateInfo, @Suppress("UNUSED_PARAMETER") progress: (Float) -> Unit): File = error("No download for ${info.versionName}")
    fun install(@Suppress("UNUSED_PARAMETER") file: File) = Unit
}

private val client by lazy {
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
}
private val model = "PC (${System.getProperty("os.name")})"

private suspend fun sendForm(form: String, fields: Map<String, String>) {
    if (System.getProperty("terrytv.quiet") != null) return // test runs stay out of Terry's sheets
    withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add("entry.$k", v) } }.build()
            val req = Request.Builder().url("https://docs.google.com/forms/d/e/$form/formResponse").post(body).header("User-Agent", "TerryTV").build()
            client.newCall(req).execute().close()
        }
    }
}

/** The same private check-ins sheet as the TVs. */
class CheckIn(@Suppress("UNUSED_PARAMETER") context: Context) {
    fun defaultName() = "Terry PC"
    suspend fun send(device: String, version: String, event: String) = sendForm(
        "1FAIpQLScFU9eJh6aCwHWE4qRRZU9k_bwnlwkLnvqOEDKPAe2dIb70Rg",
        mapOf("1027672317" to device, "1717743234" to version, "1490507570" to event, "2053100275" to model),
    )
}

/** The same private Issue Log as the TVs. */
class IssueLog {
    suspend fun send(device: String, version: String, title: String, error: String, servers: String) = sendForm(
        "1FAIpQLSeoaewyTQcmBLAAYNnHazgKw-7aEa7XE9_nADXnp8L_cTrMPA",
        mapOf("726350929" to device, "999994535" to version, "991049728" to title, "1762787582" to error, "1948022316" to servers, "1306565067" to model),
    )
}
