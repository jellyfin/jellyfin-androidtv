package org.jellyfin.playback.core.queue

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.order.DefaultOrderIndexProvider
import org.jellyfin.playback.core.queue.order.OrderIndexProvider
import org.jellyfin.playback.core.queue.order.RandomOrderIndexProvider
import org.jellyfin.playback.core.queue.order.ShuffleOrderIndexProvider
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import kotlin.math.max
import kotlin.time.Duration

class QueueService internal constructor() : PlayerService(), Queue {
	private val suppliers = mutableListOf<QueueSupplier>()
	private var currentSupplierIndex = 0
	private var currentSupplierEntryIndex = 0
	private val fetchedEntries: MutableList<QueueEntry> = mutableListOf()
	private var removedEntries = 0

	private var defaultOrderIndexProvider = DefaultOrderIndexProvider()
	private var orderIndexProvider: OrderIndexProvider = defaultOrderIndexProvider
	private var currentQueueIndicesPlayed = mutableListOf<Int>()

	override val estimatedSize get() = max(fetchedEntries.size, suppliers.sumOf { it.size } - removedEntries)

	private val _entryIndex = MutableStateFlow(Queue.INDEX_NONE)
	override val entryIndex: StateFlow<Int> get() = _entryIndex.asStateFlow()

	private val _entry = MutableStateFlow<QueueEntry?>(null)
	override val entry: StateFlow<QueueEntry?> get() = _entry.asStateFlow()

	private val _entries = MutableStateFlow<List<QueueEntry>>(emptyList())
	override val entries: StateFlow<List<QueueEntry>> get() = _entries.asStateFlow()

	override suspend fun onInitialize() {
		// Reset calculated next-up indices when playback order changes
		state.playbackOrder
			.onEach { playbackOrder ->
				orderIndexProvider = when (playbackOrder) {
					PlaybackOrder.DEFAULT -> defaultOrderIndexProvider
					PlaybackOrder.RANDOM -> RandomOrderIndexProvider()
					PlaybackOrder.SHUFFLE -> ShuffleOrderIndexProvider()
				}
			}
			.launchIn(coroutineScope)

		// Automatically advance or repeat when the current stream ends
		state.backendEvents
			.filterIsInstance<PlayerBackendEvent.MediaStreamEnded>()
			.onEach { event ->
				val currentEntry = event.stream.queueEntry
				if (currentEntry !== _entry.value) return@onEach

				val repeat = state.repeatMode.value != RepeatMode.NONE
				val nextEntry = next(usePlaybackOrder = true, useRepeatMode = true)

				if (nextEntry === currentEntry && repeat) withContext(Dispatchers.Main) {
					state.seek(Duration.ZERO)
					state.play()
				} else if (nextEntry == null && _entryIndex.value != Queue.INDEX_NONE) {
					setIndex(Queue.INDEX_NONE, true)
				}
			}
			.launchIn(coroutineScope)
	}

	// Entry management

	override fun addSupplier(supplier: QueueSupplier) {
		suppliers.add(supplier)

		if (_entryIndex.value == Queue.INDEX_NONE) {
			coroutineScope.launch { setIndex(0) }
		}
	}

	override fun getSuppliers(): Collection<QueueSupplier> {
		return suppliers.toList()
	}

	private suspend fun getOrSupplyEntry(index: Int): QueueEntry? {
		// Fetch additional entries from suppliers until we reach the desired index
		var entriesChanged = false
		while (index >= fetchedEntries.size) {
			// No more suppliers to try
			if (currentSupplierIndex >= suppliers.size) break

			val supplier = suppliers[currentSupplierIndex]
			val nextEntry = supplier.getItem(currentSupplierEntryIndex)

			if (nextEntry != null) {
				// Add entry to cache and increase entry index
				fetchedEntries.add(nextEntry)
				entriesChanged = true
				currentSupplierEntryIndex++
			} else {
				// Move to the next supplier if current one is exhausted
				currentSupplierIndex++
				currentSupplierEntryIndex = 0
			}
		}
		if (entriesChanged) _entries.value = fetchedEntries.toList()

		// Return entry or null if not found
		return if (index >= 0 && index < fetchedEntries.size) fetchedEntries[index]
		else null
	}

	override fun indexOf(entry: QueueEntry): Int? {
		return fetchedEntries.indexOf(entry).takeIf { index -> index != -1 }
	}

	override suspend fun removeEntry(entry: QueueEntry) {
		val index = indexOf(entry) ?: return
		val isCurrentEntry = _entry.value == entry

		// Add to removed list
		removedEntries++

		// Remove from fetched list
		fetchedEntries.removeAt(index)

		// Update indices
		currentQueueIndicesPlayed.removeAll { it == index }
		currentQueueIndicesPlayed.replaceAll { if (it > index) it - 1 else it }
		if (!isCurrentEntry && _entryIndex.value > index) _entryIndex.value -= 1

		orderIndexProvider.notifyRemoved(index)

		// Update emitted entries
		_entries.value = fetchedEntries.toList()

		// Play next entry if the removed entry is currently the active one
		if (isCurrentEntry) {
			val nextCurrentIndex = if (orderIndexProvider is DefaultOrderIndexProvider) index - 1 else Queue.INDEX_NONE
			val nextIndex = orderIndexProvider
				.provideIndices(1, estimatedSize, currentQueueIndicesPlayed, nextCurrentIndex)
				.firstOrNull()

			if (nextIndex != null) {
				orderIndexProvider.useNextIndex()
				setIndex(nextIndex, saveHistory = false)
			} else {
				setIndex(Queue.INDEX_NONE, saveHistory = false)
			}
		}
	}

	override fun clear() {
		suppliers.clear()
		currentSupplierIndex = 0
		currentSupplierEntryIndex = 0
		fetchedEntries.clear()
		removedEntries = 0
		_entries.value = emptyList()
		_entry.value = null
		_entryIndex.value = Queue.INDEX_NONE
		currentQueueIndicesPlayed.clear()
		orderIndexProvider.reset()
	}

	// Preloading

	private fun getNextIndices(amount: Int, usePlaybackOrder: Boolean, useRepeatMode: Boolean): Collection<Int> {
		val provider = if (usePlaybackOrder) orderIndexProvider else defaultOrderIndexProvider
		val repeatMode = if (useRepeatMode) state.repeatMode.value else RepeatMode.NONE

		return when (repeatMode) {
			RepeatMode.NONE -> provider.provideIndices(amount, estimatedSize, currentQueueIndicesPlayed, _entryIndex.value)

			RepeatMode.REPEAT_ENTRY_ONCE -> buildList(amount) {
				if (_entryIndex.value != Queue.INDEX_NONE) add(_entryIndex.value)
				addAll(provider.provideIndices(amount - size, estimatedSize, currentQueueIndicesPlayed, _entryIndex.value))
			}.take(amount)

			RepeatMode.REPEAT_ENTRY_INFINITE ->
				if (_entryIndex.value != Queue.INDEX_NONE) List(amount) { _entryIndex.value }
				else emptyList()
		}
	}

	// Jumping

	override suspend fun previous(): QueueEntry? = currentQueueIndicesPlayed.removeLastOrNull()?.let {
		setIndex(it)
	}

	override suspend fun next(usePlaybackOrder: Boolean, useRepeatMode: Boolean): QueueEntry? {
		val index = getNextIndices(1, usePlaybackOrder, useRepeatMode).firstOrNull() ?: return null

		val provider = if (usePlaybackOrder) orderIndexProvider else defaultOrderIndexProvider
		val repeatMode = if (useRepeatMode) state.repeatMode.value else RepeatMode.NONE

		// Automatically set repeat mode back to none when using the ONCE option
		if (repeatMode == RepeatMode.REPEAT_ENTRY_ONCE && index == this._entryIndex.value) {
			state.setRepeatMode(RepeatMode.NONE)
		} else if (repeatMode == RepeatMode.NONE) {
			provider.useNextIndex()
		}

		return setIndex(index, true)
	}

	override suspend fun setIndex(index: Int, saveHistory: Boolean): QueueEntry? {
		if (index < 0 && index != Queue.INDEX_NONE) return null

		// Save previous index
		if (saveHistory && _entryIndex.value != Queue.INDEX_NONE) {
			currentQueueIndicesPlayed.add(_entryIndex.value)
		}

		// Set new index
		val currentEntry = getOrSupplyEntry(index)
		_entryIndex.value = if (currentEntry == null) Queue.INDEX_NONE else index
		_entry.value = currentEntry

		return currentEntry
	}

	// Peeking

	override suspend fun peekPrevious(): QueueEntry? = currentQueueIndicesPlayed.lastOrNull()?.let {
		getOrSupplyEntry(it)
	}

	override suspend fun peekNext(
		usePlaybackOrder: Boolean,
		useRepeatMode: Boolean,
	): QueueEntry? = peekNext(1, usePlaybackOrder, useRepeatMode).firstOrNull()

	override suspend fun peekNext(
		amount: Int,
		usePlaybackOrder: Boolean,
		useRepeatMode: Boolean,
	): Collection<QueueEntry> {
		return getNextIndices(amount, usePlaybackOrder, useRepeatMode)
			.mapNotNull { index -> getOrSupplyEntry(index) }
	}
}

val PlaybackManager.queue: Queue get() = requireNotNull(getService<QueueService>())
