package org.jellyfin.androidtv.ui.livetv

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.preference.LiveTvPreferences
import org.jellyfin.androidtv.preference.constant.LiveTvChannelOrder
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.inject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

fun BaseItemDto.copyWithLastPlayedDate(
	lastPlayedDate: LocalDateTime,
) = copy(
	userData = userData?.copy(
		lastPlayedDate = lastPlayedDate,
	)
)

private val channelNumberChunks = Regex("\\d+|\\D+")

/**
 * Compare channel numbers in natural order (e.g. "2" < "10", "1.2" < "1.10").
 * Channels without a number are sorted last.
 */
internal fun compareChannelNumbers(a: String?, b: String?): Int {
	val first = a?.trim().orEmpty()
	val second = b?.trim().orEmpty()
	if (first.isEmpty() || second.isEmpty()) return first.isEmpty().compareTo(second.isEmpty())

	val firstChunks = channelNumberChunks.findAll(first).map { it.value }.toList()
	val secondChunks = channelNumberChunks.findAll(second).map { it.value }.toList()
	for (i in 0 until minOf(firstChunks.size, secondChunks.size)) {
		val x = firstChunks[i]
		val y = secondChunks[i]
		val result = if (x[0].isDigit() && y[0].isDigit()) {
			val xDigits = x.trimStart('0')
			val yDigits = y.trimStart('0')
			// Compare by length first so very long numbers do not overflow
			xDigits.length.compareTo(yDigits.length).takeIf { it != 0 } ?: xDigits.compareTo(yDigits)
		} else {
			x.compareTo(y, ignoreCase = true)
		}
		if (result != 0) return result
	}
	return firstChunks.size.compareTo(secondChunks.size)
}

internal fun Collection<BaseItemDto>.sortedByChannelOrder(
	order: LiveTvChannelOrder,
	favsAtTop: Boolean,
): List<BaseItemDto> {
	val byName = compareBy<BaseItemDto, String>(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() }
	val comparator = when (order) {
		LiveTvChannelOrder.CHANNEL_NUMBER -> Comparator<BaseItemDto> { a, b -> compareChannelNumbers(a.number, b.number) }
			.then(byName)
		else -> byName
	}

	return if (favsAtTop) sortedWith(compareByDescending<BaseItemDto> { it.userData?.isFavorite == true }.then(comparator))
	else sortedWith(comparator)
}

fun loadLiveTvChannels(fragment: Fragment, callback: (channels: Collection<BaseItemDto>?) -> Unit) {
	val liveTvPreferences by fragment.inject<LiveTvPreferences>()
	val api by fragment.inject<ApiClient>()

	fragment.viewLifecycleOwner.lifecycleScope.launch {
		val channelOrder = LiveTvChannelOrder.fromString(liveTvPreferences[LiveTvPreferences.channelOrder])
		val favsAtTop = liveTvPreferences[LiveTvPreferences.favsAtTop]
		val sortDatePlayed = channelOrder == LiveTvChannelOrder.LAST_PLAYED

		runCatching {
			withContext(Dispatchers.IO) {
				val channels = api.liveTvApi.getLiveTvChannels(
					addCurrentProgram = true,
					enableFavoriteSorting = favsAtTop,
					sortBy = if (sortDatePlayed) setOf(ItemSortBy.DATE_PLAYED) else setOf(ItemSortBy.SORT_NAME),
					sortOrder = if (sortDatePlayed) SortOrder.DESCENDING else SortOrder.ASCENDING,
				).content.items

				// Number and name orders are applied here because the server sort name is only an approximation
				if (sortDatePlayed) channels else channels.sortedByChannelOrder(channelOrder, favsAtTop)
			}
		}.fold(
			onSuccess = { channels -> callback(channels) },
			onFailure = { error ->
				if (error is CancellationException) throw error
				callback(null)
			},
		)
	}
}

fun getPrograms(
	fragment: Fragment,
	channelIds: Array<UUID>,
	startTime: LocalDateTime,
	endTime: LocalDateTime,
	callback: (programs: Collection<BaseItemDto>?) -> Unit,
) {
	val api by fragment.inject<ApiClient>()

	fragment.viewLifecycleOwner.lifecycleScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.getLiveTvPrograms(
					channelIds = channelIds.toList(),
					enableImages = false,
					sortBy = setOf(ItemSortBy.START_DATE),
					maxStartDate = endTime,
					minEndDate = startTime,
				).content.items
			}
		}.fold(
			onSuccess = { programs -> callback(programs) },
			onFailure = { error ->
				if (error is CancellationException) throw error
				callback(null)
			},
		)
	}
}

fun getScheduleRows(
	fragment: Fragment,
	seriesTimerId: String?,
	callback: (timers: Map<LocalDate, List<BaseItemDto>>?) -> Unit,
) {
	val api by fragment.inject<ApiClient>()

	fragment.lifecycleScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.getTimers(
					seriesTimerId = seriesTimerId,
				).content.items
			}
		}.fold(
			onSuccess = { timers ->
				val groupedTimers = timers
					.filterNot { it.startDate == null }
					.map { timer ->
						timer.programInfo ?: BaseItemDto(
							id = requireNotNull(timer.id?.toUUIDOrNull()),
							channelName = timer.channelName,
							name = timer.name.orEmpty(),
							type = BaseItemKind.PROGRAM,
							mediaType = MediaType.UNKNOWN,
							timerId = timer.id,
							seriesTimerId = timer.seriesTimerId,
							startDate = timer.startDate,
							endDate = timer.endDate,
						)
					}
					.map { it.copy(locationType = LocationType.VIRTUAL) }
					.groupBy { it.startDate!!.toLocalDate() }

				callback(groupedTimers)
			},
			onFailure = {
				callback(null)
			},
		)
	}
}
