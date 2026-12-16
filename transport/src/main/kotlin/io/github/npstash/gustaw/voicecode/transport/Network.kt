package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import io.github.npstash.gustaw.voicecode.core.ports.NetworkWatch
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * The default network of the phone. Android reports each new default network: the first one after a time
 * without a network, and the next one at a change, e.g. from Wi-Fi to the mobile network.
 */
internal class AndroidNetwork(context: Context) : NetworkWatch {
    private val mutableChanges: MutableSharedFlow<Unit> =
        MutableSharedFlow(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Android reports the current network at the registration: this is no change. */
    private var first: Boolean = true

    override val changes: Flow<Unit> = mutableChanges

    init {
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (first) {
                        first = false
                    } else {
                        mutableChanges.tryEmit(Unit)
                    }
                }

                override fun onLost(network: Network) {
                    first = false
                }
            },
        )
    }
}
