package org.jellyfin.androidtv.ui.v2.extension

import androidx.annotation.DrawableRes
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.CollectionType

val CollectionType.icon: Int
	@DrawableRes get() = when (this) {
		CollectionType.MOVIES -> R.drawable.ic_movie
		CollectionType.MUSIC -> R.drawable.ic_music_note
		CollectionType.HOMEVIDEOS,
		CollectionType.PHOTOS -> R.drawable.ic_photo

		CollectionType.LIVETV -> R.drawable.ic_tv_play
		CollectionType.TVSHOWS -> R.drawable.ic_tv
		CollectionType.TRAILERS -> R.drawable.ic_trailer
		CollectionType.MUSICVIDEOS -> R.drawable.ic_music_video
		CollectionType.BOXSETS -> R.drawable.ic_video_library
		CollectionType.PLAYLISTS -> R.drawable.ic_queue

		CollectionType.UNKNOWN -> R.drawable.ic_help

		else -> R.drawable.ic_folder
	}
