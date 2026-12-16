package org.jellyfin.androidtv.ui.pin

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ProfileLockRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import kotlin.math.roundToInt

private val KeyWidth = 72.dp
private val KeyHeight = 48.dp
private val KeySpacing = 8.dp
private val ArrowSize = 8.dp
private val ArrowSpace = 24.dp
private const val InitialRow = 1

enum class PinEntryStatus {
	ENTERING,
	CHECKING,
	ACCEPTED,
	REJECTED,
}

private class PinKey(
	val label: String,
	val icon: Int? = null,
	val onPress: () -> Unit,
)

/**
 * Number pad for a remote control. Up and down choose a row, then left, OK and right press its keys.
 *
 * @param length Submits as soon as this many digits are entered, or shows a confirm key when null.
 */
@Composable
fun PinEntry(
	length: Int?,
	onSubmit: (pin: String) -> Unit,
	modifier: Modifier = Modifier,
	status: PinEntryStatus = PinEntryStatus.ENTERING,
	enabled: Boolean = true,
) {
	val focusRequester = remember { FocusRequester() }
	val shake = remember { Animatable(0f) }
	var pin by remember { mutableStateOf("") }
	var submitted by remember { mutableStateOf(false) }
	val busy = status == PinEntryStatus.CHECKING || status == PinEntryStatus.ACCEPTED

	fun clearSubmitted() {
		if (submitted) pin = ""
		submitted = false
	}

	fun submit() {
		submitted = true
		onSubmit(pin)
	}

	fun addDigit(digit: Int) {
		if (!enabled || busy) return
		clearSubmitted()
		if (pin.length >= (length ?: ProfileLockRepository.PIN_LENGTH.last)) return
		pin += digit
		if (pin.length == length) submit()
	}

	fun removeDigit() {
		if (busy) return
		clearSubmitted()
		pin = pin.dropLast(1)
	}

	fun digitKey(digit: Int) = PinKey(digit.toString()) { addDigit(digit) }
	val deleteKey = PinKey(stringResource(R.string.pin_delete_digit), R.drawable.ic_backspace, ::removeDigit)
	val confirmKey = PinKey(stringResource(R.string.lbl_ok), R.drawable.ic_check) {
		if (enabled && !busy && pin.length in ProfileLockRepository.PIN_LENGTH) submit()
	}.takeIf { length == null }

	LaunchedEffect(status) {
		if (status == PinEntryStatus.REJECTED) shake.animateTo(0f, keyframes {
			durationMillis = 400
			for (step in 1..7) (if (step % 2 == 0) 12f else -12f) at step * 50
		})
		if (!busy) clearSubmitted()
	}

	Column(
		modifier = modifier.onKeyEvent { event ->
			val digit = event.key.nativeKeyCode.toDigit()
			when {
				event.type != KeyEventType.KeyDown -> false
				digit != null -> true.also { addDigit(digit) }
				event.key.nativeKeyCode == KeyEvent.KEYCODE_DEL -> true.also { removeDigit() }
				else -> false
			}
		},
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		PinDots(
			filled = pin.length,
			total = length ?: ProfileLockRepository.PIN_LENGTH.last,
			status = if (submitted) status else PinEntryStatus.ENTERING,
			modifier = Modifier.offset { IntOffset(shake.value.dp.toPx().roundToInt(), 0) },
		)
		Spacer(Modifier.height(KeySpacing * 2))

		Box(contentAlignment = Alignment.Center) {
			PinPad(
				rows = listOf(
					(1..3).map(::digitKey),
					(4..6).map(::digitKey),
					(7..9).map(::digitKey),
					listOf(deleteKey, digitKey(0), confirmKey),
				),
				busy = busy,
				focusRequester = focusRequester,
			)
			if (busy) PinProgress(accepted = status == PinEntryStatus.ACCEPTED)
		}
	}

	LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
}

@Composable
private fun PinDots(
	filled: Int,
	total: Int,
	status: PinEntryStatus,
	modifier: Modifier = Modifier,
) {
	val description = stringResource(R.string.pin_digits_entered, filled, total)
	val color by animateColorAsState(
		when (status) {
			PinEntryStatus.ACCEPTED -> JellyfinTheme.colorScheme.selectionControlActive
			PinEntryStatus.REJECTED -> JellyfinTheme.colorScheme.recording
			else -> JellyfinTheme.colorScheme.onBackground
		}
	)

	Row(
		modifier = modifier.semantics {
			contentDescription = description
			liveRegion = LiveRegionMode.Polite
		},
		horizontalArrangement = Arrangement.spacedBy(12.dp),
	) {
		repeat(total) { index ->
			Box(
				modifier = Modifier
					.size(14.dp)
					.border(2.dp, color, CircleShape)
					.then(if (index < filled) Modifier.background(color, CircleShape) else Modifier)
			)
		}
	}
}

@Composable
private fun PinPad(
	rows: List<List<PinKey?>>,
	busy: Boolean,
	focusRequester: FocusRequester,
) {
	val alpha by animateFloatAsState(if (busy) 0f else 1f)

	// The D-pad is physical, so the keys keep their side in right-to-left languages
	CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
		Column(
			modifier = Modifier.alpha(alpha),
			horizontalAlignment = Alignment.CenterHorizontally,
		) {
			rows.forEachIndexed { index, keys -> PinRow(keys, busy, if (index == InitialRow) Modifier.focusRequester(focusRequester) else Modifier) }
			Spacer(Modifier.height(KeySpacing))
			Text(
				text = stringResource(R.string.pin_hint),
				fontSize = 14.sp,
				color = JellyfinTheme.colorScheme.listCaption,
			)
		}
	}
}

@Composable
private fun PinProgress(accepted: Boolean) = Box(contentAlignment = Alignment.Center) {
	CircularProgressIndicator(
		modifier = Modifier.size(64.dp),
		color = JellyfinTheme.colorScheme.selectionControlActive,
	)
	if (accepted) Icon(
		imageVector = ImageVector.vectorResource(R.drawable.ic_check),
		contentDescription = null,
		modifier = Modifier.size(32.dp),
		tint = JellyfinTheme.colorScheme.selectionControlActive,
	)
}

@Composable
private fun PinRow(
	keys: List<PinKey?>,
	busy: Boolean,
	modifier: Modifier = Modifier,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val arrowColor = if (focused) JellyfinTheme.colorScheme.onBackground else Color.Transparent

	Row(
		modifier = modifier
			.semantics { contentDescription = keys.filterNotNull().joinToString { it.label } }
			.onKeyEvent { event ->
				val position = event.key.nativeKeyCode.toKeyPosition()
				when {
					position != null -> {
						if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) keys[position]?.onPress()
						true
					}
					else -> busy && event.key.nativeKeyCode in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
				}
			}
			.focusable(interactionSource = interactionSource)
			.drawBehind {
				drawArrow(arrowColor, tipX = ArrowSize.toPx(), direction = -1)
				if (keys.last() != null) drawArrow(arrowColor, tipX = size.width - ArrowSize.toPx(), direction = 1)
			}
			.padding(horizontal = ArrowSpace, vertical = KeySpacing / 2),
		horizontalArrangement = Arrangement.spacedBy(KeySpacing),
	) {
		for (key in keys) {
			if (key == null) Spacer(Modifier.size(KeyWidth, KeyHeight))
			else PinKeyButton(key, focused)
		}
	}
}

@Composable
private fun PinKeyButton(key: PinKey, rowFocused: Boolean) {
	val colors = JellyfinTheme.colorScheme
	val contentColor = if (rowFocused) colors.onButtonFocused else colors.onButton

	Box(
		modifier = Modifier
			.size(KeyWidth, KeyHeight)
			.clip(CircleShape)
			.background(if (rowFocused) colors.buttonFocused else colors.button)
			.focusProperties { canFocus = false }
			.clickable(onClick = key.onPress),
		contentAlignment = Alignment.Center,
	) {
		if (key.icon == null) Text(key.label, fontSize = 20.sp, color = contentColor)
		else Icon(
			imageVector = ImageVector.vectorResource(key.icon),
			contentDescription = key.label,
			tint = contentColor,
		)
	}
}

private fun DrawScope.drawArrow(color: Color, tipX: Float, direction: Int) {
	val length = ArrowSize.toPx() * direction
	val tip = Offset(tipX, center.y)
	drawPath(
		path = Path().apply {
			moveTo(tip.x, tip.y)
			lineTo(tip.x - length, tip.y - ArrowSize.toPx())
			lineTo(tip.x - length, tip.y + ArrowSize.toPx())
			close()
		},
		color = color,
	)
}

private fun Int.toKeyPosition() = when (this) {
	KeyEvent.KEYCODE_DPAD_LEFT -> 0
	KeyEvent.KEYCODE_DPAD_CENTER,
	KeyEvent.KEYCODE_ENTER,
	KeyEvent.KEYCODE_NUMPAD_ENTER -> 1
	KeyEvent.KEYCODE_DPAD_RIGHT -> 2
	else -> null
}

private fun Int.toDigit() = when (this) {
	in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> this - KeyEvent.KEYCODE_0
	in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> this - KeyEvent.KEYCODE_NUMPAD_0
	else -> null
}
