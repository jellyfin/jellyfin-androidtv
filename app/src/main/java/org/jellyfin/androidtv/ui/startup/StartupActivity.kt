package org.jellyfin.androidtv.ui.startup

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.add
import androidx.fragment.app.commit
import androidx.fragment.app.replace
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import androidx.work.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.eventhandling.SocketHandler
import org.jellyfin.androidtv.databinding.ActivityStartupBinding
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.startup.fragment.SelectServerFragment
import org.jellyfin.androidtv.ui.startup.fragment.ServerFragment
import org.jellyfin.androidtv.ui.startup.fragment.SplashFragment
import org.jellyfin.androidtv.ui.startup.fragment.StartupToolbarFragment
import org.jellyfin.androidtv.util.applyTheme
import org.jellyfin.androidtv.util.createBundle
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber
import java.util.UUID

class StartupActivity : FragmentActivity() {
	companion object {
		const val EXTRA_ITEM_ID = "ItemId"
		const val EXTRA_ITEM_IS_USER_VIEW = "ItemIsUserView"
		const val EXTRA_HIDE_SPLASH = "HideSplash"
		const val EXTRA_PLAY_NOW = "PlayNow"
		const val EXTRA_CHANNEL_ID = "ChannelId"
	}

	private val startupViewModel: StartupViewModel by viewModel()
	private val api: ApiClient by inject()
	private val mediaManager: MediaManager by inject()
	private val videoQueueManager: VideoQueueManager by inject()
	private val userPreferences: UserPreferences by inject()
	private val sessionRepository: SessionRepository by inject()
	private val userRepository: UserRepository by inject()
	private val navigationRepository: NavigationRepository by inject()
	private val workManager: WorkManager by inject()
	private val socketListener: SocketHandler by inject()

	private lateinit var binding: ActivityStartupBinding

	private val networkPermissionsRequester = registerForActivityResult(
		ActivityResultContracts.RequestMultiplePermissions()
	) { grants ->
		val anyRejected = grants.any { !it.value }

		if (anyRejected) {
			// Permission denied, exit the app.
			Toast.makeText(this, R.string.no_network_permissions, Toast.LENGTH_LONG).show()
			finish()
		} else {
			onPermissionsGranted()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		applyTheme()

		super.onCreate(savedInstanceState)

		binding = ActivityStartupBinding.inflate(layoutInflater)
		binding.background.setContent { AppBackground() }
		binding.screensaver.isVisible = false
		setContentView(binding.root)

		if (!intent.getBooleanExtra(EXTRA_HIDE_SPLASH, false)) showSplash()

		// Ensure basic permissions
		networkPermissionsRequester.launch(arrayOf(Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE))
	}

	override fun onResume() {
		super.onResume()

		applyTheme()
	}

	private fun onPermissionsGranted() = sessionRepository.state
		.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
		.filter { it == SessionRepositoryState.READY }
		.map { sessionRepository.currentSession.value }
		.distinctUntilChanged()
		.onEach { session ->
			if (session != null) {
				Timber.i("Found a session in the session repository, waiting for the currentUser in the application class.")

				showSplash()

				val currentUser = userRepository.currentUser.first { it != null }
				Timber.i("CurrentUser changed to ${currentUser?.id} while waiting for startup.")

				lifecycleScope.launch {
					openNextActivity()
				}
			} else {
				// Clear audio queue in case left over from last run
				mediaManager.clearAudioQueue()

				val server = startupViewModel.getLastServer()
				if (server != null) showServer(server.id)
				else showServerSelection()
			}
		}.launchIn(lifecycleScope)

	private suspend fun openNextActivity() {
		val itemId = when {
			intent.action == Intent.ACTION_VIEW && intent.data != null -> intent.data.toString()
			else -> intent.getStringExtra(EXTRA_ITEM_ID)
		}?.toUUIDOrNull()
		val itemIsUserView = intent.getBooleanExtra(EXTRA_ITEM_IS_USER_VIEW, false)
		val playNow = intent.getBooleanExtra(EXTRA_PLAY_NOW, false)
		val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)?.toUUIDOrNull()

		Timber.i(
			"Determining next activity (action=${intent.action}, itemId=$itemId, " +
				"itemIsUserView=$itemIsUserView, playNow=$playNow, channelId=$channelId)"
		)

		// Update background worker
		with(ProcessLifecycleOwner.get().lifecycleScope) {
			launch {
				// Cancel all current workers
				workManager.cancelAllWork().await()

				// Recreate periodic workers
				LeanbackChannelWorker.enqueue(workManager)
			}

			// Update WebSockets
			launch { socketListener.updateSession() }
		}

		// Create destination
		val destination = when {
			// Search is requested
			intent.action == Intent.ACTION_SEARCH -> Destinations.search(
				query = intent.getStringExtra(SearchManager.QUERY)
			)
			// Direct playback is requested (e.g. Live TV channel/program or video item)
			playNow && (channelId != null || itemId != null) -> resolvePlayNowDestination(itemId, channelId)
				?: resolveFallbackDestination(itemId, itemIsUserView)
			// User view item is requested
			itemId != null && itemIsUserView -> resolveUserViewDestination(itemId)
			// Other item is requested
			itemId != null -> Destinations.itemDetails(itemId)
			// No destination requested, use default
			else -> null
		}

		navigationRepository.reset(destination, true)

		val intent = Intent(this, MainActivity::class.java)
		// Clear navigation history
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_TASK_ON_HOME)
		Timber.i("Opening next activity $intent")
		startActivity(intent)
		finishAfterTransition()
	}

	private suspend fun resolveUserViewDestination(itemId: UUID): Destination.Fragment? = runCatching {
		val item = withContext(Dispatchers.IO) {
			api.userLibraryApi.getItem(itemId = itemId).content
		}
		ItemLauncherHelper.getUserViewDestination(item)
	}.onFailure { throwable ->
		if (throwable is CancellationException) throw throwable
		Timber.w(throwable, "Failed to retrieve item $itemId from server.")
	}.getOrNull()

	private suspend fun resolveFallbackDestination(
		itemId: UUID?,
		itemIsUserView: Boolean,
	): Destination.Fragment? = when {
		itemId != null && itemIsUserView -> resolveUserViewDestination(itemId)
		itemId != null -> Destinations.itemDetails(itemId)
		else -> null
	}

	private suspend fun resolvePlayNowDestination(
		itemId: UUID?,
		channelId: UUID?,
	): Destination.Fragment? = runCatching {
		val playableItem = withContext(Dispatchers.IO) {
			when {
				channelId != null -> fetchLiveTvChannel(channelId)
				itemId != null -> resolvePlayableItem(itemId)
				else -> null
			}
		} ?: return@runCatching null

		videoQueueManager.setCurrentVideoQueue(listOf(playableItem))
		videoQueueManager.setCurrentMediaPosition(0)

		if (userPreferences[UserPreferences.playbackRewriteVideoEnabled]) {
			Destinations.videoPlayerNew(null)
		} else {
			Destinations.videoPlayer(null)
		}
	}.onFailure { throwable ->
		if (throwable is CancellationException) throw throwable
		Timber.w(throwable, "Failed to resolve direct playback for itemId=$itemId, channelId=$channelId.")
	}.getOrNull()

	private suspend fun resolvePlayableItem(itemId: UUID): BaseItemDto? {
		val item = api.userLibraryApi.getItem(itemId = itemId).content
		return when (item.type) {
			BaseItemKind.TV_CHANNEL -> fetchLiveTvChannel(item.id)
			BaseItemKind.PROGRAM -> {
				val targetChannelId = item.channelId ?: item.parentId ?: return null
				fetchLiveTvChannel(targetChannelId, item)
			}
			else -> item.takeIf { it.mediaType == MediaType.VIDEO }
		}
	}

	private suspend fun fetchLiveTvChannel(
		channelId: UUID,
		fallbackProgram: BaseItemDto? = null,
	): BaseItemDto {
		val channel = api.liveTvApi.getChannel(channelId).content
		val program = channel.currentProgram ?: fallbackProgram
		return if (program != null) {
			channel.copy(
				premiereDate = program.premiereDate,
				endDate = program.endDate,
				officialRating = program.officialRating,
				runTimeTicks = program.runTimeTicks,
			)
		} else {
			channel
		}
	}

	// Fragment switching
	private fun showSplash() {
		// Prevent progress bar flashing
		if (supportFragmentManager.findFragmentById(R.id.content_view) is SplashFragment) return

		supportFragmentManager.commit {
			replace<SplashFragment>(R.id.content_view)
		}
	}

	private fun showServer(id: UUID) = supportFragmentManager.commit {
		replace<StartupToolbarFragment>(R.id.content_view)
		add<ServerFragment>(
			R.id.content_view, null, createBundle {
				putString(ServerFragment.ARG_SERVER_ID, id.toString())
			}
		)
	}

	private fun showServerSelection() = supportFragmentManager.commit {
		replace<StartupToolbarFragment>(R.id.content_view)
		add<SelectServerFragment>(R.id.content_view)
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)
	}
}
