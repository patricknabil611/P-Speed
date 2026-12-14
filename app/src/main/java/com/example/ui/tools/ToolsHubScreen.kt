package com.example.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.theme.PSpeedGradients

enum class PSpeedTool {
    VIDEO_STREAMING,
    WIFI_QR,
    CONNECTED_DEVICES,
    COVERAGE_MAP
}

@Composable
fun ToolsHubScreen(
    onOpenTool: (PSpeedTool) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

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
                title = stringResource(R.string.tools_screen_title),
                subtitle = stringResource(R.string.tools_screen_subtitle)
            )

            ToolFeatureCard(
                icon = Icons.Rounded.OndemandVideo,
                iconBrush = PSpeedGradients.actionRed,
                title = stringResource(R.string.tool_video_title),
                description = stringResource(R.string.tool_video_desc),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenTool(PSpeedTool.VIDEO_STREAMING)
                },
                testTagName = "tool_card_video"
            )

            ToolFeatureCard(
                icon = Icons.Rounded.QrCode2,
                iconBrush = PSpeedGradients.headerBlueToGrey,
                title = stringResource(R.string.tool_wifi_qr_title),
                description = stringResource(R.string.tool_wifi_qr_desc),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenTool(PSpeedTool.WIFI_QR)
                },
                testTagName = "tool_card_wifi_qr"
            )

            ToolFeatureCard(
                icon = Icons.Rounded.Devices,
                iconBrush = PSpeedGradients.headerBlueToGrey,
                title = stringResource(R.string.tool_devices_title),
                description = stringResource(R.string.tool_devices_desc),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenTool(PSpeedTool.CONNECTED_DEVICES)
                },
                testTagName = "tool_card_connected_devices"
            )

            ToolFeatureCard(
                icon = Icons.Rounded.Map,
                iconBrush = PSpeedGradients.actionRed,
                title = stringResource(R.string.tool_coverage_title),
                description = stringResource(R.string.tool_coverage_desc),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenTool(PSpeedTool.COVERAGE_MAP)
                },
                testTagName = "tool_card_coverage_map"
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ToolFeatureCard(
    icon: ImageVector,
    iconBrush: Brush,
    title: String,
    description: String,
    onClick: () -> Unit,
    testTagName: String
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(iconBrush),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tools_open_tool),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
