package app.milaffat.update

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings as AndroidSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Kollar om Milaffat själv får använda internet. Android har ingen fråga för internet,
 * men telefonen kan stänga av mobildata eller wifi för en enskild app (t.ex. "Mobildata"
 * under Appinfo). Då når appen ingenting fast telefonen har nät, och det märks här.
 */
object NetAccess {
    enum class State { OK, NO_NETWORK, BLOCKED }

    /** Kan bytas i tester. */
    internal var probe: suspend (Context) -> State = { realProbe(it) }

    /** Öppnar en anslutning. Kan bytas i tester för att låtsas att nätet är stängt för appen. */
    internal var connect: (InetSocketAddress, Int) -> Unit = { addr, timeout -> Socket().use { it.connect(addr, timeout) } }

    suspend fun check(context: Context): State = probe(context)

    /** Har telefonen något nät alls (wifi, 4G, 5G, VPN)? */
    fun hasNetwork(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    @Suppress("DEPRECATION")
    private fun blockedBySystem(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetworkInfo?.detailedState == android.net.NetworkInfo.DetailedState.BLOCKED
    }

    private suspend fun realProbe(context: Context): State = withContext(Dispatchers.IO) {
        if (!hasNetwork(context)) return@withContext State.NO_NETWORK
        if (blockedBySystem(context)) return@withContext State.BLOCKED
        // Telefonen har nät. Når appen ut? Prova direkt på IP-adress (inget namnuppslag behövs).
        for (ip in listOf("1.1.1.1", "8.8.8.8")) {
            try {
                connect(InetSocketAddress(ip, 443), 4000)
                return@withContext State.OK
            } catch (_: Exception) {
            }
        }
        try {
            val addr = UpdateNet.dns.lookup("github.com").first()
            connect(InetSocketAddress(addr, 443), 4000)
            State.OK
        } catch (_: Exception) {
            State.BLOCKED
        }
    }

    /** Var felet ett nätverksfel (inget nät eller nätet stängt för appen)? */
    fun isNetworkError(e: Throwable): Boolean {
        val all = generateSequence(e) { it.cause }.flatMap { sequenceOf(it) + it.suppressed.asSequence() }
        return all.any {
            it is java.net.UnknownHostException || it is java.net.ConnectException ||
                it is java.net.NoRouteToHostException || it is java.net.SocketTimeoutException ||
                (it is java.net.SocketException && it.message?.contains("EPERM") == true)
        }
    }

    /** Öppnar Appinfo för Milaffat, där mobildata och wifi slås på för appen. */
    fun openAppSettings(context: Context) {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
