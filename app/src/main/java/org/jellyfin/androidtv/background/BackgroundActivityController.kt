package org.jellyfin.androidtv.background

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Standard process lifecycle plus a single delayed cutoff; no persisted foreground grant. */
class BackgroundActivityController(context: Context) : DefaultLifecycleObserver {
	private val preferences = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
	val policy = BackgroundActivityPolicy(
		preferences.getBoolean(BackgroundActivityPolicy.PREFERENCE_KEY, false),
		SystemClock::elapsedRealtime,
	)
	private val handler = Handler(Looper.getMainLooper())
	private val foregroundWork = MutableStateFlow(policy.allowsForegroundWork())
	val foregroundWorkAllowed = foregroundWork.asStateFlow()
	val enabled get() = policy.enabled
	val canUseNetwork get() = policy.allowsNetwork()
	var onStopping: () -> Unit = {}
	var onQuiet: () -> Unit = {}
	var onPreferenceChanged: (Boolean) -> Unit = {}
	private val cutoff = Runnable {
		if (!canUseNetwork) {
			onQuiet()
		}
	}
	private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
		if (key == BackgroundActivityPolicy.PREFERENCE_KEY) {
			handler.removeCallbacks(cutoff)
			policy.setEnabled(preferences.getBoolean(key, false), isForeground())
			foregroundWork.value = policy.allowsForegroundWork()
			if (enabled && !foregroundWork.value) onStopping()
			onPreferenceChanged(enabled)
			cutoff.run()
		}
	}

	fun install(application: Application) {
		ProcessLifecycleOwner.get().lifecycle.addObserver(this)
		preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
		val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
		ContextCompat.registerReceiver(
			application,
			object : BroadcastReceiver() {
				override fun onReceive(context: Context, intent: Intent) {
					when {
						intent.action == Intent.ACTION_SCREEN_OFF -> stop()
						isForeground() -> activate()
						else -> cutoff.run()
					}
				}
			},
			filter,
			ContextCompat.RECEIVER_NOT_EXPORTED,
		)
		if (enabled) onPreferenceChanged(true)
	}

	private fun isForeground() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
	override fun onStart(owner: LifecycleOwner) = activate()
	override fun onStop(owner: LifecycleOwner) = stop()

	// Startup activities call this before initializing network-backed UI.
	fun activate() {
		handler.removeCallbacks(cutoff)
		policy.activate()
		foregroundWork.value = true
	}

	fun stop() {
		if (!policy.beginStopping()) return
		foregroundWork.value = false
		onStopping()
		handler.postDelayed(cutoff, BackgroundActivityPolicy.SHUTDOWN_TIMEOUT_MS)
	}
}
