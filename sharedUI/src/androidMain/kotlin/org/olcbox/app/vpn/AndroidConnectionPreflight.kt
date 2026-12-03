package org.olcbox.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.UserManager
import android.provider.Settings

/** Call only for a user-requested TUN connection. Existing consent can transfer ownership here. */
internal fun prepareUnifiedVpnPermission(context: Context, mode: AndroidConnectionMode): Intent? =
    if (mode == AndroidConnectionMode.Tun) VpnService.prepare(context) else null

internal const val ANDROID_VPN_PERMISSION_NOT_GRANTED =
    "Android did not grant VPN permission. If the prompt closed on its own, check Always-on VPN in Android settings."
internal const val ANDROID_VPN_PERMISSION_UNAVAILABLE =
    "Could not open the Android VPN permission dialog. Open Android VPN settings and try again."

internal fun androidVpnPolicyBlock(context: Context): String? {
    val userManager = context.getSystemService(UserManager::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        userManager?.hasUserRestriction(UserManager.DISALLOW_CONFIG_VPN) == true
    ) return "Your device administrator prevents changes to Android VPN settings."

    // These settings are diagnostic only. Some Android versions hide the package
    // from ordinary apps, so the system consent result remains authoritative.
    val resolver = context.contentResolver
    val alwaysOnPackage = runCatching { Settings.Secure.getString(resolver, "always_on_vpn_app") }.getOrNull()
    if (alwaysOnPackage == context.packageName) return null
    val lockdown = runCatching { Settings.Secure.getInt(resolver, "always_on_vpn_lockdown", 0) }.getOrDefault(0)
    return when {
        lockdown == 1 -> "Android blocks this VPN switch because Block connections without VPN is enabled."
        !alwaysOnPackage.isNullOrBlank() -> "Another app is set as Always-on VPN in Android settings."
        else -> null
    }
}
