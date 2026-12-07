package uk.terry.terrytv.update

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Check-ins (FB7, v0.5.2): a tiny report to Terry's private Google Form, which fills a Google Sheet
 * only he can see. Sends a device name, app and version, what happened, and the Fire TV model.
 * Never logins, channels or viewing history. Failures are ignored.
 */
class CheckIn(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** A name to tell TVs apart when none has been set: "Family AFTGAZL #3f2a". */
    @SuppressLint("HardwareIds")
    fun defaultName(): String {
        val who = if (context.packageName.endsWith(".family")) "Family" else "Terry"
        val id = runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()
        return "$who ${Build.MODEL}" + (id?.takeLast(4)?.let { " #$it" } ?: "")
    }

    suspend fun send(device: String, version: String, event: String) = withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder()
                .add(DEVICE, device)
                .add(VERSION, version)
                .add(EVENT, event)
                .add(MODEL, "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
                .build()
            val req = Request.Builder().url(URL).post(body).header("User-Agent", "TerryTV").build()
            client.newCall(req).execute().close()
        }
    }

    private companion object {
        const val URL = "https://docs.google.com/forms/d/e/1FAIpQLScFU9eJh6aCwHWE4qRRZU9k_bwnlwkLnvqOEDKPAe2dIb70Rg/formResponse"
        const val DEVICE = "entry.1027672317"
        const val VERSION = "entry.1717743234"
        const val EVENT = "entry.1490507570"
        const val MODEL = "entry.2053100275"
    }
}
