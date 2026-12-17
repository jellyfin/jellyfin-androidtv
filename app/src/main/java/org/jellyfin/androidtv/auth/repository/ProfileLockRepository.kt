package org.jellyfin.androidtv.auth.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.ProfileLock
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

sealed interface PinResult {
	data object Correct : PinResult
	data object Incorrect : PinResult
	data class Blocked(val remaining: Duration) : PinResult
	data object PasswordRequired : PinResult
	data object ServerUnavailable : PinResult
}

interface ProfileLockRepository {
	val hasLocks: Boolean

	fun getLock(serverId: UUID, userId: UUID): ProfileLock?
	fun isServerLocked(serverId: UUID): Boolean
	suspend fun setPin(serverId: UUID, userId: UUID, pin: String)
	suspend fun removePin(serverId: UUID, userId: UUID)
	suspend fun setIdleTimeout(serverId: UUID, userId: UUID, timeout: Duration)
	fun getRemainingDelay(serverId: UUID, userId: UUID): Duration
	suspend fun verifyPin(serverId: UUID, userId: UUID, pin: String): PinResult
	suspend fun clearFailedAttempts(serverId: UUID, userId: UUID)
	suspend fun syncServerPin(serverId: UUID, userId: UUID, afterSignIn: Boolean = false)
	suspend fun syncServerPins(serverId: UUID)

	companion object {
		val PIN_LENGTH = 4..6
		val DEFAULT_IDLE_TIMEOUT = 5.minutes
	}
}

class ProfileLockRepositoryImpl(
	private val authenticationStore: AuthenticationStore,
	private val serverPinApi: ServerPinApi,
	private val timeSource: TimeSource = TimeSource.Monotonic,
) : ProfileLockRepository {
	companion object {
		// PBKDF2WithHmacSHA256 requires API 26
		private const val HASH_ALGORITHM = "PBKDF2WithHmacSHA1"
		private const val HASH_ITERATIONS = 100_000
		private const val HASH_BITS = 160
		private const val SALT_BYTES = 16

		private const val ATTEMPTS_BEFORE_DELAY = 5
		private const val ATTEMPTS_BEFORE_PASSWORD = 10
		private val FIRST_DELAY = 30.seconds
	}

	private val mutex = Mutex()
	private val lastAttempts = ConcurrentHashMap<Pair<UUID, UUID>, TimeMark>()

	override val hasLocks
		get() = authenticationStore.getServers().keys.any(::isServerLocked)

	override fun getLock(serverId: UUID, userId: UUID) = authenticationStore.getUser(serverId, userId)?.lock

	override fun isServerLocked(serverId: UUID) = authenticationStore.getUsers(serverId).orEmpty().values.any { it.lock != null }

	override suspend fun setPin(serverId: UUID, userId: UUID, pin: String) {
		require(pin.length in ProfileLockRepository.PIN_LENGTH && pin.all { it in '0'..'9' })

		val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
		val hash = hash(pin, salt)

		update(serverId, userId) { current ->
			ProfileLock(
				salt = salt.toHexString(),
				hash = hash.toHexString(),
				pinLength = pin.length,
				idleTimeout = current?.idleTimeout ?: ProfileLockRepository.DEFAULT_IDLE_TIMEOUT.inWholeMilliseconds,
			)
		}
	}

	override suspend fun removePin(serverId: UUID, userId: UUID) = update(serverId, userId) { null }

	override suspend fun setIdleTimeout(serverId: UUID, userId: UUID, timeout: Duration) = update(serverId, userId) { current ->
		current?.copy(idleTimeout = timeout.inWholeMilliseconds)
	}

	override suspend fun clearFailedAttempts(serverId: UUID, userId: UUID) = update(serverId, userId) { current ->
		current?.copy(failedAttempts = 0)
	}

	override fun getRemainingDelay(serverId: UUID, userId: UUID): Duration {
		val delay = delayAfter(getLock(serverId, userId)?.failedAttempts ?: 0)
		if (delay == Duration.ZERO) return Duration.ZERO

		val lastAttempt = lastAttempts.getOrPut(serverId to userId) { timeSource.markNow() }
		return (delay - lastAttempt.elapsedNow()).coerceAtLeast(Duration.ZERO)
	}

	override suspend fun verifyPin(serverId: UUID, userId: UUID, pin: String): PinResult = withContext(NonCancellable) {
		if (getLock(serverId, userId)?.onServer == true) checkServerPin(serverId, userId, pin)
		else mutex.withLock { checkPin(serverId, userId, pin) }
	}

	override suspend fun syncServerPin(serverId: UUID, userId: UUID, afterSignIn: Boolean) {
		val status = getServerPinStatus(serverId, userId) ?: return

		update(serverId, userId) { current ->
			when (status) {
				ServerPinStatus.SET -> when {
					current?.onServer == true -> current
					else -> ProfileLock(
						pinLength = 0,
						idleTimeout = current?.idleTimeout ?: ProfileLockRepository.DEFAULT_IDLE_TIMEOUT.inWholeMilliseconds,
						onServer = true,
					)
				}
				ServerPinStatus.NOT_SET -> current.takeUnless { it?.onServer == true }
				ServerPinStatus.UNSUPPORTED -> current.takeUnless { it?.onServer == true && afterSignIn }
				ServerPinStatus.UNKNOWN -> current
			}
		}
	}

	private suspend fun getServerPinStatus(serverId: UUID, userId: UUID): ServerPinStatus? {
		val address = authenticationStore.getServer(serverId)?.address ?: return null
		val accessToken = authenticationStore.getUser(serverId, userId)?.accessToken ?: return null
		return serverPinApi.getPinStatus(address, userId, accessToken)
	}

	override suspend fun syncServerPins(serverId: UUID) {
		authenticationStore.getUsers(serverId).orEmpty()
			.filterValues { it.accessToken != null }
			.keys
			.forEach { userId -> syncServerPin(serverId, userId) }
	}

	private suspend fun checkServerPin(serverId: UUID, userId: UUID, pin: String): PinResult {
		val address = authenticationStore.getServer(serverId)?.address ?: return PinResult.PasswordRequired
		val accessToken = authenticationStore.getUser(serverId, userId)?.accessToken ?: return PinResult.PasswordRequired

		return when (serverPinApi.verifyPin(address, userId, accessToken, pin)) {
			ServerPinResult.CORRECT -> {
				// The server doesn't share the PIN's length, so remember it to submit as soon as it's entered
				updateServerLock(serverId, userId) { it.copy(pinLength = pin.length) }
				PinResult.Correct
			}
			ServerPinResult.INCORRECT -> {
				updateServerLock(serverId, userId) { it.copy(pinLength = 0) }
				PinResult.Incorrect
			}
			ServerPinResult.LOCKED_OUT -> PinResult.PasswordRequired
			// Only open the profile when the server says plainly that the PIN was removed
			ServerPinResult.NOT_SET -> when (getServerPinStatus(serverId, userId)) {
				ServerPinStatus.NOT_SET -> {
					updateServerLock(serverId, userId) { null }
					PinResult.Correct
				}
				else -> PinResult.PasswordRequired
			}
			ServerPinResult.UNAVAILABLE -> PinResult.ServerUnavailable
		}
	}

	private suspend fun updateServerLock(serverId: UUID, userId: UUID, transform: (ProfileLock) -> ProfileLock?) =
		update(serverId, userId) { current -> if (current?.onServer == true) transform(current) else current }

	private suspend fun checkPin(serverId: UUID, userId: UUID, pin: String): PinResult {
		val lock = getLock(serverId, userId) ?: return PinResult.PasswordRequired
		if (lock.failedAttempts >= ATTEMPTS_BEFORE_PASSWORD) return PinResult.PasswordRequired

		val remainingDelay = getRemainingDelay(serverId, userId)
		if (remainingDelay.isPositive()) return PinResult.Blocked(remainingDelay)

		// Count the attempt before checking it so closing the app can't be used to avoid the limit
		val attempts = lock.failedAttempts + 1
		save(serverId, userId, lock.copy(failedAttempts = attempts))

		if (MessageDigest.isEqual(hash(pin, lock.salt.hexToByteArray()), lock.hash.hexToByteArray())) {
			save(serverId, userId, lock.copy(failedAttempts = 0))
			return PinResult.Correct
		}

		lastAttempts[serverId to userId] = timeSource.markNow()
		val delay = delayAfter(attempts)

		return when {
			attempts >= ATTEMPTS_BEFORE_PASSWORD -> PinResult.PasswordRequired
			delay.isPositive() -> PinResult.Blocked(delay)
			else -> PinResult.Incorrect
		}
	}

	private fun delayAfter(attempts: Int) = when {
		attempts !in ATTEMPTS_BEFORE_DELAY until ATTEMPTS_BEFORE_PASSWORD -> Duration.ZERO
		else -> FIRST_DELAY * (1 shl (attempts - ATTEMPTS_BEFORE_DELAY))
	}

	private suspend fun update(serverId: UUID, userId: UUID, transform: (ProfileLock?) -> ProfileLock?) = mutex.withLock {
		save(serverId, userId, transform(getLock(serverId, userId)))
	}

	private suspend fun save(serverId: UUID, userId: UUID, lock: ProfileLock?) = withContext(Dispatchers.IO) {
		val user = authenticationStore.getUser(serverId, userId) ?: return@withContext
		if (user.lock != lock) authenticationStore.putUser(serverId, userId, user.copy(lock = lock))
	}

	private suspend fun hash(pin: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
		SecretKeyFactory.getInstance(HASH_ALGORITHM)
			.generateSecret(PBEKeySpec(pin.toCharArray(), salt, HASH_ITERATIONS, HASH_BITS))
			.encoded
	}
}
