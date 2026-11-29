package org.jellyfin.androidtv

import android.app.Application
import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.acra.ACRA
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.background.BackgroundActivityController
import org.jellyfin.androidtv.background.BackgroundNetworkGate
import org.jellyfin.androidtv.data.eventhandling.SocketHandler
import org.jellyfin.androidtv.di.PlaybackManagerHolder
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.telemetry.TelemetryService
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.queue
import org.koin.android.ext.android.inject

class JellyfinApplication : Application() {
	private var preferenceJob: Job? = null
	override fun onCreate() {
		super.onCreate()
		if (ACRA.isACRASenderServiceProcess()) return
		val backgroundActivity by inject<BackgroundActivityController>()
		val networkGate by inject<BackgroundNetworkGate>()
		backgroundActivity.onStopping = {
			networkGate.cancelWebSockets()
			val legacyPlayer by inject<PlaybackControllerContainer>()
			legacyPlayer.playbackController?.stop()
			val playerHolder by inject<PlaybackManagerHolder>()
			playerHolder.instance?.let { player ->
				if (player.state.playState.value != PlayState.STOPPED || player.queue.entry.value != null) {
					player.state.stop()
				}
			}
		}
		backgroundActivity.onQuiet = { networkGate.cancelConnections() }
		backgroundActivity.onPreferenceChanged = { enabled ->
			val workManager by inject<WorkManager>()
			preferenceJob?.cancel()
			preferenceJob = ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
				if (enabled) {
					LeanbackChannelWorker.cancel(workManager)
					LeanbackChannelWorker.clearChannels(this@JellyfinApplication)
				} else {
					val sessions by inject<SessionRepository>()
					if (sessions.currentSession.value == null) sessions.restoreSession(false)
					LeanbackChannelWorker.enqueue(workManager)
					val socketListener by inject<SocketHandler>()
					socketListener.updateSession()
				}
			}
		}
		backgroundActivity.install(this)
	}

	override fun attachBaseContext(base: Context?) {
		super.attachBaseContext(base)
		TelemetryService.init(this)
	}
}
