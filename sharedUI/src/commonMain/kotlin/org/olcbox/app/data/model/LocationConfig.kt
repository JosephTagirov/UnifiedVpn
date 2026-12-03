package org.olcbox.app.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

expect fun isTransportSupportedOnCurrentPlatform(transport: String): Boolean

@Serializable
data class LocationConfig(
    val name: String = "",
    val id: String = "",
    val key: String = "",
    @SerialName("bypass_provider")
    val bypassProvider: String = DEFAULT_BYPASS_PROVIDER,
    val transport: String = DEFAULT_TRANSPORT,
    @SerialName("vp8_fps")
    val vp8Fps: Int = DEFAULT_VP8_FPS,
    @SerialName("vp8_batch")
    val vp8Batch: Int = DEFAULT_VP8_BATCH,
    @SerialName("dns_server")
    val dnsServer: String = ""
) {
    fun normalized(): LocationConfig {
        val provider = normalizeProvider(bypassProvider)
        val normalizedTransport = normalizeTransport(transport, provider)
        return copy(
            name = name.trim(),
            id = id.trim(),
            key = key.trim(),
            bypassProvider = provider,
            transport = normalizedTransport,
            dnsServer = dnsServer.trim().take(MAX_DNS_SERVER_LENGTH),
            vp8Fps = sanitizeVp8Fps(vp8Fps),
            vp8Batch = sanitizeVp8Batch(vp8Batch)
        )
    }

    fun isComplete(): Boolean = id.isNotBlank() && key.isNotBlank()

    fun hasValidCryptoKey(): Boolean = isValidCryptoKey(key)

    fun isVkCalls(): Boolean = normalizeProvider(bypassProvider) == PROVIDER_VK_CALLS

    fun usesModernRtcEngine(): Boolean = normalizeProvider(bypassProvider) in
        setOf(PROVIDER_VK_CALLS, PROVIDER_SALUTE_JAZZ, PROVIDER_MTS_LINK)

    fun displayName(): String = name.ifBlank { id }

    fun providerName(): String = providerDisplayName(bypassProvider)

    fun transportName(): String = transportDisplayName(transport, bypassProvider)

    companion object {
        const val PROVIDER_JAZZ = "jazz"
        const val PROVIDER_TELEMOST = "telemost"
        const val PROVIDER_WB_STREAM = "wbstream"
        const val PROVIDER_JITSI = "jitsi"
        const val PROVIDER_VK_CALLS = "vkcalls"
        const val PROVIDER_SALUTE_JAZZ = "salutejazz"
        const val PROVIDER_MTS_LINK = "mtslink"
        const val DEFAULT_BYPASS_PROVIDER = PROVIDER_WB_STREAM

        const val TRANSPORT_DATACHANNEL = "datachannel"
        const val TRANSPORT_VP8CHANNEL = "vp8channel"
        const val TRANSPORT_SEICHANNEL = "seichannel"
        const val DEFAULT_TRANSPORT = TRANSPORT_VP8CHANNEL

        const val DEFAULT_VP8_FPS = 60
        const val DEFAULT_VP8_BATCH = 64
        const val MAX_DNS_SERVER_LENGTH = 255
        const val CRYPTO_KEY_HEX_LENGTH = 64

        val supportedBypassProviders = listOf(
            PROVIDER_JAZZ,
            PROVIDER_TELEMOST,
            PROVIDER_WB_STREAM,
            PROVIDER_JITSI,
            PROVIDER_VK_CALLS,
            PROVIDER_SALUTE_JAZZ,
            PROVIDER_MTS_LINK
        )

        val supportedTransports = listOf(
            TRANSPORT_DATACHANNEL,
            TRANSPORT_VP8CHANNEL,
            TRANSPORT_SEICHANNEL
        )

        fun supportedTransportsForProvider(provider: String): List<String> {
            val providerTransports = when (normalizeProvider(provider)) {
                PROVIDER_TELEMOST -> listOf(TRANSPORT_VP8CHANNEL, TRANSPORT_SEICHANNEL)
                PROVIDER_JITSI -> listOf(TRANSPORT_DATACHANNEL, TRANSPORT_VP8CHANNEL)
                PROVIDER_VK_CALLS, PROVIDER_MTS_LINK -> listOf(TRANSPORT_VP8CHANNEL)
                PROVIDER_SALUTE_JAZZ -> listOf(TRANSPORT_DATACHANNEL)
                else -> supportedTransports
            }
            return providerTransports.filter(::isTransportSupportedOnCurrentPlatform)
        }

        fun normalizeProvider(value: String): String {
            return when (value.trim().lowercase()) {
                PROVIDER_JAZZ, "sberjazz", "sber_jazz" -> PROVIDER_JAZZ
                PROVIDER_TELEMOST, "yandex", "yandex_telemost" -> PROVIDER_TELEMOST
                PROVIDER_WB_STREAM, "wbstream", "wb-stream", "wildberries" -> PROVIDER_WB_STREAM
                PROVIDER_JITSI, "jitsi-meet", "jitsi_meet", "meet" -> PROVIDER_JITSI
                PROVIDER_VK_CALLS, "vk", "vk_calls", "vk-calls" -> PROVIDER_VK_CALLS
                PROVIDER_SALUTE_JAZZ, "salute_jazz", "salute-jazz" -> PROVIDER_SALUTE_JAZZ
                PROVIDER_MTS_LINK, "mts", "mts_link", "mts-link" -> PROVIDER_MTS_LINK
                else -> DEFAULT_BYPASS_PROVIDER
            }
        }

        fun normalizeTransport(value: String, provider: String = DEFAULT_BYPASS_PROVIDER): String {
            val normalized = when (value.trim().lowercase()) {
                TRANSPORT_DATACHANNEL, "data", "dc" -> TRANSPORT_DATACHANNEL
                TRANSPORT_VP8CHANNEL, "vp8", "video_vp8", "video-vp8" -> TRANSPORT_VP8CHANNEL
                TRANSPORT_SEICHANNEL, "sei", "sei_channel", "sei-channel", "h264_sei" -> TRANSPORT_SEICHANNEL
                else -> defaultTransportForProvider(provider)
            }
            val supported = supportedTransportsForProvider(provider)
            return normalized.takeIf { it in supported }
                ?: fallbackTransportForProvider(provider, supported)
        }

        fun defaultTransportForProvider(provider: String): String {
            return if (normalizeProvider(provider) in setOf(PROVIDER_JITSI, PROVIDER_SALUTE_JAZZ)) {
                TRANSPORT_DATACHANNEL
            } else {
                DEFAULT_TRANSPORT
            }
        }

        fun fallbackTransportForProvider(
            provider: String,
            supportedTransports: List<String>
        ): String {
            return defaultTransportForProvider(provider).takeIf { it in supportedTransports }
                ?: supportedTransports.firstOrNull()
                ?: DEFAULT_TRANSPORT
        }

        fun providerDisplayName(provider: String): String {
            return when (normalizeProvider(provider)) {
                PROVIDER_JAZZ -> "Jazz"
                PROVIDER_TELEMOST -> "Telemost"
                PROVIDER_WB_STREAM -> "WB Stream"
                PROVIDER_JITSI -> "Jitsi"
                PROVIDER_VK_CALLS -> "VK Calls"
                PROVIDER_SALUTE_JAZZ -> "Салют Jazz"
                PROVIDER_MTS_LINK -> "МТС Линк"
                else -> "WB Stream"
            }
        }

        fun transportDisplayName(transport: String, provider: String? = null): String {
            return when (normalizeTransport(transport, provider ?: DEFAULT_BYPASS_PROVIDER)) {
                TRANSPORT_DATACHANNEL -> "DataChannel"
                TRANSPORT_VP8CHANNEL -> when (normalizeProvider(provider.orEmpty())) {
                    PROVIDER_JITSI -> "VP8 (Experimental)"
                    PROVIDER_MTS_LINK -> "VP9"
                    else -> "VP8"
                }
                TRANSPORT_SEICHANNEL -> "SEI"
                else -> "VP8"
            }
        }

        fun sanitizeVp8Fps(value: Int): Int = value.coerceIn(1, 120)

        fun sanitizeVp8Batch(value: Int): Int = value.coerceIn(1, 64)

        fun isValidCryptoKey(value: String): Boolean {
            val key = value.trim()
            return key.length == CRYPTO_KEY_HEX_LENGTH && key.all { char ->
                char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'
            }
        }

        fun isValidDnsServer(value: String): Boolean {
            val endpoint = value.trim()
            if (endpoint.isEmpty()) return true
            if (endpoint.length > MAX_DNS_SERVER_LENGTH || endpoint.any { it.isWhitespace() }) return false

            val host: String
            val portText: String
            if (endpoint.startsWith("[")) {
                val closing = endpoint.indexOf(']')
                if (closing <= 1 || closing + 1 >= endpoint.length || endpoint[closing + 1] != ':') {
                    return false
                }
                host = endpoint.substring(1, closing)
                portText = endpoint.substring(closing + 2)
            } else {
                val separator = endpoint.lastIndexOf(':')
                if (separator <= 0 || separator == endpoint.lastIndex) return false
                host = endpoint.substring(0, separator)
                portText = endpoint.substring(separator + 1)
                if (':' in host) return false
            }
            val port = portText.toIntOrNull() ?: return false
            return isValidDnsHost(host, bracketedIpv6 = endpoint.startsWith("[")) &&
                port in 1..65535
        }

        private fun isValidDnsHost(host: String, bracketedIpv6: Boolean): Boolean {
            if (host.isBlank()) return false
            if (bracketedIpv6) {
                return ':' in host && host.all {
                    it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' || it == '_' || it == '-'
                }
            }

            if (host.all { it.isDigit() || it == '.' }) {
                val octets = host.split('.')
                return octets.size == 4 && octets.all { octet ->
                    val value = octet.toIntOrNull()
                    octet.isNotEmpty() && value != null && value in 0..255
                }
            }

            val normalizedHost = host.removeSuffix(".")
            if (normalizedHost.isEmpty() || normalizedHost.length > 253) return false
            return normalizedHost.split('.').all { label ->
                label.isNotEmpty() &&
                    label.length <= 63 &&
                    label.first() != '-' &&
                    label.last() != '-' &&
                    label.all { it.isLetterOrDigit() || it == '-' }
            }
        }
    }
}

@Serializable
data class Vp8TransportConfig(
    val fps: Int = LocationConfig.DEFAULT_VP8_FPS,
    val batch: Int = LocationConfig.DEFAULT_VP8_BATCH
) {
    fun normalized(): Vp8TransportConfig {
        return copy(
            fps = LocationConfig.sanitizeVp8Fps(fps),
            batch = LocationConfig.sanitizeVp8Batch(batch)
        )
    }

    companion object {
        fun from(config: LocationConfig): Vp8TransportConfig {
            return Vp8TransportConfig(config.vp8Fps, config.vp8Batch).normalized()
        }
    }
}

@Serializable(with = LocationTransportConfigSerializer::class)
data class LocationTransportConfig(
    val type: String = LocationConfig.DEFAULT_TRANSPORT,
    val vp8: Vp8TransportConfig? = null
) {
    fun normalized(provider: String): LocationTransportConfig {
        val normalizedType = LocationConfig.normalizeTransport(type, provider)
        return copy(
            type = normalizedType,
            vp8 = if (normalizedType == LocationConfig.TRANSPORT_VP8CHANNEL) {
                (vp8 ?: Vp8TransportConfig()).normalized()
            } else {
                null
            }
        )
    }

    companion object {
        fun from(config: LocationConfig): LocationTransportConfig {
            val normalized = config.normalized()
            return LocationTransportConfig(
                type = normalized.transport,
                vp8 = if (normalized.transport == LocationConfig.TRANSPORT_VP8CHANNEL) {
                    Vp8TransportConfig.from(normalized)
                } else {
                    null
                }
            )
        }
    }
}

@Serializable
private data class LocationTransportConfigSurrogate(
    val type: String = LocationConfig.DEFAULT_TRANSPORT,
    val vp8: Vp8TransportConfig? = null
)

object LocationTransportConfigSerializer : KSerializer<LocationTransportConfig> {
    override val descriptor: SerialDescriptor = LocationTransportConfigSurrogate.serializer().descriptor

    override fun deserialize(decoder: Decoder): LocationTransportConfig {
        val jsonDecoder = decoder as? JsonDecoder ?: return LocationTransportConfig()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonPrimitive -> LocationTransportConfig(type = element.contentOrNull.orEmpty())
            is JsonObject -> {
                val surrogate = jsonDecoder.json.decodeFromJsonElement(
                    LocationTransportConfigSurrogate.serializer(),
                    element
                )
                LocationTransportConfig(
                    type = surrogate.type,
                    vp8 = surrogate.vp8
                )
            }
            else -> LocationTransportConfig()
        }
    }

    override fun serialize(encoder: Encoder, value: LocationTransportConfig) {
        val jsonEncoder = encoder as? JsonEncoder
        val surrogate = LocationTransportConfigSurrogate(
            type = value.type,
            vp8 = value.vp8
        )
        if (jsonEncoder != null) {
            jsonEncoder.encodeJsonElement(
                jsonEncoder.json.encodeToJsonElement(
                    LocationTransportConfigSurrogate.serializer(),
                    surrogate
                )
            )
        } else {
            encoder.encodeSerializableValue(LocationTransportConfigSurrogate.serializer(), surrogate)
        }
    }
}

@Serializable
data class LocationEndpointConfig(
    @SerialName("room_id")
    val roomId: String = "",
    val key: String = "",
    @SerialName("client_id")
    val legacyClientId: String? = null
)

@Serializable
data class SubscriptionMetadata(
    @SerialName("access_expires")
    val accessExpires: Long? = null,
    @SerialName("client_portal_url")
    val clientPortalUrl: String? = null,
    val name: String? = null,
    val update: String? = null,
    val refresh: String? = null,
    val color: String? = null,
    val icon: String? = null,
    val used: String? = null,
    val available: String? = null,
    @SerialName("update_interval_ms")
    val updateIntervalMs: Long? = null,
    @SerialName("manual_update_interval_ms")
    val manualUpdateIntervalMs: Long? = null,
    @SerialName("allow_insecure_requests")
    val allowInsecureRequests: Boolean = false,
    @SerialName("update_interval_hours")
    val updateIntervalHours: Int? = null,
    @SerialName("last_refresh_attempt_at_epoch_ms")
    val lastRefreshAttemptAtEpochMs: Long? = null,
    @SerialName("last_refresh_at_epoch_ms")
    val lastRefreshAtEpochMs: Long? = null,
    @SerialName("consecutive_refresh_failures")
    val consecutiveRefreshFailures: Int = 0
) {
    fun normalized(): SubscriptionMetadata {
        val migratedInterval = updateIntervalMs
            ?: updateIntervalHours?.toLong()?.times(HOUR_MS)
        return copy(
            accessExpires = accessExpires?.takeIf { it >= 0 },
            clientPortalUrl = clientPortalUrl.cleanMetadataValue(),
            name = name.cleanMetadataValue(),
            update = update.cleanMetadataValue(),
            refresh = refresh.cleanMetadataValue(),
            color = color.cleanMetadataValue(),
            icon = icon.cleanMetadataValue(),
            used = used.cleanMetadataValue(),
            available = available.cleanMetadataValue(),
            updateIntervalMs = migratedInterval?.coerceIn(MIN_UPDATE_INTERVAL_MS, MAX_UPDATE_INTERVAL_MS),
            manualUpdateIntervalMs = manualUpdateIntervalMs?.coerceIn(
                MIN_UPDATE_INTERVAL_MS,
                MAX_UPDATE_INTERVAL_MS
            ),
            updateIntervalHours = updateIntervalHours?.coerceIn(
                MIN_UPDATE_INTERVAL_HOURS,
                MAX_UPDATE_INTERVAL_HOURS
            ),
            lastRefreshAttemptAtEpochMs = lastRefreshAttemptAtEpochMs?.takeIf { it > 0 },
            lastRefreshAtEpochMs = lastRefreshAtEpochMs?.takeIf { it > 0 },
            consecutiveRefreshFailures = consecutiveRefreshFailures.coerceIn(0, MAX_FAILURE_COUNT)
        )
    }

    fun effectiveUpdateIntervalMs(): Long {
        val normalized = normalized()
        return normalized.manualUpdateIntervalMs
            ?: normalized.updateIntervalMs
            ?: DEFAULT_UPDATE_INTERVAL_MS
    }

    fun nextRefreshAtEpochMs(): Long {
        val normalized = normalized()
        if (normalized.consecutiveRefreshFailures > 0) {
            val lastAttempt = normalized.lastRefreshAttemptAtEpochMs ?: 0L
            if (lastAttempt <= 0L) return 0L
            return lastAttempt + retryDelayMs(normalized.consecutiveRefreshFailures)
        }
        val lastSuccess = normalized.lastRefreshAtEpochMs ?: 0L
        if (lastSuccess <= 0L) return 0L
        return lastSuccess + normalized.effectiveUpdateIntervalMs()
    }

    fun isEmpty(): Boolean {
        return accessExpires == null && clientPortalUrl.isNullOrBlank() &&
                name.isNullOrBlank() &&
                update.isNullOrBlank() &&
                refresh.isNullOrBlank() &&
                color.isNullOrBlank() &&
                icon.isNullOrBlank() &&
                used.isNullOrBlank() &&
                available.isNullOrBlank() &&
                updateIntervalMs == null &&
                manualUpdateIntervalMs == null &&
                !allowInsecureRequests &&
                updateIntervalHours == null &&
                lastRefreshAttemptAtEpochMs == null &&
                lastRefreshAtEpochMs == null &&
                consecutiveRefreshFailures == 0
    }

    companion object {
        const val DEFAULT_UPDATE_INTERVAL_HOURS = 24
        const val MIN_UPDATE_INTERVAL_HOURS = 1
        const val MAX_UPDATE_INTERVAL_HOURS = 720
        const val MIN_UPDATE_INTERVAL_MS = 5L * 60L * 1_000L
        const val DEFAULT_UPDATE_INTERVAL_MS = DEFAULT_UPDATE_INTERVAL_HOURS * 60L * 60L * 1_000L
        const val MAX_UPDATE_INTERVAL_MS = MAX_UPDATE_INTERVAL_HOURS * 60L * 60L * 1_000L
        const val HOUR_MS = 60L * 60L * 1_000L
        private const val RETRY_BASE_MS = 5L * 60L * 1_000L
        private const val RETRY_MAX_MS = 6L * HOUR_MS
        private const val MAX_FAILURE_COUNT = 16

        fun retryDelayMs(failureCount: Int): Long {
            val shift = (failureCount - 1).coerceIn(0, 6)
            return (RETRY_BASE_MS * (1L shl shift)).coerceAtMost(RETRY_MAX_MS)
        }
    }
}

fun parseSubscriptionRefreshIntervalMs(
    value: String,
    clampToSupportedRange: Boolean = false
): Long? {
    val match = Regex("^(\\d+)\\s*([smhd])$")
        .matchEntire(value.trim().lowercase())
        ?: return null
    val amount = match.groupValues[1].toLongOrNull() ?: return null
    val unitMs = when (match.groupValues[2]) {
        "s" -> 1_000L
        "m" -> 60L * 1_000L
        "h" -> SubscriptionMetadata.HOUR_MS
        "d" -> 24L * SubscriptionMetadata.HOUR_MS
        else -> return null
    }
    val intervalMs = if (amount > Long.MAX_VALUE / unitMs) {
        Long.MAX_VALUE
    } else {
        amount * unitMs
    }
    return if (clampToSupportedRange) {
        intervalMs.coerceIn(
            SubscriptionMetadata.MIN_UPDATE_INTERVAL_MS,
            SubscriptionMetadata.MAX_UPDATE_INTERVAL_MS
        )
    } else {
        intervalMs.takeIf {
            it in SubscriptionMetadata.MIN_UPDATE_INTERVAL_MS..
                SubscriptionMetadata.MAX_UPDATE_INTERVAL_MS
        }
    }
}

fun formatSubscriptionRefreshInterval(intervalMs: Long): String {
    val minuteMs = 60L * 1_000L
    val dayMs = 24L * SubscriptionMetadata.HOUR_MS
    return when {
        intervalMs % dayMs == 0L -> "${intervalMs / dayMs}d"
        intervalMs % SubscriptionMetadata.HOUR_MS == 0L -> {
            "${intervalMs / SubscriptionMetadata.HOUR_MS}h"
        }
        intervalMs % minuteMs == 0L -> "${intervalMs / minuteMs}m"
        else -> "${intervalMs / 1_000L}s"
    }
}

@Serializable
data class LocationMetadata(
    val name: String? = null,
    val color: String? = null,
    val icon: String? = null,
    val used: String? = null,
    val available: String? = null,
    val ip: String? = null,
    val comment: String? = null,
    val mimo: String? = null,
    val subscription: SubscriptionMetadata? = null,
    @SerialName("subscription_profile_id")
    val subscriptionProfileId: String? = null,
    @SerialName("local_subscription_group")
    val localSubscriptionGroup: String? = null
) {
    fun normalized(): LocationMetadata {
        val normalizedSubscription = subscription
            ?.normalized()
            ?.takeUnless { it.isEmpty() }
        return copy(
            name = name.cleanMetadataValue(),
            color = color.cleanMetadataValue(),
            icon = icon.cleanMetadataValue(),
            used = used.cleanMetadataValue(),
            available = available.cleanMetadataValue(),
            ip = ip.cleanMetadataValue(),
            comment = comment.cleanMetadataValue(),
            mimo = mimo.cleanMetadataValue(),
            subscription = normalizedSubscription,
            subscriptionProfileId = subscriptionProfileId.cleanMetadataValue()?.takeIf { it.length <= 128 },
            localSubscriptionGroup = localSubscriptionGroup.cleanMetadataValue()
        )
    }

    fun isEmpty(): Boolean {
        return name.isNullOrBlank() &&
                color.isNullOrBlank() &&
                icon.isNullOrBlank() &&
                used.isNullOrBlank() &&
                available.isNullOrBlank() &&
                ip.isNullOrBlank() &&
                comment.isNullOrBlank() &&
                mimo.isNullOrBlank() &&
                subscriptionProfileId.isNullOrBlank() &&
                localSubscriptionGroup.isNullOrBlank() &&
                (subscription == null || subscription.isEmpty())
    }
}

@Serializable
data class VpnProfileConfig(
    val type: String = "olcrtc",
    val name: String? = null,
    val uri: String? = null,
    @SerialName("raw_config")
    val rawConfig: String? = null,
    @SerialName("local_socks_host")
    val localSocksHost: String? = null,
    @SerialName("local_socks_port")
    val localSocksPort: Int? = null,
    @SerialName("entry_failover")
    val entryFailover: VpnEntryFailoverConfig? = null,
    @SerialName("routing_policy")
    val routingPolicy: ClientRoutingPolicy? = null
) {
    val normalizedType: String
        get() = normalizeType(type)

    fun normalized(): VpnProfileConfig {
        return copy(
            type = normalizedType,
            name = name.cleanMetadataValue(),
            uri = uri.cleanMetadataValue(),
            rawConfig = rawConfig.cleanMetadataValue(),
            localSocksHost = localSocksHost.cleanMetadataValue(),
            localSocksPort = localSocksPort?.takeIf { it in MIN_PORT..MAX_PORT },
            entryFailover = entryFailover?.normalizedOrNull(),
            routingPolicy = routingPolicy?.normalizedOrNull()
        )
    }

    fun displayName(fallback: String = ""): String {
        return name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallback.trim().takeIf { it.isNotEmpty() }
            ?: typeLabel()
    }

    fun typeLabel(): String {
        return when (normalizedType) {
            TYPE_OLCRTC -> "olcRTC"
            TYPE_VLESS -> "VLESS"
            TYPE_VMESS -> "VMess"
            TYPE_HYSTERIA2 -> "Hysteria2"
            TYPE_AMNEZIA_WG -> "AmneziaWG"
            TYPE_AMNEZIA_VPN -> "AmneziaVPN"
            TYPE_OPENFLUX -> "OpenFlux"
            else -> "VPN"
        }
    }

    fun isOlcRtc(): Boolean = normalizedType == TYPE_OLCRTC

    fun isOpenFlux(): Boolean = normalizedType == TYPE_OPENFLUX

    fun isXray(): Boolean = normalizedType in setOf(TYPE_VLESS, TYPE_VMESS, TYPE_HYSTERIA2)

    fun isCompleteFor(location: LocationConfig? = null): Boolean {
        val normalized = normalized()
        return when (normalized.normalizedType) {
            TYPE_OLCRTC -> location?.normalized()?.isComplete() == true
            TYPE_VLESS -> normalized.localSocksPort != null ||
                normalized.rawConfig?.startsWith("vless://", ignoreCase = true) == true ||
                normalized.uri?.startsWith("vless://", ignoreCase = true) == true
            TYPE_VMESS, TYPE_HYSTERIA2 -> XrayProfileConfig.parse(normalized) != null
            TYPE_AMNEZIA_WG -> !normalized.rawConfig.isNullOrBlank() ||
                normalized.uri?.startsWith("awg://", ignoreCase = true) == true
            TYPE_AMNEZIA_VPN -> !normalized.rawConfig.isNullOrBlank() ||
                normalized.uri?.startsWith("vpn://", ignoreCase = true) == true
            TYPE_OPENFLUX -> OpenFluxProfileConfig.parse(
                normalized.rawConfig?.takeIf { it.isNotBlank() } ?: normalized.uri
            )?.isValid() == true
            else -> !normalized.rawConfig.isNullOrBlank() || !normalized.uri.isNullOrBlank()
        }
    }

    fun withFallbackName(fallback: String): VpnProfileConfig {
        return if (!name.isNullOrBlank()) this else copy(name = fallback.cleanMetadataValue())
    }

    companion object {
        const val TYPE_OLCRTC = "olcrtc"
        const val TYPE_VLESS = "vless"
        const val TYPE_VMESS = "vmess"
        const val TYPE_HYSTERIA2 = "hysteria2"
        const val TYPE_AMNEZIA_WG = "amnezia_wg"
        const val TYPE_AMNEZIA_VPN = "amnezia_vpn"
        const val TYPE_OPENFLUX = "openflux"
        private const val MIN_PORT = 1
        private const val MAX_PORT = 65535

        fun normalizeType(value: String): String {
            return when (value.trim().lowercase()) {
                TYPE_OLCRTC, "olc", "olcbox", "rtc" -> TYPE_OLCRTC
                TYPE_VLESS, "happ", "happ_plus", "happ+" -> TYPE_VLESS
                TYPE_VMESS -> TYPE_VMESS
                TYPE_HYSTERIA2, "hy2" -> TYPE_HYSTERIA2
                TYPE_AMNEZIA_WG, "amneziawg", "amnezia-wg", "awg", "wireguard" -> TYPE_AMNEZIA_WG
                TYPE_AMNEZIA_VPN, "amnezia", "amneziavpn", "amnezia-vpn" -> TYPE_AMNEZIA_VPN
                TYPE_OPENFLUX -> TYPE_OPENFLUX
                else -> value.trim().lowercase().ifBlank { TYPE_OLCRTC }
            }
        }

        fun olcRtc(name: String = ""): VpnProfileConfig {
            return VpnProfileConfig(
                type = TYPE_OLCRTC,
                name = name.cleanMetadataValue()
            )
        }
    }
}

@Serializable
data class LocationEntry(
    @SerialName("storage_id")
    val storageId: String,
    val name: String = "",
    @SerialName("subscription_url")
    val subscriptionUrl: String? = null,
    val endpoint: LocationEndpointConfig? = null,
    @SerialName("auth_provider")
    val authProvider: String? = null,
    @SerialName("carrier")
    val legacyCarrier: String? = null,
    val transport: LocationTransportConfig? = null,
    @SerialName("vpn_profile")
    val vpnProfile: VpnProfileConfig? = null,
    val metadata: LocationMetadata? = null,
    @SerialName("subscriptionUrl")
    val legacySubscriptionUrl: String? = null,
    @SerialName("id")
    val legacyId: String? = null,
    @SerialName("room_id")
    val legacyRoomId: String? = null,
    @SerialName("server")
    val legacyServer: String? = null,
    @SerialName("client_id")
    val legacyClientId: String? = null,
    @SerialName("clientId")
    val legacyClientIdCamel: String? = null,
    @SerialName("key")
    val legacyKey: String? = null,
    @SerialName("password")
    val legacyPassword: String? = null,
    @SerialName("bypass_provider")
    val legacyBypassProvider: String? = null,
    @SerialName("bypassProvider")
    val legacyBypassProviderCamel: String? = null,
    @SerialName("provider")
    val legacyProvider: String? = null,
    @SerialName("vp8_fps")
    val legacyVp8Fps: Int? = null,
    @SerialName("vp8Fps")
    val legacyVp8FpsCamel: Int? = null,
    @SerialName("vp8_batch")
    val legacyVp8Batch: Int? = null,
    @SerialName("vp8Batch")
    val legacyVp8BatchCamel: Int? = null,
    @SerialName("dns_server")
    val dnsServer: String? = null,
    @SerialName("dnsServer")
    val legacyDnsServerCamel: String? = null
) {
    val location: LocationConfig
        get() {
            val provider = firstNotBlank(
                authProvider,
                legacyCarrier,
                legacyBypassProvider,
                legacyBypassProviderCamel,
                legacyProvider
            )
            val transportConfig = transport ?: LocationTransportConfig(
                type = LocationConfig.defaultTransportForProvider(provider)
            )
            val vp8Options = transportConfig.vp8
            return LocationConfig(
                name = name,
                id = firstNotBlank(endpoint?.roomId, legacyId, legacyRoomId, legacyServer),
                key = firstNotBlank(endpoint?.key, legacyKey, legacyPassword),
                bypassProvider = provider,
                transport = transportConfig.type,
                vp8Fps = vp8Options?.fps
                    ?: legacyVp8Fps
                    ?: legacyVp8FpsCamel
                    ?: LocationConfig.DEFAULT_VP8_FPS,
                vp8Batch = vp8Options?.batch
                    ?: legacyVp8Batch
                    ?: legacyVp8BatchCamel
                    ?: LocationConfig.DEFAULT_VP8_BATCH,
                dnsServer = firstNotBlank(dnsServer, legacyDnsServerCamel)
            ).normalized()
        }

    val bypassProvider: String
        get() = location.bypassProvider

    val profile: VpnProfileConfig
        get() = vpnProfile?.normalized() ?: VpnProfileConfig.olcRtc(location.displayName())

    fun displayName(): String = profile.displayName(location.displayName())

    fun isComplete(): Boolean = profile.isCompleteFor(location)

    fun normalized(): LocationEntry {
        val profileConfig = vpnProfile?.normalized()
        if (profileConfig != null && !profileConfig.isOlcRtc()) {
            val normalizedName = profileConfig.displayName(name)
            return LocationEntry(
                storageId = storageId.trim(),
                name = normalizedName,
                subscriptionUrl = firstNotBlank(subscriptionUrl, legacySubscriptionUrl).ifBlank { null },
                vpnProfile = profileConfig.withFallbackName(normalizedName),
                metadata = metadata
                    ?.normalized()
                    ?.takeUnless { it.isEmpty() }
            )
        }

        val config = location
        return LocationEntry(
            storageId = storageId.trim(),
            name = config.name,
            subscriptionUrl = firstNotBlank(subscriptionUrl, legacySubscriptionUrl).ifBlank { null },
            endpoint = LocationEndpointConfig(
                roomId = config.id,
                key = config.key
            ),
            authProvider = config.bypassProvider,
            transport = LocationTransportConfig.from(config),
            dnsServer = config.dnsServer.takeIf { it.isNotBlank() },
            vpnProfile = profileConfig?.takeIf { !it.isOlcRtc() || it.routingPolicy != null },
            metadata = metadata
                ?.normalized()
                ?.takeUnless { it.isEmpty() }
        )
    }

    companion object {
        fun from(
            storageId: String,
            location: LocationConfig,
            subscriptionUrl: String? = null,
            metadata: LocationMetadata? = null
        ): LocationEntry {
            val config = location.normalized()
            return LocationEntry(
                storageId = storageId,
                name = config.name,
                subscriptionUrl = subscriptionUrl,
                endpoint = LocationEndpointConfig(
                    roomId = config.id,
                    key = config.key
                ),
                authProvider = config.bypassProvider,
                transport = LocationTransportConfig.from(config),
                dnsServer = config.dnsServer.takeIf { it.isNotBlank() },
                metadata = metadata
            ).normalized()
        }

        fun fromProfile(
            storageId: String,
            profile: VpnProfileConfig,
            subscriptionUrl: String? = null,
            metadata: LocationMetadata? = null
        ): LocationEntry {
            val normalized = profile.normalized()
            val displayName = normalized.displayName(storageId)
            return LocationEntry(
                storageId = storageId,
                name = displayName,
                subscriptionUrl = subscriptionUrl,
                vpnProfile = normalized.withFallbackName(displayName),
                metadata = metadata
            ).normalized()
        }

        private fun firstNotBlank(vararg values: String?): String {
            return values.firstOrNull { !it.isNullOrBlank() } ?: ""
        }
    }
}

private fun String?.cleanMetadataValue(): String? {
    return this?.trim()?.takeIf { it.isNotEmpty() }
}

@Serializable
data class LocationBundleV4(
    val version: Int = 5,
    @SerialName("active_location_id")
    val activeLocationId: String? = null,
    val locations: List<LocationEntry> = emptyList()
) {
    fun normalized(): LocationBundleV4 {
        val normalizedLocations = locations
            .map { it.normalized() }
            .filter { it.storageId.isNotBlank() && it.isComplete() }
            .distinctBy { it.storageId }

        val active = activeLocationId
            ?.takeIf { id -> normalizedLocations.any { it.storageId == id } }
            ?: normalizedLocations.firstOrNull()?.storageId

        return copy(
            version = CURRENT_VERSION,
            activeLocationId = active,
            locations = normalizedLocations
        )
    }

    companion object {
        const val CURRENT_VERSION = 5
    }
}
