package moe.styx.styx2m.views.tv.comp

import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaWatched
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.getProgress

internal fun MainDataViewModelStorage.findWatchedEntry(entry: MediaEntry): MediaWatched? {
    return watchedByEntryId[entry.GUID.lowercase()]
}

internal fun MainDataViewModelStorage.progressFor(entry: MediaEntry): Long {
    return findWatchedEntry(entry).getProgress()
}

internal fun MainDataViewModelStorage.unwatchedCount(mediaStorage: MediaStorage): Int {
    val watchedMap = watchedByEntryId
    return mediaStorage.entries.count { (watchedMap[it.GUID.lowercase()]?.maxProgress ?: 0F) < 85F }
}

internal fun MainDataViewModelStorage.entryToPlay(mediaStorage: MediaStorage): MediaEntry? {
    if (mediaStorage.entries.isEmpty()) {
        return null
    }

    if (!mediaStorage.media.isSeries.toBoolean()) {
        return mediaStorage.entries.first()
    }

    val watchedMap = watchedByEntryId
    val sortedByNumber = mediaStorage.entries
        .map { entry ->
            Triple(
                entry,
                entry.entryNumber.toDoubleOrNull() ?: 0.0,
                watchedMap[entry.GUID.lowercase()]
            )
        }
        .sortedBy { it.second }
    val lastWatched = sortedByNumber.lastOrNull { it.third != null }

    if (lastWatched != null && (lastWatched.third?.maxProgress ?: 0F) < 85F) {
        return lastWatched.first
    }

    val lastWatchedNum = lastWatched?.second ?: 0.0
    val nextUnwatched = sortedByNumber.firstOrNull { (_, num, watched) ->
        watched == null && num > lastWatchedNum
    }
    if (nextUnwatched != null) {
        return nextUnwatched.first
    }

    return lastWatched?.first ?: sortedByNumber.first().first
}

internal fun MainDataViewModelStorage.playLabel(mediaStorage: MediaStorage): String {
    val entry = entryToPlay(mediaStorage) ?: return "Open"
    if (!mediaStorage.media.isSeries.toBoolean()) {
        return "Play Movie"
    }

    val watched = findWatchedEntry(entry)
    return if (watched != null && watched.maxProgress < 85F) {
        "Resume Episode ${entry.entryNumber}"
    } else {
        "Play Episode ${entry.entryNumber}"
    }
}
