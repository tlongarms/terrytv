@file:Suppress("PackageDirectoryMismatch")

package android.content

import java.io.File

/** Stand-in for Android's Context: where files go and what the app is called. */
open class Context(val filesDir: File, val packageName: String, private val version: String) {
    val packageManager = PackageManager()
    inner class PackageManager { fun getPackageInfo(name: String, flags: Int) = PackageInfo(version) }
    class PackageInfo(val versionName: String)
}
