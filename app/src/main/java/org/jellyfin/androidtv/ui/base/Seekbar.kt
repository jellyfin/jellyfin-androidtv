package org.jellyfin.androidtv.ui.base

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Immutable
data class SeekbarColors(
	val backgroundColor: Color,
	val bufferColor: Color,
	val progressColor: Color,
	val knobColor: Color,
)

object SeekbarDefaults {
	@ReadOnlyComposable
	@Composable
	fun colors(
		backgroundColor: Color = JellyfinTheme.colorScheme.rangeControlBackground,
		bufferColor: Color = JellyfinTheme.colorScheme.seekbarBuffer,
		progressColor: Color = JellyfinTheme.colorScheme.rangeControlFill,
		knobColor: Color = JellyfinTheme.colorScheme.rangeControlKnob,
	) = SeekbarColors(
		backgroundColor = backgroundColor,
		bufferColor = bufferColor,
		progressColor = progressColor,
		knobColor = knobColor,
	)
}

@Composable
fun Seekbar(
	modifier: Modifier = Modifier,
	interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
	progress: () -> Duration = { Duration.ZERO },
	buffer: () -> Duration = { Duration.ZERO },
	duration: Duration,
	seekForwardAmount: Duration = duration / 100,
	seekRewindAmount: Duration = duration / 100,
	onScrubbing: ((scrubbing: Boolean) -> Unit)? = null,
	onSeek: ((progress: Duration) -> Unit)? = null,
	enabled: Boolean = true,
	colors: SeekbarColors = SeekbarDefaults.colors(),
	boundaries: List<Duration> = emptyList(),
) {
	SeekbarImpl(
		modifier = modifier,
		interactionSource = interactionSource,
		progress = progress,
		buffer = buffer,
		range = Duration.ZERO..duration.coerceAtLeast(Duration.ZERO),
		seekForward = { it + seekForwardAmount },
		seekRewind = { it - seekRewindAmount },
		toFraction = { position ->
			when (position) {
				Duration.ZERO -> 0.0
				duration -> 1.0
				else -> position / duration
			}
		},
		onScrubbing = onScrubbing,
		onSeek = onSeek,
		enabled = enabled,
		colors = colors,
		boundaries = boundaries,
	)
}

@Composable
fun Seekbar(
	modifier: Modifier = Modifier,
	interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
	progress: () -> Float = { 0f },
	buffer: () -> Float = { 0f },
	seekForwardAmount: Float = 0.01f,
	seekRewindAmount: Float = 0.01f,
	onScrubbing: ((scrubbing: Boolean) -> Unit)? = null,
	onSeek: ((progress: Float) -> Unit)? = null,
	enabled: Boolean = true,
	colors: SeekbarColors = SeekbarDefaults.colors(),
	boundaries: List<Float> = emptyList(),
) {
	SeekbarImpl(
		modifier = modifier,
		interactionSource = interactionSource,
		progress = progress,
		buffer = buffer,
		range = 0f..1f,
		seekForward = { it + seekForwardAmount },
		seekRewind = { it - seekRewindAmount },
		toFraction = Float::toDouble,
		onScrubbing = onScrubbing,
		onSeek = onSeek,
		enabled = enabled,
		colors = colors,
		boundaries = boundaries,
	)
}

@Composable
private fun <T : Comparable<T>> SeekbarImpl(
	modifier: Modifier,
	interactionSource: MutableInteractionSource,
	progress: () -> T,
	buffer: () -> T,
	range: ClosedRange<T>,
	seekForward: (T) -> T,
	seekRewind: (T) -> T,
	toFraction: (T) -> Double,
	onScrubbing: ((scrubbing: Boolean) -> Unit)?,
	onSeek: ((progress: T) -> Unit)?,
	enabled: Boolean,
	colors: SeekbarColors,
	boundaries: List<T>,
) {
	val coroutineScope = rememberCoroutineScope()
	val focused by interactionSource.collectIsFocusedAsState()
	var progressOverride by remember { mutableStateOf<T?>(null) }
	val knobAlpha by animateFloatAsState(if (focused) 1f else 0f)
	var scrubCancelJob by remember { mutableStateOf<Job?>(null) }
	val segmentEnds = remember(boundaries, range) {
		boundaries
			// Remove boundaries at or outside the range endpoints
			.filter { it > range.start && it < range.endInclusive }
			// Remove duplicates
			.distinct()
			// Sort by lowest to highest
			.sorted()
			// Add end value
			.plus(range.endInclusive)
	}

	Box(
		modifier = modifier
			.onKeyEvent {
				if (!enabled) return@onKeyEvent false

				val isForward = it.key == Key.DirectionRight
				val isRewind = it.key == Key.DirectionLeft
				val isScrubbing = isForward || isRewind
				val isKeyUp = it.type == KeyEventType.KeyUp
				val isKeyDown = it.type == KeyEventType.KeyDown

				val currentProgress = (progressOverride ?: progress()).coerceIn(range)
				val newProgress = when {
					isKeyDown && isForward -> {
						val nextBoundary = segmentEnds.firstOrNull { boundary -> boundary > currentProgress } ?: range.endInclusive
						seekForward(currentProgress).coerceIn(range.start, nextBoundary)
					}

					isKeyDown && isRewind -> {
						val previousBoundary = segmentEnds.lastOrNull { boundary -> boundary < currentProgress } ?: range.start
						seekRewind(currentProgress).coerceIn(previousBoundary, range.endInclusive)
					}

					else -> currentProgress
				}

				if (isScrubbing && isKeyDown && onScrubbing != null) {
					scrubCancelJob?.cancel()
					onScrubbing(true)
				}

				if (currentProgress != newProgress) {
					progressOverride = newProgress
					if (onSeek != null) onSeek(newProgress)
				}

				if (isScrubbing && isKeyUp && onScrubbing != null) {
					scrubCancelJob?.cancel()
					scrubCancelJob = coroutineScope.launch {
						delay(300.milliseconds)
						onScrubbing(false)
						progressOverride = null
					}
				}

				return@onKeyEvent isScrubbing
			}
			.focusable(interactionSource = interactionSource, enabled = enabled)
			.drawWithContent {
				val barCornerRadius = CornerRadius(size.minDimension, size.minDimension)
				val halfSegmentGap = 1.dp.toPx()
				val visibleProgress = (progressOverride ?: progress()).coerceIn(range)
				val bufferX = (toFraction(buffer().coerceIn(range)) * size.width).toFloat()
				val progressX = (toFraction(visibleProgress) * size.width).toFloat()

				var startX = 0f
				for (segmentEnd in segmentEnds) {
					val lastSegment = segmentEnd == range.endInclusive
					val endX = if (lastSegment) size.width else (toFraction(segmentEnd) * size.width).toFloat()
					val gapInset = minOf(halfSegmentGap, (endX - startX) / 4f)
					val left = if (startX == 0f) startX else startX + gapInset
					val right = if (lastSegment) endX else endX - gapInset
					startX = endX

					val segmentWidth = right - left
					// Skip invisible segments
					if (segmentWidth <= 0f) continue

					val topLeft = Offset(x = left, y = 0f)
					drawRoundRect(
						color = colors.backgroundColor,
						topLeft = topLeft,
						size = size.copy(width = segmentWidth),
						cornerRadius = barCornerRadius,
					)

					val bufferWidth = minOf(bufferX, right) - left
					if (bufferWidth > 0f) {
						drawRoundRect(
							color = colors.bufferColor,
							topLeft = topLeft,
							size = size.copy(width = bufferWidth),
							cornerRadius = barCornerRadius,
						)
					}

					val progressWidth = minOf(progressX, right) - left
					if (progressWidth > 0f) {
						drawRoundRect(
							color = colors.progressColor,
							topLeft = topLeft,
							size = size.copy(width = progressWidth),
							cornerRadius = barCornerRadius,
						)
					}
				}

				// Progress knob
				drawCircle(
					color = colors.knobColor,
					alpha = knobAlpha,
					center = center.copy(
						x = progressX,
					),
					radius = size.minDimension * 2,
				)
			}
	)
}
