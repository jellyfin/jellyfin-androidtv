package org.jellyfin.androidtv.auth.repository

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private class FakeClock : Clock() {
	private var now = Instant.parse("2026-01-01T00:00:00Z")

	fun advance(duration: Duration) {
		now += duration.toJavaDuration()
	}

	override fun instant() = now
	override fun getZone() = ZoneOffset.UTC
	override fun withZone(zone: java.time.ZoneId) = this
}

class ProfileLockRepositoryTests : FunSpec({
	val server = UUID.randomUUID()
	val adult = UUID.randomUUID()
	val child = UUID.randomUUID()

	lateinit var users: MutableMap<UUID, AuthenticationStoreUser>
	lateinit var store: AuthenticationStore
	lateinit var clock: FakeClock
	lateinit var repository: ProfileLockRepository

	beforeTest {
		users = mutableMapOf(
			adult to AuthenticationStoreUser(name = "Adult", accessToken = "token"),
			child to AuthenticationStoreUser(name = "Child", accessToken = "token"),
		)
		store = mockk {
			every { getServers() } returns mapOf(server to mockk())
			every { getUsers(server) } answers { users }
			every { getUser(server, any()) } answers { users[secondArg()] }
			every { putUser(server, any(), any()) } answers {
				users[secondArg()] = thirdArg()
				true
			}
		}
		clock = FakeClock()
		repository = ProfileLockRepositoryImpl(store, clock)
	}

	suspend fun failTimes(count: Int) = repeat(count) {
		repository.verifyPin(server, adult, "0000")
		clock.advance(10.minutes)
	}

	test("A PIN only locks the profile it was set on") {
		repository.hasLocks shouldBe false
		repository.setPin(server, adult, "1234")

		repository.hasLocks shouldBe true
		repository.getLock(server, adult)?.pinLength shouldBe 4
		repository.getLock(server, child) shouldBe null
		users[adult]?.accessToken shouldBe "token"
	}

	test("The PIN is not stored in readable form and equal PINs are stored differently") {
		repository.setPin(server, adult, "123456")
		repository.setPin(server, child, "123456")

		users[adult].toString() shouldNotContain "123456"
		(users[adult]?.lock?.hash == users[child]?.lock?.hash) shouldBe false
	}

	test("PINs of the wrong length or with other characters are refused") {
		listOf("", "123", "1234567", "12a4", "١٢٣٤").forEach { pin ->
			shouldThrow<IllegalArgumentException> { repository.setPin(server, adult, pin) }
		}
	}

	test("Only the correct PIN is accepted") {
		repository.setPin(server, adult, "1234")

		repository.verifyPin(server, adult, "4321") shouldBe PinResult.Incorrect
		repository.verifyPin(server, adult, "1234") shouldBe PinResult.Correct
	}

	test("A profile without a PIN is never unlocked by one") {
		repository.verifyPin(server, child, "1234") shouldBe PinResult.PasswordRequired
	}

	test("The fifth wrong PIN starts a delay that also refuses the correct PIN") {
		repository.setPin(server, adult, "1234")
		repeat(4) { repository.verifyPin(server, adult, "0000") shouldBe PinResult.Incorrect }

		repository.verifyPin(server, adult, "0000").shouldBeInstanceOf<PinResult.Blocked>()
		repository.verifyPin(server, adult, "1234").shouldBeInstanceOf<PinResult.Blocked>()

		clock.advance(31.seconds)
		repository.verifyPin(server, adult, "1234") shouldBe PinResult.Correct
	}

	test("The delay doubles with every further wrong PIN") {
		repository.setPin(server, adult, "1234")
		failTimes(5)
		repository.verifyPin(server, adult, "0000").shouldBeInstanceOf<PinResult.Blocked>()

		clock.advance(31.seconds)
		repository.verifyPin(server, adult, "1234").shouldBeInstanceOf<PinResult.Blocked>()
		clock.advance(30.seconds)
		repository.verifyPin(server, adult, "1234") shouldBe PinResult.Correct
	}

	test("Ten wrong PINs require the password until the attempts are cleared") {
		repository.setPin(server, adult, "1234")
		failTimes(9)
		repository.verifyPin(server, adult, "0000") shouldBe PinResult.PasswordRequired
		repository.verifyPin(server, adult, "1234") shouldBe PinResult.PasswordRequired

		repository.clearFailedAttempts(server, adult)
		repository.verifyPin(server, adult, "1234") shouldBe PinResult.Correct
	}

	test("Wrong attempts survive an app restart") {
		repository.setPin(server, adult, "1234")
		failTimes(9)

		ProfileLockRepositoryImpl(store, clock).verifyPin(server, adult, "0000") shouldBe PinResult.PasswordRequired
	}

	test("The correct PIN resets the wrong attempts") {
		repository.setPin(server, adult, "1234")
		repeat(4) { repository.verifyPin(server, adult, "0000") }
		repository.verifyPin(server, adult, "1234")

		repository.verifyPin(server, adult, "0000") shouldBe PinResult.Incorrect
	}

	test("Correcting the device clock does not extend the delay") {
		repository.setPin(server, adult, "1234")
		repeat(5) { repository.verifyPin(server, adult, "0000") }
		clock.advance(-365.minutes)

		repository.verifyPin(server, adult, "1234") shouldBe PinResult.Correct
	}

	test("Changing the PIN keeps the chosen idle timeout") {
		repository.setPin(server, adult, "1234")
		repository.getLock(server, adult)?.idleTimeout shouldBe 5.minutes.inWholeMilliseconds

		repository.setIdleTimeout(server, adult, 10.minutes)
		repository.setPin(server, adult, "5678")
		repository.getLock(server, adult)?.idleTimeout shouldBe 10.minutes.inWholeMilliseconds
	}

	test("Removing the PIN unlocks the profile") {
		repository.setPin(server, adult, "1234")
		repository.removePin(server, adult)

		repository.hasLocks shouldBe false
	}
})
