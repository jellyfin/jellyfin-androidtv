package org.jellyfin.androidtv.auth.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.flow.toList
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.BrandingApi
import org.jellyfin.sdk.api.operations.SystemApi
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.discovery.DiscoveryService
import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BrandingOptionsDto
import org.jellyfin.sdk.model.api.PublicSystemInfo
import java.util.UUID

class ServerRepositoryRedirectTests : FunSpec({
	fun mockBrandingOptions() = BrandingOptionsDto(
		loginDisclaimer = null,
		customCss = null,
		splashscreenEnabled = false,
	)

	fun mockSystemInfo(id: UUID, name: String = "My Jellyfin", version: String = "10.10.7") = PublicSystemInfo(
		id = id.toString().replace("-", ""),
		serverName = name,
		version = version,
		startupWizardCompleted = true,
	)

	fun createTestJellyfin(
		apiClientsByBaseUrl: Map<String, ApiClient>,
		discoveryService: DiscoveryService? = null,
	): Jellyfin {
		val baseJellyfin = createJellyfin {
			context = mockk(relaxed = true)
			clientInfo = ClientInfo("TestClient", "1.0.0")
			deviceInfo = DeviceInfo("test-device-id", "TestDevice")
			apiClientFactory = ApiClientFactory { baseUrl, _, _, _, _, _ ->
				apiClientsByBaseUrl.getValue(requireNotNull(baseUrl))
			}
			socketConnectionFactory = mockk<SocketConnectionFactory>(relaxed = true)
		}

		return if (discoveryService != null) {
			spyk(baseJellyfin) {
				every { discovery } returns discoveryService
			}
		} else {
			baseJellyfin
		}
	}

	test("addServer resolves 307 candidate and persists redirectSourceAddress") {
		val serverId = UUID.randomUUID()
		val systemInfo = mockSystemInfo(serverId)
		val branding = mockBrandingOptions()

		val discovery = mockk<DiscoveryService>()
		every { discovery.getAddressCandidates("https://entry.example.com/") } returns listOf("https://entry.example.com/")
		coEvery { discovery.getRecommendedServers(listOf("https://target.example.com:23376")) } returns listOf(
			RecommendedServerInfo(
				address = "https://target.example.com:23376",
				responseTime = 50,
				score = RecommendedServerInfoScore.GREAT,
				issues = emptyList(),
				systemInfo = Result.success(systemInfo),
			)
		)

		val brandingApi = mockk<BrandingApi>()
		coEvery { brandingApi.getBrandingOptions() } returns Response(branding, 200, emptyMap())

		val apiClient = mockk<ApiClient>()
		every { apiClient.getOrCreateApi(BrandingApi::class, any()) } returns brandingApi

		val jellyfin = createTestJellyfin(
			apiClientsByBaseUrl = mapOf("https://target.example.com:23376" to apiClient),
			discoveryService = discovery,
		)

		val store = mockk<AuthenticationStore>(relaxed = true)
		every { store.getServer(serverId) } returns null
		every { store.getServers() } returns emptyMap()
		val savedServerSlot = slot<AuthenticationStoreServer>()
		every { store.putServer(serverId, capture(savedServerSlot)) } returns true

		val resolver = mockk<ServerRedirectResolver>()
		coEvery { resolver.resolve("https://entry.example.com/") } returns ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
		)

		val repository = ServerRepositoryImpl(jellyfin, store, resolver)
		val states = repository.addServer("https://entry.example.com/").toList()

		(states.last() is ConnectedState) shouldBe true
		savedServerSlot.captured.address shouldBe "https://target.example.com:23376"
		savedServerSlot.captured.redirectSourceAddress shouldBe "https://entry.example.com"
	}

	test("updateServer re-resolves new port when old address fails and server ID matches") {
		val serverId = UUID.randomUUID()
		val storedServer = AuthenticationStoreServer(
			name = "Home Server",
			address = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
			version = "10.10.7",
			lastRefreshed = 0L,
		)

		val oldBrandingApi = mockk<BrandingApi>()
		coEvery { oldBrandingApi.getBrandingOptions() } throws TimeoutException("old port unreachable")
		val oldApiClient = mockk<ApiClient>()
		every { oldApiClient.getOrCreateApi(BrandingApi::class, any()) } returns oldBrandingApi

		val newSystemApi = mockk<SystemApi>()
		coEvery { newSystemApi.getPublicSystemInfo() } returns Response(mockSystemInfo(serverId), 200, emptyMap())
		val newBrandingApi = mockk<BrandingApi>()
		coEvery { newBrandingApi.getBrandingOptions() } returns Response(mockBrandingOptions(), 200, emptyMap())
		val newApiClient = mockk<ApiClient>()
		every { newApiClient.getOrCreateApi(SystemApi::class, any()) } returns newSystemApi
		every { newApiClient.getOrCreateApi(BrandingApi::class, any()) } returns newBrandingApi

		val jellyfin = createTestJellyfin(
			apiClientsByBaseUrl = mapOf(
				"https://target.example.com:23376" to oldApiClient,
				"https://target.example.com:41289" to newApiClient,
			)
		)

		val store = mockk<AuthenticationStore>(relaxed = true)
		every { store.getServer(serverId) } returns storedServer
		every { store.getServers() } returns mapOf(serverId to storedServer)
		val updatedSlot = slot<AuthenticationStoreServer>()
		every { store.putServer(serverId, capture(updatedSlot)) } returns true

		val resolver = mockk<ServerRedirectResolver>()
		coEvery { resolver.resolve("https://entry.example.com") } returns ResolvedServerAddress(
			resolvedAddress = "https://target.example.com:41289",
			redirectSourceAddress = "https://entry.example.com",
		)

		val repository = ServerRepositoryImpl(jellyfin, store, resolver)
		val updated = repository.updateServer(
			Server(
				id = serverId,
				name = storedServer.name,
				address = storedServer.address,
				redirectSourceAddress = storedServer.redirectSourceAddress,
				version = storedServer.version,
			),
			force = true,
		)

		updated shouldBe true
		updatedSlot.captured.address shouldBe "https://target.example.com:41289"
		updatedSlot.captured.redirectSourceAddress shouldBe "https://entry.example.com"
	}

	test("updateServer rejects redirected target when server ID does not match") {
		val expectedServerId = UUID.randomUUID()
		val rogueServerId = UUID.randomUUID()
		val storedServer = AuthenticationStoreServer(
			name = "Home Server",
			address = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
			version = "10.10.7",
			lastRefreshed = 0L,
		)

		val oldBrandingApi = mockk<BrandingApi>()
		coEvery { oldBrandingApi.getBrandingOptions() } throws TimeoutException("old port unreachable")
		val oldApiClient = mockk<ApiClient>()
		every { oldApiClient.getOrCreateApi(BrandingApi::class, any()) } returns oldBrandingApi

		val rogueSystemApi = mockk<SystemApi>()
		coEvery { rogueSystemApi.getPublicSystemInfo() } returns Response(mockSystemInfo(rogueServerId), 200, emptyMap())
		val rogueApiClient = mockk<ApiClient>()
		every { rogueApiClient.getOrCreateApi(SystemApi::class, any()) } returns rogueSystemApi

		val jellyfin = createTestJellyfin(
			apiClientsByBaseUrl = mapOf(
				"https://target.example.com:23376" to oldApiClient,
				"https://evil.example.com:443" to rogueApiClient,
			)
		)

		val store = mockk<AuthenticationStore>(relaxed = true)
		every { store.getServer(expectedServerId) } returns storedServer

		val resolver = mockk<ServerRedirectResolver>()
		coEvery { resolver.resolve("https://entry.example.com") } returns ResolvedServerAddress(
			resolvedAddress = "https://evil.example.com:443",
			redirectSourceAddress = "https://entry.example.com",
		)

		val repository = ServerRepositoryImpl(jellyfin, store, resolver)
		val updated = repository.updateServer(
			Server(
				id = expectedServerId,
				name = storedServer.name,
				address = storedServer.address,
				redirectSourceAddress = storedServer.redirectSourceAddress,
				version = storedServer.version,
			),
			force = true,
		)

		updated shouldBe false
		verify(exactly = 0) { store.putServer(any(), any()) }
	}

	test("displayAddress prefers redirectSourceAddress and falls back to address") {
		val redirectedServer = Server(
			id = UUID.randomUUID(),
			name = "Redirected Server",
			address = "https://target.example.com:23376",
			redirectSourceAddress = "https://entry.example.com",
		)
		val directServer = Server(
			id = UUID.randomUUID(),
			name = "Direct Server",
			address = "https://direct.example.com:8920",
		)

		redirectedServer.displayAddress shouldBe "https://entry.example.com"
		directServer.displayAddress shouldBe "https://direct.example.com:8920"
	}
})
