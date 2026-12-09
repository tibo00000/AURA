package com.aura.music.data.repository

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class AndroidSettingsStoreTest {
    private lateinit var db: AuraDatabase
    private lateinit var client: HttpClient
    private lateinit var sync: SyncRepository
    private lateinit var store: AndroidSettingsStore
    private val context get() = RuntimeEnvironment.getApplication()
    private var requests = 0

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder<AuraDatabase>(context, factory = { AuraDatabaseConstructor.initialize() })
            .setDriver(AndroidSQLiteDriver()).build()
        client = HttpClient(MockEngine { requests++; error("Unexpected network request") })
        val auth = manager(MemorySessionStore(StoredSession(token("A"), null, "A", null))) { error("Unexpected auth refresh") }
        sync = SyncRepository(db, KtorAuraApiService(client, "https://example.invalid"), context, auth)
        store = AndroidSettingsStore(db) { sync.createOutboxEntity("user_settings", it.id, "set", AndroidServiceSettings.payload(it)) }
    }
    @After fun close() { client.close(); db.close() }

    @Test fun normalizationNeverBroadensMobileAndPreservesSyncCursor() = runBlocking {
        val previous = UserSettingsEntity("default", false, false, "any_network", "wifi_only", 123L, "st_cursor", "A")
        db.userSettingsDao().insertOrReplace(previous)
        store.prepare()
        val settings = requireNotNull(db.userSettingsDao().getSettings())
        assertTrue(settings.syncEnabled); assertTrue(settings.onlineSearchEnabled)
        assertEquals("wifi_only", settings.onlineSearchNetworkPolicy); assertEquals("wifi_only", settings.statsSyncNetworkPolicy)
        assertEquals(previous.lastSyncAt, settings.lastSyncAt); assertEquals("st_cursor", settings.syncToken); assertEquals("A", settings.syncTokenUserId)
        store.prepare()
        assertEquals(1, db.syncOutboxDao().getPendingOperations().size)
        for ((search, syncPolicy) in listOf("wifi_only" to "any_network", "disabled" to "any_network", "unknown" to "any_network")) {
            assertEquals("wifi_only", AndroidServiceSettings.policy(settings.copy(onlineSearchNetworkPolicy = search, statsSyncNetworkPolicy = syncPolicy)))
        }
    }

    @Test fun onePreferenceUpdatesBothWireFieldsAndOutboxTogether() = runBlocking {
        store.prepare()
        assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
        store.setMobileData(true)
        val settings = requireNotNull(db.userSettingsDao().getSettings())
        assertEquals("any_network", settings.onlineSearchNetworkPolicy); assertEquals("any_network", settings.statsSyncNetworkPolicy)
        val operation = db.syncOutboxDao().getPendingOperations().single()
        assertEquals("A", operation.userId)
        val payload = Json.parseToJsonElement(operation.payloadJson).jsonObject
        assertEquals("any_network", payload["online_search_network_policy"]!!.jsonPrimitive.content)
        assertEquals("any_network", payload["stats_sync_network_policy"]!!.jsonPrimitive.content)
        store.setMobileData(true)
        assertEquals(1, db.syncOutboxDao().getPendingOperations().size)
    }

    @Test fun failedOutboxCreationRollsBackThePreference() = runBlocking {
        store.prepare()
        val previous = db.userSettingsDao().getSettings()
        val failing = AndroidSettingsStore(db) { error("Outbox unavailable") }
        var failed = false
        try { failing.setMobileData(true) } catch (_: IllegalStateException) { failed = true }
        assertTrue(failed)
        assertEquals(previous, db.userSettingsDao().getSettings())
        assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
    }

    @Test fun manualSyncCannotBypassWifiPolicyAndOfflineCannotUseAnyNetwork() = runBlocking {
        store.prepare()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_MOBILE, 0, true, true))
        val cellular = ShadowNetworkCapabilities.newInstance()
        shadowOf(cellular).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
        shadowOf(cellular).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cellular).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(requireNotNull(cm.activeNetwork), cellular)
        assertFalse(NetworkPolicyChecker.isSyncAllowed(db.userSettingsDao().getSettings(), context))
        assertFalse(sync.performSync("fixture", force = true))
        assertEquals(0, requests)
        store.setMobileData(true)
        assertTrue(NetworkPolicyChecker.isSyncAllowed(db.userSettingsDao().getSettings(), context))
        shadowOf(cm).setActiveNetworkInfo(null)
        assertFalse(NetworkPolicyChecker.isSyncAllowed(db.userSettingsDao().getSettings(), context))
        assertFalse(sync.performSync("fixture", force = true))
        assertEquals(0, requests)
    }

    @Test fun wifiOnlyUsesTheSameUnmeteredInternetRuleAsSearch() = runBlocking {
        store.prepare()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI, 0, true, true))
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(requireNotNull(cm.activeNetwork), caps)
        val settings = requireNotNull(db.userSettingsDao().getSettings())
        assertTrue(NetworkPolicyChecker.isAllowed(true, settings.onlineSearchNetworkPolicy, context))
        assertTrue(NetworkPolicyChecker.isSyncAllowed(settings, context))
        shadowOf(caps).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(requireNotNull(cm.activeNetwork), caps)
        assertFalse(NetworkPolicyChecker.isSyncAllowed(settings, context))
    }

    @Test fun unmeteredCellularStillRequiresExplicitMobilePermission() = runBlocking {
        store.prepare()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_MOBILE, 0, true, true))
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(requireNotNull(cm.activeNetwork), caps)
        assertFalse(NetworkPolicyChecker.isSyncAllowed(db.userSettingsDao().getSettings(), context))
        store.setMobileData(true)
        assertTrue(NetworkPolicyChecker.isSyncAllowed(db.userSettingsDao().getSettings(), context))
    }
}
