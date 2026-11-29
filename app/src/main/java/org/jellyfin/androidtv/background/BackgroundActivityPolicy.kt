package org.jellyfin.androidtv.background

/** Ordinary traffic gets one grace period; only foregrounding renews access. */
class BackgroundActivityPolicy(
	enabled: Boolean,
	private val elapsedRealtime: () -> Long,
) {
	private data class State(val enabled: Boolean, val deadline: Long)

	@Volatile
	private var state = State(enabled, 0L)

	val enabled: Boolean get() = state.enabled

	@Synchronized
	fun setEnabled(value: Boolean, foreground: Boolean) {
		state = State(value, if (foreground) Long.MAX_VALUE else 0L)
	}

	@Synchronized
	fun activate() {
		state = state.copy(deadline = Long.MAX_VALUE)
	}

	@Synchronized
	fun beginStopping(): Boolean {
		val current = state
		if (!current.enabled || current.deadline != Long.MAX_VALUE) return false
		state = current.copy(deadline = elapsedRealtime() + SHUTDOWN_TIMEOUT_MS)
		return true
	}

	fun allowsForegroundWork(): Boolean {
		val current = state
		return !current.enabled || current.deadline == Long.MAX_VALUE
	}

	fun allowsNetwork(): Boolean {
		val current = state
		return !current.enabled || elapsedRealtime() < current.deadline
	}

	companion object {
		const val PREFERENCE_KEY = "disable_background_activity"
		const val SHUTDOWN_TIMEOUT_MS = 60_000L
	}
}
