package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

data class NetworkStatusSnapshot(
    val isNetworkAvailable: Boolean,
    val isInternetValidated: Boolean
)

interface NetworkMonitor {
    val isOnline: Flow<Boolean>

    fun currentSnapshot(): NetworkStatusSnapshot = NetworkStatusSnapshot(
        isNetworkAvailable = true,
        isInternetValidated = true
    )
}

/**
 * Pure helper so network validation rules can be unit-tested deterministically.
 * A network is only considered online when BOTH NET_CAPABILITY_INTERNET and
 * NET_CAPABILITY_VALIDATED are present.
 */
object NetworkCapabilitiesValidator {
    fun isValidatedInternet(hasInternet: Boolean, hasValidated: Boolean): Boolean =
        hasInternet && hasValidated
}

class ConnectivityNetworkMonitor(
    private val context: Context
) : NetworkMonitor {

    private fun readSnapshot(connectivityManager: ConnectivityManager?): NetworkStatusSnapshot {
        if (connectivityManager == null) {
            return NetworkStatusSnapshot(isNetworkAvailable = false, isInternetValidated = false)
        }
        val activeNetwork = connectivityManager.activeNetwork
            ?: return NetworkStatusSnapshot(isNetworkAvailable = false, isInternetValidated = false)
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return NetworkStatusSnapshot(isNetworkAvailable = true, isInternetValidated = false)
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val hasValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return NetworkStatusSnapshot(
            isNetworkAvailable = hasInternet,
            isInternetValidated = NetworkCapabilitiesValidator.isValidatedInternet(hasInternet, hasValidated)
        )
    }

    override fun currentSnapshot(): NetworkStatusSnapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        return readSnapshot(cm)
    }

    override val isOnline: Flow<Boolean> = callbackFlow {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (connectivityManager == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        fun checkValidatedOnline(): Boolean = readSnapshot(connectivityManager).isInternetValidated

        trySend(checkValidatedOnline())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Do NOT blindly emit true on onAvailable(): wait for VALIDATED capability.
                trySend(checkValidatedOnline())
            }

            override fun onLost(network: Network) {
                trySend(checkValidatedOnline())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val hasValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                trySend(NetworkCapabilitiesValidator.isValidatedInternet(hasInternet, hasValidated))
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        try {
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            trySend(false)
        }

        awaitClose {
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }.conflate()
}
