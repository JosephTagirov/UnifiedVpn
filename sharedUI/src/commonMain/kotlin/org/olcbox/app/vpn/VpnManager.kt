package org.olcbox.app.vpn

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.olcbox.app.data.model.LocationConfig
import org.olcbox.app.data.model.LocationEntry
import org.olcbox.app.data.model.VpnProfileConfig
import org.olcbox.app.data.repository.SubscriptionFetchProxy

sealed class VpnStatus {
    object Disconnected : VpnStatus()
    object Connecting : VpnStatus()
    object Connected : VpnStatus()
    object Reconnecting : VpnStatus()
    object Stopping : VpnStatus()
    data class Error(val message: String) : VpnStatus()
}

interface VpnManager {
    val waitingForVpnEntry: Flow<Boolean> get() = flowOf(false)
    val logs: StateFlow<List<String>>
    val status: StateFlow<VpnStatus>
    val isConnected: StateFlow<Boolean>
    val adBlockingUnavailable: StateFlow<Boolean>? get() = null
    fun needsPermission(): Boolean
    fun startVpn()
    fun stopVpn()
    suspend fun ping(
        locationConfig: LocationConfig,
        profile: VpnProfileConfig = VpnProfileConfig.olcRtc()
    ): Long?
    suspend fun checkConnection(locationConfig: LocationConfig): Long?
    fun subscriptionFetchProxy(): SubscriptionFetchProxy? = null
    val supportsAutoSpeed: Boolean get() = false
    suspend fun autoSpeedConnection(): Any? = null
    suspend fun measureProfileSpeed(entry: LocationEntry, isCurrent: Boolean): Long? = null
    fun logAutoSpeedSwitch(message: String) {}
}
