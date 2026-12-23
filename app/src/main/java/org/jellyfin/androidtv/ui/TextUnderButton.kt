package org.jellyfin.androidtv.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.TextUnderButtonBinding
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.dp

class TextUnderButton @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
	defStyleRes: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr, defStyleRes) {
	val binding = TextUnderButtonBinding.inflate(LayoutInflater.from(context), this, true)

	init {
		isFocusable = true
		isFocusableInTouchMode = true
		descendantFocusability = FOCUS_BLOCK_DESCENDANTS
		if (AndroidVersion.isAtLeastO) defaultFocusHighlightEnabled = false
	}

	private var primary = false

	/**
	 * The primary action (Play, or Resume when a resume point exists) renders
	 * as a prominent white pill with a dark icon and label. All other actions
	 * keep the translucent dark pill. Presentation only - clicks, focus and
	 * activated state are unchanged.
	 */
	fun setPrimary(primary: Boolean) {
		this.primary = primary
		val root = binding.root
		if (primary) {
			root.background = ContextCompat.getDrawable(context, R.drawable.button_pill_primary_back)
			root.setPadding(18.dp(context), 11.dp(context), 20.dp(context), 11.dp(context))
			val darkForeground = AppCompatResources.getColorStateList(context, R.color.button_pill_primary_text)
			binding.label.setTextColor(darkForeground)
			binding.imageButton.imageTintList = darkForeground
			binding.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
			binding.label.setTypeface(binding.label.typeface, Typeface.BOLD)
		} else {
			root.background = ContextCompat.getDrawable(context, R.drawable.button_pill_back)
			root.setPadding(14.dp(context), 9.dp(context), 14.dp(context), 9.dp(context))
			binding.label.setTextColor(AppCompatResources.getColorStateList(context, R.drawable.button_default_text))
			binding.imageButton.imageTintList = AppCompatResources.getColorStateList(context, R.drawable.button_icon_tint)
			binding.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
			binding.label.setTypeface(binding.label.typeface, Typeface.NORMAL)
		}
	}

	override fun onFocusChanged(hasFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
		super.onFocusChanged(hasFocus, direction, previouslyFocusedRect)
		val scale = if (hasFocus) 1.03f else 1f
		animate().scaleX(scale).scaleY(scale).setDuration(150).start()
	}

	fun setLabel(text: String?) {
		binding.label.isVisible = text != null
		binding.label.text = text
		binding.imageButton.contentDescription = text
	}

	fun setIcon(@DrawableRes resource: Int, maxHeight: Int? = null) {
		binding.imageButton.setImageResource(resource)
		binding.imageButton.maxHeight = maxHeight ?: Int.MAX_VALUE
	}

	fun setPadding(padding: Int?) {
		binding.imageButton.setPadding(padding?.dp(context) ?: 0)
	}

	companion object {
		@JvmStatic
		@Suppress("LongParameterList")
		fun create(
			context: Context,
			@DrawableRes icon: Int,
			maxHeight: Int? = null,
			padding: Int? = null,
			label: String? = null,
			onClickListener: OnClickListener
		) = TextUnderButton(context).apply {
			setLabel(label)
			setIcon(icon, maxHeight)
			setPadding(padding)
			setOnClickListener(onClickListener)
		}
	}
}
