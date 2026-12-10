package uk.terry.terrytv.data

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Networking shared by the whole app (v0.6.2).
 *
 * Some UK broadband providers (EE, Sky, BT, Virgin) block streaming servers by answering DNS
 * lookups with "no such site". TerryTV looks names up through Cloudflare, then Google, over
 * HTTPS instead, so those blocks don't apply. Local names (proxmox1, *.lan) and IP addresses use
 * the TV's own lookup, and if both secure lookups fail the TV's own lookup is the last resort.
 */
object Net {
    private val bootstrap = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val cloudflare = DnsOverHttps.Builder().client(bootstrap)
        .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
        .bootstrapDnsHosts(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("1.0.0.1"))
        .includeIPv6(false)
        .build()

    private val google = DnsOverHttps.Builder().client(bootstrap)
        .url("https://dns.google/dns-query".toHttpUrl())
        .bootstrapDnsHosts(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("8.8.4.4"))
        .includeIPv6(false)
        .build()

    private class Cached(val at: Long, val addresses: List<InetAddress>)
    private val cache = ConcurrentHashMap<String, Cached>()

    val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val host = hostname.lowercase()
            if ('.' !in host || host.endsWith(".lan") || host.endsWith(".local") || host.endsWith(".home")) return Dns.SYSTEM.lookup(hostname)
            cache[host]?.takeIf { System.currentTimeMillis() - it.at < 10 * 60_000 }?.let { return it.addresses }
            for (resolver in listOf(cloudflare, google)) {
                val found = runCatching { resolver.lookup(host) }.getOrNull()
                if (!found.isNullOrEmpty()) {
                    cache[host] = Cached(System.currentTimeMillis(), found)
                    return found
                }
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    // ---- What happened on the way (v0.6.3), for "Play failed" check-ins ----

    private val hops = java.util.concurrent.ConcurrentLinkedDeque<String>()

    private fun note(s: String) {
        hops.addLast(s)
        while (hops.size > 8) hops.pollFirst()
    }

    /** The last few servers contacted and how each answered, oldest first. Host names only, no paths. */
    fun trail(): String = hops.joinToString(" > ")

    fun clearTrail() = hops.clear()

    private val recorder = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val where = "${req.url.scheme}://${req.url.host}" + (chain.connection()?.route()?.socketAddress?.address?.hostAddress?.let { " ($it)" } ?: "")
        try {
            val resp = chain.proceed(req)
            note("$where ${resp.code}")
            resp
        } catch (e: java.io.IOException) {
            note("$where ${e.javaClass.simpleName}")
            throw e
        }
    }

    /**
     * Connections that fail before any answer (refused, timed out, secure handshake cut) never reach
     * the recorder, so note them here with the server's name, port and address (v0.6.4).
     */
    private val failures = okhttp3.EventListener.Factory {
        object : okhttp3.EventListener() {
            @Volatile var host: String? = null
            override fun dnsStart(call: okhttp3.Call, domainName: String) { host = domainName }
            override fun connectFailed(
                call: okhttp3.Call,
                inetSocketAddress: java.net.InetSocketAddress,
                proxy: java.net.Proxy,
                protocol: okhttp3.Protocol?,
                ioe: java.io.IOException,
            ) {
                val name = host ?: inetSocketAddress.hostString
                note("$name:${inetSocketAddress.port} (${inetSocketAddress.address?.hostAddress}) FAILED ${ioe.javaClass.simpleName}")
            }
        }
    }

    /** A client for API calls and downloads that uses the lookup above. */
    fun client(connectSecs: Long = 10, readSecs: Long = 60): OkHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .addNetworkInterceptor(recorder)
        .eventListenerFactory(failures)
        .connectTimeout(connectSecs, TimeUnit.SECONDS)
        .readTimeout(readSecs, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true) // films and episodes hop between http and https
        .build()

    /** Video streaming through the same lookup. Redirects between http and https are followed. */
    @OptIn(UnstableApi::class)
    fun media(connectMs: Long, readMs: Long): OkHttpDataSource.Factory =
        OkHttpDataSource.Factory(client(1, 1).newBuilder().connectTimeout(connectMs, TimeUnit.MILLISECONDS).readTimeout(readMs, TimeUnit.MILLISECONDS).build())
            .setUserAgent("TerryTV")
}
