package org.olcbox.app.ui.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.olcbox.app.data.share.ConfigShareService
import org.olcbox.app.data.share.FriendAccessPackageCodec
import org.olcbox.app.data.share.FriendAccessPackageSecurity
import org.olcbox.app.update.AndroidUpdateSettingsStore
import org.olcbox.app.update.AppUpdateInfo
import org.olcbox.app.update.AppUpdateSettings
import org.olcbox.app.update.AppUpdateService
import org.olcbox.app.update.AndroidUpdateInstaller
import org.olcbox.app.update.identity
import org.olcbox.app.update.isDownloaded
import org.olcbox.app.update.isUpdateCheckDue
import org.olcbox.app.update.shouldShowOffer
import org.olcbox.app.update.updateStatusMessage
import org.olcbox.app.ui.OlcboxAppContent
import org.olcbox.app.ui.components.ApplicationUpdateOfferSheet
import org.olcbox.app.ui.features.home.HomeScreenViewModel
import org.olcbox.app.ui.features.locations.LocationViewModel
import org.olcbox.app.ui.localization.AppText as Text
import org.olcbox.app.ui.localization.androidUiText
import org.olcbox.app.ui.navigation.AppScreen
import org.olcbox.app.ui.provisioning.FriendAccessPackageCreatorDialog
import org.olcbox.app.ui.provisioning.FriendAccessPackageInstallDialog
import org.olcbox.app.ui.provisioning.SelfHostedSetupDialog
import org.olcbox.app.ui.settings.AppAppearanceSettings
import org.olcbox.app.vpn.ANDROID_VPN_PERMISSION_NOT_GRANTED
import org.olcbox.app.vpn.ANDROID_VPN_PERMISSION_UNAVAILABLE
import org.olcbox.app.vpn.AndroidConnectionMode
import org.olcbox.app.vpn.AndroidSplitTunnelList
import org.olcbox.app.vpn.AndroidSplitTunnelMode
import org.olcbox.app.vpn.AndroidSplitTunnelProfile
import org.olcbox.app.vpn.AndroidVpnManager
import org.olcbox.app.vpn.VpnStatus
import org.olcbox.app.vpn.androidVpnPolicyBlock
import org.olcbox.app.vpn.prepareUnifiedVpnPermission
import org.olcbox.app.vpn.service.OlcboxVpnState

@Composable
fun AndroidMainScreen(
    viewModel: HomeScreenViewModel,
    locationViewModel: LocationViewModel,
    vpnManager: AndroidVpnManager,
    appUpdateService: AppUpdateService? = null,
    appearanceSettings: AppAppearanceSettings = AppAppearanceSettings(),
    onAppearanceSettingsChanged: (AppAppearanceSettings) -> Unit = {}
) {
    OpenFluxVerificationDialog()

    var currentScreenRoute by rememberSaveable { mutableStateOf("home") }
    var currentLocationId by rememberSaveable { mutableStateOf<String?>(null) }

    val currentScreen: AppScreen =
        when (currentScreenRoute) {
            "location_settings" -> AppScreen.LocationSettings(currentLocationId)
            else -> AppScreen.Home
        }

    val navigate: (AppScreen) -> Unit = { screen ->
        when (screen) {
            AppScreen.Home -> {
                currentScreenRoute = "home"
                currentLocationId = null
            }
            is AppScreen.LocationSettings -> {
                currentScreenRoute = "location_settings"
                currentLocationId = screen.locationId
            }
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun showLocalizedToast(message: String?, duration: Int = Toast.LENGTH_SHORT) {
        Toast.makeText(
            context,
            context.androidUiText(message.orEmpty(), appearanceSettings.language),
            duration
        ).show()
    }
    val connectionMode by vpnManager.connectionMode.collectAsState()
    val proxySettings by vpnManager.proxySettings.collectAsState()
    val splitTunnelProfile by vpnManager.splitTunnelProfile.collectAsState()
    val splitTunnelSettings by vpnManager.splitTunnelSettings.collectAsState()
    val installedApps by vpnManager.installedApps.collectAsState()
    val homeState by viewModel.state.collectAsState()
    val logs by viewModel.logs.collectAsState()
    val pendingLogSaveCallbacks = remember {
        mutableStateOf<Pair<(String) -> Unit, (String) -> Unit>?>(null)
    }
    var pendingVpnAction by rememberSaveable {
        mutableStateOf<PendingVpnPermissionAction?>(null)
    }
    var vpnPermissionError by rememberSaveable { mutableStateOf<String?>(null) }
    var isAppSettingsOpen by remember { mutableStateOf(false) }
    var appSettingsInitialRoute by remember { mutableStateOf(AppSettingsInitialRoute.Hub) }
    var shareSheetPayload by remember { mutableStateOf<Pair<String, String>?>(null) }
    var splitTunnelRestartPending by remember { mutableStateOf(false) }
    var isSelfHostedSetupOpen by remember { mutableStateOf(false) }
    var isFriendPackageCreatorOpen by remember { mutableStateOf(false) }
    var pendingEncryptedFriendPackage by remember { mutableStateOf<String?>(null) }
    val updateSettingsStore = remember(context) {
        AndroidUpdateSettingsStore(context)
    }
    val updateInstaller = remember(context, vpnManager) {
        AndroidUpdateInstaller(context) {
            vpnManager.subscriptionFetchProxy()
        }
    }
    var updateSettings by remember { mutableStateOf(AppUpdateSettings()) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var updateOffer by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var relaunchAfterInstall by remember { mutableStateOf(false) }
    var pendingUpdateInstall by remember { mutableStateOf<AppUpdateInfo?>(null) }
    val subscriptionShareItems = locationViewModel.locations.toList()
        .mapNotNull { item ->
            val url = item.subscriptionUrl
                ?.trim()
                ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?: return@mapNotNull null
            url to item
        }
        .groupBy({ it.first }, { it.second })
        .entries
        .sortedBy { it.key }
        .map { (url, items) ->
            val metadata = items.firstNotNullOfOrNull { it.metadata?.subscription }
            org.olcbox.app.data.share.SubscriptionShareItem(
                url = url,
                name = metadata?.name?.takeIf { it.isNotBlank() }
                    ?: items.first().fullName,
                updateIntervalMs = metadata?.effectiveUpdateIntervalMs(),
                sourceUpdateIntervalMs = metadata?.updateIntervalMs,
                manualUpdateIntervalMs = metadata?.manualUpdateIntervalMs,
                updateIntervalHours = metadata?.updateIntervalHours,
                lastRefreshAtEpochMs = metadata?.lastRefreshAtEpochMs,
                nextRefreshAtEpochMs = metadata?.nextRefreshAtEpochMs(),
                locationCount = items.size
            )
        }

    val updateInstallLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        val pendingInfo = pendingUpdateInstall
        pendingUpdateInstall = null
        if (relaunchAfterInstall && result.resultCode == Activity.RESULT_OK) {
            relaunchAfterInstall = false
            updateInstaller.relaunchIntent()?.let { intent ->
                runCatching { context.startActivity(intent) }
            }
        } else {
            relaunchAfterInstall = false
            if (pendingInfo != null) {
                updateOffer = pendingInfo
                updateStatusText = "Update installation was canceled or failed"
            }
        }
    }

    LaunchedEffect(homeState.activeProfile?.normalizedType) {
        vpnManager.selectSplitTunnelProfile(
            AndroidSplitTunnelProfile.fromProfileType(homeState.activeProfile?.normalizedType)
        )
    }

    fun markSplitTunnelChanged(changedProfile: AndroidSplitTunnelProfile) {
        val activeProfile = AndroidSplitTunnelProfile.fromProfileType(
            homeState.activeProfile?.normalizedType
        )
        if (changedProfile == activeProfile &&
            homeState.isVpnConnected &&
            connectionMode == AndroidConnectionMode.Tun
        ) {
            splitTunnelRestartPending = true
        }
    }

    fun applyPendingSplitTunnelRestart() {
        if (splitTunnelRestartPending && homeState.isVpnConnected && connectionMode == AndroidConnectionMode.Tun) {
            viewModel.restartVpnIfRunning()
        }
        splitTunnelRestartPending = false
    }

    suspend fun saveUpdateSettings(settings: AppUpdateSettings) {
        val normalized = settings.normalized()
        updateSettings = normalized
        updateSettingsStore.save(normalized)
    }

    fun showUpdateResult(info: AppUpdateInfo, settings: AppUpdateSettings): String {
        updateOffer = info.takeIf { it.isUpdateAvailable && !it.isDownloaded(settings) }
        return info.updateStatusMessage(settings)
    }

    fun checkUpdate(manual: Boolean) {
        val service = appUpdateService
        if (service == null) {
            updateStatusText = "Update service unavailable"
            return
        }
        scope.launch {
            val previousSettings = updateSettings
            val checkStartedAt = kotlin.time.Clock.System.now().toEpochMilliseconds()
            if (!manual && !previousSettings.isUpdateCheckDue(checkStartedAt)) return@launch

            updateStatusText = "Checking Unified VPN updates..."
            val proxy = vpnManager.subscriptionFetchProxy()
            val result = service.check(previousSettings.channel, proxy)
            val checkedAt = kotlin.time.Clock.System.now().toEpochMilliseconds()
            val checkedSettings = previousSettings.copy(lastCheckAtEpochMs = checkedAt).normalized()
            saveUpdateSettings(checkedSettings)
            val statusParts = mutableListOf<String>()
            result.fold(
                onSuccess = { info ->
                    if (manual || info.shouldShowOffer(previousSettings, checkedAt)) {
                        statusParts += showUpdateResult(info, checkedSettings)
                    } else {
                        updateOffer = null
                    }
                },
                onFailure = { error ->
                    statusParts += error.message ?: "Unified VPN update check failed"
                }
            )
            updateStatusText = statusParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        }
    }

    fun downloadUpdate(info: AppUpdateInfo) {
        if (updateDownloadProgress != null || pendingUpdateInstall != null) return
        if (!updateInstaller.canRequestPackageInstalls()) {
            val result = updateInstaller.openUnknownSourcesSettings()
            updateStatusText = result.exceptionOrNull()?.let { error ->
                "Installation failed: ${error.message ?: "unknown error"}"
            } ?: "Allow Unified VPN to install updates, then tap Download again"
            showLocalizedToast(updateStatusText, Toast.LENGTH_LONG)
            return
        }

        updateDownloadProgress = 0f
        scope.launch {
            try {
                updateStatusText = "Downloading ${info.asset.name}..."
                val result = updateInstaller.download(info.asset) { progress ->
                    updateDownloadProgress = progress
                }
                val file = result.getOrElse { error ->
                    updateStatusText = "Download failed: ${error.message ?: "unknown error"}"
                    showLocalizedToast(updateStatusText, Toast.LENGTH_LONG)
                    return@launch
                }
                updateStatusText = "Installing ${info.asset.name}"
                saveUpdateSettings(updateSettings.copy(lastCheckAtEpochMs = null))
                relaunchAfterInstall = true
                pendingUpdateInstall = info
                runCatching {
                    updateInstallLauncher.launch(updateInstaller.installIntent(file))
                }.onFailure { error ->
                    relaunchAfterInstall = false
                    pendingUpdateInstall = null
                    updateOffer = info
                    updateStatusText = "Installation failed: ${error.message ?: "unknown error"}"
                    showLocalizedToast(updateStatusText, Toast.LENGTH_LONG)
                }
            } finally {
                updateDownloadProgress = null
            }
        }
    }

    fun postponeUpdate(info: AppUpdateInfo) {
        if (updateDownloadProgress != null || pendingUpdateInstall != null) return
        scope.launch {
            saveUpdateSettings(updateSettings.copy(lastSeenUpdateVersion = info.identity()))
            updateOffer = null
        }
    }

    LaunchedEffect(appUpdateService) {
        val loaded = updateSettingsStore.load()
        updateSettings = loaded
        if (appUpdateService != null) {
            checkUpdate(manual = false)
        }
    }

    fun reloadLocationsAfterImport(onComplete: () -> Unit = {}) {
        locationViewModel.loadLocations {
            viewModel.loadCurrentConfig(onComplete)
        }
    }

    fun importOrOpenFriendPackage(
        rawText: String,
        onComplete: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (FriendAccessPackageSecurity.isEncryptedPackage(rawText)) {
            pendingEncryptedFriendPackage = rawText.trim()
            return
        }
        viewModel.onImportFullConfig(
            rawText = rawText,
            onComplete = onComplete,
            onError = onError
        )
    }

    fun applyVpnPermissionAction(action: PendingVpnPermissionAction) {
        when (action) {
            PendingVpnPermissionAction.Connect -> {
                val status = vpnManager.status.value
                if (status == VpnStatus.Disconnected || status is VpnStatus.Error) viewModel.ToggleVpn()
            }
            PendingVpnPermissionAction.SwitchToTun -> {
                vpnManager.selectConnectionMode(AndroidConnectionMode.Tun)
                viewModel.restartVpnIfRunning()
            }
        }
    }

    val vpnRequestLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val action = pendingVpnAction
        pendingVpnAction = null
        if (action != null) {
            if (result.resultCode == Activity.RESULT_OK) applyVpnPermissionAction(action)
            else vpnPermissionError = androidVpnPolicyBlock(context) ?: ANDROID_VPN_PERMISSION_NOT_GRANTED
        }
    }

    fun requestVpnStart(action: PendingVpnPermissionAction, mode: AndroidConnectionMode) {
        if (pendingVpnAction != null) return
        try {
            val permission = prepareUnifiedVpnPermission(context, mode)
            if (permission == null) {
                applyVpnPermissionAction(action)
            } else {
                val policy = androidVpnPolicyBlock(context)
                if (policy != null) {
                    vpnPermissionError = policy
                } else {
                    pendingVpnAction = action
                    vpnRequestLauncher.launch(permission)
                }
            }
        } catch (_: RuntimeException) {
            pendingVpnAction = null
            vpnPermissionError = androidVpnPolicyBlock(context) ?: ANDROID_VPN_PERMISSION_UNAVAILABLE
        }
    }

    vpnPermissionError?.let { message ->
        AlertDialog(
            onDismissRequest = { vpnPermissionError = null },
            title = { Text("Android VPN permission") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    vpnPermissionError = null
                    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                        .onFailure { showLocalizedToast(ANDROID_VPN_PERMISSION_UNAVAILABLE) }
                }) { Text("Android VPN settings") }
            },
            dismissButton = { TextButton(onClick = { vpnPermissionError = null }) { Text("Close") } }
        )
    }

    fun connectAfterProfileImport() {
        if (homeState.isVpnConnected) {
            viewModel.restartVpnIfRunning()
        } else {
            requestVpnStart(PendingVpnPermissionAction.Connect, connectionMode)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) {
            OlcboxVpnState.addLog("Config file selection canceled")
        } else {
            OlcboxVpnState.addLog("Config file selected")
            viewModel.readImportTextFromSource(
                source = uri,
                onText = { text ->
                    OlcboxVpnState.addLog("Config file read (${text.length} characters)")
                    importOrOpenFriendPackage(
                        rawText = text,
                        onComplete = {
                            reloadLocationsAfterImport {
                                OlcboxVpnState.addLog("Configuration imported")
                                showLocalizedToast("Configuration imported")
                            }
                        },
                        onError = { message ->
                            OlcboxVpnState.addLog("Config import failed: $message")
                            showLocalizedToast(message, Toast.LENGTH_LONG)
                        }
                    )
                },
                onError = { message ->
                    OlcboxVpnState.addLog("Config file read failed: $message")
                    showLocalizedToast(message, Toast.LENGTH_LONG)
                }
            )
        }
    }

    val qrScannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult

        val rawText = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_TEXT)
            ?.trim()
            .orEmpty()

        if (rawText.isBlank()) return@rememberLauncherForActivityResult

        importOrOpenFriendPackage(
            rawText = rawText,
            onComplete = {
                reloadLocationsAfterImport {
                    showLocalizedToast("QR imported")
                }
            },
            onError = { message -> showLocalizedToast(message, Toast.LENGTH_LONG) }
        )
    }

    val logSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val callbacks = pendingLogSaveCallbacks.value
        pendingLogSaveCallbacks.value = null
        if (uri == null || callbacks == null) return@rememberLauncherForActivityResult

        viewModel.onSaveLogsToFile(
            target = uri,
            onSaved = callbacks.first,
            onError = callbacks.second
        )
    }

    fun navigateHomeFromLocationSettings() {
        viewModel.loadCurrentConfig()
        navigate(AppScreen.Home)
    }

    BackHandler(enabled = currentScreen is AppScreen.LocationSettings) {
        navigateHomeFromLocationSettings()
    }

    OlcboxAppContent(
        homeViewModel = viewModel,
        locationViewModel = locationViewModel,
        currentScreen = currentScreen,
        onNavigate = navigate,
        onToggleClick = {
            when (vpnManager.status.value) {
                VpnStatus.Disconnected, is VpnStatus.Error -> {
                    if (homeState.isVpnLoading) viewModel.ToggleVpn()
                    else requestVpnStart(PendingVpnPermissionAction.Connect, connectionMode)
                }
                VpnStatus.Connected, VpnStatus.Connecting, VpnStatus.Reconnecting -> viewModel.ToggleVpn()
                VpnStatus.Stopping -> Unit
            }
        },
        onImportFileRequested = {
            filePickerLauncher.launch(arrayOf("*/*"))
        },
        onImportFromClipboardRequested = { onImported, onError ->
            viewModel.readImportTextFromClipboard(
                onText = { text ->
                    importOrOpenFriendPackage(
                        rawText = text,
                        onComplete = { reloadLocationsAfterImport(onImported) },
                        onError = onError
                    )
                },
                onError = onError
            )
        },
        onScanQrRequested = {
            qrScannerLauncher.launch(Intent(context, QrScannerActivity::class.java))
        },
        onCopyConfigRequested = {
            viewModel.onCopyFullConfigClicked()
        },
        onShareLocationRequested = { config ->
            shareSheetPayload = "Location QR" to ConfigShareService.olcRtcUri(config)
        },
        onShareOpenFluxRequested = { config, name ->
            val uri = ConfigShareService.openFluxUri(config, name)
            if (uri != null) shareSheetPayload = "OpenFlux profile" to uri
            else showLocalizedToast("Could not share this profile")
        },
        onSaveLogsRequested = { onSaved, onError ->
            pendingLogSaveCallbacks.value = onSaved to onError
            logSaveLauncher.launch(viewModel.suggestedLogsFileName())
        },
        showAppSettingsButton = true,
        showSplitTunnelingButton = true,
        canScanQr = true,
        onSelfHostedRequested = {
            isSelfHostedSetupOpen = true
        },
        onAppSettingsClick = {
            appSettingsInitialRoute = AppSettingsInitialRoute.Hub
            vpnManager.refreshInstalledApps()
            isAppSettingsOpen = true
        },
        onSplitTunnelingClick = {
            appSettingsInitialRoute = AppSettingsInitialRoute.SplitTunneling
            vpnManager.refreshInstalledApps()
            isAppSettingsOpen = true
        }
    )

    if (isFriendPackageCreatorOpen) {
        FriendAccessPackageCreatorDialog(
            onDismiss = { isFriendPackageCreatorOpen = false },
            onProvisioned = { vlessUri, awgConfig, packagePassword ->
                viewModel.onCreateFriendAccessPackage(
                    vlessUri = vlessUri,
                    awgConfig = awgConfig,
                    onCreated = { plainPackage ->
                        scope.launch {
                            try {
                                val encrypted = withContext(Dispatchers.Default) {
                                    FriendAccessPackageSecurity.encrypt(plainPackage, packagePassword)
                                }
                                isFriendPackageCreatorOpen = false
                                shareSheetPayload = "Encrypted friend package" to encrypted
                            } catch (failure: Exception) {
                                showLocalizedToast(
                                    failure.message ?: "Could not encrypt friend package",
                                    Toast.LENGTH_LONG
                                )
                            }
                        }
                    },
                    onError = { message -> showLocalizedToast(message, Toast.LENGTH_LONG) }
                )
            }
        )
    }

    pendingEncryptedFriendPackage?.let { encryptedPackage ->
        FriendAccessPackageInstallDialog(
            encryptedPackage = encryptedPackage,
            onDismiss = { pendingEncryptedFriendPackage = null },
            onDecoded = { packageValue ->
                val profiles = FriendAccessPackageCodec.profilesImportText(packageValue)
                viewModel.onImportFullConfig(
                    rawText = profiles,
                    onComplete = {
                        reloadLocationsAfterImport {
                            pendingEncryptedFriendPackage = null
                            showLocalizedToast(
                                "olcRTC, VLESS, VMess, Hysteria2, and AmneziaWG are ready",
                                Toast.LENGTH_LONG
                            )
                            connectAfterProfileImport()
                        }
                    },
                    onError = { message -> showLocalizedToast(message, Toast.LENGTH_LONG) }
                )
            }
        )
    }

    if (isSelfHostedSetupOpen) {
        SelfHostedSetupDialog(
            onDismiss = { isSelfHostedSetupOpen = false },
            onProvisioned = { config ->
                viewModel.onImportFullConfig(
                    rawText = config,
                    onComplete = {
                        reloadLocationsAfterImport {
                            isSelfHostedSetupOpen = false
                            showLocalizedToast("Self-hosted AmneziaWG is ready", Toast.LENGTH_LONG)
                            connectAfterProfileImport()
                        }
                    },
                    onError = { message ->
                        showLocalizedToast(message, Toast.LENGTH_LONG)
                    }
                )
            }
        )
    }

    shareSheetPayload?.let { (title, payload) ->
        AndroidConfigShareSheet(
            title = title,
            payload = payload,
            onDismiss = { shareSheetPayload = null }
        )
    }

    updateOffer?.let { info ->
        ApplicationUpdateOfferSheet(
            info = info,
            downloadProgress = updateDownloadProgress,
            onLater = { postponeUpdate(info) },
            onDownload = { downloadUpdate(info) }
        )
    }

    if (isAppSettingsOpen) {
        AppSettingsSheet(
            initialRoute = appSettingsInitialRoute,
            selectedMode = connectionMode,
            proxySettings = proxySettings,
            splitTunnelSettings = splitTunnelSettings,
            splitTunnelProfile = splitTunnelProfile,
            installedApps = installedApps,
            logs = logs,
            appearanceSettings = appearanceSettings,
            updateSettings = updateSettings,
            updateStatusText = updateStatusText,
            updateDownloadProgress = updateDownloadProgress,
            subscriptions = subscriptionShareItems,
            enabled = !homeState.isVpnLoading,
            isConnectionActive = homeState.isVpnConnected,
            onDismiss = {
                isAppSettingsOpen = false
                applyPendingSplitTunnelRestart()
            },
            onCopyConfigClick = {
                viewModel.onCopyFullConfigClicked()
                showLocalizedToast("Config copied")
            },
            onCreateFriendPackageClick = {
                isAppSettingsOpen = false
                isFriendPackageCreatorOpen = true
            },
            onSaveLogsClick = {
                val showToast: (String) -> Unit = { message ->
                    showLocalizedToast(message)
                }
                pendingLogSaveCallbacks.value = showToast to showToast
                logSaveLauncher.launch(viewModel.suggestedLogsFileName())
            },
            onShareLogsClick = {
                val showToast: (String) -> Unit = { message ->
                    showLocalizedToast(message)
                }
                viewModel.onShareLogs(showToast, showToast)
            },
            onUpdateIntervalSelected = { hours ->
                scope.launch {
                    saveUpdateSettings(updateSettings.copy(intervalHours = hours))
                }
            },
            onCheckUpdatesClick = {
                checkUpdate(manual = true)
            },
            onSubscriptionShareClick = { url ->
                shareSheetPayload = "Subscription QR" to ConfigShareService.subscriptionQrText(url)
            },
            onSubscriptionRefreshClick = { url, onFinished ->
                viewModel.refreshSubscription(url) { updatedCount ->
                    reloadLocationsAfterImport {
                        showLocalizedToast(
                            viewModel.state.value.subscriptionRefreshMessage
                                ?: if (updatedCount > 0) "Subscription updated" else "Subscription not updated"
                        )
                        onFinished()
                    }
                }
            },
            onSubscriptionRefreshIntervalChanged = { url, intervalMs ->
                viewModel.setSubscriptionRefreshInterval(url, intervalMs) {
                    locationViewModel.loadLocations {
                        showLocalizedToast(
                            if (intervalMs == null) {
                                "Subscription refresh set to Auto"
                            } else {
                                "Subscription refresh rate saved"
                            }
                        )
                    }
                }
            },
            onSubscriptionDeleteClick = { url ->
                viewModel.deleteSubscription(url) { removedLocations ->
                    reloadLocationsAfterImport {
                        viewModel.restartVpnIfRunning()
                        showLocalizedToast(
                            "Subscription deleted · $removedLocations locations removed"
                        )
                    }
                }
            },
            onAppearanceSettingsChanged = onAppearanceSettingsChanged,
            onModeSelected = { mode ->
                if (mode != connectionMode) {
                    if (mode == AndroidConnectionMode.Tun && homeState.isVpnConnected) {
                        requestVpnStart(PendingVpnPermissionAction.SwitchToTun, mode)
                    } else {
                        vpnManager.selectConnectionMode(mode)
                        if (homeState.isVpnConnected) viewModel.restartVpnIfRunning()
                    }
                }
            },
            onAdBlockingChanged = vpnManager::setAdBlockingEnabled,
            onProxySettingsSaved = { host, username, password, port ->
                vpnManager.updateProxySettings(host, username, password, port)
                if (homeState.isVpnConnected) {
                    viewModel.restartVpnIfRunning()
                }
            },
            onProxyPasswordRegenerated = {
                vpnManager.regenerateProxyPassword()
                if (homeState.isVpnConnected) {
                    viewModel.restartVpnIfRunning()
                }
            },
            onSplitTunnelProfileSelected = vpnManager::selectSplitTunnelProfile,
            onSplitTunnelModeSelected = { mode: AndroidSplitTunnelMode ->
                vpnManager.selectSplitTunnelMode(mode)
                markSplitTunnelChanged(splitTunnelProfile)
            },
            onSplitTunnelAppToggled = { list: AndroidSplitTunnelList, packageName: String ->
                vpnManager.toggleSplitTunnelApp(list, packageName)
                markSplitTunnelChanged(splitTunnelProfile)
            },
            onSplitTunnelAppsSelected = { list: AndroidSplitTunnelList, packages: Set<String> ->
                vpnManager.setSplitTunnelApps(list, packages)
                markSplitTunnelChanged(splitTunnelProfile)
            }
        )
    }
}

private enum class PendingVpnPermissionAction { Connect, SwitchToTun }
