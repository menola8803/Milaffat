package app.milaffat.update

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Nätet för uppdateringar. Fungerar på wifi, mobilnät och med VPN:
 * först telefonens vanliga namnuppslag, och om det misslyckas (t.ex. när en VPN:s
 * DNS inte svarar) slås namnet upp via krypterad DNS (DoH) hos Cloudflare och Google,
 * som nås direkt på IP-adress utan att behöva något namnuppslag.
 */
object UpdateNet {
    /** Kan bytas i tester för att låtsas att telefonens DNS inte fungerar. */
    internal var systemDns: Dns = Dns.SYSTEM

    /** Kan stängas av i tester (som när appen inte får använda nätet alls). */
    internal var dohEnabled = true

    private val bootstrap = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun doh(url: String, vararg ips: String): Dns = DnsOverHttps.Builder()
        .client(bootstrap)
        .url(url.toHttpUrl())
        .bootstrapDnsHosts(ips.map { InetAddress.getByName(it) })
        .includeIPv6(false)
        .build()

    private val dohServers: List<Dns> by lazy {
        listOf(
            doh("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1"),
            doh("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4"),
        )
    }

    /** Vilket sätt som senast hittade värden (för test och felsökning). */
    @Volatile var lastLookup: String = ""
        internal set

    val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val first = try {
                return systemDns.lookup(hostname).also { lastLookup = "system" }
            } catch (e: UnknownHostException) {
                e
            }
            if (!dohEnabled) throw first
            for ((i, server) in dohServers.withIndex()) {
                try {
                    val r = server.lookup(hostname)
                    if (r.isNotEmpty()) {
                        lastLookup = "doh$i"
                        return r
                    }
                } catch (ignored: Exception) {
                }
            }
            throw first
        }
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Utan automatiska omdirigeringar, för att läsa GitHubs "Location". */
    val noRedirect: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }
}
