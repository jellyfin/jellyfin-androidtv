package org.jellyfin.androidtv.ui.startup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import java.util.UUID

class PickSignedInUserTests : FunSpec({
	val alice = UUID.fromString("00000000-0000-0000-0000-00000000000a")
	val bob = UUID.fromString("00000000-0000-0000-0000-00000000000b")

	fun user(lastUsed: Long, token: String? = "token") =
		AuthenticationStoreUser(name = "user", lastUsed = lastUsed, accessToken = token)

	test("prefers the last active user when signed in on the server") {
		pickSignedInUser(mapOf(alice to user(1), bob to user(2)), lastUserId = alice) shouldBe alice
	}

	test("falls back to the most recently used signed-in user") {
		pickSignedInUser(mapOf(alice to user(1), bob to user(2)), lastUserId = null) shouldBe bob
		pickSignedInUser(mapOf(alice to user(1), bob to user(2)), lastUserId = UUID.randomUUID()) shouldBe bob
	}

	test("skips signed-out users") {
		pickSignedInUser(mapOf(alice to user(1), bob to user(2, token = null)), lastUserId = bob) shouldBe alice
	}

	test("returns null when nobody is signed in") {
		pickSignedInUser(mapOf(alice to user(1, token = null)), lastUserId = alice) shouldBe null
		pickSignedInUser(emptyMap(), lastUserId = null) shouldBe null
	}
})
