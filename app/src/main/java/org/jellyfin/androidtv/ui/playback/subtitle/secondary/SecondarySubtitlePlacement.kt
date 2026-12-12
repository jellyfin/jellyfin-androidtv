package org.jellyfin.androidtv.ui.playback.subtitle.secondary

/**
 * Decides where the secondary subtitle goes, based on where the primary subtitle is on screen.
 *
 * Positions are fractions of the subtitle area's height, from 0 at the top to 1 at the bottom, like Media3's
 * `Cue.LINE_TYPE_FRACTION`.
 *
 * - When the primary shows text or images at the bottom, the secondary goes directly above them, [gapFraction] higher.
 * - When the primary shows nothing, the secondary keeps its last position so it doesn't jump between primary lines. Before
 *   any primary has been seen, it goes at the bottom, where the primary would be.
 * - When the primary is drawn outside the subtitle view (libass, or burned into the video), its position is unknown and the
 *   secondary goes at the top.
 */
class SecondarySubtitlePlacement {
	/**
	 * Where the primary subtitle is on screen.
	 */
	sealed interface Primary {
		/**
		 * Nothing at the bottom of the screen.
		 */
		data object Empty : Primary

		/**
		 * Text or images at the bottom of the screen, with their top edge at [topFraction].
		 */
		data class Bottom(val topFraction: Float) : Primary

		/**
		 * Drawn outside the subtitle view, at an unknown position.
		 */
		data object External : Primary
	}

	/**
	 * Where to draw the secondary subtitle.
	 */
	sealed interface Position {
		/**
		 * With its bottom edge at [lineFraction].
		 */
		data class Above(val lineFraction: Float) : Position

		/**
		 * With its top edge at [lineFraction].
		 */
		data class Below(val lineFraction: Float) : Position
	}

	private var heldLineFraction: Float? = null

	/**
	 * Returns where to draw the secondary subtitle for [primary]. [bottomPaddingFraction] is the subtitle bottom padding from the
	 * user's preferences, and [gapFraction] is the space to leave between the primary and the secondary.
	 */
	fun place(primary: Primary, bottomPaddingFraction: Float, gapFraction: Float): Position = when (primary) {
		is Primary.Bottom -> {
			val line = (primary.topFraction - gapFraction).coerceIn(0f, 1f)
			heldLineFraction = line
			Position.Above(line)
		}

		Primary.Empty -> Position.Above(heldLineFraction ?: (1f - bottomPaddingFraction).coerceIn(0f, 1f))

		Primary.External -> Position.Below(bottomPaddingFraction.coerceIn(0f, 1f))
	}

	/**
	 * Forgets the last position, so the secondary goes at the bottom until the primary shows something again. Used when the
	 * secondary track or the primary changes.
	 */
	fun reset() {
		heldLineFraction = null
	}
}
