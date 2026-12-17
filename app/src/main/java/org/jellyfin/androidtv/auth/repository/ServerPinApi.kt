package org.jellyfin.androidtv.auth.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jellyfin.androidtv.util.sdk.forUser
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.get
import org.jellyfin.sdk.api.client.extensions.post
import org.jellyfin.sdk.model.DeviceInfo
import timber.log.Timber
import java.util.UUID

enum class ServerPinStatus {
	SET,
	NOT_SET,

	UNSUPPORTED,

	UNKNOWN,
}

enum class ServerPinResult {
	CORRECT,
	INCORRECT,
	LOCKED_OUT,
	NOT_SET,
	UNAVAILABLE,
}

interface ServerPinApi {
	suspend fun getPinStatus(address: String, userId: UUID, accessToken: String): ServerPinStatus
	suspend fun verifyPin(address: String, userId: UUID, accessToken: String, pin: String): ServerPinResult
}

class ServerPinApiImpl(
	private val jellyfin: Jellyfin,
	private val defaultDeviceInfo: DeviceInfo,
) : ServerPinApi {
	private companion object {
		const val STATUS_FORBIDDEN = 403
		const val STATUS_NOT_FOUND = 404
		const val STATUS_METHOD_NOT_ALLOWED = 405
		const val STATUS_TOO_MANY_REQUESTS = 429
	}

	@Serializable
	private data class PinStatus(@SerialName("HasPin") val hasPin: Boolean)

	@Serializable
	private data class VerifyPin(@SerialName("Pin") val pin: String)

	private fun createApi(address: String, userId: UUID, accessToken: String) =
		jellyfin.createApi(address, accessToken, deviceInfo = defaultDeviceInfo.forUser(userId))

	override suspend fun getPinStatus(address: String, userId: UUID, accessToken: String) = withContext(Dispatchers.IO) {
		try {
			val hasPin = createApi(address, userId, accessToken).get<PinStatus>("/Users/Pin").content.hasPin
			if (hasPin) ServerPinStatus.SET else ServerPinStatus.NOT_SET
		} catch (err: InvalidStatusException) {
			Timber.w(err, "Unable to read the profile PIN status")
			if (err.status == STATUS_NOT_FOUND || err.status == STATUS_METHOD_NOT_ALLOWED) ServerPinStatus.UNSUPPORTED
			else ServerPinStatus.UNKNOWN
		} catch (err: ApiClientException) {
			Timber.w(err, "Unable to read the profile PIN status")
			ServerPinStatus.UNKNOWN
		}
	}

	override suspend fun verifyPin(address: String, userId: UUID, accessToken: String, pin: String) = withContext(Dispatchers.IO) {
		try {
			createApi(address, userId, accessToken).post<Unit>("/Users/Pin/Verify", requestBody = VerifyPin(pin))
			ServerPinResult.CORRECT
		} catch (err: InvalidStatusException) {
			when (err.status) {
				STATUS_FORBIDDEN -> ServerPinResult.INCORRECT
				STATUS_NOT_FOUND -> ServerPinResult.NOT_SET
				STATUS_TOO_MANY_REQUESTS -> ServerPinResult.LOCKED_OUT
				else -> ServerPinResult.UNAVAILABLE
			}
		} catch (err: ApiClientException) {
			Timber.w(err, "Unable to check the profile PIN")
			ServerPinResult.UNAVAILABLE
		}
	}
}
