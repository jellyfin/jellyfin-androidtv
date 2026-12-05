package org.jellyfin.androidtv.ui.playback

import android.graphics.Bitmap
import androidx.media3.common.text.Cue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk

class LetterboxSubtitleRouterTests : FunSpec({
	test("Plain text cues with default placement can use the full screen") {
		val cue = Cue.Builder().setText("Hello").build()
		LetterboxSubtitleRouter.canUseFullScreen(cue) shouldBe true
	}

	test("WebVTT cues with default placement can use the full screen") {
		// Media3's WebVTT parser centers cues without a position setting, and stacks cues without a
		// line setting from the bottom using negative line numbers (-1, -2, ...)
		val first = Cue.Builder().setText("Hello").setPosition(0.5f).setLine(-1f, Cue.LINE_TYPE_NUMBER).build()
		val second = Cue.Builder().setText("World").setPosition(0.5f).setLine(-2f, Cue.LINE_TYPE_NUMBER).build()
		LetterboxSubtitleRouter.canUseFullScreen(first) shouldBe true
		LetterboxSubtitleRouter.canUseFullScreen(second) shouldBe true
	}

	test("Text cues placed at the top stay on the video") {
		val numberLine = Cue.Builder().setText("Sign").setPosition(0.5f).setLine(0f, Cue.LINE_TYPE_NUMBER).build()
		val fractionLine = Cue.Builder().setText("Sign").setLine(0.1f, Cue.LINE_TYPE_FRACTION).build()
		LetterboxSubtitleRouter.canUseFullScreen(numberLine) shouldBe false
		LetterboxSubtitleRouter.canUseFullScreen(fractionLine) shouldBe false
	}

	test("Text cues with a bottom fraction line stay on the video") {
		// SSA and TTML cues always carry a fraction line, even for ordinary dialogue
		val cue = Cue.Builder().setText("Dialogue").setPosition(0.5f).setLine(0.95f, Cue.LINE_TYPE_FRACTION).build()
		LetterboxSubtitleRouter.canUseFullScreen(cue) shouldBe false
	}

	test("Text cues positioned off center stay on the video") {
		val cue = Cue.Builder().setText("Sign").setPosition(0.2f).build()
		LetterboxSubtitleRouter.canUseFullScreen(cue) shouldBe false
	}

	test("Bitmap cues stay on the video") {
		val cue = Cue.Builder().setBitmap(mockk<Bitmap>(relaxed = true)).build()
		LetterboxSubtitleRouter.canUseFullScreen(cue) shouldBe false
	}
})
