package org.jellyfin.androidtv.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView

/**
 * Lets plain text subtitles use the letterbox (black bar) area of the screen.
 *
 * Media3's [androidx.media3.ui.PlayerView] places its [SubtitleView] inside the aspect-ratio-constrained
 * content frame, so every subtitle is drawn on top of the picture, even when there is a black bar
 * right below it. That restriction is required for some formats: bitmap subtitles (PGS, VobSub, DVB)
 * and positioned cues (ASS signs, `{\an8}` tags) carry coordinates relative to the video.
 *
 * Plain text cues with default placement have no such coordinates, so this listener moves them to
 * [fullScreenView], a [SubtitleView] that covers the whole player. Every other cue is left in
 * [videoView] (the PlayerView's own subtitle view).
 *
 * Must be added to the player *after* [androidx.media3.ui.PlayerView.setPlayer]: player listeners are
 * called in the order they were added, so this listener runs after the PlayerView has given every cue
 * to [videoView] and can replace that list before the next frame is drawn.
 */
@OptIn(UnstableApi::class)
class LetterboxSubtitleRouter(
	private val videoView: SubtitleView,
	private val fullScreenView: SubtitleView,
) : Player.Listener {
	override fun onCues(cueGroup: CueGroup) {
		val (fullScreenCues, videoCues) = cueGroup.cues.partition(::canUseFullScreen)
		videoView.setCues(videoCues)
		fullScreenView.setCues(fullScreenCues)
	}

	companion object {
		/**
		 * Horizontal position Media3 gives centered cues, e.g. every WebVTT cue without a position setting.
		 */
		private const val CENTER_POSITION = 0.5f

		/**
		 * Whether a cue can be drawn relative to the screen instead of the video. It must be text (not a
		 * bitmap) in the default placement: horizontally centered, and at the bottom.
		 *
		 * Media3 does not always leave default placement unset. WebVTT cues get a centered position, and
		 * cues without a line get a negative line number, which stacks them up from the bottom. Both still
		 * mean "default placement". Cues placed elsewhere, such as at the top or with a fraction line (SSA,
		 * TTML regions), stay on the video.
		 */
		fun canUseFullScreen(cue: Cue): Boolean = cue.bitmap == null &&
			(cue.position == Cue.DIMEN_UNSET || cue.position == CENTER_POSITION) &&
			(cue.line == Cue.DIMEN_UNSET || (cue.lineType == Cue.LINE_TYPE_NUMBER && cue.line < 0))
	}
}
