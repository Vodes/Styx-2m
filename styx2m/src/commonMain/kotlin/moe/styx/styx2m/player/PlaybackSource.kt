package moe.styx.styx2m.player

sealed interface PlaybackSource {
    data class LocalFile(val path: String) : PlaybackSource
    data class RemoteUrl(val url: String) : PlaybackSource
    data class Unavailable(val message: String) : PlaybackSource
}

internal val PlaybackSource.diagnosticLabel: String
    get() = when (this) {
        is PlaybackSource.LocalFile -> "Local"
        is PlaybackSource.RemoteUrl -> "Stream"
        is PlaybackSource.Unavailable -> "Unavailable"
    }
