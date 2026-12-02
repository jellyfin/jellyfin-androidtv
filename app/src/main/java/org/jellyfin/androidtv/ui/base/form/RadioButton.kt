package org.jellyfin.androidtv.ui.base.form

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme

@Composable
fun RadioButton(
	checked: Boolean,
	modifier: Modifier = Modifier,
	shape: Shape = CircleShape,
	containerColor: Color = JellyfinTheme.colorScheme.selectionControl,
	activeContainerColor: Color = JellyfinTheme.colorScheme.selectionControlActive,
	contentColor: Color = JellyfinTheme.colorScheme.onSelectionControl,
) {
	val transition = updateTransition(checked, label = "Radio button")
	val backgroundColor by transition.animateColor(label = "Background color") { checked ->
		if (checked) activeContainerColor else activeContainerColor.copy(alpha = 0f)
	}
	val borderColor by transition.animateColor(label = "Border color") { checked ->
		if (checked) containerColor.copy(alpha = 0f) else containerColor
	}
	val checkmarkAlpha by transition.animateFloat(label = "Checkmark alpha") { checked ->
		if (checked) 1f else 0f
	}

	Box(
		modifier = modifier
			.defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
			.background(backgroundColor, shape)
			.border(2.dp, borderColor, shape),
	) {
		Icon(
			painter = painterResource(R.drawable.ic_check),
			tint = contentColor,
			contentDescription = null,
			modifier = Modifier
				.matchParentSize()
				.graphicsLayer {
					alpha = checkmarkAlpha
				}
				.padding(3.dp),
		)
	}
}
