package io.github.hddq.restoid.data

import android.net.NetworkCapabilities
import android.os.BatteryManager
import kotlin.math.roundToInt

enum class ChargingPowerSource {
    AC,
    USB,
    WIRELESS,
    DOCK,
    UNKNOWN
}

enum class ChargingState {
    CHARGING,
    FULL,
    PLUGGED_NOT_CHARGING,
    NOT_CHARGING,
    UNKNOWN
}

data class BatteryConditionStatus(
    val levelPercent: Int?,
    val isBatteryNotLow: Boolean?,
    val chargingState: ChargingState,
    val powerSource: ChargingPowerSource = ChargingPowerSource.UNKNOWN
) {
    val isChargingMet: Boolean?
        get() = when (chargingState) {
            ChargingState.CHARGING,
            ChargingState.FULL -> true
            ChargingState.PLUGGED_NOT_CHARGING,
            ChargingState.NOT_CHARGING -> false
            ChargingState.UNKNOWN -> null
        }
}

enum class NetworkTransport {
    WIFI,
    ETHERNET,
    CELLULAR,
    VPN,
    OTHER,
    NONE
}

data class NetworkConditionStatus(
    val isConnected: Boolean,
    val isUnmetered: Boolean,
    val transport: NetworkTransport,
    val isBlocked: Boolean = false
) {
    val isUnmeteredMet: Boolean
        get() = isConnected && isUnmetered && !isBlocked
}

internal val DISCONNECTED_NETWORK_STATUS = NetworkConditionStatus(
    isConnected = false,
    isUnmetered = false,
    transport = NetworkTransport.NONE
)

data class TriggerConditionStatusSnapshot(
    val battery: BatteryConditionStatus = BatteryConditionStatus(
        levelPercent = null,
        isBatteryNotLow = null,
        chargingState = ChargingState.UNKNOWN
    ),
    val network: NetworkConditionStatus = DISCONNECTED_NETWORK_STATUS
)

internal const val WORKMANAGER_BATTERY_LOW_THRESHOLD = 0.15f

internal fun evaluateBatteryStatus(
    status: Int,
    level: Int,
    scale: Int,
    plugged: Int,
    hasBatteryLowExtra: Boolean,
    batteryLowExtra: Boolean,
    isDockPlugged: Boolean = false
): BatteryConditionStatus {
    val levelPercent = if (level >= 0 && scale > 0) {
        ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
    } else {
        null
    }

    val isBatteryNotLow = when {
        status == BatteryManager.BATTERY_STATUS_UNKNOWN -> true
        hasBatteryLowExtra -> !batteryLowExtra
        level >= 0 && scale > 0 -> (level.toFloat() / scale.toFloat()) > WORKMANAGER_BATTERY_LOW_THRESHOLD
        else -> null
    }

    val powerSource = when {
        (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> ChargingPowerSource.AC
        (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> ChargingPowerSource.USB
        (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> ChargingPowerSource.WIRELESS
        isDockPlugged -> ChargingPowerSource.DOCK
        else -> ChargingPowerSource.UNKNOWN
    }

    val chargingState = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> ChargingState.CHARGING
        BatteryManager.BATTERY_STATUS_FULL -> ChargingState.FULL
        BatteryManager.BATTERY_STATUS_NOT_CHARGING,
        BatteryManager.BATTERY_STATUS_DISCHARGING -> {
            if (plugged != 0) ChargingState.PLUGGED_NOT_CHARGING else ChargingState.NOT_CHARGING
        }
        else -> ChargingState.UNKNOWN
    }

    return BatteryConditionStatus(
        levelPercent = levelPercent,
        isBatteryNotLow = isBatteryNotLow,
        chargingState = chargingState,
        powerSource = powerSource
    )
}

internal fun evaluateNetworkStatus(
    hasActiveNetwork: Boolean,
    hasInternet: Boolean,
    isNotMetered: Boolean,
    hasWifi: Boolean,
    hasEthernet: Boolean,
    hasCellular: Boolean,
    hasVpn: Boolean,
    isBlocked: Boolean = false
): NetworkConditionStatus {
    if (!hasActiveNetwork || !hasInternet) {
        return DISCONNECTED_NETWORK_STATUS.copy(isBlocked = isBlocked)
    }

    val transport = when {
        hasWifi -> NetworkTransport.WIFI
        hasEthernet -> NetworkTransport.ETHERNET
        hasCellular -> NetworkTransport.CELLULAR
        hasVpn -> NetworkTransport.VPN
        else -> NetworkTransport.OTHER
    }

    return NetworkConditionStatus(
        isConnected = true,
        isUnmetered = isNotMetered,
        transport = transport,
        isBlocked = isBlocked
    )
}

internal fun evaluateNetworkCapabilities(
    hasCapability: (Int) -> Boolean,
    hasTransport: (Int) -> Boolean
): NetworkConditionStatus {
    return evaluateNetworkStatus(
        hasActiveNetwork = true,
        hasInternet = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        isNotMetered = hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        hasWifi = hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        hasEthernet = hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
        hasCellular = hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
        hasVpn = hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    )
}
