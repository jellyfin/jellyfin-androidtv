package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import androidx.media3.common.text.Cue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.TextCueVerticalPosition.Area
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.TextCueVerticalPosition.Line
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.TextCueVerticalPosition.Text

private val area = Area(top = 0, bottom = 1_000)
private val oneLine = Text(height = 100, firstLineHeight = 100)
private val twoLines = Text(height = 200, firstLineHeight = 100)
private const val BOTTOM_PADDING = 0.08f

private fun fraction(value: Float, anchor: Int) = Line(value, Cue.LINE_TYPE_FRACTION, anchor)
private fun number(value: Float) = Line(value, Cue.LINE_TYPE_NUMBER, Cue.ANCHOR_TYPE_START)
private val unset = Line(Cue.DIMEN_UNSET, Cue.TYPE_UNSET, Cue.TYPE_UNSET)

class TextCueVerticalPositionTests : FunSpec({
	test("a cue without a line sits at the bottom, raised by the bottom padding") {
		TextCueVerticalPosition.top(unset, oneLine, area, BOTTOM_PADDING) shouldBe 820
		TextCueVerticalPosition.top(unset, twoLines, area, BOTTOM_PADDING) shouldBe 720
	}

	test("mov_text cues start at 85% of the height, below where the bottom padding puts other cues") {
		// Media3's Tx3gParser gives every cue line 0.85 with its top edge as the anchor
		TextCueVerticalPosition.top(fraction(0.85f, Cue.ANCHOR_TYPE_START), oneLine, area, BOTTOM_PADDING) shouldBe 850
	}

	test("a cue that would run past the bottom is moved up to fit") {
		TextCueVerticalPosition.top(fraction(0.85f, Cue.ANCHOR_TYPE_START), twoLines, area, BOTTOM_PADDING) shouldBe 800
	}

	test("a fraction line anchored at the end puts the bottom of the cue on the line") {
		TextCueVerticalPosition.top(fraction(0.92f, Cue.ANCHOR_TYPE_END), oneLine, area, BOTTOM_PADDING) shouldBe 820
	}

	test("a fraction line anchored in the middle centers the cue on the line") {
		TextCueVerticalPosition.top(fraction(0.5f, Cue.ANCHOR_TYPE_MIDDLE), oneLine, area, BOTTOM_PADDING) shouldBe 450
	}

	test("a cue that would start above the top is moved down to fit") {
		TextCueVerticalPosition.top(fraction(0f, Cue.ANCHOR_TYPE_END), oneLine, area, BOTTOM_PADDING) shouldBe 0
	}

	test("positive line numbers count lines from the top") {
		TextCueVerticalPosition.top(number(0f), oneLine, area, BOTTOM_PADDING) shouldBe 0
		TextCueVerticalPosition.top(number(2f), oneLine, area, BOTTOM_PADDING) shouldBe 200
	}

	test("negative line numbers count lines from the bottom") {
		TextCueVerticalPosition.top(number(-1f), twoLines, area, BOTTOM_PADDING) shouldBe 800
		TextCueVerticalPosition.top(number(-2f), oneLine, area, BOTTOM_PADDING) shouldBe 800
	}

	test("positions are offset by the top of the area") {
		val paddedArea = Area(top = 100, bottom = 1_100)
		TextCueVerticalPosition.top(unset, oneLine, paddedArea, BOTTOM_PADDING) shouldBe 920
		TextCueVerticalPosition.top(fraction(0.85f, Cue.ANCHOR_TYPE_START), oneLine, paddedArea, BOTTOM_PADDING) shouldBe 950
	}
})
