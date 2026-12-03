package moe.styx.styx2m.player

import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.containsAny
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import kotlin.math.abs

internal const val PLAYER_PERFORMANCE_OVERLAY_KEY = "player-performance-overlay"
internal const val SUBTITLE_DELAY_STEP_MS = 100L
internal val PlaybackSpeedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

val PlaybackStatus.isPausedOrEnded: Boolean
    get() = this is PlaybackStatus.Paused || this is PlaybackStatus.EOF

val PlaybackStatus.isLoading: Boolean
    get() = this is PlaybackStatus.Buffering || this is PlaybackStatus.Seeking

fun clampSeekPosition(targetSeconds: Long, durationSeconds: Long): Long {
    if (durationSeconds <= 0L) return targetSeconds.coerceAtLeast(0L)
    return targetSeconds.coerceIn(0L, (durationSeconds - 1L).coerceAtLeast(0L))
}

fun formatPlaybackSpeed(speed: Float, includeNormalLabel: Boolean = false): String {
    if (abs(speed - 1.0f) < 0.01f) {
        return if (includeNormalLabel) "1× (Normal)" else "1×"
    }
    return "$speed×".replace(".0×", "×")
}

fun formatSubtitleDelay(delayMs: Long): String = if (delayMs >= 0L) "+${delayMs}ms" else "${delayMs}ms"

fun hasActiveSettingsOverrides(
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    subtitleDelayMs: Long
): Boolean = abs(playbackSpeed - 1.0f) > 0.01f ||
    aspectMode != VideoAspectMode.FIT ||
    subtitleDelayMs != 0L

fun buildPlayerHeaderLabels(
    mediaName: String,
    isSeries: Boolean,
    entry: MediaEntry?,
    embeddedTitle: String,
    durationSeconds: Long,
    fallbackChapterTitle: String? = null
): Pair<String, String?> {
    val cleanEmbedded = embeddedTitle.trim().takeIf { it.isNotBlank() && !it.contains("?token") }
    val primaryTitle = mediaName.ifBlank { cleanEmbedded ?: "Unknown" }

    val subtitleParts = buildList {
        if (isSeries && entry != null && entry.entryNumber.isNotBlank()) {
            add("Ep ${entry.entryNumber}")
        }
        val entryTitle = entry?.nameEN?.takeIf { it.isNotBlank() }
            ?: entry?.nameDE?.takeIf { it.isNotBlank() }
            ?: cleanEmbedded?.takeIf { !it.equals(primaryTitle, ignoreCase = true) }
        if (!entryTitle.isNullOrBlank()) {
            add(entryTitle)
        } else if (!fallbackChapterTitle.isNullOrBlank()) {
            add(fallbackChapterTitle)
        }
        if (durationSeconds > 0L) {
            add(durationSeconds.secondsDurationString())
        }
    }

    return primaryTitle to subtitleParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

fun List<Chapter>.normalizedSorted(): List<Chapter> {
    if (isNormalizedSorted()) return this
    return filter { !it.time.isNaN() && !it.time.isInfinite() && it.time >= 0f }
        .sortedBy(Chapter::time)
}

private fun List<Chapter>.isNormalizedSorted(): Boolean {
    var prev = -1f
    for (chapter in this) {
        val t = chapter.time
        if (t.isNaN() || t.isInfinite() || t < 0f || t < prev) return false
        prev = t
    }
    return true
}

fun List<Chapter>.activeChapterIndexAt(positionSeconds: Long): Int {
    if (isEmpty()) return -1
    return indexOfLast { it.time <= positionSeconds + 0.5f }.coerceAtLeast(0)
}

fun List<Chapter>.activeChapterAt(positionSeconds: Long): Chapter? {
    if (isEmpty()) return null
    val sorted = normalizedSorted()
    val index = sorted.activeChapterIndexAt(positionSeconds)
    return sorted.getOrNull(index)
}

fun String.isIntroOrOutroChapter(): Boolean {
    if (isBlank()) return false
    return containsAny("op", "opening", "intro", "ed", "ending", "credits", "outro")
}

data class PlayerClockState(
    val currentClock: String,
    val finishClock: String
)

private class ClockStateCache(var value: PlayerClockState = EmptyPlayerClockState)

@Composable
fun rememberPlayerClock(
    active: Boolean,
    remainingSeconds: Long,
    durationSeconds: Long
): PlayerClockState {
    var clockTick by remember { mutableIntStateOf(0) }
    val lastState = remember { ClockStateCache() }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            delay(15_000L)
            clockTick += 1
        }
    }
    if (!active) {
        return lastState.value
    }
    val remainingBucket = remainingSeconds / 15L
    val hasDuration = durationSeconds > 0L
    val currentClock = remember(clockTick) { currentClockTimeString(0L) }
    val finishClock = remember(clockTick, remainingBucket, hasDuration) {
        if (hasDuration) currentClockTimeString(remainingSeconds) else ""
    }
    return PlayerClockState(currentClock = currentClock, finishClock = finishClock).also {
        lastState.value = it
    }
}

private val EmptyPlayerClockState = PlayerClockState(currentClock = "", finishClock = "")

data class PlayerTrackGroups(
    val audioTracks: List<PlayerTrack>,
    val subtitleTracks: List<PlayerTrack>
) {
    val hasTracks: Boolean
        get() = audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty()
}

@Composable
fun rememberPlayerTrackGroups(tracks: List<PlayerTrack>): PlayerTrackGroups = remember(tracks) {
    PlayerTrackGroups(
        audioTracks = tracks.filter { it.type == PlayerTrackType.AUDIO },
        subtitleTracks = tracks.filter { it.type == PlayerTrackType.SUBTITLE }
    )
}

@Composable
fun PlayerDiagnosticsPollingEffect(
    mediaPlayer: MediaPlayer,
    enabled: Boolean
) {
    LaunchedEffect(enabled) {
        mediaPlayer.setDiagnosticsEnabled(enabled)
    }
    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer.setDiagnosticsEnabled(false)
        }
    }
}
