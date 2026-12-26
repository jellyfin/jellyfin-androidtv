package org.jellyfin.androidtv.ui.v2.composable

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.v2.NavigationViewModel
import org.jellyfin.androidtv.ui.v2.Routes
import org.jellyfin.androidtv.ui.v2.extension.icon
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

@Composable
fun Navigation() {
	val sessionRepository = koinInject<SessionRepository>()
	val mediaManager = koinInject<MediaManager>()
	val userRepository = koinInject<UserRepository>()
	val api = koinInject<ApiClient>()
	val viewModel = koinActivityViewModel<NavigationViewModel>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()
	val router = LocalRouter.current
	val activity = LocalActivity.current
	val loadedUserViews by viewModel.userViews.collectAsStateWithLifecycle()
	val currentUser by userRepository.currentUser.collectAsStateWithLifecycle()
	val userViews = loadedUserViews.orEmpty()
	val homeFocusRequester = remember { FocusRequester() }

	Column(
		verticalArrangement = Arrangement.spacedBy(4.dp),
		modifier = Modifier
			.padding(12.dp)
			.fillMaxHeight()
			.focusKey("navigation")
			.focusRestorer(homeFocusRequester)
			.verticalScroll(rememberScrollState())
	) {
		// Top

		NavigationButton(
			onClick = {
				if (activity != null && !activity.isFinishing) {
					mediaManager.clearAudioQueue()
					sessionRepository.destroyCurrentSession()
					activity.startActivity(ActivityDestinations.startup(activity))
					activity.finishAfterTransition()
				}
			},
			prefix = {
				val userImage = remember(currentUser, api) { currentUser?.primaryImage?.getUrl(api) }
				ProfilePicture(
					url = userImage,
					contentDescription = stringResource(R.string.lbl_switch_user),
					modifier = Modifier.clip(CircleShape),
				)
			},
			dense = true,
			modifier = Modifier
				.focusKey("account")
		) {
			Text(text = currentUser?.name.orEmpty(), softWrap = false, overflow = TextOverflow.Ellipsis)
		}

		Spacer(Modifier.weight(1f))

		// Center (user views)

		NavigationButton(
			onClick = {},
			prefix = {
				Icon(
					painter = painterResource(R.drawable.ic_search),
					contentDescription = stringResource(R.string.lbl_search),
				)
			},
			modifier = Modifier.focusKey("search"),
		) {
			Text(text = stringResource(R.string.lbl_search), softWrap = false, overflow = TextOverflow.Ellipsis)
		}

		NavigationButton(
			onClick = { router.push(Routes.MAIN) },
			prefix = {
				Icon(
					painter = painterResource(R.drawable.ic_house),
					contentDescription = stringResource(R.string.lbl_home),
				)
			},
			modifier = Modifier.focusKey("home", focusRequester = homeFocusRequester),
		) {
			Text(text = stringResource(R.string.lbl_home), softWrap = false, overflow = TextOverflow.Ellipsis)
		}

		userViews.take(6).forEach { userView ->
			NavigationButton(
				onClick = {},
				prefix = {
					Icon(
						painter = painterResource((userView.collectionType ?: CollectionType.UNKNOWN).icon),
						contentDescription = userView.name,
					)
				},
				modifier = Modifier.focusKey("userView_${userView.id}"),
			) {
				Text(
					text = userView.name.orEmpty(),
					softWrap = false,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}

		NavigationButton(
			onClick = { router.push(Routes.LIBRARIES) },
			prefix = {
				Icon(painterResource(R.drawable.ic_more), contentDescription = null)
			},
			modifier = Modifier.focusKey("more"),
		) {
			Text(text = stringResource(R.string.more), softWrap = false, overflow = TextOverflow.Ellipsis)
		}

		Spacer(Modifier.weight(1f))

		// Bottom (settings)

		NavigationButton(
			onClick = { settingsViewModel.show() },
			prefix = {
				Icon(
					painter = painterResource(R.drawable.ic_settings),
					contentDescription = stringResource(R.string.settings),
				)
			},
			modifier = Modifier.focusKey("settings"),
		) {
			Text(text = stringResource(R.string.settings), softWrap = false, overflow = TextOverflow.Ellipsis)
		}
	}
}
