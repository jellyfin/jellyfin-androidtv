package org.jellyfin.androidtv.auth.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ProfileLock(
	@SerialName("salt") val salt: String = "",
	@SerialName("hash") val hash: String = "",
	@SerialName("pin_length") val pinLength: Int,
	@SerialName("idle_timeout") val idleTimeout: Long,
	@SerialName("failed_attempts") val failedAttempts: Int = 0,
	@SerialName("on_server") val onServer: Boolean = false,
)
