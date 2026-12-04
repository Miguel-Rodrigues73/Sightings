package pt.sightings.core.data.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import pt.sightings.core.data.model.NetworkStatus

/**
 * Online/offline and metered/unmetered, as a StateFlow. Screens use it to show an offline banner,
 * disable online-only actions and pick image quality (connectivity-based adaptation).
 */
class ConnectivityObserver(context: Context, scope: CoroutineScope) {

    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    val status: StateFlow<NetworkStatus> = callbackFlow {
        trySend(connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork).toStatus())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.toStatus())
            }

            override fun onLost(network: Network) {
                trySend(NetworkStatus(isOnline = false, isMetered = false))
            }
        }
        connectivityManager.registerDefaultNetworkCallback(callback)
        awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
    }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, NetworkStatus(isOnline = true, isMetered = false))

    private fun NetworkCapabilities?.toStatus() = NetworkStatus(
        isOnline = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        isMetered = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
    )
}
