@file:Suppress("PackageDirectoryMismatch")

package android.net

import java.net.URLEncoder

object Uri {
    /** Like Android's: everything but letters, digits and _-!.~'()* is escaped, spaces as %20. */
    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        .replace("%21", "!").replace("%7E", "~").replace("%27", "'").replace("%28", "(").replace("%29", ")")
}
