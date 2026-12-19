package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DebridDownloadState
import com.nuvio.tv.core.debrid.DebridDownloadStatus
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.theme.NuvioTheme

// CineX: progress sheet for a stream queued for download on the shared TorBox account.
@Composable
internal fun DownloadProgressSheet(
    downloadState: DebridDownloadState,
    isStreamable: Boolean = false,
    onStop: () -> Unit,
    onClose: () -> Unit,
    onStartStreaming: () -> Unit = {}
) {
    val stopFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    val streamingFocusRequester = remember { FocusRequester() }
    LaunchedEffect(downloadState.status, isStreamable) {
        when {
            isStreamable -> streamingFocusRequester.requestFocus()
            downloadState.status == DebridDownloadStatus.READY -> streamingFocusRequester.requestFocus()
            downloadState.status == DebridDownloadStatus.FAILED ||
            downloadState.status == DebridDownloadStatus.NO_VALID_SOURCE -> stopFocusRequester.requestFocus()
            else -> closeFocusRequester.requestFocus()
        }
    }

    val statusText = when {
        isStreamable -> "Stream is ready — tap Stream to play"
        downloadState.status == DebridDownloadStatus.FAILED && downloadState.failureReason == "slots_full" ->
            "TorBox download slots full — cancel an existing download to add more"
        downloadState.status == DebridDownloadStatus.DOWNLOADING -> {
            val pct = downloadState.progressPct?.let { "%.0f%%".format(it) }
            if (pct != null) "Downloading $pct — checking stream availability..."
            else "Downloading — checking stream availability..."
        }
        downloadState.status == DebridDownloadStatus.QUEUED -> {
            val pos = downloadState.queuePosition?.takeIf { it > 0 }
            if (pos != null) "Queued — waiting for a free slot (position $pos)..."
            else "Queued — waiting for a free slot..."
        }
        else -> when (downloadState.status) {
            DebridDownloadStatus.QUEUED -> stringResource(R.string.stream_download_queued)
            DebridDownloadStatus.DOWNLOADING -> stringResource(R.string.stream_download_downloading)
            DebridDownloadStatus.READY -> stringResource(R.string.stream_download_ready)
            DebridDownloadStatus.FAILED -> stringResource(R.string.stream_download_failed)
            DebridDownloadStatus.NO_VALID_SOURCE -> stringResource(R.string.stream_download_no_source)
        }
    }

    val etaText = downloadState.etaMinutes?.takeIf { it > 0 }?.let { eta ->
        stringResource(R.string.stream_download_eta, eta)
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                .background(NuvioTheme.colors.BackgroundCard)
        ) {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .padding(NuvioTheme.spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.stream_download_sheet_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = NuvioTheme.colors.TextPrimary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

                Text(
                    text = downloadState.streamName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.extendedColors.textSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )

                Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

                if (downloadState.status == DebridDownloadStatus.QUEUED ||
                    downloadState.status == DebridDownloadStatus.DOWNLOADING
                ) {
                    val pct = downloadState.progressPct
                    if (pct != null && pct > 0f) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { pct / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = NuvioTheme.colors.Primary,
                            trackColor = NuvioTheme.colors.BackgroundElevated
                        )
                    } else {
                        androidx.compose.material3.LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = NuvioTheme.colors.Primary,
                            trackColor = NuvioTheme.colors.BackgroundElevated
                        )
                    }
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    textAlign = TextAlign.Center
                )

                val progressPct = downloadState.progressPct
                val seeds = downloadState.seeds
                val speedMbps = downloadState.speedMbps
                if (progressPct != null && progressPct > 0f) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    Text(
                        text = "${progressPct.toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
                if (etaText != null) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    Text(
                        text = etaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
                if (seeds != null && seeds > 0) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    Text(
                        text = "$seeds seeders",
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
                if (speedMbps != null && speedMbps > 0.0) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    Text(
                        text = String.format(java.util.Locale.US, "%.1f MB/s", speedMbps),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (downloadState.status == DebridDownloadStatus.QUEUED ||
                        downloadState.status == DebridDownloadStatus.DOWNLOADING
                    ) {
                        var stopFocused by remember { mutableStateOf(false) }
                        Card(
                            onClick = onStop,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(stopFocusRequester)
                                .onFocusChanged { stopFocused = it.isFocused },
                            colors = CardDefaults.colors(
                                containerColor = NuvioTheme.colors.BackgroundElevated,
                                focusedContainerColor = NuvioTheme.colors.Secondary
                            ),
                            border = CardDefaults.border(
                                focusedBorder = Border(
                                    border = BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing),
                                    shape = RoundedCornerShape(NuvioTheme.radii.md)
                                )
                            ),
                            shape = CardDefaults.shape(shape = RoundedCornerShape(NuvioTheme.radii.md)),
                            scale = CardDefaults.scale(focusedScale = 1.05f)
                        ) {
                            Text(
                                text = stringResource(R.string.stream_download_stop),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (stopFocused) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.TextPrimary,
                                modifier = Modifier
                                    .padding(horizontal = NuvioTheme.spacing.lg, vertical = 14.dp)
                                    .fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        }

                        // "Stream" button — only enabled when background polling confirms TorBox
                        // can serve the file via requestdl (isStreamable), or download is READY.
                        val isStreamActive = isStreamable || downloadState.status == DebridDownloadStatus.READY
                        var streamingFocused by remember { mutableStateOf(false) }
                        Card(
                            onClick = { if (isStreamActive) onStartStreaming() },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(streamingFocusRequester)
                                .onFocusChanged { streamingFocused = it.isFocused },
                            colors = CardDefaults.colors(
                                containerColor = if (isStreamActive) NuvioTheme.colors.Primary else NuvioTheme.colors.BackgroundElevated,
                                focusedContainerColor = if (isStreamActive) NuvioTheme.colors.Primary else NuvioTheme.colors.BackgroundElevated
                            ),
                            border = CardDefaults.border(
                                focusedBorder = Border(
                                    border = BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing),
                                    shape = RoundedCornerShape(NuvioTheme.radii.md)
                                )
                            ),
                            shape = CardDefaults.shape(shape = RoundedCornerShape(NuvioTheme.radii.md)),
                            scale = CardDefaults.scale(focusedScale = if (isStreamActive) 1.05f else 1.0f)
                        ) {
                            Text(
                                text = stringResource(R.string.stream_download_stream_now),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isStreamActive) NuvioTheme.colors.OnPrimary else NuvioTheme.extendedColors.textSecondary,
                                modifier = Modifier
                                    .padding(horizontal = NuvioTheme.spacing.lg, vertical = 14.dp)
                                    .fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    var closeFocused by remember { mutableStateOf(false) }
                    Card(
                        onClick = onClose,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (downloadState.status != DebridDownloadStatus.QUEUED &&
                                    downloadState.status != DebridDownloadStatus.DOWNLOADING
                                ) Modifier.focusRequester(stopFocusRequester)
                                else Modifier.focusRequester(closeFocusRequester)
                            )
                            .onFocusChanged { closeFocused = it.isFocused },
                        colors = CardDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundElevated,
                            focusedContainerColor = NuvioTheme.colors.Secondary
                        ),
                        border = CardDefaults.border(
                            focusedBorder = Border(
                                border = BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.FocusRing),
                                shape = RoundedCornerShape(NuvioTheme.radii.md)
                            )
                        ),
                        shape = CardDefaults.shape(shape = RoundedCornerShape(NuvioTheme.radii.md)),
                        scale = CardDefaults.scale(focusedScale = 1.05f)
                    ) {
                        Text(
                            text = stringResource(R.string.stream_download_close),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (closeFocused) NuvioTheme.colors.OnSecondary else NuvioTheme.colors.TextPrimary,
                            modifier = Modifier
                                .padding(horizontal = NuvioTheme.spacing.lg, vertical = 14.dp)
                                .fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
