package org.jellyfin.androidtv.auth.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.clientLogApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.operations.ClientLogApi
import org.jellyfin.sdk.api.operations.UserApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.UserDto
import java.util.UUID

class SessionRepositoryTests : FunSpec({
	val serverId = UUID.fromString("00000000-0000-0000-0000-000000000001")
	val userId = UUID.fromString("00000000-0000-0000-0000-000000000002")
	val otherUserId = UUID.fromString("00000000-0000-0000-0000-000000000003")

	val server = Server(
		id = serverId,
		name = "Test Server",
		address = "https://jellyfin.example.test",
		version = ServerRepository.minimumServerVersion.toString(),
	)
	val storeServer = AuthenticationStoreServer(
		name = "Test Server",
		address = "https://jellyfin.example.test",
	)
	val storeUser = AuthenticationStoreUser(name = "Primary", accessToken = "token-1")
	val otherStoreUser = AuthenticationStoreUser(name = "Secondary", accessToken = "token-2")
	val userDto = UserDto(
		id = userId,
		name = "Primary",
		serverId = serverId.toString(),
		hasPassword = true,
		hasConfiguredPassword = true,
		hasConfiguredEasyPassword = false,
	)
	val otherUserDto = UserDto(
		id = otherUserId,
		name = "Secondary",
		serverId = serverId.toString(),
		hasPassword = true,
		hasConfiguredPassword = true,
		hasConfiguredEasyPassword = false,
	)

	beforeSpec {
		mockkStatic("org.jellyfin.sdk.api.client.extensions.ApiClientExtensionsKt")
	}

	afterSpec {
		unmockkStatic("org.jellyfin.sdk.api.client.extensions.ApiClientExtensionsKt")
	}

	data class Fixture(
		val repository: SessionRepositoryImpl,
		val authPrefs: AuthenticationPreferences,
		val apiClient: ApiClient,
		val serverRepository: ServerRepository,
		val userRepository: UserRepository,
		val userApi: UserApi,
	)

	fun createFixture(
		alwaysAuthenticate: Boolean = false,
		autoLoginBehavior: UserSelectBehavior = UserSelectBehavior.LAST_USER,
	): Fixture {
		val authPrefs = mockk<AuthenticationPreferences>(relaxed = true) {
			every { get(AuthenticationPreferences.alwaysAuthenticate) } returns alwaysAuthenticate
			every { get(AuthenticationPreferences.autoLoginUserBehavior) } returns autoLoginBehavior
			every { get(AuthenticationPreferences.lastServerId) } returns serverId.toString()
			every { get(AuthenticationPreferences.lastUserId) } returns userId.toString()
			every { get(AuthenticationPreferences.autoLoginServerId) } returns serverId.toString()
			every { get(AuthenticationPreferences.autoLoginUserId) } returns userId.toString()
		}
		val authStore = mockk<AuthenticationStore>(relaxed = true) {
			every { getServer(serverId) } returns storeServer
			every { getUser(serverId, userId) } returns storeUser
			every { getUser(serverId, otherUserId) } returns otherStoreUser
		}
		val userApi = mockk<UserApi> {
			coEvery { getCurrentUser() } returns mockk<Response<UserDto>> {
				every { content } returns userDto
			}
		}
		val clientLogApi = mockk<ClientLogApi> {
			every { logFileUrl() } returns "https://jellyfin.example.test/ClientLog/Document"
		}
		val apiClient = mockk<ApiClient>(relaxed = true) {
			every { this@mockk.userApi } returns userApi
			every { this@mockk.clientLogApi } returns clientLogApi
		}
		val serverRepository = mockk<ServerRepository>(relaxed = true) {
			coEvery { getServer(serverId, true) } returns server
		}
		val userRepository = mockk<UserRepository>(relaxed = true)
		val repository = SessionRepositoryImpl(
			authenticationPreferences = authPrefs,
			authenticationStore = authStore,
			userApiClient = apiClient,
			preferencesRepository = mockk<PreferencesRepository>(relaxed = true),
			defaultDeviceInfo = DeviceInfo(id = "device-1", name = "TV"),
			userRepository = userRepository,
			serverRepository = serverRepository,
			telemetryPreferences = mockk<TelemetryPreferences>(relaxed = true),
		)
		return Fixture(repository, authPrefs, apiClient, serverRepository, userRepository, userApi)
	}

	test("restoreSession restores once and skips repeated calls") {
		val fixture = createFixture()

		fixture.repository.restoreSession(destroyOnly = false)
		fixture.repository.restoreSession(destroyOnly = false)

		fixture.repository.currentSession.value?.userId shouldBe userId
		coVerify(exactly = 1) { fixture.serverRepository.getServer(serverId, true) }
		coVerify(exactly = 1) { fixture.userApi.getCurrentUser() }
	}

	test("restoreSession does not re-authenticate after destroyCurrentSession") {
		val fixture = createFixture()

		fixture.repository.destroyCurrentSession()
		fixture.repository.restoreSession(destroyOnly = false)

		fixture.repository.currentSession.value.shouldBeNull()
		coVerify(exactly = 0) { fixture.serverRepository.getServer(any(), any()) }
		coVerify(exactly = 0) { fixture.userApi.getCurrentUser() }
	}

	test("restoreSession does not overwrite session set by switchCurrentSession") {
		val fixture = createFixture(autoLoginBehavior = UserSelectBehavior.SPECIFIC_USER)
		coEvery { fixture.userApi.getCurrentUser() } returns mockk<Response<UserDto>> {
			every { content } returns otherUserDto
		}

		fixture.repository.switchCurrentSession(serverId, otherUserId) shouldBe true
		fixture.repository.restoreSession(destroyOnly = false)

		fixture.repository.currentSession.value?.userId shouldBe otherUserId
		coVerify(exactly = 1) { fixture.userApi.getCurrentUser() }
	}

	test("restoreSession with destroyOnly still destroys initialized session when alwaysAuthenticate is enabled") {
		val fixture = createFixture(alwaysAuthenticate = false)
		fixture.repository.restoreSession(destroyOnly = false)
		fixture.repository.currentSession.value?.userId shouldBe userId

		every { fixture.authPrefs[AuthenticationPreferences.alwaysAuthenticate] } returns true
		fixture.repository.restoreSession(destroyOnly = true)

		fixture.repository.currentSession.value.shouldBeNull()
		verify { fixture.userRepository.setCurrentUser(null) }
		verify { fixture.serverRepository.setCurrentServer(null) }
	}

	test("restoreSession retries after ApiClientException failure") {
		val fixture = createFixture()
		coEvery { fixture.userApi.getCurrentUser() } throws ApiClientException("offline") andThen mockk<Response<UserDto>> {
			every { content } returns userDto
		}

		fixture.repository.restoreSession(destroyOnly = false)
		fixture.repository.currentSession.value.shouldBeNull()
		verify { fixture.apiClient.update(baseUrl = null, accessToken = null, deviceInfo = any()) }

		fixture.repository.restoreSession(destroyOnly = false)
		fixture.repository.currentSession.value?.userId shouldBe userId
		coVerify(exactly = 2) { fixture.userApi.getCurrentUser() }
	}
})
