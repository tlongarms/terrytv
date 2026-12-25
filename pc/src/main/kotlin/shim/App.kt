@file:Suppress("PackageDirectoryMismatch")

package android.app

import java.io.File

class Application(filesDir: File, packageName: String, version: String) : android.content.Context(filesDir, packageName, version)
