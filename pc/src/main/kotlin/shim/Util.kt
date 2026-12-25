@file:Suppress("PackageDirectoryMismatch")

package android.util

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser

object Xml { fun newPullParser(): XmlPullParser = KXmlParser() }

object Base64 {
    const val DEFAULT = 0
    fun decode(s: String, flags: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(s)
}
