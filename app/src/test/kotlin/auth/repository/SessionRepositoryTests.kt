package org.jellyfin.androidtv.auth.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import java.util.UUID

class SessionRepositoryTests : FunSpec({
	val serverId = UUID.randomUUID()
	val userId = UUID.randomUUID()
	val serverRepository = mockk<ServerRepository>(relaxed = true) {
		coEvery { getServer(serverId, any()) } returns null
	}
	val userRepository = mockk<UserRepository>(relaxed = true)
	val profileLockRepository = mockk<ProfileLockRepository> {
		coEvery { syncServerPin(any(), any()) } returns Unit
	}
	val repository = SessionRepositoryImpl(
		authenticationPreferences = mockk(relaxed = true) {
			every { get(AuthenticationPreferences.alwaysAuthenticate) } returns false
			every { get(AuthenticationPreferences.autoLoginUserBehavior) } returns UserSelectBehavior.LAST_USER
			every { get(AuthenticationPreferences.lastServerId) } returns serverId.toString()
			every { get(AuthenticationPreferences.lastUserId) } returns userId.toString()
		},
		authenticationStore = mockk<AuthenticationStore> {
			every { getUser(serverId, userId) } returns AuthenticationStoreUser(name = "User", accessToken = "token")
		},
		userApiClient = mockk(),
		preferencesRepository = mockk(),
		defaultDeviceInfo = mockk(),
		userRepository = userRepository,
		serverRepository = serverRepository,
		telemetryPreferences = mockk(),
		profileLockRepository = profileLockRepository,
	)

	test("No user is signed in automatically while a profile is locked") {
		every { profileLockRepository.hasLocks } returns true
		repository.restoreSession(destroyOnly = false)

		coVerify(exactly = 0) { serverRepository.getServer(any(), any()) }
		repository.currentSession.value shouldBe null
		repository.visibility shouldBe SessionVisibility.SIGNED_OUT
	}

	test("Leaving the app does not sign out the current user because another profile is locked") {
		clearMocks(userRepository)
		every { profileLockRepository.hasLocks } returns true
		repository.restoreSession(destroyOnly = true)

		verify(exactly = 0) { userRepository.setCurrentUser(null) }
	}

	test("The last user is signed in automatically without locks") {
		every { profileLockRepository.hasLocks } returns false
		repository.restoreSession(destroyOnly = false)

		coVerify(exactly = 1) { serverRepository.getServer(serverId, any()) }
		repository.visibility shouldBe SessionVisibility.PUBLIC
	}

	test("A PIN added on the server stops the last user being signed in automatically") {
		clearMocks(profileLockRepository, answers = false)
		var serverPinSynced = false
		coEvery { profileLockRepository.syncServerPin(serverId, userId) } answers { serverPinSynced = true }
		every { profileLockRepository.hasLocks } answers { serverPinSynced }
		repository.restoreSession(destroyOnly = false)

		coVerify(exactly = 1) { profileLockRepository.syncServerPin(serverId, userId) }
		repository.currentSession.value shouldBe null
	}
})
