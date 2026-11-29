package org.jellyfin.androidtv.background

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class BackgroundActivityPolicyTests : FunSpec({
	test("default-off does not restrict background traffic") {
		val policy = BackgroundActivityPolicy(false) { 0 }
		policy.beginStopping() shouldBe false
		policy.allowsNetwork() shouldBe true
	}
	test("ordinary requests remain allowed for sixty seconds then fail even without a timer callback") {
		var time = 0L
		val policy = BackgroundActivityPolicy(true) { time }
		policy.activate()
		policy.beginStopping() shouldBe true
		time = 59_999
		policy.allowsNetwork() shouldBe true
		time = 60_000
		policy.allowsNetwork() shouldBe false
		time = 24 * 60 * 60 * 1000L
		policy.allowsNetwork() shouldBe false
	}
	test("repeated background notifications do not extend the deadline") {
		var time = 0L
		val policy = BackgroundActivityPolicy(true) { time }
		policy.activate()
		policy.beginStopping()
		time = 50_000
		policy.beginStopping() shouldBe false
		time = 60_000
		policy.allowsNetwork() shouldBe false
	}
	test("foreground return cancels cutoff and the next departure gets a fresh grace period") {
		var time = 0L
		val policy = BackgroundActivityPolicy(true) { time }
		policy.activate()
		policy.beginStopping()
		time = 30_000
		policy.activate()
		time = 90_000
		policy.allowsNetwork() shouldBe true
		policy.beginStopping()
		time = 149_999
		policy.allowsNetwork() shouldBe true
		time = 150_000
		policy.allowsNetwork() shouldBe false
		policy.activate()
		policy.allowsNetwork() shouldBe true
	}
	test("a background-only process starts blocked and disabling the setting restores access") {
		val policy = BackgroundActivityPolicy(true) { 1_000_000 }
		policy.allowsNetwork() shouldBe false
		policy.setEnabled(false, false)
		policy.allowsNetwork() shouldBe true
	}
})
