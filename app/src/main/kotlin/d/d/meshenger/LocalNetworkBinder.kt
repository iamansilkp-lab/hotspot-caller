/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build

/*
 * When a phone joins a Wi-Fi network that has no internet (for example another phone's hotspot
 * in the countryside), Android prefers mobile data for app traffic, or has nothing at all.
 * Connections to the other phone on the local network can then fail even though both are on
 * the same Wi-Fi.
 *
 * While the connected Wi-Fi is not validated, send this app's traffic over that Wi-Fi.
 * With working internet the normal Android behavior is kept.
 *
 * The phone that *provides* the hotspot has no Wi-Fi "network" to bind to; local traffic to its
 * clients is routed correctly by Android already.
 */
class LocalNetworkBinder(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var bound: Network? = null

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || callback != null) {
            return
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                update(network, capabilities)
            }

            override fun onLost(network: Network) {
                release(network)
            }
        }

        try {
            cm.registerNetworkCallback(request, cb)
            callback = cb
        } catch (e: Exception) {
            Log.d(this, "start() $e")
        }
    }

    fun stop() {
        callback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        callback = null
        release(bound)
    }

    @Synchronized
    private fun update(network: Network, capabilities: NetworkCapabilities) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return
        }

        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!hasInternet) {
            if (bound != network) {
                Log.d(this, "update() Wi-Fi without internet, bind to $network")
                cm.bindProcessToNetwork(network)
                bound = network
            }
        } else if (bound == network) {
            release(network)
        }
    }

    @Synchronized
    private fun release(network: Network?) {
        if (network != null && network == bound) {
            Log.d(this, "release() unbind from $network")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                cm.bindProcessToNetwork(null)
            }
            bound = null
        }
    }
}
