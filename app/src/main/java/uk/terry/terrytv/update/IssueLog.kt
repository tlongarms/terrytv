package uk.terry.terrytv.update

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Issue Log (v0.6.3): when something won't play, a row goes to Terry's private "TerryTV problems"
 * Google Form and its sheet, kept apart from check-ins. Sends the title, the kind of failure and
 * the servers contacted (names and addresses only). Logins are removed before sending. Failures
 * to send are ignored.
 */
class IssueLog {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun send(device: String, version: String, title: String, error: String, servers: String) = withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder()
                .add(DEVICE, device)
                .add(VERSION, version)
                .add(TITLE, title)
                .add(ERROR, error)
                .add(SERVERS, servers)
                .add(MODEL, "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
                .build()
            val req = Request.Builder().url(URL).post(body).header("User-Agent", "TerryTV").build()
            client.newCall(req).execute().close()
        }
    }

    private companion object {
        const val URL = "https://docs.google.com/forms/d/e/1FAIpQLSeoaewyTQcmBLAAYNnHazgKw-7aEa7XE9_nADXnp8L_cTrMPA/formResponse"
        const val DEVICE = "entry.726350929"
        const val VERSION = "entry.999994535"
        const val TITLE = "entry.991049728"
        const val ERROR = "entry.1762787582"
        const val SERVERS = "entry.1948022316"
        const val MODEL = "entry.1306565067"
    }
}
