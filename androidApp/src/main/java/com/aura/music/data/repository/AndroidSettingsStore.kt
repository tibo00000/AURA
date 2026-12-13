package com.aura.music.data.repository

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.SyncOutboxEntity
import com.aura.music.data.local.UserSettingsEntity
import com.aura.music.data.network.AndroidServiceSettings

internal class AndroidSettingsStore(
    private val database: AuraDatabase,
    private val operation: (UserSettingsEntity) -> SyncOutboxEntity,
) {
    suspend fun prepare() = change { AndroidServiceSettings.normalize(it) }
    suspend fun setMobileData(allowed: Boolean) = change { AndroidServiceSettings.withMobileData(it, allowed) }

    private suspend fun change(transform: (UserSettingsEntity) -> UserSettingsEntity) {
        database.useWriterConnection { writer -> writer.immediateTransaction {
            val previous = database.userSettingsDao().getSettings()
            val current = previous ?: UserSettingsEntity("default", true, true, "wifi_only", "wifi_only")
            val updated = transform(current)
            if (previous != updated) {
                database.userSettingsDao().insertOrReplace(updated)
                // Initial local defaults are not a user mutation. Every later normalization/change is atomic with outbox.
                if (previous != null) database.syncOutboxDao().insert(operation(updated))
            }
        } }
    }
}
