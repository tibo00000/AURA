package com.aura.music.ui.screens

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.music.BuildConfig
import com.aura.music.core.AppUpdateManager
import com.aura.music.core.AuthSessionManager
import com.aura.music.core.UpdateState
import com.aura.music.data.local.UserSettingsEntity
import com.aura.music.data.network.AndroidServiceSettings
import com.aura.music.data.network.NetworkPolicyChecker
import com.aura.music.data.repository.DownloadRepository
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.data.repository.SyncRepository
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.components.AuraCloudIcons
import com.aura.music.ui.components.ShimmerTrackList
import com.aura.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsPage { Main, YouTube, Updates }

@Composable
fun SettingsScreen(
    repository: LocalLibraryRepository, downloadRepository: DownloadRepository, syncRepository: SyncRepository,
    onNavigateBack: () -> Unit = {}, onNavigateToSandbox: () -> Unit, onNavigateToCloudSync: () -> Unit,
    appUpdateManager: AppUpdateManager? = null, onOpenWhatsNew: () -> Unit = {}, onIsrcReview: () -> Unit = {},
    onNavigateToPhoneStorage: () -> Unit = {},
) {
    val context = LocalContext.current
    val auth = remember(context) { AuthSessionManager.getInstance(context) }
    val owner by auth.sessionScope.collectAsState()
    val loggedIn by auth.isLoggedIn.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var revision by remember(owner) { mutableIntStateOf(0) }
    var page by remember { mutableStateOf(SettingsPage.Main) }
    var showAccount by remember { mutableStateOf(false) }
    var showLogin by remember(owner) { mutableStateOf(false) }
    var manual by remember(owner) { mutableStateOf(false) }
    var cookies by remember(owner) { mutableStateOf("") }
    var syncing by remember(owner) { mutableStateOf(false) }
    var saving by remember(owner) { mutableStateOf(false) }
    var uploading by remember(owner) { mutableStateOf(false) }
    val conflict by remember(syncRepository) { syncRepository.observePlaylistSyncConflict() }.collectAsState(false)
    val settings by produceState<UserSettingsEntity?>(null, repository, owner, revision) {
        repository.ensureDefaults()
        value = repository.getSettings()
    }
    fun back() { page = SettingsPage.Main; cookies = ""; manual = false }
    BackHandler(enabled = page != SettingsPage.Main, onBack = ::back)

    fun syncNow() {
        if (syncing) return
        syncing = true
        val selectedOwner = owner
        scope.launch {
            try {
                val allowed = withContext(Dispatchers.IO) { NetworkPolicyChecker.isSyncAllowed(repository.getSettings(), context) }
                if (!allowed) { snackbar.showSnackbar("Connexion Wi-Fi requise ou réseau indisponible."); return@launch }
                val result = withContext(Dispatchers.IO) {
                    val device = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "android"
                    syncRepository.performSync(device, force = true, scope = selectedOwner)
                }
                if (owner == selectedOwner) {
                    revision++
                    snackbar.showSnackbar(if (result) "Synchronisation terminée" else "Synchronisation non confirmée. Réessaie.")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { snackbar.showSnackbar("Synchronisation indisponible. Réessaie.") }
            finally { syncing = false }
        }
    }
    fun upload(text: String) {
        if (uploading || text.isBlank()) return
        uploading = true
        val selectedOwner = owner
        scope.launch {
            try {
                val lease = auth.validSession(scope = selectedOwner ?: error("Compte requis"))
                downloadRepository.uploadCookies(text, lease.bearer).collect { result ->
                    if (auth.sessionScope.value == selectedOwner) {
                        if (result.isSuccess) cookies = ""
                        snackbar.showSnackbar(if (result.isSuccess) "Session YouTube mise à jour" else "Envoi de la session impossible. Réessaie.")
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { snackbar.showSnackbar("Connexion requise ou session indisponible.") }
            finally { uploading = false }
        }
    }
    if (appUpdateManager != null) {
        val update by appUpdateManager.state.collectAsState()
        LaunchedEffect(update) {
            if (update is UpdateState.UpToDate) {
                appUpdateManager.dismiss()
                snackbar.showSnackbar("AURA est à jour")
            }
        }
    }
    RouteScaffold(title = when (page) {
        SettingsPage.Main -> "Paramètres"
        SettingsPage.YouTube -> "Accès YouTube"
        SettingsPage.Updates -> "Mises à jour"
    }, onNavigateBack = if (page == SettingsPage.Main) null else ::back, snackbarHostState = snackbar) {
        when (page) {
            SettingsPage.Main -> if (settings == null) ShimmerTrackList(5) else SettingsOverviewContent(
                connected = loggedIn, mobileAllowed = AndroidServiceSettings.policy(settings!!) == "any_network",
                busy = saving, syncing = syncing, conflict = conflict,
                onAccount = { showAccount = true }, onSync = ::syncNow, onCloud = onNavigateToCloudSync,
                onMobileChanged = { allowed ->
                    if (!saving) {
                        saving = true
                        scope.launch {
                            try { repository.setMobileDataAllowed(allowed); revision++ }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { snackbar.showSnackbar("Le réglage n’a pas été enregistré. Réessaie.") }
                            finally { saving = false }
                        }
                    }
                }, onYouTube = { page = SettingsPage.YouTube }, onIsrc = onIsrcReview,
                onUpdates = { page = SettingsPage.Updates }, onPhone = onNavigateToPhoneStorage)
            SettingsPage.YouTube -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("intro") { Text("Connecte ta session YouTube.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary) }
                item("login") {
                    Button(onClick = { showLogin = true }, enabled = loggedIn && !uploading, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.PlayCircleOutline, null); Spacer(Modifier.width(8.dp)); Text("Se connecter à YouTube")
                    }
                    if (!loggedIn) TextButton(onClick = { showAccount = true }) { Text("Se connecter à AURA") }
                    if (uploading) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                item("manual-toggle") { TextButton(onClick = { manual = !manual }) { Text("Autre méthode") } }
                if (manual) item("manual") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(value = cookies, onValueChange = { cookies = it },
                            label = { Text("Session au format Netscape") }, minLines = 4, maxLines = 8,
                            modifier = Modifier.fillMaxWidth(), enabled = !uploading)
                        Button(onClick = { upload(cookies) }, enabled = loggedIn && cookies.isNotBlank() && !uploading) { Text("Envoyer la session") }
                    }
                }
            }
            SettingsPage.Updates -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                if (appUpdateManager != null) Button(onClick = { appUpdateManager.checkForUpdate(isManual = true) }, modifier = Modifier.fillMaxWidth()) { Text("Vérifier les mises à jour") }
                TextButton(onClick = onOpenWhatsNew) { Text("Voir les nouveautés") }
            }
        }
    }
    if (showAccount) androidx.compose.ui.window.Dialog(onDismissRequest = { showAccount = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        com.aura.music.ui.auth.AuthScreen(onNavigateBack = { showAccount = false })
    }
    if (showLogin) YouTubeLoginDialog(onCookiesExtracted = { showLogin = false; upload(it) }, onDismiss = { showLogin = false })
}

@Composable
internal fun SettingsOverviewContent(
    connected: Boolean, mobileAllowed: Boolean, busy: Boolean, syncing: Boolean, conflict: Boolean,
    onAccount: () -> Unit, onSync: () -> Unit, onCloud: () -> Unit, onMobileChanged: (Boolean) -> Unit,
    onYouTube: () -> Unit, onIsrc: () -> Unit, onUpdates: () -> Unit, onPhone: () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize().background(DeepBlack), contentPadding = PaddingValues(vertical = 12.dp)) {
        item("account") {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onAccount).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).heightIn(min = 60.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(DarkGraphite), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PersonOutline, null, tint = BlazeOrange)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Mon compte", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Text(if (syncing) "Synchronisation…" else if (connected) "Connecté" else "Se connecter",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
                if (connected) IconButton(onClick = onSync, enabled = !syncing) {
                    if (syncing) CircularProgressIndicator(Modifier.size(20.dp), color = BlazeOrange, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Sync, "Synchroniser maintenant", tint = BlazeOrange)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = HairlineDark)
            if (conflict) Text("Une playlist attend une vérification.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        item("cloud") { SettingsNavigationRow(AuraCloudIcons.Cloud, "Cloud AURA", "Fichiers sur ton VPS", onCloud) }
        item("phone") { SettingsNavigationRow(Icons.Rounded.Smartphone, "Sur ce téléphone", "Fichiers disponibles hors ligne", onPhone) }
        item("network") {
            Row(Modifier.fillMaxWidth().toggleable(value = mobileAllowed, enabled = !busy, role = Role.Switch,
                onValueChange = onMobileChanged).semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 16.dp)
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.Smartphone, null, tint = BlazeOrange)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Données mobiles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    Text("Recherche et synchronisation", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(checked = mobileAllowed, onCheckedChange = null, enabled = !busy)
            }
            HorizontalDivider(Modifier.padding(start = 60.dp, end = 20.dp), color = HairlineDark)
        }
        item("youtube") { SettingsNavigationRow(Icons.Rounded.PlayCircleOutline, "Accès YouTube", null, onYouTube) }
        item("isrc") { SettingsNavigationRow(Icons.Rounded.QrCodeScanner, "Vérifier les ISRC", null, onIsrc) }
        item("version") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("AURA ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                TextButton(onClick = onUpdates) { Text("Mises à jour", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun SettingsNavigationRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 16.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = BlazeOrange)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = TextPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
    }
}
