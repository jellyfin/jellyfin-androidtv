package org.jellyfin.androidtv.auth.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.last
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.AutomaticAuthenticateMethod
import org.jellyfin.androidtv.auth.model.IncorrectPinState
import org.jellyfin.androidtv.auth.model.PinAuthenticateMethod
import org.jellyfin.androidtv.auth.model.PinBlockedState
import org.jellyfin.androidtv.auth.model.PrivateUser
import org.jellyfin.androidtv.auth.model.ProfileLock
import org.jellyfin.androidtv.auth.model.RequirePinState
import org.jellyfin.androidtv.auth.model.RequireSignInState
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class AuthenticationRepositoryTests : FunSpec({
	val server = Server(UUID.randomUUID(), "Server", "http://localhost", "99.0.0")
	val user = PrivateUser(UUID.randomUUID(), server.id, "User", "token", null, 0)
	val lock = ProfileLock(salt = "", hash = "", pinLength = 4, idleTimeout = 0)

	lateinit var storedUser: AuthenticationStoreUser
	lateinit var sessionRepository: SessionRepository
	lateinit var profileLockRepository: ProfileLockRepository
	lateinit var repository: AuthenticationRepository

	beforeTest {
		storedUser = AuthenticationStoreUser(name = "User", accessToken = "token", lock = lock)
		val store = mockk<AuthenticationStore>(relaxed = true) {
			every { getUser(server.id, user.id) } answers { storedUser }
		}
		sessionRepository = mockk { coEvery { switchCurrentSession(server.id, user.id) } returns false }
		profileLockRepository = mockk(relaxed = true)
		repository = AuthenticationRepositoryImpl(
			jellyfin = mockk(),
			sessionRepository = sessionRepository,
			authenticationStore = store,
			userApiClient = mockk(relaxed = true),
			authenticationPreferences = mockk { every { get(AuthenticationPreferences.alwaysAuthenticate) } returns false },
			defaultDeviceInfo = mockk(),
			profileLockRepository = profileLockRepository,
		)
	}

	test("A stored token is not used for a locked profile") {
		repository.authenticate(server, AutomaticAuthenticateMethod(user)).last() shouldBe RequirePinState

		coVerify(exactly = 0) { sessionRepository.switchCurrentSession(any(), any()) }
	}

	test("An unlocked profile opens without a PIN") {
		storedUser = storedUser.copy(lock = null)

		repository.authenticate(server, AutomaticAuthenticateMethod(user)).collect()

		coVerify(exactly = 1) { sessionRepository.switchCurrentSession(server.id, user.id) }
	}

	test("The correct PIN opens the profile") {
		coEvery { profileLockRepository.verifyPin(server.id, user.id, "1234") } returns PinResult.Correct

		repository.authenticate(server, PinAuthenticateMethod(user, "1234")).collect()

		coVerify(exactly = 1) { sessionRepository.switchCurrentSession(server.id, user.id) }
	}

	test("No other PIN result opens the profile") {
		mapOf(
			PinResult.Incorrect to IncorrectPinState,
			PinResult.Blocked(30.seconds) to PinBlockedState(30.seconds),
			PinResult.PasswordRequired to RequireSignInState,
			PinResult.ServerUnavailable to ServerUnavailableState,
		).forEach { (result, state) ->
			coEvery { profileLockRepository.verifyPin(any(), any(), any()) } returns result

			repository.authenticate(server, PinAuthenticateMethod(user, "0000")).last() shouldBe state
		}

		coVerify(exactly = 0) { sessionRepository.switchCurrentSession(any(), any()) }
	}

	test("A server PIN is checked again before asking for it") {
		storedUser = storedUser.copy(lock = lock.copy(onServer = true))
		coEvery { profileLockRepository.syncServerPin(server.id, user.id) } answers { storedUser = storedUser.copy(lock = null) }

		repository.authenticate(server, AutomaticAuthenticateMethod(user)).collect()

		coVerify(exactly = 1) { profileLockRepository.syncServerPin(server.id, user.id) }
		coVerify(exactly = 1) { sessionRepository.switchCurrentSession(server.id, user.id) }
	}

	test("A PIN newly set on the server is asked for before an unlocked profile opens") {
		storedUser = storedUser.copy(lock = null)
		coEvery { profileLockRepository.syncServerPin(server.id, user.id) } answers {
			storedUser = storedUser.copy(lock = lock.copy(onServer = true))
		}

		repository.authenticate(server, AutomaticAuthenticateMethod(user)).last() shouldBe RequirePinState

		coVerify(exactly = 0) { sessionRepository.switchCurrentSession(any(), any()) }
	}
})
