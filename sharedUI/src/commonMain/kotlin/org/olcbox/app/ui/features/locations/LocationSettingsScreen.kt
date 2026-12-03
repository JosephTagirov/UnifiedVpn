package org.olcbox.app.ui.features.locations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import org.olcbox.app.ui.localization.AppText as Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.olcbox.app.data.model.LocationConfig
import org.olcbox.app.data.model.OpenFluxProfileConfig
import org.olcbox.app.data.model.VpnProfileConfig
import org.olcbox.app.ui.components.PingButton
import org.olcbox.app.ui.components.SensitiveValueVisibilityButton
import org.olcbox.app.ui.features.home.HomeScreenViewModel
import org.olcbox.app.ui.localization.localizeUiText
import org.olcbox.app.ui.theme.LocalAppLanguagePreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSettingsTopBar(
    shareEnabled: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    TopAppBar(
        title = { Text("Location settings") },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back"
                )
            }
        },
        actions = {
            IconButton(
                onClick = onShare,
                enabled = shareEnabled,
                modifier = Modifier
                    .padding(end = 4.dp)
                    .size(48.dp),
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = "Share location"
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSettingsScreen(
    viewModel: LocationViewModel,
    homeViewModel: HomeScreenViewModel,
    onShareLocationRequested: (LocationConfig) -> Unit = {},
    onShareOpenFluxRequested: (OpenFluxProfileConfig, String) -> Unit = { _, _ -> },
    onBack: () -> Unit
) {
    val config = viewModel.editingConfig
    val name = viewModel.editingName
    val isSaving = viewModel.isSaving
    var pendingOpenFluxShare by remember { mutableStateOf<Pair<OpenFluxProfileConfig, String>?>(null) }
    val normalizedTransport = LocationConfig.normalizeTransport(
        config.transport,
        config.bypassProvider
    )
    Scaffold(
        topBar = {
            LocationSettingsTopBar(
                shareEnabled = (viewModel.isEditingOlcRtc || viewModel.isEditingOpenFlux) &&
                    viewModel.isFormValid && !isSaving,
                onBack = onBack,
                onShare = {
                    if (viewModel.isEditingOpenFlux) {
                        pendingOpenFluxShare = viewModel.editingOpenFluxConfig to viewModel.editingName
                    } else {
                        onShareLocationRequested(viewModel.editingConfig)
                    }
                }
            )
        },
        bottomBar = {
            Column(modifier = Modifier.imePadding()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ActionsBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    showDelete = viewModel.editingId != null,
                    isSaving = isSaving,
                    isFormValid = viewModel.isFormValid,
                    onDelete = {
                        viewModel.editingId?.let { id ->
                            viewModel.deleteLocation(id) { onBack() }
                        } ?: onBack()
                    },
                    onSave = {
                        viewModel.saveEditing {
                            homeViewModel.loadCurrentConfig()
                            homeViewModel.restartVpnIfRunning()
                            onBack()
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                SettingsTextField(
                    value = name,
                    onValueChange = viewModel::onNameChanged,
                    label = "Name",
                    placeholder = "Location name",
                    enabled = !isSaving,
                    isError = viewModel.nameError != null,
                    supportingText = viewModel.nameError,
                    leadingIcon = Icons.Rounded.Public,
                    onClear = { viewModel.onNameChanged("") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                )
            }

            if (viewModel.canChooseLocalSubscriptionGroup) {
                item {
                    val groups = viewModel.subscriptionGroupLabels
                    SettingsDropdown(
                        label = "Profile group",
                        selectedValue = viewModel.editingLocalSubscriptionGroup,
                        options = listOf("") + groups.keys,
                        enabled = !isSaving,
                        onValueSelected = viewModel::onLocalSubscriptionGroupChanged,
                        valueLabel = { groups[it] ?: "Profiles" }
                    )
                }
            }

            item {
                ProfileTypePicker(
                    selectedType = viewModel.editingProfile.normalizedType,
                    enabled = !isSaving,
                    onTypeSelected = viewModel::onProfileTypeChanged
                )
            }

            if (viewModel.isEditingOlcRtc) {
                item {
                    ConnectionTypePicker(
                        selectedProvider = config.bypassProvider,
                        serviceProvider = viewModel.editingServiceProvider,
                        enabled = !isSaving,
                        onProviderSelected = viewModel::onBypassProviderChanged
                    )
                }

                if (!isJitsiProvider(config.bypassProvider)) {
                    item {
                        ProviderPicker(
                            selectedProvider = config.bypassProvider,
                            enabled = !isSaving,
                            onProviderSelected = viewModel::onBypassProviderChanged
                        )
                    }
                }

                if (LocationConfig.supportedTransportsForProvider(config.bypassProvider).size > 1) {
                    item {
                        TransportPicker(
                            selectedProvider = config.bypassProvider,
                            selectedTransport = config.transport,
                            enabled = !isSaving,
                            onTransportSelected = viewModel::onTransportChanged
                        )
                    }
                }

                if (normalizedTransport == LocationConfig.TRANSPORT_VP8CHANNEL) {
                    item {
                        Vp8OptionsCard(
                            fps = config.vp8Fps,
                            batch = config.vp8Batch,
                            enabled = !isSaving,
                            onFpsChanged = viewModel::onVp8FpsChanged,
                            onBatchChanged = viewModel::onVp8BatchChanged
                        )
                    }
                }

                item {
                    SettingsTextField(
                        value = config.id,
                        onValueChange = viewModel::onServerChanged,
                        label = roomIdLabel(config.bypassProvider),
                        placeholder = roomIdPlaceholder(config.bypassProvider),
                        enabled = !isSaving,
                        isError = viewModel.serverError != null,
                        supportingText = viewModel.serverError,
                        leadingIcon = Icons.Rounded.MeetingRoom,
                        onClear = { viewModel.onServerChanged("") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = roomKeyboardType(config.bypassProvider),
                            imeAction = ImeAction.Next
                        )
                    )
                }

                if (config.isVkCalls()) {
                    item { VkCallsRoomHelp(enabled = !isSaving) }
                }

                item {
                    SettingsTextField(
                        value = config.key,
                        onValueChange = viewModel::onPasswordChanged,
                        label = "Encryption key",
                        placeholder = "64 hex characters",
                        enabled = !isSaving,
                        isError = viewModel.keyError != null,
                        supportingText = viewModel.keyError,
                        leadingIcon = Icons.Rounded.Key,
                        onClear = { viewModel.onPasswordChanged("") },
                        sensitive = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        )
                    )
                }

                item {
                    SettingsTextField(
                        value = config.dnsServer,
                        onValueChange = viewModel::onDnsServerChanged,
                        label = "DNS server (optional)",
                        placeholder = "Auto, or 1.1.1.1:53",
                        enabled = !isSaving,
                        isError = viewModel.dnsError != null,
                        supportingText = viewModel.dnsError,
                        leadingIcon = Icons.Rounded.Public,
                        onClear = { viewModel.onDnsServerChanged("") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        )
                    )
                }

                item {
                    PingButton(
                        homeViewModel = homeViewModel,
                        configGetter = { viewModel.editingConfig }
                    )
                }
            } else if (viewModel.isEditingOpenFlux) {
                item {
                    SettingsDropdown(
                        label = "Transport",
                        selectedValue = viewModel.editingOpenFluxConfig.normalized().transport,
                        options = OpenFluxProfileConfig.supportedTransports,
                        enabled = !isSaving,
                        onValueSelected = viewModel::onOpenFluxTransportChanged,
                        supportingText = viewModel.openFluxTransportError,
                        valueLabel = { transport ->
                            when (transport) {
                                OpenFluxProfileConfig.TRANSPORT_YANDEX -> "Yandex Docs (classic)"
                                OpenFluxProfileConfig.TRANSPORT_VYANDEX -> "Yandex Docs (Volga)"
                                OpenFluxProfileConfig.TRANSPORT_TELEMOST -> "Telemost (experimental)"
                                OpenFluxProfileConfig.TRANSPORT_MAILRU -> "Mail.ru (experimental)"
                                else -> "Unsupported OpenFlux transport"
                            }
                        }
                    )
                }
                item {
                    SettingsDropdown(
                        label = "Wire codec",
                        selectedValue = viewModel.editingOpenFluxConfig.normalized().wireCodec,
                        options = if (viewModel.editingOpenFluxConfig.isSession) listOf(OpenFluxProfileConfig.CODEC_SESSION)
                            else OpenFluxProfileConfig.classicWireCodecs,
                        enabled = !isSaving && !viewModel.editingOpenFluxConfig.isSession,
                        onValueSelected = viewModel::onOpenFluxWireCodecChanged,
                        supportingText = viewModel.openFluxWireCodecError,
                        valueLabel = { codec ->
                            when (codec) {
                                OpenFluxProfileConfig.CODEC_LEGACY -> "Compatibility (LZ4)"
                                OpenFluxProfileConfig.CODEC_BATCH -> "Batch (Zstd v2)"
                                OpenFluxProfileConfig.CODEC_SESSION -> "Encrypted Session"
                                else -> "Unsupported OpenFlux wire codec"
                            }
                        }
                    )
                }
                item {
                    SettingsTextField(
                        value = viewModel.editingOpenFluxConfig.documentUrl,
                        onValueChange = viewModel::onOpenFluxDocumentUrlChanged,
                        label = if (viewModel.editingOpenFluxConfig.isSession) "Transport URL" else "Yandex document URL",
                        placeholder = when (viewModel.editingOpenFluxConfig.transport) {
                            OpenFluxProfileConfig.TRANSPORT_TELEMOST -> "https://telemost.yandex.ru/j/..."
                            OpenFluxProfileConfig.TRANSPORT_MAILRU -> "https://cloud.mail.ru/public/..."
                            else -> "https://docs.yandex.ru/..."
                        },
                        enabled = !isSaving,
                        isError = viewModel.openFluxDocumentUrlError != null,
                        supportingText = viewModel.openFluxDocumentUrlError,
                        leadingIcon = Icons.Rounded.Link,
                        onClear = { viewModel.onOpenFluxDocumentUrlChanged("") },
                        sensitive = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        )
                    )
                }
                item {
                    SettingsTextField(
                        value = viewModel.editingOpenFluxConfig.encryptionKey,
                        onValueChange = viewModel::onOpenFluxEncryptionKeyChanged,
                        label = "Encryption key",
                        placeholder = "64 hex characters",
                        enabled = !isSaving,
                        isError = viewModel.openFluxEncryptionKeyError != null,
                        supportingText = viewModel.openFluxEncryptionKeyError,
                        leadingIcon = Icons.Rounded.Key,
                        onClear = { viewModel.onOpenFluxEncryptionKeyChanged("") },
                        sensitive = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        )
                    )
                }
            } else {
                item {
                    SettingsTextField(
                        value = viewModel.editingProfile.uri.orEmpty(),
                        onValueChange = viewModel::onProfileUriChanged,
                        label = "Profile URI (optional)",
                        placeholder = "vless://, vmess://, hysteria2://, awg://, or vpn://",
                        enabled = !isSaving,
                        isError = false,
                        supportingText = null,
                        leadingIcon = Icons.Rounded.Link,
                        onClear = { viewModel.onProfileUriChanged("") },
                        sensitive = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        )
                    )
                }
                item {
                    SettingsTextField(
                        value = viewModel.editingProfile.rawConfig.orEmpty(),
                        onValueChange = viewModel::onProfileRawConfigChanged,
                        label = "Raw configuration (optional)",
                        placeholder = "Paste the complete profile configuration",
                        enabled = !isSaving,
                        isError = viewModel.profileError != null,
                        supportingText = viewModel.profileError,
                        leadingIcon = Icons.Rounded.Code,
                        onClear = { viewModel.onProfileRawConfigChanged("") },
                        sensitive = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        singleLine = false,
                        minLines = 5
                    )
                }
                item {
                    SettingsTextField(
                        value = viewModel.editingProfile.localSocksHost.orEmpty(),
                        onValueChange = viewModel::onLocalSocksHostChanged,
                        label = "Local SOCKS host (optional)",
                        placeholder = "127.0.0.1",
                        enabled = !isSaving,
                        isError = false,
                        supportingText = null,
                        leadingIcon = Icons.Rounded.Public,
                        onClear = { viewModel.onLocalSocksHostChanged("") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        )
                    )
                }
                item {
                    SettingsTextField(
                        value = viewModel.editingLocalSocksPort,
                        onValueChange = viewModel::onLocalSocksPortChanged,
                        label = "Local SOCKS port (optional)",
                        placeholder = "1080",
                        enabled = !isSaving,
                        isError = viewModel.localSocksPortError != null,
                        supportingText = viewModel.localSocksPortError,
                        leadingIcon = Icons.Rounded.Public,
                        onClear = { viewModel.onLocalSocksPortChanged("") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        )
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
    pendingOpenFluxShare?.let { (shareConfig, shareName) ->
        AlertDialog(
            onDismissRequest = { pendingOpenFluxShare = null },
            title = { Text("Share OpenFlux profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("This link contains the encryption key. Share it only with trusted people.")
                    Text("Only one device can use this OpenFlux document at a time. A second connection may disconnect the first.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingOpenFluxShare = null
                    onShareOpenFluxRequested(shareConfig, shareName)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pendingOpenFluxShare = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun VkCallsRoomHelp(enabled: Boolean) {
    val uriHandler = LocalUriHandler.current
    var openFailed by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { openFailed = runCatching { uriHandler.openUri("https://vk.com/calls") }.isFailure },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Link, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Create a VK Calls link")
        }
        Text(
            "In VK Calls, create a call and copy its invitation link into Room URL. " +
                "The server and all clients must use the same link; creating a new call for an existing subscription will not reconnect its server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (openFailed) Text("Open vk.com/calls in your browser to create a call.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun SectionTitle(
    title: String,
    subtitle: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ConnectionTypePicker(
    selectedProvider: String,
    serviceProvider: String,
    enabled: Boolean,
    onProviderSelected: (String) -> Unit
) {
    val normalizedProvider = LocationConfig.normalizeProvider(selectedProvider)
    val selectedIsJitsi = isJitsiProvider(normalizedProvider)
    val normalizedServiceProvider = LocationConfig.normalizeProvider(serviceProvider)
    val options = listOf(ConnectionType.Service, ConnectionType.Jitsi)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle(title = "Connection type")

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEachIndexed { index, type ->
                val selected = when (type) {
                    ConnectionType.Service -> !selectedIsJitsi
                    ConnectionType.Jitsi -> selectedIsJitsi
                }
                SegmentedButton(
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size
                    ),
                    selected = selected,
                    onClick = {
                        onProviderSelected(
                            when (type) {
                                ConnectionType.Service -> normalizedServiceProvider
                                ConnectionType.Jitsi -> LocationConfig.PROVIDER_JITSI
                            }
                        )
                    },
                    enabled = enabled,
                    label = {
                        Text(
                            text = type.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun ProviderPicker(
    selectedProvider: String,
    enabled: Boolean,
    onProviderSelected: (String) -> Unit
) {
    val selected = LocationConfig.normalizeProvider(selectedProvider)
    val options = LocationConfig.supportedBypassProviders
        .filterNot { it == LocationConfig.PROVIDER_JITSI }

    SettingsDropdown(
        label = "Service",
        selectedValue = selected,
        options = options,
        enabled = enabled,
        onValueSelected = onProviderSelected,
        valueLabel = LocationConfig::providerDisplayName
    )
}

@Composable
private fun ProfileTypePicker(
    selectedType: String,
    enabled: Boolean,
    onTypeSelected: (String) -> Unit
) {
    val options = listOf(
        VpnProfileConfig.TYPE_OLCRTC,
        VpnProfileConfig.TYPE_OPENFLUX,
        VpnProfileConfig.TYPE_VLESS,
        VpnProfileConfig.TYPE_VMESS,
        VpnProfileConfig.TYPE_HYSTERIA2,
        VpnProfileConfig.TYPE_AMNEZIA_WG,
        VpnProfileConfig.TYPE_AMNEZIA_VPN
    )
    SettingsDropdown(
        label = "Profile type",
        selectedValue = selectedType,
        options = options,
        enabled = enabled,
        onValueSelected = onTypeSelected,
        valueLabel = { VpnProfileConfig(type = it).typeLabel() }
    )
}

@Composable
private fun TransportPicker(
    selectedProvider: String,
    selectedTransport: String,
    enabled: Boolean,
    onTransportSelected: (String) -> Unit
) {
    val provider = LocationConfig.normalizeProvider(selectedProvider)
    val selected = LocationConfig.normalizeTransport(selectedTransport, provider)
    val options = LocationConfig.supportedTransportsForProvider(provider)

    SettingsDropdown(
        label = "Transport",
        selectedValue = selected,
        options = options,
        enabled = enabled,
        onValueSelected = onTransportSelected,
        valueLabel = { transport ->
            LocationConfig.transportDisplayName(transport, provider)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDropdown(
    label: String,
    selectedValue: String,
    options: List<String>,
    enabled: Boolean,
    onValueSelected: (String) -> Unit,
    supportingText: String? = null,
    valueLabel: (String) -> String
) {
    var expanded by remember { mutableStateOf(false) }
    val canExpand = enabled && options.size > 1
    val language = LocalAppLanguagePreference.current.resolve(Locale.current.language)

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (canExpand) expanded = it },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = localizeUiText(valueLabel(selectedValue), language),
            onValueChange = {},
            label = { Text(label) },
            enabled = enabled,
            readOnly = true,
            singleLine = true,
            isError = supportingText != null,
            supportingText = supportingText?.let { { Text(it) } },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, canExpand)
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(valueLabel(option)) },
                    onClick = {
                        onValueSelected(option)
                        expanded = false
                    },
                    leadingIcon = {
                        if (option == selectedValue) {
                            Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

@Composable
private fun Vp8OptionsCard(
    fps: Int,
    batch: Int,
    enabled: Boolean,
    onFpsChanged: (String) -> Unit,
    onBatchChanged: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionTitle(
            title = "VP8 options",
            subtitle = "Fine-tune stream performance"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NumericTextField(
                value = fps,
                label = "FPS",
                enabled = enabled,
                onValueChange = onFpsChanged,
                modifier = Modifier.weight(1f)
            )
            NumericTextField(
                value = batch,
                label = "Batch",
                enabled = enabled,
                onValueChange = onBatchChanged,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    enabled: Boolean,
    isError: Boolean,
    supportingText: String?,
    leadingIcon: ImageVector,
    onClear: () -> Unit,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    sensitive: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1
) {
    var sensitiveValueVisible by remember(sensitive, label) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val resolvedKeyboardActions = keyboardActions ?: KeyboardActions(
        onDone = { focusManager.clearFocus() }
    )
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        minLines = minLines,
        leadingIcon = { Icon(leadingIcon, contentDescription = null) },
        supportingText = supportingText?.let { { Text(it) } },
        visualTransformation = if (sensitive && !sensitiveValueVisible) {
            PasswordVisualTransformation()
        } else {
            visualTransformation
        },
        keyboardOptions = keyboardOptions,
        keyboardActions = resolvedKeyboardActions,
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (sensitive) {
                    SensitiveValueVisibilityButton(
                        visible = sensitiveValueVisible,
                        onVisibilityChanged = { sensitiveValueVisible = it },
                        valueLabel = label,
                        enabled = enabled && value.isNotEmpty()
                    )
                }
                if (value.isNotEmpty() && enabled) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            }
        }
    )
}

@Composable
private fun NumericTextField(
    value: Int,
    label: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value.takeIf { it > 0 }?.toString().orEmpty(),
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Next
        ),
        modifier = modifier
    )
}

@Composable
private fun ActionsBar(
    modifier: Modifier = Modifier,
    showDelete: Boolean,
    isSaving: Boolean,
    isFormValid: Boolean,
    onDelete: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showDelete) {
            OutlinedIconButton(
                onClick = onDelete,
                modifier = Modifier.size(56.dp),
                enabled = !isSaving,
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete")
            }

            Spacer(modifier = Modifier.width(14.dp))
        }

        Button(
            onClick = onSave,
            modifier = Modifier
                .weight(1f)
                .height(56.dp),
            enabled = !isSaving && isFormValid,
            shape = CircleShape.copy(all = androidx.compose.foundation.shape.CornerSize(28.dp))
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(Icons.Rounded.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Save", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun roomIdPlaceholder(provider: String): String {
    return when (LocationConfig.normalizeProvider(provider)) {
        LocationConfig.PROVIDER_TELEMOST -> "12345678901234"
        LocationConfig.PROVIDER_JAZZ -> "room id or any"
        LocationConfig.PROVIDER_WB_STREAM -> "123e4567-e89b-12d3-a456-426614174000"
        LocationConfig.PROVIDER_JITSI -> "https://meet.example.com/room"
        LocationConfig.PROVIDER_VK_CALLS -> "https://vk.ru/call/join/..."
        LocationConfig.PROVIDER_SALUTE_JAZZ -> "code:password"
        LocationConfig.PROVIDER_MTS_LINK -> "https://my.mts-link.ru/j/123/456"
        else -> "room id"
    }
}

private fun roomIdLabel(provider: String): String {
    return if (isJitsiProvider(provider) || LocationConfig.normalizeProvider(provider) in setOf(LocationConfig.PROVIDER_VK_CALLS, LocationConfig.PROVIDER_MTS_LINK)) "Room URL" else "Room ID"
}

private fun roomKeyboardType(provider: String): KeyboardType {
    return if (isJitsiProvider(provider) || LocationConfig.normalizeProvider(provider) in setOf(LocationConfig.PROVIDER_VK_CALLS, LocationConfig.PROVIDER_MTS_LINK)) KeyboardType.Uri else KeyboardType.Text
}

private fun isJitsiProvider(provider: String): Boolean {
    return LocationConfig.normalizeProvider(provider) == LocationConfig.PROVIDER_JITSI
}

private enum class ConnectionType(val label: String) {
    Service("Service"),
    Jitsi("Jitsi")
}
