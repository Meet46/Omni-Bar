package io.github.meet46.omnibar

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Android 17 (API 37) blocks apps that target it from reaching local-network addresses
 * (like the laptop at 192.168.x.x) unless they hold the runtime ACCESS_LOCAL_NETWORK
 * permission. Without it, packets are silently dropped and connects time out.
 */
object LocalNetworkAccess {

    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    const val NOT_GRANTED = "Allow local network access in the Omni-Bar app first"
    private const val FIRST_SDK = 37

    fun required(): Boolean = Build.VERSION.SDK_INT >= FIRST_SDK

    fun granted(context: Context): Boolean =
        !required() || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
}
