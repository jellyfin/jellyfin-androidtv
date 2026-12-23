package org.jellyfin.androidtv.ui.presentation

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.model.api.CollectionType

/**
 * Presenter for the library views ("My Media") row on the home screen.
 *
 * Each library is rendered as a slim, fully rounded category pill - an icon and
 * the library name - in the style of modern streaming services: dark and
 * translucent with a subtle border when idle, filled white with dark text when
 * focused. The items are the same [BaseRowItem]s used by [CardPresenter], so
 * selection and click handling in the home screen are unaffected.
 */
private const val FOCUSED_PILL_SCALE = 1.08f

class LibraryPillPresenter : Presenter() {
	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true

			setOnLongClickListener {
				context.getActivity()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) ?: false
			}
		}

		return PillViewHolder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
		if (viewHolder !is PillViewHolder) return
		if (item !is BaseRowItem) return

		viewHolder.bind(item)
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		if (viewHolder !is PillViewHolder) return

		viewHolder.unbind()
	}

	private inner class PillViewHolder(composeView: ComposeView) : ViewHolder(composeView) {
		private val _item = MutableStateFlow<BaseRowItem?>(null)
		private val _focused = MutableStateFlow(false)

		init {
			composeView.setContent {
				val item by _item.collectAsState()
				val focused by _focused.collectAsState()

				LibraryPillContent(
					item = item,
					focused = focused,
				)
			}

			_focused.value = view.isFocused
			composeView.onFocusChangeListener = { _, focused -> _focused.value = focused }
		}

		fun bind(item: BaseRowItem) {
			_item.value = item
			_focused.value = view.isFocused
		}

		fun unbind() {
			_item.value = null
			_focused.value = false
		}
	}
}

private fun BaseRowItem.libraryPillIconRes(): Int = when (baseItem?.collectionType) {
	CollectionType.MOVIES -> R.drawable.ic_movie
	CollectionType.TVSHOWS -> R.drawable.ic_tv
	CollectionType.BOXSETS -> R.drawable.ic_grid
	CollectionType.MUSIC -> R.drawable.ic_music_album
	CollectionType.MUSICVIDEOS -> R.drawable.ic_clapperboard
	CollectionType.LIVETV -> R.drawable.ic_tv_guide
	CollectionType.PLAYLISTS -> R.drawable.ic_mix
	CollectionType.PHOTOS -> R.drawable.ic_photos
	CollectionType.HOMEVIDEOS -> R.drawable.ic_camera
	CollectionType.TRAILERS -> R.drawable.ic_trailer
	else -> R.drawable.ic_folder
}

@Composable
@Stable
private fun LibraryPillContent(
	item: BaseRowItem?,
	focused: Boolean,
) {
	val context = LocalContext.current
	val name = remember(item, context) { item?.getName(context) ?: item?.getCardName(context) }
	if (item == null || name == null) return

	val iconRes = remember(item) { item.libraryPillIconRes() }
	val contentColor = if (focused) Tokens.Color.colorBluegrey950 else Tokens.Color.colorWhite

	Row(
		modifier = Modifier
			.shadow(
				elevation = if (focused) 12.dp else 0.dp,
				shape = CircleShape,
				clip = false,
			)
			.graphicsLayer {
				val scale = if (focused) FOCUSED_PILL_SCALE else 1f
				scaleX = scale
				scaleY = scale
			}
			.clip(CircleShape)
			.background(
				color = if (focused) Tokens.Color.colorWhite else Color.Black.copy(alpha = 0.45f),
				shape = CircleShape,
			)
			.border(
				width = 1.dp,
				color = if (focused) Tokens.Color.colorWhite else Tokens.Color.colorWhite.copy(alpha = 0.35f),
				shape = CircleShape,
			)
			.height(44.dp)
			.padding(horizontal = 20.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Image(
			painter = painterResource(iconRes),
			contentDescription = null,
			colorFilter = ColorFilter.tint(contentColor),
			modifier = Modifier.size(20.dp),
		)

		Text(
			text = name,
			color = contentColor,
			fontSize = 15.sp,
			fontWeight = FontWeight.Medium,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
