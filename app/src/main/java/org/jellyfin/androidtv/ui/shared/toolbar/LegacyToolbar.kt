package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.ui.platform.ComposeView
import java.util.UUID
import org.jellyfin.androidtv.ui.base.JellyfinTheme

/**
 * Attaches the Compose [MainToolbar] to a [ComposeView] hosted by a legacy
 * (View-based) fragment, so browsing screens built on the old layouts get the
 * same top toolbar as the Compose screens. [activeLibraryViewId] highlights
 * the library button matching the view being browsed, when applicable.
 */
object LegacyToolbar {
	@JvmStatic
	@JvmOverloads
	fun attach(composeView: ComposeView, activeLibraryViewId: UUID? = null) {
		composeView.setContent {
			JellyfinTheme {
				MainToolbar(activeLibraryViewId = activeLibraryViewId)
			}
		}
	}
}
