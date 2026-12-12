package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import androidx.media3.common.text.Cue
import kotlin.math.roundToInt

/**
 * Where Media3's `SubtitlePainter` draws a text cue vertically, given the cue's line settings and the height of its laid-out
 * text. Used to find the top of the primary subtitle, so the secondary can go above it.
 *
 * Kept free of Android classes so it can be unit tested. Matches `SubtitlePainter.setupTextLayout` in Media3 1.11.1.
 */
internal object TextCueVerticalPosition {
	/**
	 * The vertical settings of a cue: Media3's `Cue.line`, `Cue.lineType` and `Cue.lineAnchor`.
	 */
	data class Line(val value: Float, val type: Int, val anchor: Int) {
		companion object {
			fun of(cue: Cue) = Line(cue.line, cue.lineType, cue.lineAnchor)
		}
	}

	/**
	 * The text measurements: the height of all lines, and of the first line only (used for line-number positions).
	 */
	data class Text(val height: Int, val firstLineHeight: Int)

	/**
	 * The area cues are drawn in, in pixels.
	 */
	data class Area(val top: Int, val bottom: Int) {
		val height get() = bottom - top
	}

	/**
	 * Returns the top of the cue in pixels. A cue without a line sits at the bottom, raised by [bottomPaddingFraction] of the
	 * area's height. A cue with a line is placed by it and kept inside the area.
	 */
	fun top(line: Line, text: Text, area: Area, bottomPaddingFraction: Float): Int {
		if (line.value == Cue.DIMEN_UNSET) {
			return area.bottom - text.height - (area.height * bottomPaddingFraction).toInt()
		}

		val top = if (line.type == Cue.LINE_TYPE_FRACTION) {
			val anchorPosition = (area.height * line.value).roundToInt() + area.top
			when (line.anchor) {
				Cue.ANCHOR_TYPE_END -> anchorPosition - text.height
				Cue.ANCHOR_TYPE_MIDDLE -> (anchorPosition * 2 - text.height) / 2
				else -> anchorPosition
			}
		} else if (line.value >= 0) {
			// Line numbers count from the top
			(line.value * text.firstLineHeight).roundToInt() + area.top
		} else {
			// Negative line numbers count from the bottom
			((line.value + 1) * text.firstLineHeight).roundToInt() + area.bottom - text.height
		}

		return when {
			top + text.height > area.bottom -> area.bottom - text.height
			top < area.top -> area.top
			else -> top
		}
	}
}
