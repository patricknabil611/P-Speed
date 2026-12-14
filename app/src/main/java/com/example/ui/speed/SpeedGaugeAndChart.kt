package com.example.ui.speed

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.network.SpeedTestPhase
import com.example.core.network.ThroughputPoint
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.BrandBlueStart
import com.example.ui.theme.BrandMagentaEnd
import com.example.ui.theme.BrandRedStart
import com.example.ui.theme.BrandSlateEnd
import com.example.ui.theme.LocalPSpeedUiConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

private fun mbpsToGaugeFraction(mbps: Double): Float {
    if (mbps <= 0.0) return 0f
    // Logarithmic scale tuned for 0..1000 Mbps so 10, 50, 100, 300, 1000 Mbps spread cleanly
    val normalized = ln(1.0 + mbps / 8.0) / ln(1.0 + 1000.0 / 8.0)
    return normalized.toFloat().coerceIn(0f, 1f)
}

@Composable
fun AnimatedSpeedGauge(
    mbps: Double,
    phase: SpeedTestPhase,
    speedUnit: SpeedUnit,
    modifier: Modifier = Modifier
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val targetFraction = mbpsToGaugeFraction(mbps)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (uiConfig.reduceAnimations) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessLow
            )
        },
        label = "gaugeFraction"
    )

    val unitText = if (speedUnit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mbs)
    }
    val formattedValue = if (phase == SpeedTestPhase.IDLE && mbps <= 0.0) {
        "0.0"
    } else {
        speedUnit.formatValue(mbps)
    }
    val phaseLabel = when (phase) {
        SpeedTestPhase.IDLE -> stringResource(R.string.speed_phase_idle)
        SpeedTestPhase.CONNECTING -> stringResource(R.string.speed_phase_connecting)
        SpeedTestPhase.PING -> stringResource(R.string.speed_phase_ping)
        SpeedTestPhase.DOWNLOAD -> stringResource(R.string.speed_phase_download)
        SpeedTestPhase.UPLOAD -> stringResource(R.string.speed_phase_upload)
        SpeedTestPhase.DONE -> stringResource(R.string.speed_phase_done)
        SpeedTestPhase.CANCELLED -> stringResource(R.string.speed_phase_cancelled)
        SpeedTestPhase.ERROR -> stringResource(R.string.speed_phase_error)
    }

    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val gaugeCd = stringResource(R.string.cd_speed_gauge, "$formattedValue $unitText")

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.18f)
            .semantics { contentDescription = gaugeCd },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            val strokePx = size.minDimension * 0.085f
            val diameter = size.minDimension - strokePx
            val topLeft = Offset(
                x = (size.width - diameter) / 2f,
                y = (size.height - diameter) / 2f + size.height * 0.04f
            )
            val arcSize = Size(diameter, diameter)
            val center = Offset(topLeft.x + diameter / 2f, topLeft.y + diameter / 2f)
            val radius = diameter / 2f

            val startAngle = 150f
            val totalSweep = 240f

            // Background track arc
            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Subtle inner tick marks
            val tickCount = 24
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount
                val angleRad = (startAngle + totalSweep * frac) * (PI / 180.0)
                val isMajor = i % 4 == 0
                val innerR = radius - strokePx * 0.78f - if (isMajor) 12f else 6f
                val outerR = radius - strokePx * 0.78f
                val startPt = Offset(
                    center.x + (innerR * cos(angleRad)).toFloat(),
                    center.y + (innerR * sin(angleRad)).toFloat()
                )
                val endPt = Offset(
                    center.x + (outerR * cos(angleRad)).toFloat(),
                    center.y + (outerR * sin(angleRad)).toFloat()
                )
                drawLine(
                    color = if (frac <= animatedFraction) BrandBlueStart.copy(alpha = 0.85f) else tickColor,
                    start = startPt,
                    end = endPt,
                    strokeWidth = if (isMajor) 3.5f else 2f,
                    cap = StrokeCap.Round
                )
            }

            // Active blue-to-grey gradient sweep arc
            val activeSweep = (totalSweep * animatedFraction).coerceAtLeast(if (phase == SpeedTestPhase.IDLE) 0f else 2f)
            if (activeSweep > 0f) {
                val activeBrush = if (phase == SpeedTestPhase.ERROR) {
                    Brush.linearGradient(
                        colors = listOf(BrandRedStart, BrandMagentaEnd),
                        start = Offset(topLeft.x, topLeft.y + diameter),
                        end = Offset(topLeft.x + diameter, topLeft.y)
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(BrandBlueStart, Color(0xFF4F79F6), BrandSlateEnd),
                        start = Offset(topLeft.x, topLeft.y + diameter),
                        end = Offset(topLeft.x + diameter, topLeft.y)
                    )
                }

                drawArc(
                    brush = activeBrush,
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Red indicator tip dot on arc head
                val tipAngleRad = (startAngle + activeSweep) * (PI / 180.0)
                val tipCenter = Offset(
                    center.x + (radius * cos(tipAngleRad)).toFloat(),
                    center.y + (radius * sin(tipAngleRad)).toFloat()
                )
                drawCircle(
                    color = Color.White,
                    radius = strokePx * 0.44f,
                    center = tipCenter
                )
                drawCircle(
                    color = BrandRedStart,
                    radius = strokePx * 0.28f,
                    center = tipCenter
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 24.dp)
        ) {
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = unitText,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = when (phase) {
                    SpeedTestPhase.ERROR -> MaterialTheme.colorScheme.errorContainer
                    SpeedTestPhase.DONE -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = phaseLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = when (phase) {
                        SpeedTestPhase.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                        SpeedTestPhase.DONE -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
fun LiveThroughputChart(
    points: List<ThroughputPoint>,
    speedUnit: SpeedUnit,
    modifier: Modifier = Modifier
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val downloadColor = BrandBlueStart
    val uploadColor = uiConfig.chartUpload
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val unitLabel = if (speedUnit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mbs)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.chart_live_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot(color = downloadColor, label = stringResource(R.string.metric_download))
                    LegendDot(color = uploadColor, label = stringResource(R.string.metric_upload))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (points.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.chart_waiting_samples),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val maxVal = (points.maxOfOrNull { it.mbps } ?: 10.0).coerceAtLeast(5.0) * 1.15
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = "${speedUnit.formatValue(maxVal)} $unitLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    // Horizontal grid lines
                    for (i in 0..3) {
                        val y = h * (i / 3f)
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1.5f
                        )
                    }

                    val stepX = w / (points.size - 1).coerceAtLeast(1)

                    fun drawSegment(isUpload: Boolean, lineColor: Color) {
                        val indexed = points.mapIndexedNotNull { idx, pt ->
                            if (pt.isUpload == isUpload) idx to pt else null
                        }
                        if (indexed.size < 2) return

                        val linePath = Path()
                        val areaPath = Path()
                        indexed.forEachIndexed { i, (idx, pt) ->
                            val x = idx * stepX
                            val y = h - ((pt.mbps / maxVal).toFloat().coerceIn(0f, 1f) * (h - 6f)) - 3f
                            if (i == 0) {
                                linePath.moveTo(x, y)
                                areaPath.moveTo(x, h)
                                areaPath.lineTo(x, y)
                            } else {
                                linePath.lineTo(x, y)
                                areaPath.lineTo(x, y)
                            }
                        }
                        val lastX = indexed.last().first * stepX
                        areaPath.lineTo(lastX, h)
                        areaPath.close()

                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(
                                width = 4.5f,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    drawSegment(isUpload = false, lineColor = downloadColor)
                    drawSegment(isUpload = true, lineColor = uploadColor)
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            color = color,
            shape = CircleShape,
            modifier = Modifier.size(8.dp)
        ) {}
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
