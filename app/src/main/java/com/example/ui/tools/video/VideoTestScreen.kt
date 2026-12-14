package com.example.ui.tools.video

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.video.QualityRating
import com.example.core.video.StreamLinkStatus
import com.example.core.video.VideoStreamCatalog
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.shimmerPlaceholder
import com.example.ui.speed.networkTypeLabel
import com.example.ui.theme.LocalPSpeedUiConfig
import com.example.ui.theme.PSpeedGradients
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun VideoTestScreen(
    viewModel: VideoTestViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val player by viewModel.playerFlow.collectAsStateWithLifecycle()
    val network by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val uiConfig = LocalPSpeedUiConfig.current

    BackHandler {
        viewModel.stopTest()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            if (uiState.isRunning) {
                viewModel.stopTest()
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PSpeedGradientHeader(
                title = stringResource(R.string.video_test_title),
                subtitle = stringResource(R.string.video_test_subtitle),
                trailing = {
                    IconButton(
                        onClick = {
                            viewModel.stopTest()
                            onBack()
                        },
                        modifier = Modifier.testTag("video_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }
                }
            )

            // Live ExoPlayer preview card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0E1018)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (player != null) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        this.player = player
                                    }
                                },
                                update = { pv ->
                                    if (pv.player !== player) {
                                        pv.player = player
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayCircleOutline,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = phaseLabel(uiState.phase),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }

                        if (uiState.currentResolutionHeight > 0 && uiState.isRunning) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = VideoStreamCatalog.formatResolutionLabel(uiState.currentResolutionHeight),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.activeStream?.let {
                                stringResource(R.string.video_active_stream, it.name)
                            } ?: phaseLabel(uiState.phase),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (uiState.savedToHistory) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = uiConfig.statusGood.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = stringResource(R.string.video_saved_to_history),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = uiConfig.statusGood,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    if (uiState.isRunning) {
                        LinearProgressIndicator(
                            progress = { uiState.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }

                    if (uiState.isRunning) {
                        GradientActionButton(
                            text = stringResource(R.string.video_stop_test),
                            icon = Icons.Rounded.Close,
                            onClick = { viewModel.stopTest() },
                            brush = PSpeedGradients.actionRed,
                            modifier = Modifier.fillMaxWidth(),
                            testTagName = "video_stop_button"
                        )
                    } else {
                        GradientActionButton(
                            text = stringResource(
                                if (uiState.phase == VideoTestPhase.DONE) R.string.video_retest
                                else R.string.video_start_test
                            ),
                            icon = Icons.Rounded.PlayArrow,
                            onClick = { viewModel.onStartClicked() },
                            brush = PSpeedGradients.actionRed,
                            modifier = Modifier.fillMaxWidth(),
                            testTagName = "video_start_button"
                        )
                    }
                }
            }

            // Error card
            if (uiState.phase == VideoTestPhase.ERROR) {
                val msg = if (uiState.noStreamsReachable) {
                    stringResource(R.string.video_error_no_stream)
                } else {
                    stringResource(R.string.video_error_playback, uiState.errorMessage.orEmpty())
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Recommendation + 4-tier quality ratings card
            val rec = uiState.recommendation
            if (rec != null) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_recommendation_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.video_recommended_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.video_recommended_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = rec.recommendedQuality,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.video_quality_ratings_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QualityTierChip("480p", rec.rating480p, Modifier.weight(1f))
                            QualityTierChip("720p", rec.rating720p, Modifier.weight(1f))
                            QualityTierChip("1080p", rec.rating1080p, Modifier.weight(1f))
                            QualityTierChip("4K", rec.rating4k, Modifier.weight(1f))
                        }
                    }
                }
            }

            // Metrics Grid (Start-up, Buffering, Avg Bitrate, Peak Resolution, Dropped Frames)
            val placeholder = stringResource(R.string.value_placeholder)
            val msUnit = stringResource(R.string.unit_ms)
            val mbpsUnit = stringResource(R.string.unit_mbps)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VideoMetricCard(
                    icon = Icons.Rounded.Timer,
                    label = stringResource(R.string.video_metric_startup),
                    value = uiState.startupTimeMs?.let { "$it $msUnit" } ?: placeholder,
                    shimmer = uiState.phase == VideoTestPhase.LOADING,
                    modifier = Modifier.weight(1f)
                )
                VideoMetricCard(
                    icon = Icons.Rounded.HourglassTop,
                    label = stringResource(R.string.video_metric_buffering),
                    value = if (uiState.phase == VideoTestPhase.IDLE) {
                        placeholder
                    } else {
                        stringResource(
                            R.string.video_buffering_value,
                            uiState.bufferingCount,
                            uiState.bufferingDurationMs / 1000.0
                        )
                    },
                    shimmer = false,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VideoMetricCard(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.video_metric_bitrate),
                    value = if (uiState.averageBitrateMbps > 0.0) {
                        "${String.format(Locale.US, "%.1f", uiState.averageBitrateMbps)} $mbpsUnit"
                    } else placeholder,
                    shimmer = uiState.phase == VideoTestPhase.LOADING,
                    modifier = Modifier.weight(1f)
                )
                VideoMetricCard(
                    icon = Icons.Rounded.HighQuality,
                    label = stringResource(R.string.video_metric_resolution),
                    value = if (uiState.maxResolutionHeight > 0) {
                        VideoStreamCatalog.formatResolutionLabel(uiState.maxResolutionHeight)
                    } else placeholder,
                    shimmer = uiState.phase == VideoTestPhase.LOADING,
                    modifier = Modifier.weight(1f)
                )
            }

            VideoMetricCard(
                icon = Icons.Rounded.SlowMotionVideo,
                label = stringResource(R.string.video_metric_dropped),
                value = if (uiState.phase == VideoTestPhase.IDLE) placeholder else uiState.droppedFrames.toString(),
                shimmer = false,
                modifier = Modifier.fillMaxWidth()
            )

            // Public Stream Link Verification Status Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.video_stream_links_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    VideoStreamCatalog.streams.forEach { stream ->
                        val status = uiState.linkStatuses[stream.id] ?: StreamLinkStatus.IDLE
                        val (statusText, statusColor, icon) = when (status) {
                            StreamLinkStatus.REACHABLE -> Triple(
                                stringResource(R.string.video_link_ok),
                                uiConfig.statusGood,
                                Icons.Rounded.CheckCircle
                            )
                            StreamLinkStatus.CHECKING -> Triple(
                                stringResource(R.string.video_link_checking),
                                MaterialTheme.colorScheme.primary,
                                Icons.Rounded.HourglassTop
                            )
                            StreamLinkStatus.UNAVAILABLE -> Triple(
                                stringResource(R.string.video_link_failed),
                                uiConfig.statusPoor,
                                Icons.Rounded.ErrorOutline
                            )
                            StreamLinkStatus.IDLE -> Triple(
                                stringResource(R.string.video_link_idle),
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                Icons.Rounded.PlayCircleOutline
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stream.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${stream.protocol} • ${stream.maxTierLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = statusColor.copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = statusColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (uiState.showMobileDataDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.onDismissMobileData() },
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.video_mobile_warning_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.video_mobile_warning_message,
                        networkTypeLabel(network.type)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.onConfirmMobileData() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("video_mobile_continue_button")
                ) {
                    Text(stringResource(R.string.action_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onDismissMobileData() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun phaseLabel(phase: VideoTestPhase): String = when (phase) {
    VideoTestPhase.IDLE -> stringResource(R.string.video_phase_idle)
    VideoTestPhase.CHECKING_LINKS -> stringResource(R.string.video_phase_checking_links)
    VideoTestPhase.LOADING -> stringResource(R.string.video_phase_loading)
    VideoTestPhase.PLAYING -> stringResource(R.string.video_phase_playing)
    VideoTestPhase.DONE -> stringResource(R.string.video_phase_done)
    VideoTestPhase.ERROR -> stringResource(R.string.video_phase_error)
}

@Composable
fun QualityTierChip(
    tierLabel: String,
    rating: QualityRating,
    modifier: Modifier = Modifier
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val (color, label) = when (rating) {
        QualityRating.SMOOTH -> uiConfig.statusGood to stringResource(R.string.video_rating_smooth)
        QualityRating.FAIR -> uiConfig.statusFair to stringResource(R.string.video_rating_fair)
        QualityRating.POOR -> uiConfig.statusPoor to stringResource(R.string.video_rating_poor)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.14f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = tierLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VideoMetricCard(
    icon: ImageVector,
    label: String,
    value: String,
    shimmer: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (shimmer) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(24.dp)
                        .shimmerPlaceholder(enabled = true, cornerRadiusDp = 8)
                )
            } else {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
