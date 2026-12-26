package com.nuvio.app.features.downloads

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.normalizeSeasonNumber
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.PluginsUiState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.streams.InstalledStreamAddonTarget
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamLoadCompletion
import com.nuvio.app.features.streams.StreamSearchSessions
import com.nuvio.app.features.streams.StreamSearchTargets
import com.nuvio.app.features.streams.streamAddonInstanceId
import com.nuvio.app.features.streams.supportsStream
import com.nuvio.app.features.streams.toPluginProviderGroups
import com.nuvio.app.features.usenet.UsenetStreamSource
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class BulkDownloadProgress(
    val label: String,
    val current: Int,
    val total: Int,
    val queued: Int,
    val skipped: Int,
    val failed: Int,
)

object AutoDownloadManager {
    private const val STREAM_SEARCH_TIMEOUT_MS = 20_000L
    private val log = Logger.withTag("AutoDownloadManager")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _bulkProgress = MutableStateFlow<BulkDownloadProgress?>(null)
    val bulkProgress: StateFlow<BulkDownloadProgress?> = _bulkProgress.asStateFlow()

    private var activeBulkJob: Job? = null

    fun cancelBulkDownload() {
        activeBulkJob?.cancel()
        activeBulkJob = null
        _bulkProgress.value = null
        NuvioToastController.show("Bulk download queuing cancelled")
    }

    fun enqueueFromPoster(preview: MetaPreview) {
        scope.launch {
            val label = preview.name.ifBlank { preview.id }
            if (preview.type.equals("series", ignoreCase = true) ||
                preview.type.equals("tv", ignoreCase = true) ||
                preview.type.equals("anime", ignoreCase = true)
            ) {
                NuvioToastController.show("Loading episodes for $label...")
                val meta = MetaDetailsRepository.fetch(preview.type, preview.id)
                if (meta != null && meta.videos.isNotEmpty()) {
                    enqueueAllSeasons(meta)
                } else {
                    NuvioToastController.show("Could not load episodes for $label")
                }
                return@launch
            }
            NuvioToastController.show("Finding download for $label...")
            val result = resolveAndEnqueue(
                contentType = preview.type,
                videoId = preview.id,
                parentMetaId = preview.id,
                parentMetaType = preview.type,
                title = label,
                logo = preview.logo,
                poster = preview.poster,
                background = preview.background,
                seasonNumber = null,
                episodeNumber = null,
                episodeTitle = null,
                episodeThumbnail = null,
            )
            when (result) {
                DownloadEnqueueResult.Started -> NuvioToastController.show("Downloading $label")
                DownloadEnqueueResult.Replaced -> NuvioToastController.show("Updated download for $label")
                null -> NuvioToastController.show("No downloadable stream found for $label")
                else -> NuvioToastController.show(result.toastMessage())
            }
        }
    }

    fun enqueueFromContinueWatching(item: ContinueWatchingItem) {
        scope.launch {
            val label = buildString {
                append(item.title)
                if (item.seasonNumber != null && item.episodeNumber != null) {
                    append(" S")
                    append(item.seasonNumber.toString().padStart(2, '0'))
                    append('E')
                    append(item.episodeNumber.toString().padStart(2, '0'))
                }
            }
            NuvioToastController.show("Finding download for $label...")

            val result = resolveAndEnqueue(
                contentType = item.parentMetaType,
                videoId = item.videoId,
                parentMetaId = item.parentMetaId,
                parentMetaType = item.parentMetaType,
                title = item.title,
                logo = item.logo,
                poster = item.poster,
                background = item.background,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                episodeTitle = item.episodeTitle,
                episodeThumbnail = item.episodeThumbnail,
            )

            when (result) {
                DownloadEnqueueResult.Started -> NuvioToastController.show("Downloading $label")
                DownloadEnqueueResult.Replaced -> NuvioToastController.show("Updated download for $label")
                null -> NuvioToastController.show("No downloadable stream found for $label")
                else -> NuvioToastController.show(result.toastMessage())
            }
        }
    }

    fun enqueueSeason(
        meta: MetaDetails,
        seasonNumber: Int,
        todayIsoDate: String? = null,
    ) {
        val episodes = meta.videos
            .filter { video ->
                normalizeSeasonNumber(video.season) == normalizeSeasonNumber(seasonNumber) &&
                    isEpisodeReleased(video, todayIsoDate)
            }
            .sortedBy { it.episode ?: Int.MAX_VALUE }

        if (episodes.isEmpty()) {
            NuvioToastController.show("No released episodes found for Season $seasonNumber")
            return
        }

        val label = if (seasonNumber <= 0) "${meta.name} Specials" else "${meta.name} Season $seasonNumber"
        startBulkQueue(meta = meta, episodes = episodes, label = label)
    }

    fun enqueueAllSeasons(
        meta: MetaDetails,
        todayIsoDate: String? = null,
    ) {
        val episodes = meta.videos
            .filter { video ->
                val season = normalizeSeasonNumber(video.season) ?: 0
                season > 0 && isEpisodeReleased(video, todayIsoDate)
            }
            .sortedWith(compareBy({ normalizeSeasonNumber(it.season) ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }))

        if (episodes.isEmpty()) {
            NuvioToastController.show("No released episodes found for ${meta.name}")
            return
        }

        startBulkQueue(meta = meta, episodes = episodes, label = "${meta.name} (All Seasons)")
    }

    private fun startBulkQueue(
        meta: MetaDetails,
        episodes: List<MetaVideo>,
        label: String,
    ) {
        activeBulkJob?.cancel()
        DownloadsRepository.ensureLoaded()

        activeBulkJob = scope.launch {
            var queued = 0
            var skipped = 0
            var failed = 0
            val total = episodes.size

            _bulkProgress.value = BulkDownloadProgress(
                label = label,
                current = 0,
                total = total,
                queued = 0,
                skipped = 0,
                failed = 0,
            )
            NuvioToastController.show("Preparing $total episodes for $label...")

            try {
                episodes.forEachIndexed { index, episode ->
                    val season = normalizeSeasonNumber(episode.season)
                    val epNum = episode.episode
                    if (DownloadsRepository.isContentQueuedOrCompleted(meta.id, season, epNum)) {
                        skipped++
                    } else {
                        val videoId = buildPlaybackVideoId(
                            parentMetaId = meta.id,
                            seasonNumber = season,
                            episodeNumber = epNum,
                            fallbackVideoId = episode.id,
                        )
                        val result = resolveAndEnqueue(
                            contentType = meta.type,
                            videoId = videoId,
                            parentMetaId = meta.id,
                            parentMetaType = meta.type,
                            title = meta.name,
                            logo = meta.logo,
                            poster = meta.poster,
                            background = meta.background,
                            seasonNumber = season,
                            episodeNumber = epNum,
                            episodeTitle = episode.title,
                            episodeThumbnail = episode.thumbnail,
                        )
                        if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                            queued++
                        } else {
                            failed++
                        }
                    }

                    _bulkProgress.value = BulkDownloadProgress(
                        label = label,
                        current = index + 1,
                        total = total,
                        queued = queued,
                        skipped = skipped,
                        failed = failed,
                    )
                }

                val summary = buildString {
                    append("Queued $queued")
                    if (skipped > 0) append(", skipped $skipped")
                    if (failed > 0) append(", unavailable $failed")
                    append(" for $label")
                }
                NuvioToastController.show(summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                _bulkProgress.value = null
            }
        }
    }

    private suspend fun resolveAndEnqueue(
        contentType: String,
        videoId: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        episodeThumbnail: String?,
    ): DownloadEnqueueResult? {
        DownloadsRepository.ensureLoaded()
        val qualityPref = DownloadQualityOption.fromKey(DownloadsRepository.uiState.value.preferredQuality)
        val allowP2p = P2pSettingsRepository.isVisible && run {
            P2pSettingsRepository.ensureLoaded()
            P2pSettingsRepository.uiState.value.p2pEnabled
        }

        val candidates = collectStreams(
            type = contentType,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
        )
        val bestStream = DownloadPreferences.selectBestDownloadStream(
            streams = candidates,
            preferredQuality = qualityPref,
            allowP2p = allowP2p,
        ) ?: return null

        return DownloadsRepository.enqueueFromStream(
            contentType = contentType,
            videoId = videoId,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            title = title,
            logo = logo,
            poster = poster,
            background = background,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            episodeThumbnail = episodeThumbnail,
            stream = bestStream,
        )
    }

    private suspend fun collectStreams(
        type: String,
        videoId: String,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
    ): List<StreamItem> {
        val embeddedStreams = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (embeddedStreams.isNotEmpty()) {
            return embeddedStreams
        }

        val pluginUiState = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.initialize()
            PluginRepository.uiState.value
        } else {
            PluginsUiState(pluginsEnabled = false)
        }
        val debridSettings = DebridSettingsRepository.snapshot()
        val serverSources = ServerStreams.sources(type, videoId, season, episode, false, debridSettings)
        val installedAddons = AddonRepository.uiState.value.addons.enabledAddons()
        val pluginScrapers = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.getEnabledScrapersForType(type)
        } else {
            emptyList()
        }
        val pluginProviderGroups = pluginScrapers.toPluginProviderGroups(
            repositories = pluginUiState.repositories,
            groupByRepository = pluginUiState.groupStreamsByRepository,
        )
        val usenetSource = UsenetStreamSource.create(type, videoId, season, episode, parentMetaId)
        val streamAddons = installedAddons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            if (!manifest.supportsStream(type, videoId)) return@mapNotNull null
            InstalledStreamAddonTarget(
                addonName = addon.displayTitle.ifBlank { manifest.name },
                addonId = addon.streamAddonInstanceId(manifest.id),
                manifest = manifest,
                manifestUrl = addon.manifestUrl,
            )
        }

        if (streamAddons.isEmpty() && pluginProviderGroups.isEmpty() && serverSources.isEmpty() && usenetSource == null) {
            return emptyList()
        }

        val targets = StreamSearchTargets(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            streamAddons = streamAddons,
            serverSources = serverSources,
            pluginProviderGroups = pluginProviderGroups,
            usenetSource = usenetSource,
        )

        val collected = mutableListOf<StreamItem>()
        withTimeoutOrNull(STREAM_SEARCH_TIMEOUT_MS) {
            StreamSearchSessions.search(
                profileId = ProfileRepository.activeProfileId,
                targets = targets,
                forceRefresh = false,
            ).collect { completion ->
                when (completion) {
                    is StreamLoadCompletion.Addon -> collected += completion.group.streams
                    is StreamLoadCompletion.PluginScraper -> collected += completion.streams
                }
            }
        }
        log.d { "Collected ${collected.size} candidate streams for type=$type id=$videoId" }
        return collected
    }

    private fun isEpisodeReleased(video: MetaVideo, todayIsoDate: String?): Boolean {
        val released = video.released?.take(10)?.takeIf { it.length == 10 } ?: return true
        if (todayIsoDate == null) return true
        return released <= todayIsoDate
    }
}
