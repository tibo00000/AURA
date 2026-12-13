package com.aura.music.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

/** Import/acquisition scenarios require connectivity; force no longer bypasses the production network gate. */
internal fun allowFixtureInternet(context: Context) {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
        ConnectivityManager.TYPE_WIFI, 0, true, true))
    val capabilities = ShadowNetworkCapabilities.newInstance()
    shadowOf(capabilities).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    shadowOf(manager).setNetworkCapabilities(requireNotNull(manager.activeNetwork), capabilities)
}
