package io.github.hddq.restoid.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal class ConditionSnapshotAccumulator(
    initialBattery: BatteryConditionStatus,
    initialNetwork: NetworkConditionStatus,
    private val onSnapshot: (TriggerConditionStatusSnapshot) -> Unit
) {
    private val lock = Any()
    private var latestBattery: BatteryConditionStatus = initialBattery
    private var latestNetwork: NetworkConditionStatus = initialNetwork

    fun emitCurrent() {
        synchronized(lock) {
            onSnapshot(
                TriggerConditionStatusSnapshot(
                    battery = latestBattery,
                    network = latestNetwork
                )
            )
        }
    }

    fun updateBattery(updated: BatteryConditionStatus) {
        synchronized(lock) {
            latestBattery = updated
            onSnapshot(
                TriggerConditionStatusSnapshot(
                    battery = latestBattery,
                    network = latestNetwork
                )
            )
        }
    }

    fun updateNetwork(updated: NetworkConditionStatus) {
        synchronized(lock) {
            latestNetwork = updated
            onSnapshot(
                TriggerConditionStatusSnapshot(
                    battery = latestBattery,
                    network = latestNetwork
                )
            )
        }
    }
}

internal class DefaultNetworkCallbackState<N> {
    private var trackedNetwork: N? = null
    private var lastCapabilitiesStatus: NetworkConditionStatus? = null
    private var isBlocked: Boolean = false

    fun onAvailable(network: N): NetworkConditionStatus? = synchronized(this) {
        if (trackedNetwork != network) {
            trackedNetwork = network
            lastCapabilitiesStatus = null
            isBlocked = false
        }
        null
    }

    fun onCapabilitiesChanged(
        network: N,
        status: NetworkConditionStatus
    ): NetworkConditionStatus = synchronized(this) {
        if (trackedNetwork != network) {
            trackedNetwork = network
            isBlocked = false
        }
        lastCapabilitiesStatus = status
        status.copy(isBlocked = isBlocked)
    }

    fun onBlockedStatusChanged(
        network: N,
        blocked: Boolean
    ): NetworkConditionStatus? = synchronized(this) {
        if (trackedNetwork != null && trackedNetwork != network) {
            return null
        }
        trackedNetwork = network
        isBlocked = blocked
        val cached = lastCapabilitiesStatus
        when {
            cached != null -> cached.copy(isBlocked = blocked)
            blocked -> DISCONNECTED_NETWORK_STATUS.copy(isBlocked = true)
            else -> null
        }
    }

    fun onLost(network: N): NetworkConditionStatus? = synchronized(this) {
        if (trackedNetwork == null || trackedNetwork == network) {
            trackedNetwork = null
            lastCapabilitiesStatus = null
            isBlocked = false
            DISCONNECTED_NETWORK_STATUS
        } else {
            null
        }
    }

    fun onUnavailable(): NetworkConditionStatus = synchronized(this) {
        trackedNetwork = null
        lastCapabilitiesStatus = null
        isBlocked = false
        DISCONNECTED_NETWORK_STATUS
    }
}

class ScheduleConditionMonitor(context: Context) {

    private val appContext = context.applicationContext

    fun readCurrentStatus(): TriggerConditionStatusSnapshot {
        val connectivityManager = runCatching {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
        return TriggerConditionStatusSnapshot(
            battery = readBatteryStatus(appContext),
            network = readNetworkStatus(connectivityManager)
        )
    }

    fun observeStatus(): Flow<TriggerConditionStatusSnapshot> = callbackFlow {
        val connectivityManager = runCatching {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()

        val accumulator = ConditionSnapshotAccumulator(
            initialBattery = readBatteryStatus(appContext),
            initialNetwork = readNetworkStatus(connectivityManager),
            onSnapshot = { snapshot -> trySend(snapshot) }
        )
        accumulator.emitCurrent()

        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val updated = when (action) {
                    Intent.ACTION_BATTERY_CHANGED -> parseBatteryIntent(intent)
                    Intent.ACTION_BATTERY_LOW -> readBatteryStatus(appContext).copy(isBatteryNotLow = false)
                    Intent.ACTION_BATTERY_OKAY -> readBatteryStatus(appContext).copy(isBatteryNotLow = true)
                    Intent.ACTION_POWER_CONNECTED,
                    Intent.ACTION_POWER_DISCONNECTED -> readBatteryStatus(appContext)
                    else -> return
                }
                accumulator.updateBattery(updated)
            }
        }

        val batteryFilter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
        }

        val receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                appContext,
                batteryReceiver,
                batteryFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            true
        }.getOrDefault(false)

        val networkCallbackState = DefaultNetworkCallbackState<Network>()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkCallbackState.onAvailable(network)?.let(accumulator::updateNetwork)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                val status = evaluateCapabilities(networkCapabilities)
                accumulator.updateNetwork(networkCallbackState.onCapabilitiesChanged(network, status))
            }

            override fun onLost(network: Network) {
                networkCallbackState.onLost(network)?.let(accumulator::updateNetwork)
            }

            override fun onUnavailable() {
                accumulator.updateNetwork(networkCallbackState.onUnavailable())
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                networkCallbackState.onBlockedStatusChanged(network, blocked)?.let(accumulator::updateNetwork)
            }
        }

        val networkCallbackRegistered = if (connectivityManager != null) {
            runCatching {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        awaitClose {
            if (receiverRegistered) {
                try {
                    appContext.unregisterReceiver(batteryReceiver)
                } catch (_: Exception) {
                }
            }
            if (networkCallbackRegistered && connectivityManager != null) {
                try {
                    connectivityManager.unregisterNetworkCallback(networkCallback)
                } catch (_: Exception) {
                }
            }
        }
    }.distinctUntilChanged()

    companion object {
        private fun readBatteryStatus(context: Context): BatteryConditionStatus {
            val batteryIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull() ?: return BatteryConditionStatus(
                levelPercent = null,
                isBatteryNotLow = null,
                chargingState = ChargingState.UNKNOWN
            )
            return parseBatteryIntent(batteryIntent)
        }

        private fun parseBatteryIntent(intent: Intent): BatteryConditionStatus {
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val hasBatteryLowExtra = intent.hasExtra(BatteryManager.EXTRA_BATTERY_LOW)
            val batteryLowExtra = intent.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false)
            val isDockPlugged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (plugged and BatteryManager.BATTERY_PLUGGED_DOCK) != 0

            return evaluateBatteryStatus(
                status = status,
                level = level,
                scale = scale,
                plugged = plugged,
                hasBatteryLowExtra = hasBatteryLowExtra,
                batteryLowExtra = batteryLowExtra,
                isDockPlugged = isDockPlugged
            )
        }

        private fun readNetworkStatus(connectivityManager: ConnectivityManager?): NetworkConditionStatus {
            if (connectivityManager == null) {
                return DISCONNECTED_NETWORK_STATUS
            }
            val activeNetwork = runCatching { connectivityManager.activeNetwork }.getOrNull()
                ?: return DISCONNECTED_NETWORK_STATUS
            val capabilities = runCatching {
                connectivityManager.getNetworkCapabilities(activeNetwork)
            }.getOrNull()
                ?: return DISCONNECTED_NETWORK_STATUS
            return evaluateCapabilities(capabilities)
        }

        private fun evaluateCapabilities(capabilities: NetworkCapabilities): NetworkConditionStatus {
            return evaluateNetworkCapabilities(
                hasCapability = capabilities::hasCapability,
                hasTransport = capabilities::hasTransport
            )
        }
    }
}
