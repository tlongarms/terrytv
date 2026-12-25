@file:Suppress("PackageDirectoryMismatch")

package androidx.media3.common

/** What the shared code needs to log a failed film; [errorCodeName] is mpv's reason on a PC. */
class PlaybackException(val errorCodeName: String, cause: Throwable? = null) : Exception(cause)
