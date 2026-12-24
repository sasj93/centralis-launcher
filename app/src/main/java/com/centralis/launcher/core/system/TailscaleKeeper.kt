package com.centralis.launcher.core.system

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The head unit sleeps on ignition off and the Tailscale VPN may not come back by itself.
 *
 * So: whenever Wi-Fi gets internet and no VPN is up, ask Tailscale to connect, through the
 * broadcast its app offers for automation (`com.tailscale.ipn.CONNECT_VPN`). Nothing is changed in
 * system settings; if Tailscale is not installed or not logged in this does nothing. It only asks
 * while the SSH bridge option is on (off by default): that is what needs the VPN.
 */
@Singleton
class TailscaleKeeper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val main = Handler(Looper.getMainLooper())
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var started = false
    private var wanted: () -> Boolean = { false }
    private var lastAskMs = 0L

    /** [wanted] is read before every request, so turning the option off takes effect at once. */
    fun start(wanted: () -> Boolean) {
        this.wanted = wanted
        if (started) return
        started = true
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching {
            cm.registerNetworkCallback(wifi, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Give Tailscale a moment in case it does reconnect by itself, then check.
                    main.postDelayed({ ensure() }, 4_000)
                    main.postDelayed({ ensure() }, 20_000)
                }
            })
        }
        main.postDelayed({ ensure() }, 8_000)
    }

    private fun vpnUp(): Boolean = runCatching {
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrDefault(false)

    private fun installed(): Boolean = runCatching { context.packageManager.getPackageInfo(PKG, 0); true }.getOrDefault(false)

    fun ensure() {
        if (!wanted() || vpnUp() || !installed()) return
        val now = System.currentTimeMillis()
        if (now - lastAskMs < 15_000) return
        lastAskMs = now
        runCatching {
            context.sendBroadcast(Intent(ACTION_CONNECT).setClassName(PKG, "$PKG.IPNReceiver"))
            Log.i("TailscaleKeeper", "pedi ao Tailscale para conectar")
        }
    }

    companion object {
        private const val PKG = "com.tailscale.ipn"
        private const val ACTION_CONNECT = "com.tailscale.ipn.CONNECT_VPN"
    }
}
