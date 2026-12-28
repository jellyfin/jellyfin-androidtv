package org.jellyfin.androidtv.ui.base.indication

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.CacheDrawModifierNode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.ceil

data class FocusBorderIndication(
	val width: Dp,
	val color: Color,
	val shape: Shape,
) : IndicationNodeFactory {
	override fun create(
		interactionSource: InteractionSource,
	): DelegatableNode = FocusBorderIndicationNode(
		interactionSource = interactionSource,
		width = width,
		color = color,
		shape = shape,
	)
}

private class FocusBorderIndicationNode(
	private val interactionSource: InteractionSource,
	width: Dp,
	color: Color,
	shape: Shape,
) : DelegatingNode() {
	private var focused by mutableStateOf(false)

	init {
		delegate(CacheDrawModifierNode {
			val outline = shape.createOutline(size, layoutDirection, this)
			val path = if (outline is Outline.Generic) outline.path else Path().apply { addOutline(outline) }
			val widthPx = if (width == Dp.Hairline) 1f else ceil(width.toPx())
			val stroke = Stroke(widthPx * 2)

			onDrawWithContent {
				drawContent()

				if (focused && widthPx > 0f) {
					clipPath(path) {
						drawPath(path, color, style = stroke)
					}
				}
			}
		})
	}

	override fun onAttach() {
		coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
			val focusInteractions = mutableSetOf<FocusInteraction.Focus>()
			interactionSource.interactions.collect { interaction ->
				when (interaction) {
					is FocusInteraction.Focus -> focusInteractions.add(interaction)
					is FocusInteraction.Unfocus -> focusInteractions.remove(interaction.focus)
					else -> return@collect
				}
				focused = focusInteractions.isNotEmpty()
			}
		}
	}

	override fun onDetach() {
		focused = false
	}
}
