package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamItem

enum class DownloadQualityOption(
    val storageKey: String,
    val label: String,
    val targetHeight: Int?,
) {
    AUTO(
        storageKey = "auto",
        label = "Auto (Best available)",
        targetHeight = null,
    ),
    UHD_4K(
        storageKey = "2160p",
        label = "4K (2160p)",
        targetHeight = 2160,
    ),
    FHD_1080P(
        storageKey = "1080p",
        label = "1080p (Full HD)",
        targetHeight = 1080,
    ),
    HD_720P(
        storageKey = "720p",
        label = "720p (HD)",
        targetHeight = 720,
    ),
    SD_480P(
        storageKey = "480p",
        label = "480p (SD)",
        targetHeight = 480,
    );

    companion object {
        fun fromKey(key: String?): DownloadQualityOption {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.storageKey == normalized } ?: AUTO
        }
    }
}

enum class DownloadSubtitleOption(
    val storageKey: String,
    val label: String,
    private val matchTokens: List<String>,
) {
    ALL(
        storageKey = "all",
        label = "All languages",
        matchTokens = emptyList(),
    ),
    ARABIC(
        storageKey = "ar",
        label = "Arabic (ar)",
        matchTokens = listOf("ar", "ara", "arb", "arabic", "عرب", "العربية"),
    ),
    ENGLISH(
        storageKey = "en",
        label = "English (en)",
        matchTokens = listOf("en", "eng", "english"),
    ),
    SPANISH(
        storageKey = "es",
        label = "Spanish (es)",
        matchTokens = listOf("es", "spa", "spanish", "español", "espanol"),
    ),
    FRENCH(
        storageKey = "fr",
        label = "French (fr)",
        matchTokens = listOf("fr", "fra", "fre", "french", "français", "francais"),
    ),
    TURKISH(
        storageKey = "tr",
        label = "Turkish (tr)",
        matchTokens = listOf("tr", "tur", "turkish", "türkçe", "turkce"),
    ),
    OFF(
        storageKey = "off",
        label = "Off (No subtitles)",
        matchTokens = emptyList(),
    );

    fun matches(language: String?, name: String?): Boolean {
        if (this == ALL) return true
        if (this == OFF) return false
        val normalizedLang = language?.trim()?.lowercase().orEmpty()
        val normalizedName = name?.trim()?.lowercase().orEmpty()
        val primaryLang = normalizedLang.substringBefore('-').substringBefore('_')
        return matchTokens.any { token ->
            normalizedLang == token ||
                primaryLang == token ||
                (token.length >= 3 && (normalizedLang.contains(token) || normalizedName.contains(token)))
        }
    }

    companion object {
        fun fromKey(key: String?): DownloadSubtitleOption {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.storageKey == normalized } ?: ALL
        }
    }
}

object DownloadPreferences {
    const val DEFAULT_QUALITY_KEY: String = "auto"
    const val DEFAULT_SUBTITLE_KEY: String = "all"

    fun parseStreamHeight(stream: StreamItem): Int? {
        val text = buildString {
            append(stream.name.orEmpty()).append(' ')
            append(stream.title.orEmpty()).append(' ')
            append(stream.description.orEmpty()).append(' ')
            append(stream.behaviorHints.filename.orEmpty())
        }.lowercase()

        return when {
            Regex("\\b(2160p|4k|uhd)\\b").containsMatchIn(text) -> 2160
            Regex("\\b(1440p|2k)\\b").containsMatchIn(text) -> 1440
            Regex("\\b(1080p|fhd|fullhd|full hd)\\b").containsMatchIn(text) -> 1080
            Regex("\\b(720p|hd)\\b").containsMatchIn(text) -> 720
            Regex("\\b(480p|sd)\\b").containsMatchIn(text) -> 480
            Regex("\\b(360p)\\b").containsMatchIn(text) -> 360
            else -> null
        }
    }

    fun isStreamDownloadable(stream: StreamItem, allowP2p: Boolean): Boolean {
        if (stream.behaviorHints.clearKeys != null) return false
        val directUrl = stream.playableDirectUrl?.trim().orEmpty()
        if (directUrl.isNotBlank()) {
            val lower = directUrl.lowercase()
            if (lower.startsWith("magnet:")) return false
            if (lower.endsWith(".m3u8") || lower.contains(".m3u8?")) return false
            if (lower.endsWith(".mpd") || lower.contains(".mpd?")) return false
            if (lower.endsWith(".torrent") || lower.contains(".torrent?")) return false
            if (lower.startsWith("http://") || lower.startsWith("https://")) return true
        }
        return allowP2p && stream.p2pInfoHash != null
    }

    fun selectBestDownloadStream(
        streams: List<StreamItem>,
        preferredQuality: DownloadQualityOption,
        allowP2p: Boolean,
    ): StreamItem? {
        val downloadable = streams.filter { isStreamDownloadable(it, allowP2p) }
        if (downloadable.isEmpty()) return null

        val target = preferredQuality.targetHeight
        return downloadable.maxByOrNull { stream ->
            val directBonus = if (!stream.playableDirectUrl.isNullOrBlank()) 1_000_000 else 0
            val debridBonus = if (stream.debridResolved) 100_000 else 0
            val height = parseStreamHeight(stream) ?: 0
            val qualityScore = if (target == null) {
                height * 10
            } else {
                when {
                    height == target -> 50_000
                    height in 1..target -> 25_000 + height * 5
                    height > target -> 10_000 - (height - target)
                    else -> 5_000
                }
            }
            directBonus + debridBonus + qualityScore
        }
    }
}
