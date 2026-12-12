package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitlePlacement.Position
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitlePlacement.Primary

private const val BOTTOM_PADDING = 0.08f
private const val GAP = 0.02f

private fun SecondarySubtitlePlacement.place(primary: Primary) = place(primary, BOTTOM_PADDING, GAP)

private infix fun Position.shouldBeAbove(lineFraction: Float) {
	shouldBeInstanceOf<Position.Above>().lineFraction shouldBe (lineFraction plusOrMinus 0.0001f)
}

private infix fun Position.shouldBeBelow(lineFraction: Float) {
	shouldBeInstanceOf<Position.Below>().lineFraction shouldBe (lineFraction plusOrMinus 0.0001f)
}

class SecondarySubtitlePlacementTests : FunSpec({
	test("goes at the bottom before any primary is seen") {
		SecondarySubtitlePlacement().place(Primary.Empty) shouldBeAbove 0.92f
	}

	test("goes directly above the primary, leaving the gap") {
		SecondarySubtitlePlacement().place(Primary.Bottom(topFraction = 0.8f)) shouldBeAbove 0.78f
	}

	test("follows the primary when its height changes") {
		val placement = SecondarySubtitlePlacement()
		placement.place(Primary.Bottom(topFraction = 0.8f)) shouldBeAbove 0.78f
		placement.place(Primary.Bottom(topFraction = 0.85f)) shouldBeAbove 0.83f
	}

	test("keeps its last position while the primary shows nothing") {
		val placement = SecondarySubtitlePlacement()
		placement.place(Primary.Bottom(topFraction = 0.8f))
		placement.place(Primary.Empty) shouldBeAbove 0.78f
		placement.place(Primary.Empty) shouldBeAbove 0.78f
	}

	test("goes at the top when the primary is drawn outside the subtitle view") {
		SecondarySubtitlePlacement().place(Primary.External) shouldBeBelow BOTTOM_PADDING
	}

	test("a primary drawn outside the subtitle view doesn't change the kept position") {
		val placement = SecondarySubtitlePlacement()
		placement.place(Primary.Bottom(topFraction = 0.8f))
		placement.place(Primary.External)
		placement.place(Primary.Empty) shouldBeAbove 0.78f
	}

	test("reset goes back to the bottom") {
		val placement = SecondarySubtitlePlacement()
		placement.place(Primary.Bottom(topFraction = 0.8f))
		placement.reset()
		placement.place(Primary.Empty) shouldBeAbove 0.92f
	}

	test("stays inside the screen when the primary reaches the top") {
		SecondarySubtitlePlacement().place(Primary.Bottom(topFraction = 0.01f)) shouldBeAbove 0f
	}
})
