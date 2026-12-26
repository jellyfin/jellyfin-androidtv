package org.jellyfin.androidtv.ui.v2

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.navigation.RouteComposable
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.v2.composable.Navigation
import org.jellyfin.androidtv.ui.v2.composable.NavigationLayout
import org.jellyfin.androidtv.ui.v2.screen.LibrariesScreen
import org.koin.compose.koinInject

object Routes {
	const val MAIN = "/"
	const val LIBRARIES = "/libraries"
}

val routes = mapOf<String, RouteComposable>(
	Routes.MAIN to { TemporaryMainScreen() },
	Routes.LIBRARIES to { LibrariesScreen() },
)

@Composable
fun TemporaryMainScreen() {
	val userPreferences = koinInject<UserPreferences>()
	var experimentalUiEnabled by rememberPreference(userPreferences, UserPreferences.experimentalUiEnabled)

	NavigationLayout(
		navigation = { Navigation() },
	) {
		Button(
			onClick = { experimentalUiEnabled = false },
			enabled = experimentalUiEnabled
		) {
			Text("Go back to stable UI (requires app restart)")
		}
	}
}
