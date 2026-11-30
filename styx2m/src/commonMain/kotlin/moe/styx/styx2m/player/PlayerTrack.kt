package moe.styx.styx2m.player

enum class PlayerTrackType {
    AUDIO,
    SUBTITLE,
    VIDEO,
    UNKNOWN
}

data class PlayerTrack(
    val id: Int,
    val type: PlayerTrackType,
    val title: String? = null,
    val language: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val isSelected: Boolean = false,
    val codec: String? = null,
    val channels: Int? = null
)

fun PlayerTrack.displayTitle(): String {
    val lang = language?.takeIf { it.isNotBlank() }?.let(::formatLanguageLabel)
    val label = title?.trim()?.takeIf { it.isNotBlank() }
    return when {
        lang != null && label != null -> {
            if (label.contains(lang, ignoreCase = true)) label else "$lang · $label"
        }

        lang != null -> lang
        label != null -> label
        else -> "Track #$id"
    }
}

fun PlayerTrack.displayMetadata(): String? {
    val parts = buildList {
        codec?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
        if (type == PlayerTrackType.AUDIO && channels != null && channels > 0) {
            add(
                when (channels) {
                    1 -> "Mono"
                    2 -> "2.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> "${channels}ch"
                }
            )
        }
        if (isForced) add("Forced")
        if (isDefault) add("Default")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun formatLanguageLabel(raw: String): String {
    return when (raw.lowercase()) {
        "en", "eng" -> "English"
        "ja", "jpn" -> "Japanese"
        "de", "deu", "ger" -> "German"
        "fr", "fra", "fre" -> "French"
        "es", "spa" -> "Spanish"
        "it", "ita" -> "Italian"
        "pt", "por" -> "Portuguese"
        "ru", "rus" -> "Russian"
        "ko", "kor" -> "Korean"
        "zh", "zho", "chi" -> "Chinese"
        "und" -> "Unknown"
        else -> raw.replaceFirstChar { it.uppercase() }
    }
}
