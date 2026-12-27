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
import kotlin.time.times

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
	progress: Duration = Duration.ZERO,
	buffer: Duration = Duration.ZERO,
	duration: Duration = Duration.ZERO,
	seekForwardAmount: Duration = duration / 100,
	seekRewindAmount: Duration = duration / 100,
	onScrubbing: ((scrubbing: Boolean) -> Unit)? = null,
	onSeek: ((progress: Duration) -> Unit)? = null,
	enabled: Boolean = true,
	colors: SeekbarColors = SeekbarDefaults.colors(),
	boundaries: List<Duration> = emptyList(),
) {
	val durationMs = duration.inWholeMilliseconds.toFloat().coerceAtLeast(1f)
	val progressPercentage = progress.inWholeMilliseconds.toFloat() / durationMs
	val bufferPercentage = buffer.inWholeMilliseconds.toFloat() / durationMs
	val seekForwardPercentage = seekForwardAmount.inWholeMilliseconds.toFloat() / durationMs
	val seekRewindPercentage = seekRewindAmount.inWholeMilliseconds.toFloat() / durationMs
	val boundariesPercentage = remember(boundaries, durationMs) {
		boundaries.map { it.inWholeMilliseconds.toFloat() / durationMs }
	}

	Seekbar(
		modifier = modifier,
		interactionSource = interactionSource,
		progress = progressPercentage,
		buffer = bufferPercentage,
		seekForwardAmount = seekForwardPercentage,
		seekRewindAmount = seekRewindPercentage,
		onScrubbing = onScrubbing,
		onSeek = if (onSeek == null) null else { progress -> onSeek(progress.toDouble() * duration) },
		enabled = enabled,
		colors = colors,
		boundaries = boundariesPercentage,
	)
}

@Composable
fun Seekbar(
	modifier: Modifier = Modifier,
	interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
	progress: Float = 0f,
	buffer: Float = 0f,
	seekForwardAmount: Float = 0.01f,
	seekRewindAmount: Float = 0.01f,
	onScrubbing: ((scrubbing: Boolean) -> Unit)? = null,
	onSeek: ((progress: Float) -> Unit)? = null,
	enabled: Boolean = true,
	colors: SeekbarColors = SeekbarDefaults.colors(),
	boundaries: List<Float> = emptyList(),
) {
	val coroutineScope = rememberCoroutineScope()
	val focused by interactionSource.collectIsFocusedAsState()
	var progressOverride by remember { mutableStateOf<Float?>(null) }
	val visibleProgress = progressOverride ?: progress
	val knobAlpha by animateFloatAsState(if (focused) 1f else 0f)
	var scrubCancelJob by remember { mutableStateOf<Job?>(null) }
	val segmentEnds = remember(boundaries) {
		boundaries
			// Remvoe invalid boundaries (not >0% or <100%)
			.filter { it > 0f && it < 1f }
			// Remove duplicates
			.distinct()
			// Sort by lowest to highest
			.sorted()
			// Add end value
			.plus(1f)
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

				val currentProgress = progressOverride ?: progress
				val newProgress = when {
					isKeyDown && isForward -> {
						val nextBoundary = segmentEnds.firstOrNull { boundary -> boundary > currentProgress } ?: 1f
						(currentProgress + seekForwardAmount).coerceAtMost(nextBoundary)
					}

					isKeyDown && isRewind -> {
						val previousBoundary = segmentEnds.lastOrNull { boundary -> boundary < currentProgress } ?: 0f
						(currentProgress - seekRewindAmount).coerceAtLeast(previousBoundary)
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
				val bufferX = buffer * size.width
				val progressX = visibleProgress * size.width

				var startX = 0f
				for (segmentEnd in segmentEnds) {
					val endX = segmentEnd * size.width
					val gapInset = minOf(halfSegmentGap, (endX - startX) / 4f)
					val left = if (startX == 0f) startX else startX + gapInset
					val right = if (segmentEnd == 1f) endX else endX - gapInset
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
