package org.jellyfin.androidtv.ui.playback.subtitle.secondary

import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitlePlacement.Position
import org.jellyfin.androidtv.ui.playback.subtitle.secondary.SecondarySubtitlePlacement.Primary
import kotlin.math.roundToInt

/**
 * Shows a secondary subtitle track in a second [SubtitleView], next to the primary subtitle drawn by the player.
 *
 * The second view is added right after [primaryView], in the same parent, so it covers the same area and follows the
 * player's layout changes. It uses the same [appearance] as the primary.
 *
 * Cues come from a [SubtitleCueTimeline] set with [setTimeline]. They're updated from the player's position on the main
 * thread: each update shows the cues for the current position and schedules the next one at the next cue start or end. Any
 * player event that changes the timing (play, pause, seek, speed, buffering) updates them immediately.
 *
 * The secondary is placed relative to the primary with [SecondarySubtitlePlacement]. Position tags in the secondary track
 * are ignored so it never covers the primary. Nothing is shown while [primaryMode] is [PrimaryMode.NONE].
 *
 * All methods must be called on the main thread. Call [release] before the player is released.
 */
@OptIn(UnstableApi::class)
class SecondarySubtitleRenderer(
	private val player: Player,
	private val primaryView: SubtitleView,
	private val appearance: SubtitleAppearance,
) : SecondarySubtitleController.Display {
	/**
	 * How the primary subtitle is shown.
	 */
	enum class PrimaryMode {
		/**
		 * No primary subtitle. The secondary is hidden.
		 */
		NONE,

		/**
		 * Drawn by the player in [primaryView]. Its cues are used to place the secondary.
		 */
		CUES,

		/**
		 * Drawn somewhere else, like libass or burned into the video. The secondary goes at the top.
		 */
		EXTERNAL,
	}

	private companion object {
		// Same as Media3's SubtitlePainter
		const val TEXT_PADDING_RATIO = 0.125f

		// Space between the primary and the secondary, relative to the text size
		const val GAP_RATIO = 0.25f

		// Primary cues starting above this line are signs or captions placed elsewhere, not the subtitle at the bottom
		const val BOTTOM_AREA_START = 0.5f
	}

	private val context = primaryView.context
	private val handler = Handler(Looper.getMainLooper())
	private val placement = SecondarySubtitlePlacement()
	private val view = SubtitleView(context).also(appearance::applyTo)

	// Text settings matching the ones Media3's SubtitlePainter uses for the primary, to measure its height
	private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
		typeface = appearance.style.typeface
	}
	private val spacingAdd: Float
	private val spacingMult: Float

	private var timeline: SubtitleCueTimeline<Cue>? = null
	private var primary: Primary = Primary.Empty
	private var released = false

	/**
	 * How the primary subtitle is shown. Changing it moves the secondary back to the bottom until the primary shows something.
	 */
	override var primaryMode: PrimaryMode = PrimaryMode.NONE
		set(value) {
			if (field == value) return
			field = value
			placement.reset()
			measurePrimary()
			update()
		}

	// The cue start or end the pending scheduled update is for, or null
	private var scheduledBoundaryMs: Long? = null

	private val updateRunnable = Runnable { update(scheduledBoundaryMs) }

	private val playerListener = object : Player.Listener {
		override fun onCues(cueGroup: CueGroup) {
			measurePrimary(cueGroup.cues)
			update()
		}

		override fun onIsPlayingChanged(isPlaying: Boolean) = update()

		override fun onPlaybackStateChanged(playbackState: Int) = update()

		override fun onPositionDiscontinuity(
			oldPosition: Player.PositionInfo,
			newPosition: Player.PositionInfo,
			reason: Int,
		) = update()

		override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = update()
	}

	private val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
		if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
			measurePrimary()
			update()
		}
	}

	init {
		val attributes = context.obtainStyledAttributes(
			null,
			intArrayOf(android.R.attr.lineSpacingExtra, android.R.attr.lineSpacingMultiplier),
			0,
			0,
		)
		spacingAdd = attributes.getDimensionPixelSize(0, 0).toFloat()
		spacingMult = attributes.getFloat(1, 1f)
		attributes.recycle()

		val parent = primaryView.parent as ViewGroup
		parent.addView(
			view,
			parent.indexOfChild(primaryView) + 1,
			ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
		)
		view.addOnLayoutChangeListener(layoutListener)
		player.addListener(playerListener)
	}

	/**
	 * Shows the cues of [timeline], or nothing when it's null. A new timeline starts at the bottom until the primary shows
	 * something.
	 */
	override fun setTimeline(timeline: SubtitleCueTimeline<Cue>?) {
		if (released) return
		this.timeline = timeline
		placement.reset()
		update()
	}

	/**
	 * Stops updating, removes the second view and stops listening to the player.
	 */
	fun release() {
		if (released) return
		released = true
		handler.removeCallbacks(updateRunnable)
		player.removeListener(playerListener)
		view.removeOnLayoutChangeListener(layoutListener)
		view.setCues(emptyList())
		(view.parent as? ViewGroup)?.removeView(view)
		timeline = null
	}

	/**
	 * Shows the cues for the current position and schedules the next update at the next cue start or end, while playing.
	 *
	 * [boundaryMs] is the cue start or end a scheduled update was scheduled for. See [SubtitleUpdateSchedule.positionFor].
	 */
	private fun update(boundaryMs: Long? = null) {
		handler.removeCallbacks(updateRunnable)
		scheduledBoundaryMs = null
		if (released) return

		val timeline = timeline
		if (timeline == null || primaryMode == PrimaryMode.NONE) {
			view.setCues(emptyList())
			return
		}

		val positionMs = SubtitleUpdateSchedule.positionFor(player.currentPosition, boundaryMs)
		val position = placement.place(primary, appearance.bottomPaddingFraction, gapFraction())
		view.setCues(positioned(timeline.cuesAt(positionMs), position))

		// While paused or buffering the cues stay as they are, until the next player event
		if (!player.isPlaying) return
		val nextBoundaryMs = timeline.nextBoundaryAfter(positionMs) ?: return
		val next = SubtitleUpdateSchedule.next(positionMs, nextBoundaryMs, player.playbackParameters.speed)
		scheduledBoundaryMs = next.boundaryMs
		handler.postDelayed(updateRunnable, next.delayMs)
	}

	/**
	 * Combines [cues] into a single cue at [position], so overlapping cues are stacked as lines instead of drawn over each
	 * other, and any position from the track itself is dropped.
	 */
	private fun positioned(cues: List<Cue>, position: Position): List<Cue> {
		val texts = cues.mapNotNull { cue -> cue.text?.takeIf { it.isNotBlank() } }
		if (texts.isEmpty()) return emptyList()

		val text = texts.singleOrNull() ?: SpannableStringBuilder().apply {
			texts.forEachIndexed { index, cueText ->
				if (index > 0) append('\n')
				append(cueText)
			}
		}

		val cue = Cue.Builder().setText(text).apply {
			when (position) {
				is Position.Above -> setLine(position.lineFraction, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END)
				is Position.Below -> setLine(position.lineFraction, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
			}
		}.build()

		return listOf(cue)
	}

	private fun gapFraction(): Float {
		val areaHeight = primaryView.height - primaryView.paddingTop - primaryView.paddingBottom
		if (areaHeight <= 0) return 0f
		return appearance.textSizePx(context) * GAP_RATIO / areaHeight
	}

	/**
	 * Finds where the primary subtitle is on screen from its [cues], doing the same layout as Media3's SubtitlePainter.
	 */
	private fun measurePrimary(cues: List<Cue> = player.currentCues.cues) {
		primary = when (primaryMode) {
			PrimaryMode.NONE -> Primary.Empty
			PrimaryMode.EXTERNAL -> Primary.External
			PrimaryMode.CUES -> measurePrimaryCues(cues)
		}
	}

	private fun measurePrimaryCues(cues: List<Cue>): Primary {
		val left = primaryView.paddingLeft
		val top = primaryView.paddingTop
		val right = primaryView.width - primaryView.paddingRight
		val bottom = primaryView.height - primaryView.paddingBottom
		if (right <= left || bottom <= top) return Primary.Empty

		val area = Area(left, top, right, bottom)
		val bottomAreaStart = top + area.height * BOTTOM_AREA_START
		val cueTop = cues
			.mapNotNull { cue -> if (cue.bitmap != null) bitmapTop(cue, area) else textTop(cue, area) }
			.filter { it >= bottomAreaStart }
			.minOrNull() ?: return Primary.Empty

		return Primary.Bottom((cueTop - top).toFloat() / area.height)
	}

	private data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
		val width get() = right - left
		val height get() = bottom - top
	}

	/**
	 * Returns the top of a text cue, like SubtitlePainter.setupTextLayout. Cues with their own line (mov_text always has one)
	 * are placed by it.
	 */
	private fun textTop(cue: Cue, area: Area): Int? {
		val text = cue.text?.takeIf { it.isNotBlank() } ?: return null

		val defaultTextSizePx = appearance.textSizePx(context)
		textPaint.textSize = defaultTextSizePx

		val paddingX = (defaultTextSizePx * TEXT_PADDING_RATIO).roundToInt()
		var availableWidth = area.width - paddingX * 2
		if (cue.size != Cue.DIMEN_UNSET) availableWidth = (availableWidth * cue.size).toInt()
		if (availableWidth <= 0) return null

		val cueTextSizePx = resolveTextSize(cue.textSizeType, cue.textSize, primaryView.height, area.height)
		val sizedText = if (cueTextSizePx > 0) {
			SpannableStringBuilder(text).apply {
				setSpan(AbsoluteSizeSpan(cueTextSizePx.toInt()), 0, length, Spanned.SPAN_PRIORITY)
			}
		} else {
			text
		}

		@Suppress("DEPRECATION")
		val layout = StaticLayout(sizedText, textPaint, availableWidth, Layout.Alignment.ALIGN_CENTER, spacingMult, spacingAdd, true)

		return TextCueVerticalPosition.top(
			line = TextCueVerticalPosition.Line.of(cue),
			text = TextCueVerticalPosition.Text(
				height = layout.height,
				firstLineHeight = layout.getLineBottom(0) - layout.getLineTop(0),
			),
			area = TextCueVerticalPosition.Area(area.top, area.bottom),
			bottomPaddingFraction = appearance.bottomPaddingFraction,
		)
	}

	/**
	 * Returns the top of a bitmap cue, like SubtitlePainter.setupBitmapLayout.
	 */
	private fun bitmapTop(cue: Cue, area: Area): Int? {
		val bitmap = cue.bitmap ?: return null
		if (cue.line == Cue.DIMEN_UNSET || cue.size == Cue.DIMEN_UNSET || bitmap.width == 0) return null

		val anchorY = area.top + area.height * cue.line
		val width = (area.width * cue.size).roundToInt()
		val height = if (cue.bitmapHeight != Cue.DIMEN_UNSET) {
			(area.height * cue.bitmapHeight).roundToInt()
		} else {
			(width * (bitmap.height.toFloat() / bitmap.width)).roundToInt()
		}

		return when (cue.lineAnchor) {
			Cue.ANCHOR_TYPE_END -> anchorY - height
			Cue.ANCHOR_TYPE_MIDDLE -> anchorY - height / 2
			else -> anchorY
		}.roundToInt()
	}

	/**
	 * Returns a cue's own text size in pixels, like SubtitleViewUtils.resolveTextSize.
	 */
	private fun resolveTextSize(type: Int, size: Float, viewHeight: Int, areaHeight: Int): Float = when {
		size == Cue.DIMEN_UNSET -> Cue.DIMEN_UNSET
		type == Cue.TEXT_SIZE_TYPE_ABSOLUTE -> size
		type == Cue.TEXT_SIZE_TYPE_FRACTIONAL -> size * viewHeight
		type == Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING -> size * areaHeight
		else -> Cue.DIMEN_UNSET
	}
}
