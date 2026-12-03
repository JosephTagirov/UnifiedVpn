package org.olcbox.app.data.datasource

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.olcbox.app.CurrentAppInfo
import org.olcbox.app.data.identity.DeviceIdentityProvider
import org.olcbox.app.data.model.LocationBundleV4
import org.olcbox.app.data.model.LocationConfig
import org.olcbox.app.data.model.LocationEntry
import org.olcbox.app.data.model.OpenFluxProfileConfig
import org.olcbox.app.data.model.SubscriptionMetadata
import org.olcbox.app.data.model.VpnProfileConfig
import org.olcbox.app.data.model.isTransportSupportedOnCurrentPlatform
import org.olcbox.app.data.repository.SubscriptionFetchProxy
import org.olcbox.app.data.share.ConfigShareService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocationsRepositoryImplTest {

    @Test
    fun localProfileGroupSurvivesSubscriptionRefreshAndCanBeCleared() = runTest {
        val url = "https://example.test/phone"
        val localProfile = VpnProfileConfig(type = "vless", uri = "vless://test@local.example.test:443")
        val group = "Phone|$url"
        val repository = LocationsRepositoryImpl(
            FakeLocationsDataSource(),
            HttpClient(MockEngine { respond("vless://test@provider.example.test:443#Managed") }),
            deviceIdentityProvider = StaticIdentityProvider("test-hwid")
        )
        assertTrue(repository.importText(url))
        repository.saveProfile("local", localProfile, group)

        assertEquals(1, repository.refreshSubscription(url))
        val local = repository.getBundle().locations.single { it.storageId == "local" }
        assertEquals(group, local.metadata?.localSubscriptionGroup)
        assertNull(local.subscriptionUrl)
        assertEquals(localProfile.uri, local.profile.uri)
        assertEquals("local", repository.getActiveLocationId())

        repository.saveProfile("local", localProfile)
        assertEquals(group, repository.getBundle().locations.single { it.storageId == "local" }
            .metadata?.localSubscriptionGroup)
        repository.saveProfile("local", localProfile, localGroup = "")
        assertNull(repository.getBundle().locations.single { it.storageId == "local" }
            .metadata?.localSubscriptionGroup)
    }

    @Test
    fun rejectsUnsafeSubscriptionUrlsBeforeAnyRequest() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine { requests++; respond("vless://user@example.test:443") })
        val source = FakeLocationsDataSource()
        val repository = LocationsRepositoryImpl(source, client, deviceIdentityProvider = StaticIdentityProvider("test-hwid"))
        for (url in listOf("https://user:pass@example.test/sub", "https://example.test/sub#private", "https://example.test:0/sub", "file:///private", "javascript:alert(1)")) {
            assertFalse(repository.importText(url))
        }
        assertEquals(0, requests)
        assertNull(source.stored)
    }

    @Test
    fun subscriptionTlsFailureDoesNotDowngradeSecurityOrReplaceProfiles() = runTest {
        val original = LocationBundleV4(activeLocationId = "old", locations = listOf(LocationEntry.fromProfile("old", VpnProfileConfig(type="vless", uri="vless://user@example.test:443"))))
        val source = FakeLocationsDataSource(original)
        val client = HttpClient(MockEngine { throw IllegalStateException("TLS certificate validation failed") })
        val repository = LocationsRepositoryImpl(source, client, deviceIdentityProvider = StaticIdentityProvider("test-hwid"), subscriptionHttpClientFactory = { _, _ -> error("Unexpected insecure client fallback") })
        val failure = repository.importTextDetailed("https://ru-kvn.example.test/sub") as org.olcbox.app.data.repository.LocationImportResult.Failure
        assertEquals(org.olcbox.app.data.repository.LocationImportFailureKind.Tls, failure.kind)
        assertEquals(original, source.stored)
    }

    @Test
    fun savedSubscriptionRetriesThroughTheSameSocksWithDeviceIdentityWhenDirectAccessIsBlocked() = runTest {
        val url = "https://example.test/sub"
        val source = FakeLocationsDataSource()
        val proxy = SubscriptionFetchProxy("127.0.0.1", 1080, "test-user", "test-password")
        var directRequests = 0
        val replies = mutableListOf("host unreachable", "timed out")
        val proxiedIdentities = mutableListOf<String?>()
        val repository = LocationsRepositoryImpl(
            source,
            HttpClient(MockEngine {
                directRequests++
                check(directRequests == 1) { "The network allowlist blocks the subscription host" }
                respond("vless://user@example.test:443#Saved")
            }),
            deviceIdentityProvider = StaticIdentityProvider("test-hwid"),
            subscriptionHttpClientFactory = { selectedProxy, insecure ->
                assertEquals(proxy, selectedProxy)
                assertFalse(insecure)
                HttpClient(MockEngine { request ->
                    assertEquals(url, request.url.toString())
                    proxiedIdentities += request.headers["x-hwid"]
                    if (replies.isNotEmpty()) error(replies.removeAt(0))
                    respond("vless://user@example.test:443#Updated")
                })
            }
        )
        assertTrue(repository.importText(url))
        val activeId = assertNotNull(source.stored).activeLocationId

        assertEquals(1, repository.refreshSubscription(url, proxy))
        assertEquals(1, directRequests)
        assertEquals(listOf<String?>("test-hwid", "test-hwid", "test-hwid"), proxiedIdentities)
        assertEquals(activeId, assertNotNull(source.stored).activeLocationId)
        assertEquals("Updated", assertNotNull(source.stored).locations.single().displayName())
    }

    @Test
    fun exhaustedSocksRefreshKeepsSavedProfilesAndDoesNotTryWithoutTheTunnel() = runTest {
        val url = "https://example.test/sub"
        val source = FakeLocationsDataSource()
        val proxy = SubscriptionFetchProxy("127.0.0.1", 1080)
        var directRequests = 0
        var proxiedRequests = 0
        val repository = LocationsRepositoryImpl(
            source,
            HttpClient(MockEngine {
                directRequests++
                respond("vless://user@example.test:443#Saved")
            }),
            deviceIdentityProvider = StaticIdentityProvider("test-hwid"),
            subscriptionHttpClientFactory = { selectedProxy, _ ->
                assertEquals(proxy, selectedProxy)
                HttpClient(MockEngine {
                    proxiedRequests++
                    error("SOCKS: host unreachable")
                })
            }
        )
        assertTrue(repository.importText(url))
        val original = assertNotNull(source.stored)

        assertEquals(0, repository.refreshSubscriptions(proxy))
        assertEquals(1, directRequests)
        assertEquals(3, proxiedRequests)
        val saved = assertNotNull(source.stored)
        assertEquals(original.activeLocationId, saved.activeLocationId)
        assertEquals(original.locations.single().profile, saved.locations.single().profile)
        assertEquals(url, saved.locations.single().subscriptionUrl)
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    @Test
    fun importsSingletonBase64AwgAndJazzSelectionsWithoutDroppingExistingProfile() = runTest {
        val awg = LocationEntry.fromProfile("awg", VpnProfileConfig(type = "amnezia_wg", name = "AWG", rawConfig = "[Interface]\nPrivateKey = test\n[Peer]\nEndpoint = example.test:18443"))
        val jazz = LocationEntry.from("jazz", LocationConfig("Jazz", "test-room", "a".repeat(64), LocationConfig.PROVIDER_JAZZ))
        for (entry in listOf(awg, jazz)) {
            val source = FakeLocationsDataSource()
            val repository = LocationsRepositoryImpl(source)
            assertTrue(repository.importText("vless://manual@example.invalid:443#Manual"))
            val active = source.stored?.activeLocationId
            val envelope = """{"format":"unifiedvpn-selection-v2","profiles":[${kotlinx.serialization.json.Json.encodeToString(LocationEntry.serializer(), entry)}]}"""
            val encoded = kotlin.io.encoding.Base64.encode(envelope.encodeToByteArray())
            assertTrue(repository.importText(encoded))
            val bundle = assertNotNull(source.stored)
            assertEquals(active, bundle.activeLocationId)
            assertEquals(listOf("Manual", entry.displayName()), bundle.locations.map { it.displayName() })
            assertEquals(entry.profile.normalizedType, bundle.locations.last().profile.normalizedType)
        }
    }

    @Test
    fun selectedSetAcceptsSixteenButRejectsSeventeenWithoutMutation() = runTest {
        fun envelope(count: Int): String = """{"format":"unifiedvpn-selection-v2","profiles":[${(1..count).joinToString(",") { i ->
            kotlinx.serialization.json.Json.encodeToString(LocationEntry.serializer(), LocationEntry.fromProfile("test-$i", VpnProfileConfig(type="vless",name="Test $i",uri="vless://user-$i@example.invalid:443")))
        }}]}"""
        val source = FakeLocationsDataSource()
        val repository = LocationsRepositoryImpl(source)
        assertTrue(repository.importText(envelope(16)))
        assertEquals(16, source.stored?.locations?.size)
        val original = source.stored
        assertFalse(repository.importText(envelope(17)))
        assertEquals(original, source.stored)
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    @Test
    fun mixedNativeSubscriptionRefreshPreservesTypesOriginalUrlAndStorageIds() = runTest {
        val url = "https://ru-kvn.example.test/manage/sub/device?format=all"
        val vmess = "vmess://" + kotlin.io.encoding.Base64.encode("""{"ps":"VMess","add":"example.test","port":"443","id":"11111111-1111-4111-8111-111111111111","net":"ws","tls":"tls"}""".encodeToByteArray())
        val body = "vless://manual@example.test:443#VLESS\n$vmess\nhy2://private-auth@example.test:54443/?sni=tls.example.test#Hysteria2"
        val source = FakeLocationsDataSource()
        val repository = LocationsRepositoryImpl(source, HttpClient(MockEngine { respond(body) }), deviceIdentityProvider = StaticIdentityProvider("hwid-test"))
        assertTrue(repository.importText(url))
        val first = assertNotNull(source.stored)
        assertEquals(listOf("vless", "vmess", "hysteria2"), first.locations.map { it.profile.normalizedType })
        assertTrue(first.locations.all { it.isComplete() && it.subscriptionUrl == url })
        assertEquals(1, repository.refreshSubscription(url))
        val updated = assertNotNull(source.stored)
        assertEquals(first.locations.map { it.storageId }, updated.locations.map { it.storageId })
        assertEquals(first.activeLocationId, updated.activeLocationId)
        assertTrue(updated.locations.all { it.subscriptionUrl == url })
    }

    @Test
    fun activeSelectionCompareAndSetReturnsRevisionForSafeRollback() = runTest {
        val repository = selectionRepository()
        val initialRevision = repository.changes.value
        val selectedRevision = assertNotNull(repository.compareAndSetActiveLocationId(initialRevision, "b"))
        assertEquals(initialRevision + 1, selectedRevision)
        assertEquals("b", repository.getActiveLocationId())

        val restoredRevision = assertNotNull(repository.compareAndSetActiveLocationId(selectedRevision, "a"))
        assertEquals(selectedRevision + 1, restoredRevision)
        assertEquals("a", repository.getActiveLocationId())
    }

    @Test
    fun activeSelectionCompareAndSetRejectsStaleRevision() = runTest {
        val repository = selectionRepository()
        val observedRevision = repository.changes.value
        repository.setActiveLocationId("c")

        assertNull(repository.compareAndSetActiveLocationId(observedRevision, "b"))
        assertEquals("c", repository.getActiveLocationId())
    }

    @Test
    fun activeSelectionRollbackDoesNotOverwriteNewUserSelection() = runTest {
        val repository = selectionRepository()
        val selectedRevision = assertNotNull(repository.compareAndSetActiveLocationId(repository.changes.value, "b"))
        repository.setActiveLocationId("c")

        assertNull(repository.compareAndSetActiveLocationId(selectedRevision, "a"))
        assertEquals("c", repository.getActiveLocationId())
    }

    @Test
    fun activeSelectionRollbackRejectsAbaAndRepeatedSelection() = runTest {
        val repository = selectionRepository()
        val selectedRevision = assertNotNull(repository.compareAndSetActiveLocationId(repository.changes.value, "b"))
        repository.setActiveLocationId("c")
        repository.setActiveLocationId("b")
        assertNull(repository.compareAndSetActiveLocationId(selectedRevision, "a"))

        val repeatedRevision = repository.changes.value
        repository.setActiveLocationId("b")
        assertNull(repository.compareAndSetActiveLocationId(repeatedRevision, "a"))
        assertEquals("b", repository.getActiveLocationId())
    }

    @Test
    fun activeSelectionCompareAndSetRejectsDeletedFallbackWithoutMutation() = runTest {
        val repository = selectionRepository()
        val selectedRevision = assertNotNull(repository.compareAndSetActiveLocationId(repository.changes.value, "b"))
        repository.deleteLocation("a")
        val currentRevision = repository.changes.value

        assertNull(repository.compareAndSetActiveLocationId(selectedRevision, "a"))
        assertNull(repository.compareAndSetActiveLocationId(currentRevision, "a"))
        assertEquals(currentRevision, repository.changes.value)
        assertEquals("b", repository.getActiveLocationId())
    }

    @Test
    fun competingSelectionsWithOneRevisionHaveOnlyOneWinner() = runTest {
        val repository = selectionRepository()
        val revision = repository.changes.value
        val attempts = listOf("b", "c").map { target ->
            async { repository.compareAndSetActiveLocationId(revision, target) }
        }.awaitAll()

        assertEquals(1, attempts.count { it != null })
        assertEquals(revision + 1, repository.changes.value)
        assertTrue(repository.getActiveLocationId() in listOf("b", "c"))
    }

    private fun selectionRepository() = LocationsRepositoryImpl(
        FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "a",
                locations = listOf("a", "b", "c").map { id ->
                    LocationEntry.fromProfile(
                        id,
                        VpnProfileConfig(type = VpnProfileConfig.TYPE_VLESS, name = id, uri = "vless://test@example.invalid:443")
                    )
                }
            )
        )
    )

    @Test
    fun importsEncryptedOpenFluxUriWithItsDisplayName() = runTest {
        val source = FakeLocationsDataSource()
        val config = openFluxConfig()

        assertTrue(LocationsRepositoryImpl(source).importText(config.toUri() + "#Yandex%20Docs"))

        val entry = assertNotNull(source.stored).locations.single()
        assertEquals(VpnProfileConfig.TYPE_OPENFLUX, entry.profile.normalizedType)
        assertEquals("Yandex Docs", entry.displayName())
        assertEquals(config, OpenFluxProfileConfig.parse(entry.profile.rawConfig))
        assertEquals(config.toUri(), entry.profile.uri)
        assertTrue(entry.isComplete())
    }

    @Test
    fun importsStandaloneOpenFluxProfileJson() = runTest {
        val source = FakeLocationsDataSource()
        val config = openFluxConfig()

        assertTrue(LocationsRepositoryImpl(source).importText(config.toJson()))

        val entry = assertNotNull(source.stored).locations.single()
        assertTrue(entry.profile.isOpenFlux())
        assertEquals(config, OpenFluxProfileConfig.parse(entry.profile.rawConfig))
        assertEquals("OpenFlux", entry.displayName())
    }

    @Test
    fun rejectsOpenFluxProfilesWithoutValidEncryptionOrDocumentUrls() = runTest {
        val invalid = listOf(
            openFluxConfig().copy(encryptionKey = ""),
            openFluxConfig().copy(encryptionKey = "a".repeat(63)),
            openFluxConfig().copy(encryptionKey = "z".repeat(64)),
            openFluxConfig().copy(documentUrl = "http://docs.yandex.ru/docs/view?url=document"),
            openFluxConfig().copy(documentUrl = "https://example.invalid/document"),
            openFluxConfig().copy(transport = "max")
        )
        invalid.forEach { config ->
            val source = FakeLocationsDataSource()
            assertFalse(LocationsRepositoryImpl(source).importText(config.toJson()))
            assertTrue(source.stored?.locations.isNullOrEmpty())
        }
        assertFalse(LocationsRepositoryImpl(FakeLocationsDataSource()).importText("openflux://not-json"))
    }

    @Test
    fun bundleRoundTripPreservesOpenFluxAndOtherExternalProfiles() = runTest {
        val entries = listOf(
            LocationEntry.fromProfile(
                storageId = "openflux-volga-test",
                profile = VpnProfileConfig(
                    type = VpnProfileConfig.TYPE_OPENFLUX,
                    name = "Yandex Volga",
                    rawConfig = openFluxConfig().copy(transport = "vyandex").toJson()
                )
            ),
            LocationEntry.fromProfile(
                storageId = "openflux-test",
                profile = VpnProfileConfig(
                    type = VpnProfileConfig.TYPE_OPENFLUX,
                    name = "Yandex Docs",
                    rawConfig = openFluxConfig().toJson()
                )
            ),
            LocationEntry.fromProfile(
                storageId = "vless-test",
                profile = VpnProfileConfig(
                    type = VpnProfileConfig.TYPE_VLESS,
                    name = "VLESS",
                    uri = "vless://test@example.invalid:443"
                )
            )
        )
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(activeLocationId = "openflux-test", locations = entries)
        )
        val exported = LocationsRepositoryImpl(source).exportBundle()
        val restored = FakeLocationsDataSource()

        assertTrue(LocationsRepositoryImpl(restored).importText(exported))

        val bundle = assertNotNull(restored.stored)
        assertEquals("openflux-test", bundle.activeLocationId)
        assertEquals(entries, bundle.locations)
    }

    @Test
    fun importsStandaloneVolgaProfileJsonWithoutSelectingAnotherTransport() = runTest {
        val source = FakeLocationsDataSource()
        val config = openFluxConfig().copy(transport = "vyandex")

        assertTrue(LocationsRepositoryImpl(source).importText(config.toJson()))

        val entry = assertNotNull(source.stored).locations.single()
        assertTrue(entry.isComplete())
        assertEquals(config, OpenFluxProfileConfig.parse(entry.profile.rawConfig))
    }

    @Test
    fun importsMultipleOpenFluxLinksWithoutReplacingExistingProfiles() = runTest {
        val source = FakeLocationsDataSource()
        val repository = LocationsRepositoryImpl(source)
        assertTrue(repository.importText("vless://test@example.invalid:443#Existing"))
        assertTrue(
            repository.importText(
                openFluxConfig().toUri() + "#First\n" +
                    openFluxConfig().copy(encryptionKey = "cd".repeat(32)).toUri() + "#Second"
            )
        )

        val profiles = assertNotNull(source.stored).locations.map { it.profile }
        assertEquals(listOf("Existing", "First", "Second"), profiles.map { it.name })
        assertEquals(2, profiles.count { it.isOpenFlux() })
    }

    private fun openFluxConfig() = OpenFluxProfileConfig(
        documentUrl = "https://docs.yandex.ru/docs/view?url=ya-disk-public%3A%2F%2Ftest-document",
        encryptionKey = "ab".repeat(32)
    )

    @Test
    fun importsMixedVlessVkCallsAndOpenFluxWithoutDroppingCompanions() = runTest {
        val source = FakeLocationsDataSource()
        val links = "vless://test@example.invalid:443#VLESS\n" +
            "olcrtc://vkcalls?vp8channel@room-mixed#${"a".repeat(64)}${'$'}VK Calls\n" +
            openFluxConfig().toUri() + "#OpenFlux"
        assertTrue(LocationsRepositoryImpl(source).importText(links))
        val entries = assertNotNull(source.stored).locations
        assertEquals(listOf("vless", "olcrtc", "openflux"), entries.map { it.profile.normalizedType })
        assertEquals(LocationConfig.PROVIDER_VK_CALLS, entries[1].location.bypassProvider)
        assertTrue(entries.all { it.isComplete() })
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    @Test
    fun refreshesBase64MixedSubscriptionWithOneGroupAndPreservesOtherProfiles() = runTest {
        val url = "https://example.test/unified/device"
        val existing = LocationEntry.fromProfile("manual", VpnProfileConfig(
            type = "vless", name = "Manual", uri = "vless://manual@example.invalid:443"))
        val old = LocationEntry.fromProfile("old-openflux", VpnProfileConfig(
            type = "openflux", rawConfig = openFluxConfig().toJson()), subscriptionUrl = url)
        val source = FakeLocationsDataSource(LocationBundleV4(activeLocationId = "manual", locations = listOf(existing, old)))
        val links = "vless://test@example.invalid:443#VLESS\n" +
            "olcrtc://vkcalls?vp8channel@room-mixed#${"a".repeat(64)}${'$'}VK Calls\n" +
            openFluxConfig().toUri() + "#OpenFlux"
        val encoded = kotlin.io.encoding.Base64.Default.encode(links.encodeToByteArray())
        val repository = LocationsRepositoryImpl(source, HttpClient(MockEngine { respond(encoded) }),
            deviceIdentityProvider = StaticIdentityProvider("hwid-test"))
        assertEquals(1, repository.refreshSubscription(url))
        val bundle = assertNotNull(source.stored)
        assertEquals(existing, bundle.locations.first())
        assertEquals("manual", bundle.activeLocationId)
        val updated = bundle.locations.filter { it.subscriptionUrl == url }
        assertEquals(listOf("vless", "olcrtc", "openflux"), updated.map { it.profile.normalizedType })
        assertEquals(1, updated.map { it.metadata?.subscription?.name }.distinct().size)
    }

    @Test
    fun exportsAndImportsBundleV5WithActiveLocation() = runTest {
        val first = LocationEntry.from(
            "amsterdam",
            LocationConfig("Amsterdam", "room-a", "key-a", LocationConfig.PROVIDER_JAZZ)
        )
        val second = LocationEntry.from(
            "berlin",
            LocationConfig("Berlin", "room-b", "key-b", LocationConfig.PROVIDER_TELEMOST)
        )
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "berlin",
                locations = listOf(first, second)
            )
        )
        val exported = LocationsRepositoryImpl(source).exportBundle()
        assertTrue("\"version\": 5" in exported)
        assertTrue("\"endpoint\"" in exported)
        assertTrue("\"auth_provider\"" in exported)
        assertTrue("\"client_id\"" !in exported)
        assertTrue("\"bypass_provider\"" !in exported)
        val importedSource = FakeLocationsDataSource()

        LocationsRepositoryImpl(importedSource).importText(exported)

        val imported = importedSource.stored
        assertNotNull(imported)
        assertEquals(5, imported.version)
        assertEquals("berlin", imported.activeLocationId)
        assertEquals(listOf("amsterdam", "berlin"), imported.locations.map { it.storageId })
        assertEquals(
            LocationConfig.PROVIDER_TELEMOST,
            imported.locations[1].location.bypassProvider
        )
    }

    @Test
    fun migratesLegacyLocationsAndPreservesActiveSelection() = runTest {
        val source = FakeLocationsDataSource(
            legacy = listOf(
                "legacy_a" to """{"name":"A","server":"room-a","password":"key-a","provider":"jazz"}""",
                "legacy_b" to """{"name":"B","server":"room-b","password":"key-b","turn":{"type":"wbstream"}}"""
            ),
            legacyActive = "legacy_b"
        )
        val bundle = LocationsRepositoryImpl(source).getBundle()

        assertEquals("legacy_b", bundle.activeLocationId)
        assertEquals(listOf("legacy_a", "legacy_b"), bundle.locations.map { it.storageId })
        assertEquals(LocationConfig.PROVIDER_WB_STREAM, bundle.locations[1].location.bypassProvider)
        assertEquals(bundle, source.stored)
    }

    @Test
    fun normalizesStoredWbStreamAliasToCanonicalProvider() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "wb",
                locations = listOf(
                    LocationEntry(
                        storageId = "wb",
                        name = "WB",
                        legacyId = "room-wb",
                        legacyKey = "key-wb",
                        legacyBypassProvider = "wbstream"
                    )
                )
            )
        )

        val active = LocationsRepositoryImpl(source).getActiveLocation()

        assertNotNull(active)
        assertEquals(LocationConfig.PROVIDER_WB_STREAM, active.bypassProvider)
        assertEquals(LocationConfig.PROVIDER_WB_STREAM, active.location.bypassProvider)
    }

    @Test
    fun importsWbStreamAliasAsCanonicalProvider() = runTest {
        val source = FakeLocationsDataSource()
        val input = """
            {
              "version": 3,
              "active_location_id": "wb",
              "locations": [
                {
                  "storage_id": "wb",
                  "name": "WB",
                  "id": "room-wb",
                  "key": "key-wb",
                  "bypass_provider": "wbstream"
                }
              ]
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(LocationConfig.PROVIDER_WB_STREAM, imported.locations.first().bypassProvider)
    }

    @Test
    fun importsSingleLegacyLocationWithTurnProvider() = runTest {
        val source = FakeLocationsDataSource()
        val input = """
            {
              "hysteria": {
                "name": "Paris",
                "server": "room-paris",
                "password": "key-paris"
              },
              "turn": {
                "type": "telemost"
              }
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals("imported_paris", imported.activeLocationId)
        assertEquals(1, imported.locations.size)
        assertEquals("room-paris", imported.locations.first().location.id)
        assertEquals(
            LocationConfig.PROVIDER_TELEMOST,
            imported.locations.first().location.bypassProvider
        )
    }

    @Test
    fun importsLegacyOlcRtcUriWithClientIdAndMimoName() = runTest {
        val source = FakeLocationsDataSource()
        val input = "olcrtc://wbstream?seichannel@room-01#${"a".repeat(64)}%android-01${'$'}RU / olc free sub / IPv6"

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        val entry = imported.locations.single()
        val location = entry.location
        assertEquals(LocationConfig.PROVIDER_WB_STREAM, location.bypassProvider)
        val expectedTransport = if (isTransportSupportedOnCurrentPlatform(LocationConfig.TRANSPORT_SEICHANNEL)) {
            LocationConfig.TRANSPORT_SEICHANNEL
        } else {
            LocationConfig.TRANSPORT_VP8CHANNEL
        }
        assertEquals(expectedTransport, location.transport)
        assertEquals("room-01", location.id)
        assertEquals("RU / olc free sub / IPv6", location.name)
        assertEquals("RU / olc free sub / IPv6", entry.metadata?.mimo)
        assertNull(entry.metadata?.subscription)
    }

    @Test
    fun importsJitsiOlcRtcUriWithRoomUrl() = runTest {
        val source = FakeLocationsDataSource()
        val key = "b".repeat(64)
        val input = "olcrtc://jitsi?datachannel@https://meet.cryptopro.ru/myroom#$key${'$'}Jitsi room"

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        val location = imported.locations.single().location
        assertEquals(LocationConfig.PROVIDER_JITSI, location.bypassProvider)
        assertEquals(LocationConfig.TRANSPORT_DATACHANNEL, location.transport)
        assertEquals("https://meet.cryptopro.ru/myroom", location.id)
        assertEquals("Jitsi room", location.name)
    }

    @Test
    fun importsOlcRtcSubscriptionAndAppliesLocalNames() = runTest {
        val source = FakeLocationsDataSource()
        val input = """
            #name: Test subscription
            #update: 1778011200
            #refresh: 10m
            #color: #4A90E2
            #icon: flag-ru
            #used: 10mb/10gb
            #available: 9.99gb

            olcrtc://wbstream?seichannel@room-01#${"a".repeat(64)}%android-01${'$'}RU / default name
            ##name: RU-1
            ##color: #4A90E2
            ##icon: node-ru
            ##used: 500mb/10gb
            ##available: 9.5gb
            ##ip: 203.0.113.10
            ##comment: primary

            olcrtc://jazz?datachannel@room-02#${"b".repeat(64)}%android-02${'$'}DE / backup
            ##name: DE-Backup
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(listOf("RU-1", "DE-Backup"), imported.locations.map { it.location.name })
        assertEquals(
            listOf(LocationConfig.PROVIDER_WB_STREAM, LocationConfig.PROVIDER_JAZZ),
            imported.locations.map { it.location.bypassProvider }
        )
        assertEquals("imported_ru-1", imported.activeLocationId)

        val firstMetadata = imported.locations[0].metadata
        assertNotNull(firstMetadata)
        assertEquals("RU-1", firstMetadata.name)
        assertEquals("#4A90E2", firstMetadata.color)
        assertEquals("node-ru", firstMetadata.icon)
        assertEquals("500mb/10gb", firstMetadata.used)
        assertEquals("9.5gb", firstMetadata.available)
        assertEquals("203.0.113.10", firstMetadata.ip)
        assertEquals("primary", firstMetadata.comment)
        assertEquals("RU / default name", firstMetadata.mimo)

        val subscriptionMetadata = firstMetadata.subscription
        assertNotNull(subscriptionMetadata)
        assertEquals("Test subscription", subscriptionMetadata.name)
        assertEquals("1778011200", subscriptionMetadata.update)
        assertEquals("10m", subscriptionMetadata.refresh)
        assertEquals("#4A90E2", subscriptionMetadata.color)
        assertEquals("flag-ru", subscriptionMetadata.icon)
        assertEquals("10mb/10gb", subscriptionMetadata.used)
        assertEquals("9.99gb", subscriptionMetadata.available)
        assertEquals(subscriptionMetadata, imported.locations[1].metadata?.subscription)
    }

    fun importUpdatesMatchingStorageIdsAndAppendsNewLocations() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "custom_paris",
                locations = listOf(
                    LocationEntry.from(
                        "custom_paris",
                        LocationConfig(
                            name = "Paris",
                            id = "room-old",
                            key = "a".repeat(64),
                            bypassProvider = LocationConfig.PROVIDER_WB_STREAM
                        )
                    ),
                    LocationEntry.from(
                        "custom_berlin",
                        LocationConfig(
                            name = "Berlin",
                            id = "room-berlin",
                            key = "b".repeat(64),
                            bypassProvider = LocationConfig.PROVIDER_TELEMOST
                        )
                    )
                )
            )
        )
        val input = """
            {
              "version": 4,
              "active_location_id": "sub_wb",
              "locations": [
                {
                  "storage_id": "custom_paris",
                  "name": "Paris updated",
                  "endpoint": {
                    "room_id": "room-new",
                    "key": "${"c".repeat(64)}",
                    "client_id": "phone-1"
                  },
                  "carrier": "wbstream",
                  "transport": {
                    "type": "datachannel"
                  }
                },
                {
                  "storage_id": "sub_wb",
                  "name": "WB sub",
                  "subscription_url": "https://example.com/sub.md",
                  "endpoint": {
                    "room_id": "room-sub",
                    "key": "${"d".repeat(64)}",
                    "client_id": "phone-2"
                  },
                  "carrier": "wbstream",
                  "transport": {
                    "type": "vp8channel"
                  }
                }
              ]
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(listOf("custom_paris", "custom_berlin", "sub_wb"), imported.locations.map { it.storageId })
        assertEquals("room-new", imported.locations[0].location.id)
        assertEquals("room-berlin", imported.locations[1].location.id)
        assertEquals("https://example.com/sub.md", imported.locations[2].subscriptionUrl)
        assertEquals("sub_wb", imported.activeLocationId)
    }

    @Test
    fun invalidLocationCannotBecomeActiveLocation() = runTest {
        val source = FakeLocationsDataSource()
        val incomplete = LocationConfig(name = "Broken", id = "room", key = "")

        LocationsRepositoryImpl(source).saveLocation("broken", incomplete)

        val bundle = source.stored
        assertNotNull(bundle)
        assertNull(bundle.activeLocationId)
        assertTrue(bundle.locations.isEmpty())
    }

    @Test
    fun telemostLocationsForceVp8AndOtherProvidersCanUseDatachannel() = runTest {
        val source = FakeLocationsDataSource()
        val input = """
            {
              "version": 3,
              "locations": [
                {
                  "storage_id": "telemost",
                  "name": "Telemost",
                  "id": "75047680642749",
                  "key": "${"a".repeat(64)}",
                  "bypass_provider": "telemost",
                  "transport": "datachannel"
                },
                {
                  "storage_id": "wb",
                  "name": "WB",
                  "id": "room-wb",
                  "key": "${"b".repeat(64)}",
                  "bypass_provider": "wbstream",
                  "transport": "datachannel"
                }
              ]
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(LocationConfig.TRANSPORT_VP8CHANNEL, imported.locations[0].location.transport)
        assertEquals(LocationConfig.TRANSPORT_DATACHANNEL, imported.locations[1].location.transport)
    }

    @Test
    fun importsUnsupportedVideochannelAsDefaultTransport() = runTest {
        val source = FakeLocationsDataSource()
        val input = """
            {
              "version": 4,
              "active_location_id": "telemost-video",
              "locations": [
                {
                  "storage_id": "telemost-video",
                  "name": "Telemost Video",
                  "endpoint": {
                    "room_id": "75047680642749",
                    "key": "${"c".repeat(64)}"
                  },
                  "carrier": "telemost",
                  "transport": {
                    "type": "videochannel"
                  }
                }
              ]
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        val location = imported.locations.first().location
        assertEquals(5, imported.version)
        assertEquals(LocationConfig.PROVIDER_TELEMOST, location.bypassProvider)
        assertEquals(LocationConfig.TRANSPORT_VP8CHANNEL, location.transport)
    }

    @Test
    fun exposesAllWorkingProviderTransportPairs() {
        assertEquals(
            listOf(
                LocationConfig.TRANSPORT_VP8CHANNEL,
                LocationConfig.TRANSPORT_SEICHANNEL
            ).filter(::isTransportSupportedOnCurrentPlatform),
            LocationConfig.supportedTransportsForProvider(LocationConfig.PROVIDER_TELEMOST)
        )
        assertEquals(
            listOf(
                LocationConfig.TRANSPORT_DATACHANNEL,
                LocationConfig.TRANSPORT_VP8CHANNEL,
                LocationConfig.TRANSPORT_SEICHANNEL
            ).filter(::isTransportSupportedOnCurrentPlatform),
            LocationConfig.supportedTransportsForProvider(LocationConfig.PROVIDER_JAZZ)
        )
        assertEquals(
            LocationConfig.supportedTransportsForProvider(LocationConfig.PROVIDER_JAZZ),
            LocationConfig.supportedTransportsForProvider(LocationConfig.PROVIDER_WB_STREAM)
        )
        assertEquals(
            listOf(
                LocationConfig.TRANSPORT_DATACHANNEL,
                LocationConfig.TRANSPORT_VP8CHANNEL
            ),
            LocationConfig.supportedTransportsForProvider(LocationConfig.PROVIDER_JITSI)
        )
        assertEquals(
            LocationConfig.TRANSPORT_VP8CHANNEL,
            LocationConfig.normalizeTransport(LocationConfig.TRANSPORT_VP8CHANNEL, LocationConfig.PROVIDER_JITSI)
        )
    }

    @Test
    fun olcRtcSingleProfileImportDoesNotOverwriteExistingStorageId() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "imported_room-01",
                locations = listOf(
                    LocationEntry.from(
                        "imported_room-01",
                        LocationConfig("Old", "room-old", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM)
                    )
                )
            )
        )

        LocationsRepositoryImpl(source).importText(
            "olcrtc://wbstream?seichannel@room-01#${"b".repeat(64)}${'$'}New"
        )

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(listOf("imported_room-01", "imported_new"), imported.locations.map { it.storageId })
        assertEquals("room-old", imported.locations[0].location.id)
        assertEquals("room-01", imported.locations[1].location.id)
        assertEquals("imported_new", imported.activeLocationId)
    }

    @Test
    fun bundleRestoreUpdatesMatchingStorageIds() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "same",
                locations = listOf(
                    LocationEntry.from(
                        "same",
                        LocationConfig("Old", "room-old", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM)
                    )
                )
            )
        )

        val input = """
            {
              "version": 4,
              "active_location_id": "same",
              "locations": [
                {
                  "storage_id": "same",
                  "name": "Updated",
                  "endpoint": {
                    "room_id": "room-new",
                    "key": "${"b".repeat(64)}",
                    "client_id": "desktop"
                  },
                  "carrier": "wbstream",
                  "transport": {"type": "datachannel"}
                }
              ]
            }
        """.trimIndent()

        LocationsRepositoryImpl(source).importText(input)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(listOf("same"), imported.locations.map { it.storageId })
        assertEquals("room-new", imported.locations.single().location.id)
    }

    @Test
    fun subscriptionHeaderSetsIntervalAndIdentityHeaders() = runTest {
        var userAgent: String? = null
        var hwid: String? = null
        val engine = MockEngine { request ->
            userAgent = request.headers[HttpHeaders.UserAgent]
            hwid = request.headers["x-hwid"]
            respond(
                content = "olcrtc://wbstream?vp8channel@room#${"c".repeat(64)}${'$'}Sub",
                headers = headersOf("profile-update-interval", "6")
            )
        }
        val source = FakeLocationsDataSource()

        LocationsRepositoryImpl(
            dataSource = source,
            httpClient = HttpClient(engine),
            deviceIdentityProvider = StaticIdentityProvider("hwid-test")
        ).importText("https://example.test/sub.txt")

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(CurrentAppInfo.userAgent, userAgent)
        assertEquals("hwid-test", hwid)
        assertEquals(
            6L * SubscriptionMetadata.HOUR_MS,
            imported.locations.single().metadata?.subscription?.effectiveUpdateIntervalMs()
        )
        assertEquals("https://example.test/sub.txt", imported.locations.single().subscriptionUrl)
    }

    @Test
    fun subscriptionImportFallsBackWhenIdentityResponseIsNotConfig() = runTest {
        val userAgents = mutableListOf<String?>()
        val hwids = mutableListOf<String?>()
        val engine = MockEngine { request ->
            userAgents += request.headers[HttpHeaders.UserAgent]
            hwids += request.headers["x-hwid"]
            if (userAgents.size == 1) {
                respond("<html>blocked</html>")
            } else {
                respond(
                    content = "\uFEFFolcrtc://wbstream?vp8channel@room#${"d".repeat(64)}${'$'}Fallback",
                    headers = headersOf("profile-update-interval", "12")
                )
            }
        }
        val source = FakeLocationsDataSource()

        val imported = LocationsRepositoryImpl(
            dataSource = source,
            httpClient = HttpClient(engine),
            deviceIdentityProvider = StaticIdentityProvider("hwid-test")
        ).importText("https://example.test/sub.txt")

        val bundle = source.stored
        assertTrue(imported)
        assertNotNull(bundle)
        assertEquals(2, userAgents.size)
        assertEquals(CurrentAppInfo.userAgent, userAgents[0])
        assertEquals("hwid-test", hwids[0])
        assertTrue(userAgents[1]?.startsWith("Mozilla/5.0") == true)
        assertNull(hwids[1])
        assertEquals("room", bundle.locations.single().location.id)
        assertEquals(
            12L * SubscriptionMetadata.HOUR_MS,
            bundle.locations.single().metadata?.subscription?.effectiveUpdateIntervalMs()
        )
        assertEquals("https://example.test/sub.txt", bundle.locations.single().subscriptionUrl)
    }

    @Test
    fun refreshSingleSubscriptionPreservesOtherSubscriptions() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "beta",
                locations = listOf(
                    LocationEntry.from(
                        "alpha",
                        LocationConfig("Alpha", "room-alpha", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
                        subscriptionUrl = "https://example.test/alpha"
                    ),
                    LocationEntry.from(
                        "beta",
                        LocationConfig("Beta", "room-beta", "b".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
                        subscriptionUrl = "https://example.test/beta"
                    )
                )
            )
        )
        val engine = MockEngine { request ->
            respond("olcrtc://wbstream?vp8channel@room-alpha-new#${"c".repeat(64)}${'$'}Alpha")
        }

        val updated = LocationsRepositoryImpl(
            dataSource = source,
            httpClient = HttpClient(engine),
            deviceIdentityProvider = StaticIdentityProvider("hwid-test")
        ).refreshSubscription("https://example.test/alpha")

        val bundle = source.stored
        assertEquals(1, updated)
        assertNotNull(bundle)
        assertEquals(listOf("imported_alpha", "beta"), bundle.locations.map { it.storageId })
        assertEquals("room-beta", bundle.locations.first { it.storageId == "beta" }.location.id)
        assertEquals("https://example.test/beta", bundle.locations.first { it.storageId == "beta" }.subscriptionUrl)
        assertEquals("room-alpha-new", bundle.locations.first { it.subscriptionUrl == "https://example.test/alpha" }.location.id)
        assertEquals("beta", bundle.activeLocationId)
    }

    @Test
    fun subscriptionUpdatesKeepDraggedOrderAndSelectedProfile() = runTest {
        val url = "https://example.test/sub"
        val first = "vless://first@example.test:443#First"
        val chosen = "vless://second@example.test:443#Chosen"
        var response = "$first\n$chosen"
        val source = FakeLocationsDataSource()
        val repository = LocationsRepositoryImpl(source, HttpClient(MockEngine { respond(response) }),
            deviceIdentityProvider = StaticIdentityProvider("test-hwid"))
        assertTrue(repository.importText(url))
        val (firstId, chosenId) = repository.getAllLocations().map { it.storageId }
        assertTrue(repository.importText("vless://manual@example.test:443#Manual"))
        val manualId = repository.getAllLocations().last().storageId
        repository.moveLocation(chosenId, firstId)
        repository.setActiveLocationId(chosenId)

        response = "$first\n${chosen.substringBefore('#')}#Renamed\nvless://new@example.test:443#New"
        assertEquals(1, repository.refreshSubscription(url))
        val refreshed = repository.getAllLocations()
        assertEquals(listOf("Renamed", "First", "New", "Manual"), refreshed.map { it.displayName() })
        assertEquals(listOf(chosenId, firstId, manualId), refreshed.filterNot { it.displayName() == "New" }.map { it.storageId })
        assertEquals(chosenId, repository.getActiveLocationId())

        assertTrue(repository.importText(url))
        assertEquals(refreshed.map { it.storageId }, repository.getAllLocations().map { it.storageId })
        assertEquals(chosenId, repository.getActiveLocationId())
    }

    @Test
    fun subscriptionPublisherIdKeepsActiveProfileOnKeyRotation() = runTest {
        val url = "https://example.test/sub"
        fun bundle(vararg entries: LocationEntry) = kotlinx.serialization.json.Json.encodeToString(
            LocationBundleV4.serializer(), LocationBundleV4(locations = entries.toList())
        )
        fun profile(id: String, config: String) = LocationEntry.fromProfile(
            storageId = id,
            profile = VpnProfileConfig(type = "vless", uri = "vless://$config@example.test:443#$id")
        )
        val other = profile("other", "unchanged")
        var response = bundle(profile("chosen", "old"), other)
        val repository = LocationsRepositoryImpl(FakeLocationsDataSource(), HttpClient(MockEngine { respond(response) }),
            deviceIdentityProvider = StaticIdentityProvider("test-hwid"))
        assertTrue(repository.importText(url))
        val chosenId = assertNotNull(repository.getActiveLocationId())

        response = bundle(other, profile("chosen", "rotated"))
        assertEquals(1, repository.refreshSubscription(url))
        assertEquals(listOf("chosen", "other"), repository.getAllLocations().map { it.displayName() })
        assertEquals(chosenId, repository.getActiveLocationId())
        assertEquals("vless://rotated@example.test:443#chosen", repository.getActiveLocation()?.profile?.uri)
    }

    @Test
    fun failedSingleSubscriptionRefreshDoesNotDropExistingSubscription() = runTest {
        val source = FakeLocationsDataSource(
            stored = LocationBundleV4(
                activeLocationId = "alpha",
                locations = listOf(
                    LocationEntry.from(
                        "alpha",
                        LocationConfig("Alpha", "room-alpha", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
                        subscriptionUrl = "https://example.test/alpha"
                    )
                )
            )
        )
        val engine = MockEngine {
            respond("<html>not a config</html>")
        }

        val updated = LocationsRepositoryImpl(
            dataSource = source,
            httpClient = HttpClient(engine),
            deviceIdentityProvider = StaticIdentityProvider("hwid-test")
        ).refreshSubscription("https://example.test/alpha")

        val bundle = source.stored
        assertEquals(0, updated)
        assertNotNull(bundle)
        assertEquals(listOf("alpha"), bundle.locations.map { it.storageId })
        assertEquals("room-alpha", bundle.locations.single().location.id)
        assertEquals("alpha", bundle.activeLocationId)
    }

    @Test
    fun configShareRoundTripsTransportOptions() = runTest {
        val source = FakeLocationsDataSource()
        val config = LocationConfig(
            name = "Shared",
            id = "room",
            key = "d".repeat(64),
            bypassProvider = LocationConfig.PROVIDER_WB_STREAM,
            transport = LocationConfig.TRANSPORT_VP8CHANNEL,
            vp8Fps = 48,
            vp8Batch = 32
        )

        val shared = ConfigShareService.olcRtcUri(config)
        assertTrue("%" !in shared)

        LocationsRepositoryImpl(source).importText(shared)

        val imported = source.stored
        assertNotNull(imported)
        assertEquals(48, imported.locations.single().location.vp8Fps)
        assertEquals(32, imported.locations.single().location.vp8Batch)
    }

    @Test
    fun importsVlessUriProfile() = runTest {
        val source = FakeLocationsDataSource()
        val uri = "vless://11111111-1111-1111-1111-111111111111@example.com:443" +
            "?security=reality&sni=example.com&fp=chrome&pbk=public-key&sid=abcd#Berlin%20VLESS"

        val imported = LocationsRepositoryImpl(source).importText(uri)

        assertTrue(imported)
        val bundle = source.stored
        assertNotNull(bundle)
        val entry = bundle.locations.single()
        assertEquals(VpnProfileConfig.TYPE_VLESS, entry.profile.normalizedType)
        assertEquals("Berlin VLESS", entry.displayName())
        assertEquals(uri, entry.profile.rawConfig)
        assertTrue(entry.isComplete())
    }

    @Test
    fun importsAmneziaWireGuardProfile() = runTest {
        val source = FakeLocationsDataSource()
        val config = """
            # Home Amnezia
            [Interface]
            PrivateKey = private-key
            Address = 10.7.0.2/32

            [Peer]
            PublicKey = public-key
            Endpoint = vpn.example.com:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val imported = LocationsRepositoryImpl(source).importText(config)

        assertTrue(imported)
        val bundle = source.stored
        assertNotNull(bundle)
        val entry = bundle.locations.single()
        assertEquals(VpnProfileConfig.TYPE_AMNEZIA_WG, entry.profile.normalizedType)
        assertEquals("Home Amnezia", entry.displayName())
        assertEquals(config, entry.profile.rawConfig)
        assertTrue(entry.isComplete())
    }

    @Test
    fun importsAmneziaVpnUriProfile() = runTest {
        val source = FakeLocationsDataSource()
        val uri = "vpn://selfHostedBackupPayload#Home%20Amnezia"

        val imported = LocationsRepositoryImpl(source).importText(uri)

        assertTrue(imported)
        val bundle = source.stored
        assertNotNull(bundle)
        val entry = bundle.locations.single()
        assertEquals(VpnProfileConfig.TYPE_AMNEZIA_VPN, entry.profile.normalizedType)
        assertEquals("Home Amnezia", entry.displayName())
        assertEquals(uri, entry.profile.rawConfig)
        assertEquals(uri, entry.profile.uri)
        assertTrue(entry.isComplete())
    }

    @Test
    fun editingLocationKeepsItsPosition() = runTest {
        val entries = listOf("first", "second", "third").mapIndexed { index, id ->
            LocationEntry.from(
                id,
                LocationConfig(
                    name = id,
                    id = "room-$id",
                    key = ('a' + index).toString().repeat(64),
                    bypassProvider = LocationConfig.PROVIDER_WB_STREAM
                )
            )
        }
        val source = FakeLocationsDataSource(
            LocationBundleV4(activeLocationId = "first", locations = entries)
        )

        LocationsRepositoryImpl(source).saveLocation(
            "second",
            entries[1].location.copy(name = "Renamed")
        )

        assertEquals(listOf("first", "second", "third"), source.stored?.locations?.map { it.storageId })
        assertEquals("Renamed", source.stored?.locations?.get(1)?.displayName())
    }

    @Test
    fun editingExternalProfileKeepsItsPositionAndSubscription() = runTest {
        val external = LocationEntry.fromProfile(
            storageId = "vless",
            profile = VpnProfileConfig(
                type = VpnProfileConfig.TYPE_VLESS,
                name = "Old name",
                uri = "vless://old@example.test:443"
            ),
            subscriptionUrl = "https://example.test/sub"
        )
        val source = FakeLocationsDataSource(
            LocationBundleV4(
                activeLocationId = "vless",
                locations = listOf(
                    LocationEntry.from(
                        "rtc",
                        LocationConfig("RTC", "room", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM)
                    ),
                    external
                )
            )
        )

        LocationsRepositoryImpl(source).saveProfile(
            "vless",
            external.profile.copy(name = "New name", uri = "vless://new@example.test:443")
        )

        assertEquals(listOf("rtc", "vless"), source.stored?.locations?.map { it.storageId })
        assertEquals("New name", source.stored?.locations?.last()?.displayName())
        assertEquals("https://example.test/sub", source.stored?.locations?.last()?.subscriptionUrl)
    }

    @Test
    fun movingLocationSwapsEntriesWithoutChangingActiveProfile() = runTest {
        val entries = listOf("first", "second", "third").map { id ->
            LocationEntry.from(
                id,
                LocationConfig(id, "room-$id", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM)
            )
        }
        val source = FakeLocationsDataSource(
            LocationBundleV4(activeLocationId = "second", locations = entries)
        )

        LocationsRepositoryImpl(source).moveLocation("second", "first")

        assertEquals(listOf("second", "first", "third"), source.stored?.locations?.map { it.storageId })
        assertEquals("second", source.stored?.activeLocationId)
    }

    @Test
    fun subscriptionSharingListsDistinctUrls() {
        val first = LocationEntry.from(
            "first",
            LocationConfig("First", "room-a", "a".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
            subscriptionUrl = "https://example.test/a"
        )
        val second = LocationEntry.from(
            "second",
            LocationConfig("Second", "room-b", "b".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
            subscriptionUrl = "https://example.test/b"
        )
        val third = LocationEntry.from(
            "third",
            LocationConfig("Third", "room-c", "c".repeat(64), LocationConfig.PROVIDER_WB_STREAM),
            subscriptionUrl = "https://example.test/a"
        )

        val items = ConfigShareService.subscriptionShareItems(listOf(first, second, third))

        assertEquals(listOf("https://example.test/a", "https://example.test/b"), items.map { it.url })
        assertEquals(2, items.first().locationCount)
        assertEquals("https://example.test/b", ConfigShareService.subscriptionQrText(items[1].url))
    }

    private class FakeLocationsDataSource(
        var stored: LocationBundleV4? = null,
        private val legacy: List<Pair<String, String>> = emptyList(),
        private val legacyActive: String? = null
    ) : LocationsDataSource {

        override suspend fun loadLocationBundle(): LocationBundleV4? = stored

        override suspend fun saveLocationBundle(bundle: LocationBundleV4) {
            stored = bundle
        }

        override suspend fun loadLegacyLocations(): List<Pair<String, String>> = legacy

        override suspend fun loadLegacyActiveLocationId(): String? = legacyActive
    }

    private class StaticIdentityProvider(
        private val value: String
    ) : DeviceIdentityProvider {
        override suspend fun hwid(): String = value
    }
}
