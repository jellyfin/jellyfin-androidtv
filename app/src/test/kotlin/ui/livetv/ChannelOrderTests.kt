package org.jellyfin.androidtv.ui.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.LiveTvChannelOrder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class ChannelOrderTests : FunSpec({
	fun channel(name: String, number: String?, favorite: Boolean = false) = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.TV_CHANNEL,
		name = name,
		number = number,
		userData = if (favorite) UserItemDataDto(
			playbackPositionTicks = 0,
			playCount = 0,
			isFavorite = true,
			played = false,
			key = name,
			itemId = UUID.randomUUID(),
		) else null,
	)

	test("channel numbers are sorted naturally with missing numbers last") {
		val channels = listOf(
			channel("none", null),
			channel("ten", "10"),
			channel("two", "2"),
			channel("one-ten", "1.10"),
			channel("one-two", "1.2"),
			channel("blank", " "),
		)

		channels.sortedByChannelOrder(LiveTvChannelOrder.CHANNEL_NUMBER, favsAtTop = false)
			.map { it.name } shouldBe listOf("one-two", "one-ten", "two", "ten", "blank", "none")
	}

	test("name order ignores case") {
		val channels = listOf(channel("b", "1"), channel("A", "2"), channel("c", "3"))

		channels.sortedByChannelOrder(LiveTvChannelOrder.NAME, favsAtTop = false)
			.map { it.name } shouldBe listOf("A", "b", "c")
	}

	test("favorites are kept first when enabled") {
		val channels = listOf(channel("a", "1"), channel("b", "2", favorite = true))

		channels.sortedByChannelOrder(LiveTvChannelOrder.CHANNEL_NUMBER, favsAtTop = true)
			.map { it.name } shouldBe listOf("b", "a")
	}
})
