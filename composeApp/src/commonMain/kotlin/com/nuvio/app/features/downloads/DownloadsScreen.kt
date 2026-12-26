package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_delete_confirm_message
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.downloads_delete_message
import nuvio.composeapp.generated.resources.downloads_delete_title
import nuvio.composeapp.generated.resources.downloads_empty_message
import nuvio.composeapp.generated.resources.downloads_empty_title
import nuvio.composeapp.generated.resources.downloads_episodes
import nuvio.composeapp.generated.resources.downloads_open_directory
import nuvio.composeapp.generated.resources.downloads_open_directory_failed
import nuvio.composeapp.generated.resources.downloads_pause_all
import nuvio.composeapp.generated.resources.downloads_resume_all
import nuvio.composeapp.generated.resources.downloads_section_active
import nuvio.composeapp.generated.resources.downloads_section_downloaded
import nuvio.composeapp.generated.resources.downloads_show_downloads
import nuvio.composeapp.generated.resources.downloads_titles
import nuvio.composeapp.generated.resources.downloads_watched_count
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: (DownloadItem) -> Unit,
    initialShowId: String? = null,
    onNavigateToShow: ((showId: String, title: String) -> Unit)? = null,
    onBackFromShow: (() -> Unit)? = null,
    topChromePadding: Dp? = null,
    showBackButton: Boolean = true,
) {
    val uiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.completedItems.size) {
        DownloadsRepository.markCompletedSeen()
    }

    var selectedShowId by rememberSaveable(initialShowId) { mutableStateOf(initialShowId) }
    var actionsItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var showPreferencesDialog by rememberSaveable { mutableStateOf(false) }
    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var confirmBulkDelete by rememberSaveable { mutableStateOf(false) }
    val visibleItems = remember(selectedShowId, uiState.items) {
        if (selectedShowId == null) uiState.items
        else uiState.items.filter { it.isEpisode && it.parentMetaId == selectedShowId }
    }
    val selectedIdSet = remember(selectedIds) { selectedIds.toSet() }
    fun toggleSelectIds(ids: List<String>) {
        val allSelected = ids.isNotEmpty() && ids.all { it in selectedIdSet }
        selectedIds = if (allSelected) {
            selectedIds.filterNot { it in ids }
        } else {
            (selectedIds + ids).distinct()
        }
    }
    val bulkProgress by remember { AutoDownloadManager.bulkProgress }.collectAsStateWithLifecycle()
    val selectedQuality = DownloadQualityOption.fromKey(uiState.preferredQuality)
    val selectedSubtitle = DownloadSubtitleOption.fromKey(uiState.preferredSubtitleLanguage)
    val speeds = rememberDownloadSpeeds(uiState.items)
    val watchStatusOf = remember(watchProgressState, watchedState) {
        { item: DownloadItem -> item.watchStatus(watchProgressState) }
    }
    val openDownloadsDirectoryFailedText = stringResource(Res.string.downloads_open_directory_failed)
    val selectedShowTitle = remember(selectedShowId, uiState.items) {
        selectedShowId?.let { showId ->
            uiState.items.firstOrNull { it.isEpisode && it.parentMetaId == showId }?.title
        }
    }
    val onOpenActions: (DownloadItem) -> Unit = { actionsItemId = it.id }

    PlatformBackHandler(enabled = selectedShowId != null && onBackFromShow == null) {
        selectedShowId = null
    }

    NuvioScreen {
        stickyHeader {
            NuvioScreenHeader(
                title = if (selectedShowId == null) {
                    stringResource(Res.string.compose_settings_root_downloads_title)
                } else {
                    selectedShowTitle ?: stringResource(Res.string.downloads_show_downloads)
                },
                topPadding = topChromePadding,
                onBack = if (showBackButton || selectedShowId != null) {
                    {
                        if (selectedShowId != null) {
                            onBackFromShow?.invoke() ?: run { selectedShowId = null }
                        } else {
                            onBack()
                        }
                    }
                } else null,
                actions = {
                    if (visibleItems.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                isSelectionMode = !isSelectionMode
                                if (!isSelectionMode) selectedIds = emptyList()
                            },
                        ) {
                            Text(if (isSelectionMode) "Done" else "Select")
                        }
                    }
                    IconButton(
                        onClick = { showPreferencesDialog = true },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Download preferences",
                        )
                    }
                    IconButton(
                        onClick = {
                            if (!DownloadsPlatformDownloader.openDownloadsDirectory()) {
                                NuvioToastController.show(openDownloadsDirectoryFailedText)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = stringResource(Res.string.downloads_open_directory),
                        )
                    }
                },
            )
        }

        if (selectedShowId == null) {
            item(key = "download_defaults_banner") {
                val tokens = MaterialTheme.nuvio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = tokens.spacing.screenHorizontal, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.colors.surfaceCard)
                        .clickable { showPreferencesDialog = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Default Download Settings",
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.colors.textPrimary,
                        )
                        Text(
                            text = "${selectedQuality.label}  ·  Subtitles: ${selectedSubtitle.label}",
                            style = MaterialTheme.nuvioTypeScale.bodySm,
                            color = tokens.colors.textMuted,
                        )
                    }
                    Text(
                        text = "Change",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.accent,
                    )
                }
            }
            bulkProgress?.let { progress ->
                item(key = "bulk_queue_progress") {
                    val tokens = MaterialTheme.nuvio
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = tokens.spacing.screenHorizontal, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tokens.colors.surfaceCard)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Queuing ${progress.label}",
                                style = MaterialTheme.typography.titleSmall,
                                color = tokens.colors.textPrimary,
                            )
                            Text(
                                text = "${progress.current}/${progress.total} checked  ·  ${progress.queued} queued",
                                style = MaterialTheme.nuvioTypeScale.bodySm,
                                color = tokens.colors.textMuted,
                            )
                        }
                        IconButton(onClick = { AutoDownloadManager.cancelBulkDownload() }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel queuing",
                            )
                        }
                    }
                }
            }
        }

        if (isSelectionMode) {
            item(key = "selection_action_bar") {
                val tokens = MaterialTheme.nuvio
                val allVisibleIds = visibleItems.map { it.id }
                val allSelected = allVisibleIds.isNotEmpty() && allVisibleIds.all { it in selectedIdSet }
                val selectedItems = uiState.items.filter { it.id in selectedIdSet }
                val canPause = selectedItems.any { it.status == DownloadStatus.Downloading }
                val canResume = selectedItems.any { it.status == DownloadStatus.Paused || it.status == DownloadStatus.Failed }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = tokens.spacing.screenHorizontal, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.colors.surfaceCard)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${selectedItems.size} selected",
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.colors.textPrimary,
                        )
                        TextButton(
                            onClick = {
                                selectedIds = if (allSelected) emptyList() else allVisibleIds
                            },
                        ) {
                            Text(if (allSelected) "Clear" else "Select All")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (canPause) {
                            TextButton(
                                onClick = {
                                    selectedItems
                                        .filter { it.status == DownloadStatus.Downloading }
                                        .forEach { DownloadsRepository.pauseDownload(it.id) }
                                },
                            ) {
                                Text("Pause")
                            }
                        }
                        if (canResume) {
                            TextButton(
                                onClick = {
                                    selectedItems.forEach { item ->
                                        when (item.status) {
                                            DownloadStatus.Paused -> DownloadsRepository.resumeDownload(item.id)
                                            DownloadStatus.Failed -> DownloadsRepository.retryDownload(item.id)
                                            else -> Unit
                                        }
                                    }
                                },
                            ) {
                                Text("Resume")
                            }
                        }
                        if (selectedItems.isNotEmpty()) {
                            TextButton(onClick = { confirmBulkDelete = true }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        val showId = selectedShowId
        if (showId == null) {
            downloadsRootContent(
                items = uiState.items,
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                isSelectionMode = isSelectionMode,
                selectedIdSet = selectedIdSet,
                onToggleSelectIds = ::toggleSelectIds,
                onPlay = onOpenDownload,
                onOpenShow = { item ->
                    isSelectionMode = false
                    selectedIds = emptyList()
                    onNavigateToShow?.invoke(item.parentMetaId, item.title) ?: run { selectedShowId = item.parentMetaId }
                },
                onOpenActions = onOpenActions,
            )
        } else {
            downloadsShowContent(
                episodes = uiState.items
                    .filter { it.isEpisode && it.parentMetaId == showId }
                    .sortedForSeriesDownloads(),
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                isSelectionMode = isSelectionMode,
                selectedIdSet = selectedIdSet,
                onToggleSelectIds = ::toggleSelectIds,
                onPlay = onOpenDownload,
                onOpenActions = onOpenActions,
            )
        }
    }

    val actionsItem = actionsItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    DownloadActionSheet(
        item = actionsItem,
        watchStatus = actionsItem?.let(watchStatusOf) ?: DownloadWatchStatus(),
        onDismiss = { actionsItemId = null },
        onPlay = { actionsItem?.let(onOpenDownload) },
        onToggleTransfer = { actionsItem?.toggleTransfer() },
        onOpenDetails = { actionsItem?.let(onOpenDetails) },
        onDelete = { deleteItemId = actionsItem?.id },
    )

    val deleteItem = deleteItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    if (deleteItem != null) {
        DeleteDownloadDialog(
            item = deleteItem,
            onConfirm = {
                DownloadsRepository.cancelDownload(deleteItem.id)
                deleteItemId = null
            },
            onDismiss = { deleteItemId = null },
        )
    }

    if (confirmBulkDelete) {
        val count = selectedIdSet.size
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = { Text("Delete $count download(s)?") },
            text = { Text("The selected files will be permanently removed from your device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        selectedIds.forEach { DownloadsRepository.cancelDownload(it) }
                        selectedIds = emptyList()
                        isSelectionMode = false
                        confirmBulkDelete = false
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBulkDelete = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showPreferencesDialog) {
        DownloadPreferencesDialog(
            selectedQuality = selectedQuality,
            selectedSubtitle = selectedSubtitle,
            onSelectQuality = { DownloadsRepository.setPreferredQuality(it.storageKey) },
            onSelectSubtitle = { DownloadsRepository.setPreferredSubtitleLanguage(it.storageKey) },
            onDismiss = { showPreferencesDialog = false },
        )
    }
}

@Composable
private fun DownloadPreferencesDialog(
    selectedQuality: DownloadQualityOption,
    selectedSubtitle: DownloadSubtitleOption,
    onSelectQuality: (DownloadQualityOption) -> Unit,
    onSelectSubtitle: (DownloadSubtitleOption) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Default Download Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Preferred Quality",
                    style = MaterialTheme.typography.titleSmall,
                )
                DownloadQualityOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectQuality(option) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = option == selectedQuality,
                            onClick = { onSelectQuality(option) },
                        )
                        Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    text = "Subtitle Language",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                DownloadSubtitleOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSubtitle(option) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = option == selectedSubtitle,
                            onClick = { onSelectSubtitle(option) },
                        )
                        Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
    )
}

private fun LazyListScope.downloadsRootContent(
    items: List<DownloadItem>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    isSelectionMode: Boolean,
    selectedIdSet: Set<String>,
    onToggleSelectIds: (List<String>) -> Unit,
    onPlay: (DownloadItem) -> Unit,
    onOpenShow: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
) {
    if (items.isEmpty()) {
        item(key = "empty") {
            DownloadsEmptyState(
                title = stringResource(Res.string.downloads_empty_title),
                message = stringResource(Res.string.downloads_empty_message),
            )
        }
        return
    }

    val entries = items.downloadedEntries()

    item(key = "summary") {
        val titleCount = items.distinctBy { it.parentMetaId }.size
        val activeCount = items.count { it.status != DownloadStatus.Completed }
        SummaryText(
            listOfNotNull(
                pluralStringResource(Res.plurals.downloads_titles, titleCount, titleCount),
                formatBytes(items.sumOf { it.sizeOnDiskBytes }),
                "$activeCount active".takeIf { activeCount > 0 },
            ),
        )
    }

    items(items = entries, key = { it.key }) { entry ->
        when (entry) {
            is DownloadedEntry.Movie -> {
                val item = entry.item
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelectionMode) {
                        Checkbox(
                            checked = item.id in selectedIdSet,
                            onCheckedChange = { onToggleSelectIds(listOf(item.id)) },
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (item.status == DownloadStatus.Completed) {
                            DownloadedMovieRow(
                                item = item,
                                watchStatus = watchStatusOf(item),
                                onPlay = { if (isSelectionMode) onToggleSelectIds(listOf(item.id)) else onPlay(item) },
                                onOpenActions = { onOpenActions(item) },
                            )
                        } else {
                            ActiveDownloadRow(
                                item = item,
                                speedBytesPerSecond = speeds[item.id],
                                inShowPage = false,
                                onToggle = { if (isSelectionMode) onToggleSelectIds(listOf(item.id)) else item.toggleTransfer() },
                                onOpenActions = { onOpenActions(item) },
                            )
                        }
                    }
                }
            }
            is DownloadedEntry.Show -> {
                val episodeIds = entry.episodes.map { it.id }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelectionMode) {
                        Checkbox(
                            checked = episodeIds.isNotEmpty() && episodeIds.all { it in selectedIdSet },
                            onCheckedChange = { onToggleSelectIds(episodeIds) },
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        DownloadedShowRow(
                            cover = entry.episodes.first(),
                            episodeCount = entry.episodes.size,
                            sizeBytes = entry.episodes.sumOf { it.sizeOnDiskBytes },
                            downloadingCount = entry.downloadingCount,
                            onOpen = { if (isSelectionMode) onToggleSelectIds(episodeIds) else onOpenShow(entry.episodes.first()) },
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.downloadsShowContent(
    episodes: List<DownloadItem>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    isSelectionMode: Boolean,
    selectedIdSet: Set<String>,
    onToggleSelectIds: (List<String>) -> Unit,
    onPlay: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
) {
    if (episodes.isEmpty()) {
        item(key = "empty") {
            DownloadsEmptyState(title = stringResource(Res.string.downloads_empty_title))
        }
        return
    }

    item(key = "summary") {
        val watchedCount = episodes.count { watchStatusOf(it).isWatched }
        SummaryText(
            listOfNotNull(
                pluralStringResource(Res.plurals.downloads_episodes, episodes.size, episodes.size),
                formatBytes(episodes.sumOf { it.sizeOnDiskBytes }),
                stringResource(Res.string.downloads_watched_count, watchedCount).takeIf { watchedCount > 0 },
            ),
        )
    }

    episodes
        .groupBy { it.seasonNumber ?: 0 }
        .toList()
        .sortedBy { (season, _) -> season }
        .forEach { (season, seasonEpisodes) ->
            item(key = "season_$season") {
                SectionHeader(
                    title = if (season == 0) {
                        stringResource(Res.string.episodes_specials)
                    } else {
                        stringResource(Res.string.episodes_season, season)
                    },
                    detail = listOf(
                        pluralStringResource(Res.plurals.downloads_episodes, seasonEpisodes.size, seasonEpisodes.size),
                        formatBytes(seasonEpisodes.sumOf { it.sizeOnDiskBytes }),
                    ).joinToString(DownloadTextSeparator),
                )
            }
            items(items = seasonEpisodes, key = { it.id }) { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelectionMode) {
                        Checkbox(
                            checked = item.id in selectedIdSet,
                            onCheckedChange = { onToggleSelectIds(listOf(item.id)) },
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (item.status == DownloadStatus.Completed) {
                            DownloadedEpisodeRow(
                                item = item,
                                watchStatus = watchStatusOf(item),
                                onPlay = { if (isSelectionMode) onToggleSelectIds(listOf(item.id)) else onPlay(item) },
                                onOpenActions = { onOpenActions(item) },
                            )
                        } else {
                            ActiveDownloadRow(
                                item = item,
                                speedBytesPerSecond = speeds[item.id],
                                inShowPage = true,
                                onToggle = { if (isSelectionMode) onToggleSelectIds(listOf(item.id)) else item.toggleTransfer() },
                                onOpenActions = { onOpenActions(item) },
                            )
                        }
                    }
                }
            }
        }
}

@Composable
private fun SummaryText(parts: List<String>) {
    Text(
        text = parts.joinToString(DownloadTextSeparator),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}

@Composable
private fun SectionHeader(
    title: String,
    detail: String? = null,
    actionText: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = NuvioTokens.Space.s8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioSectionLabel(text = title)
        when {
            actionText != null -> NuvioActionLabel(text = actionText, onClick = onAction)
            detail != null -> Text(
                text = detail,
                style = MaterialTheme.nuvioTypeScale.bodySm,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun DownloadsEmptyState(
    title: String,
    message: String? = null,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTokens.Space.s24, vertical = NuvioTokens.Space.s64),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = NuvioTokens.Space.s8)
                .size(NuvioTokens.Space.s64)
                .clip(tokens.shapes.avatar)
                .background(tokens.colors.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(NuvioTokens.Icon.xl),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DeleteDownloadDialog(
    item: DownloadItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = listOfNotNull(item.title, item.episodeCode()).joinToString(" ")
    val sizeBytes = item.sizeOnDiskBytes
    NuvioStatusModal(
        title = stringResource(Res.string.downloads_delete_title, name),
        message = if (sizeBytes > 0L) {
            stringResource(Res.string.downloads_delete_message, formatBytes(sizeBytes))
        } else {
            stringResource(Res.string.action_delete_confirm_message)
        },
        isVisible = true,
        destructive = true,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

private sealed interface DownloadedEntry {
    val key: String
    val addedAtEpochMs: Long

    data class Movie(val item: DownloadItem) : DownloadedEntry {
        override val key: String get() = item.id
        override val addedAtEpochMs: Long get() = item.createdAtEpochMs
    }

    data class Show(
        val episodes: List<DownloadItem>,
        val downloadingCount: Int,
    ) : DownloadedEntry {
        override val key: String get() = "show:${episodes.first().parentMetaId}"
        override val addedAtEpochMs: Long get() = episodes.maxOf { it.createdAtEpochMs }
    }
}

private fun List<DownloadItem>.downloadedEntries(): List<DownloadedEntry> {
    val movies = filterNot { it.isEpisode }
        .map { DownloadedEntry.Movie(it) }
    val shows = filter { it.isEpisode }
        .groupBy { it.parentMetaId }
        .map { (_, episodes) ->
            DownloadedEntry.Show(
                episodes = episodes.sortedForSeriesDownloads(),
                downloadingCount = episodes.count { it.status != DownloadStatus.Completed },
            )
        }
    return (movies + shows).sortedByDescending { it.addedAtEpochMs }
}

private fun DownloadItem.toggleTransfer() {
    when (status) {
        DownloadStatus.Downloading -> DownloadsRepository.pauseDownload(id)
        DownloadStatus.Paused -> DownloadsRepository.resumeDownload(id)
        DownloadStatus.Failed -> DownloadsRepository.retryDownload(id)
        DownloadStatus.Completed -> Unit
    }
}
