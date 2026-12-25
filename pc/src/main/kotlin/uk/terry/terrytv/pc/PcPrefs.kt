package uk.terry.terrytv.pc

import java.io.File
import java.util.Properties

/** Things only a PC has: volume, window size and place. Kept beside the shared settings. */
class PcPrefs(dir: File) {
    private val file = File(dir, "pc.properties")
    private val props = Properties().apply { runCatching { file.inputStream().use { load(it) } } }

    fun int(key: String, default: Int) = props.getProperty(key)?.toIntOrNull() ?: default

    @Synchronized
    fun set(key: String, value: Int) {
        if (props.setProperty(key, "$value") == "$value") return
        runCatching { file.outputStream().use { props.store(it, null) } }
    }
}
