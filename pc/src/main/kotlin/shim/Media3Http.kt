@file:Suppress("PackageDirectoryMismatch")

package androidx.media3.datasource.okhttp

/** Named by the shared Net.kt; video on a PC goes through mpv, so nothing here is used. */
class OkHttpDataSource private constructor() {
    class Factory(@Suppress("UNUSED_PARAMETER") client: okhttp3.OkHttpClient) {
        fun setUserAgent(@Suppress("UNUSED_PARAMETER") agent: String) = this
    }
}
