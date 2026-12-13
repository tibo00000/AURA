package com.aura.music.data.network

import com.aura.music.data.local.UserSettingsEntity

/** Android has automatic services and one conservative policy; legacy wire fields remain compatible. */
internal object AndroidServiceSettings {
    fun policy(settings: UserSettingsEntity): String =
        if (settings.onlineSearchNetworkPolicy == "any_network" && settings.statsSyncNetworkPolicy == "any_network")
            "any_network" else "wifi_only"

    fun normalize(settings: UserSettingsEntity): UserSettingsEntity {
        val policy = policy(settings)
        return settings.copy(syncEnabled = true, onlineSearchEnabled = true,
            onlineSearchNetworkPolicy = policy, statsSyncNetworkPolicy = policy)
    }

    fun withMobileData(settings: UserSettingsEntity, allowed: Boolean): UserSettingsEntity {
        val policy = if (allowed) "any_network" else "wifi_only"
        return normalize(settings.copy(onlineSearchNetworkPolicy = policy, statsSyncNetworkPolicy = policy))
    }

    fun payload(settings: UserSettingsEntity): Map<String, Any?> = mapOf(
        "online_search_enabled" to true,
        "online_search_network_policy" to settings.onlineSearchNetworkPolicy,
        "stats_sync_network_policy" to settings.statsSyncNetworkPolicy,
    )
}
