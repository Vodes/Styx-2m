package moe.styx.styx2m.views.tv.comp

import kotlinx.coroutines.launch
import moe.styx.common.compose.extensions.extrapolatedDurationSeconds
import moe.styx.common.compose.navigation.screenModelScope
import moe.styx.common.compose.threads.RequestQueue
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.Media
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaWatched
import moe.styx.common.extension.currentUnixSeconds
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.getProgress
import moe.styx.styx2m.misc.secondsDurationString
import kotlin.math.roundToInt

internal fun MainDataViewModelStorage.findWatchedEntry(entry: MediaEntry): MediaWatched? {
    return watchedByEntryId[entry.GUID.lowercase()]
}

internal fun MainDataViewModelStorage.progressFor(entry: MediaEntry): Long {
    return findWatchedEntry(entry).getProgress()
}

internal fun MainDataViewModelStorage.entryToPlay(media: Media, entries: List<MediaEntry>): MediaEntry? {
    if (entries.isEmpty()) {
        return null
    }

    if (!media.isSeries.toBoolean()) {
        return entries.first()
    }

    val watchedMap = watchedByEntryId
    var firstEntry: MediaEntry? = null
    var firstEntryNum = Double.POSITIVE_INFINITY
    var lastCompletedEntry: MediaEntry? = null
    var lastCompletedNum = Double.NEGATIVE_INFINITY

    for (entry in entries) {
        val num = entry.entryNumber.toDoubleOrNull() ?: 0.0
        if (num < firstEntryNum) {
            firstEntryNum = num
            firstEntry = entry
        }
        val watched = watchedMap[entry.GUID.lowercase()]
        if (watched != null && watched.maxProgress >= 85F && num >= lastCompletedNum) {
            lastCompletedNum = num
            lastCompletedEntry = entry
        }
    }

    if (lastCompletedEntry == null) {
        return firstEntry
    }

    var nextAfterCompleted: MediaEntry? = null
    var nextAfterCompletedNum = Double.POSITIVE_INFINITY
    for (entry in entries) {
        val num = entry.entryNumber.toDoubleOrNull() ?: 0.0
        if (num > lastCompletedNum && num < nextAfterCompletedNum) {
            nextAfterCompletedNum = num
            nextAfterCompleted = entry
        }
    }

    return nextAfterCompleted ?: lastCompletedEntry
}

internal fun MainDataViewModelStorage.entryToPlay(mediaStorage: MediaStorage): MediaEntry? {
    return entryToPlay(mediaStorage.media, mediaStorage.entries)
}

internal fun MainDataViewModelStorage.playLabel(media: Media, entry: MediaEntry?): String {
    if (entry == null) return "Open"
    val watched = findWatchedEntry(entry)
    val inProgress = watched != null && watched.progress > 0L && watched.maxProgress < 85F
    if (!media.isSeries.toBoolean()) {
        return if (inProgress) "Resume Movie" else "Play Movie"
    }

    return if (inProgress) {
        "Resume Ep ${entry.entryNumber}"
    } else {
        "Play Ep ${entry.entryNumber}"
    }
}

internal fun MainDataViewModelStorage.playLabel(mediaStorage: MediaStorage): String {
    return playLabel(mediaStorage.media, entryToPlay(mediaStorage))
}

internal fun MainDataViewModelStorage.mediaProgressFraction(media: Media, entries: List<MediaEntry>): Float {
    val target = entryToPlay(media, entries) ?: return 0f
    val watched = findWatchedEntry(target) ?: return 0f
    if (watched.maxProgress >= 85F) return 0f
    return (watched.progressPercent / 100f).coerceIn(0f, 1f)
}

internal fun MainDataViewModelStorage.nextActionBadge(media: Media, entries: List<MediaEntry>): String {
    val target = entryToPlay(media, entries) ?: return "Open"
    val watched = findWatchedEntry(target)
    val inProgress = watched != null && watched.progress > 0L && watched.maxProgress < 85F
    val pct = watched?.progressPercent?.roundToInt()?.coerceIn(1, 99)

    if (!media.isSeries.toBoolean()) {
        return when {
            inProgress && pct != null -> "Resume · $pct%"
            watched != null && watched.maxProgress >= 85F -> "Watched"
            else -> "Play Movie"
        }
    }

    return when {
        inProgress && pct != null -> "Resume Ep ${target.entryNumber} · $pct%"
        watched != null && watched.maxProgress >= 85F -> "Watched"
        else -> "Next: Ep ${target.entryNumber}"
    }
}

internal fun MediaWatched.progressSummaryLabel(): String? {
    if (maxProgress >= 85F) return null
    val pct = progressPercent.roundToInt().coerceIn(0, 99)
    val estimatedTotal = extrapolatedDurationSeconds()
    return when {
        progress > 0L && estimatedTotal != null -> {
            "${progress.secondsDurationString()} / ~${estimatedTotal.secondsDurationString()}"
        }

        progress > 0L && pct > 0 -> {
            "${progress.secondsDurationString()} · $pct%"
        }

        pct > 0 -> "$pct%"
        else -> null
    }
}

internal fun MainDataViewModel.toggleFavourite(media: Media, isCurrentlyFavourite: Boolean) {
    val jobs = if (isCurrentlyFavourite) {
        RequestQueue.removeFav(media)
    } else {
        RequestQueue.addFav(media)
    } ?: return
    screenModelScope.launch {
        jobs.first.join()
        updateData(forceUpdate = true)
    }
}

internal fun MainDataViewModel.toggleEntryWatched(entry: MediaEntry, currentlyWatched: Boolean) {
    screenModelScope.launch {
        if (currentlyWatched) {
            val jobs = RequestQueue.removeWatched(entry)
            jobs.first.join()
        } else {
            val jobs = RequestQueue.updateWatched(
                MediaWatched(
                    entryID = entry.GUID,
                    userID = "",
                    lastWatched = currentUnixSeconds(),
                    progress = 0L,
                    progressPercent = 100F,
                    maxProgress = 100F
                )
            )
            jobs.first.join()
        }
        updateData(forceUpdate = true)
    }
}
