package org.jellyfin.androidtv.integration.dream

import android.service.dreams.DreamService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.integration.dream.composable.DreamHost
import org.koin.android.ext.android.inject

/**
 * An Android [DreamService] (screensaver) that shows TV series and movies from all libraries.
 * Use `adb shell am start -n "com.android.systemui/.Somnambulator"` to start after changing the
 * default screensaver in the device settings.
 */
class LibraryDreamService : DreamServiceCompat() {
	private val sessionRepository by inject<SessionRepository>()

	override fun onAttachedToWindow() {
		super.onAttachedToWindow()

		isInteractive = false
		isFullscreen = true

		setContent {
			DreamHost()
		}
	}

	override fun onDreamingStarted() {
		super.onDreamingStarted()

		lifecycleScope.launch(Dispatchers.IO) {
			sessionRepository.restoreSession(destroyOnly = false)
		}
	}
}
