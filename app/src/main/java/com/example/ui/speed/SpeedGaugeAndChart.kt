package com.example.ui.speed

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.network.SpeedTestPhase
import com.example.core.network.ThroughputPoint
import com.example.domain.model.SpeedUnit
import com.example.ui.theme.BrandBlueStart
import com.example.ui.theme.BrandMagentaEnd
import com.example.ui.theme.BrandRedStart
import com.example.ui.theme.BrandSlateEnd
import com.example.ui.theme.GaugeCapBodyDark
import com.example.ui.theme.GaugeCapBodyLight
import com.example.ui.theme.GaugeCapRingDark
import com.example.ui.theme.GaugeCapRingLight
import com.example.ui.theme.GaugeShadowDark
import com.example.ui.theme.GaugeShadowLight
import com.example.ui.theme.GaugeTrackDark
import com.example.ui.theme.GaugeTrackLight
import com.example.ui.theme.LocalPSpeedUiConfig
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val GAUGE_SCALE_MBPS: List<Double> = listOf(
    0.0, 10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1000.0
)

private const val GAUGE_START_ANGLE_DEG = 135f
private const val GAUGE_TOTAL_SWEEP_DEG = 270f

/**
 * Piecewise-linear interpolation across the 8 evenly spaced scale marks
 * (0, 10, 25, 50, 100, 250, 500, 1000 Mbps) so the needle position matches
 * the visual scale accurately for both Mbps and MB/s.
 */
internal fun mbpsToGaugeFraction(mbps: Double): Float {
    if (!mbps.isFinite() || mbps <= 0.0) return 0f
    val maxMark = GAUGE_SCALE_MBPS.last()
    if (mbps >= maxMark) return 1f
    val segmentCount = GAUGE_SCALE_MBPS.size - 1
    for (i in 0 until segmentCount) {
        val low = GAUGE_SCALE_MBPS[i]
        val high = GAUGE_SCALE_MBPS[i + 1]
        if (mbps <= high) {
            val segFrac = ((mbps - low) / (high - low)).coerceIn(0.0, 1.0)
            return ((i + segFrac) / segmentCount.toDouble()).toFloat().coerceIn(0f, 1f)
        }
    }
    return 1f
}

/**
 * Formats a scale mark in the active SpeedUnit (Mbps or MB/s).
 */
internal fun formatGaugeScaleMark(mbpsMark: Double, unit: SpeedUnit): String {
    val converted = unit.convertFromMbps(mbpsMark)
    if (converted <= 0.0) return "0"
    return when (unit) {
        SpeedUnit.MBPS -> converted.toInt().toString()
        SpeedUnit.MB_PER_SEC -> {
            val formatted = String.format(Locale.US, "%.1f", converted)
            if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted
        }
    }
}

@Composable
fun AnimatedSpeedGauge(
    mbps: Double,
    phase: SpeedTestPhase,
    speedUnit: SpeedUnit,
    modifier: Modifier = Modifier
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val isDark = uiConfig.isDark
    val reduceAnimations = uiConfig.reduceAnimations

    val isRunning = phase == SpeedTestPhase.CONNECTING ||
        phase == SpeedTestPhase.PING ||
        phase == SpeedTestPhase.DOWNLOAD ||
        phase == SpeedTestPhase.UPLOAD

    val needleFraction = remember { Animatable(0f) }
    var isIntroSweeping by remember { mutableStateOf(false) }
    var isReturningToZero by remember { mutableStateOf(false) }
    var isUploadArc by remember { mutableStateOf(phase == SpeedTestPhase.UPLOAD) }

    val latestPhase by rememberUpdatedState(phase)
    val latestReduceAnimations by rememberUpdatedState(reduceAnimations)

    val displayedMbps = when (phase) {
        SpeedTestPhase.DOWNLOAD,
        SpeedTestPhase.UPLOAD,
        SpeedTestPhase.DONE -> mbps.coerceAtLeast(0.0)
        else -> 0.0
    }
    val targetFraction = mbpsToGaugeFraction(displayedMbps)

    // On Start: sweep once to the end and back, then track live download readings
    LaunchedEffect(isRunning) {
        if (isRunning && (latestPhase == SpeedTestPhase.CONNECTING || latestPhase == SpeedTestPhase.PING)) {
            isUploadArc = false
            isReturningToZero = false
            if (latestReduceAnimations) {
                isIntroSweeping = false
                needleFraction.snapTo(0f)
            } else {
                isIntroSweeping = true
                try {
                    needleFraction.snapTo(0f)
                    needleFraction.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
                    )
                    needleFraction.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing)
                    )
                } finally {
                    isIntroSweeping = false
                }
            }
        }
    }

    // Between Download and Upload: smoothly return to zero, then switch to the red upload arc
    LaunchedEffect(phase) {
        when (phase) {
            SpeedTestPhase.UPLOAD -> {
                isReturningToZero = true
                try {
                    if (latestReduceAnimations) {
                        needleFraction.snapTo(0f)
                    } else {
                        needleFraction.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                        )
                    }
                    isUploadArc = true
                } finally {
                    isReturningToZero = false
                }
            }
            SpeedTestPhase.CONNECTING,
            SpeedTestPhase.PING,
            SpeedTestPhase.DOWNLOAD,
            SpeedTestPhase.DONE,
            SpeedTestPhase.IDLE,
            SpeedTestPhase.CANCELLED,
            SpeedTestPhase.ERROR -> {
                isReturningToZero = false
                isUploadArc = false
            }
        }
    }

    // Smoothly track real live readings with critically damped motion (no jumping or shaking)
    LaunchedEffect(targetFraction, phase, isIntroSweeping, isReturningToZero, reduceAnimations) {
        if (isIntroSweeping || isReturningToZero) return@LaunchedEffect
        val goal = when (phase) {
            SpeedTestPhase.DOWNLOAD,
            SpeedTestPhase.UPLOAD,
            SpeedTestPhase.DONE -> targetFraction
            else -> 0f
        }
        if (reduceAnimations) {
            needleFraction.snapTo(goal)
        } else {
            val stiffness = when (phase) {
                SpeedTestPhase.DONE -> 85f
                SpeedTestPhase.DOWNLOAD, SpeedTestPhase.UPLOAD -> 115f
                else -> 130f
            }
            needleFraction.animateTo(
                targetValue = goal,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = stiffness
                )
            )
        }
    }

    val unitText = if (speedUnit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mbs)
    }

    val formattedValue = when {
        isIntroSweeping || isReturningToZero -> "0.0"
        phase == SpeedTestPhase.DOWNLOAD || phase == SpeedTestPhase.UPLOAD || phase == SpeedTestPhase.DONE -> {
            speedUnit.formatValue(displayedMbps)
        }
        else -> "0.0"
    }

    val directionOrStatusLabel = when (phase) {
        SpeedTestPhase.DOWNLOAD, SpeedTestPhase.DONE -> stringResource(R.string.metric_download)
        SpeedTestPhase.UPLOAD -> stringResource(R.string.metric_upload)
        SpeedTestPhase.IDLE -> stringResource(R.string.speed_phase_idle)
        SpeedTestPhase.CONNECTING -> stringResource(R.string.speed_phase_connecting)
        SpeedTestPhase.PING -> stringResource(R.string.speed_phase_ping)
        SpeedTestPhase.CANCELLED -> stringResource(R.string.speed_phase_cancelled)
        SpeedTestPhase.ERROR -> stringResource(R.string.speed_phase_error)
    }

    val gaugeCd = stringResource(
        R.string.cd_speed_gauge_detailed,
        directionOrStatusLabel,
        formattedValue,
        unitText
    )

    val scaleLabels = remember(speedUnit) {
        GAUGE_SCALE_MBPS.map { formatGaugeScaleMark(it, speedUnit) }
    }
    val textMeasurer = rememberTextMeasurer()
    val scaleTextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    )
    val measuredLabels = remember(scaleLabels, scaleTextStyle) {
        scaleLabels.map { label ->
            textMeasurer.measure(
                text = label,
                style = scaleTextStyle,
                maxLines = 1
            )
        }
    }

    val trackColor = if (isDark) GaugeTrackDark else GaugeTrackLight
    val capRingColor = if (isDark) GaugeCapRingDark else GaugeCapRingLight
    val capBodyColor = if (isDark) GaugeCapBodyDark else GaugeCapBodyLight
    val shadowColor = if (isDark) GaugeShadowDark else GaugeShadowLight
    val tickInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.40f)
    val labelActiveColor = MaterialTheme.colorScheme.onSurface
    val labelInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.74f)

    val arcStartColor = if (isUploadArc) BrandRedStart else BrandBlueStart
    val arcEndColor = if (isUploadArc) BrandMagentaEnd else BrandSlateEnd
    val displayFraction = needleFraction.value.coerceIn(0f, 1f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.04f)
            .testTag("speed_needle_gauge")
            .semantics(mergeDescendants = true) {
                contentDescription = gaugeCd
            }
    ) {
        val boxHeight = maxHeight
        val isCompactGauge = maxWidth < 250.dp

        // Keep the dial geometry strictly left-to-right even when the app language is Arabic (RTL)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                val strokePx = minOf(22.dp.toPx(), size.minDimension * 0.082f)
                val edgePadding = strokePx / 2f + 4.dp.toPx()
                val diameter = (size.minDimension - edgePadding * 2f).coerceAtLeast(1f)
                val radius = diameter / 2f
                val center = Offset(
                    x = size.width / 2f,
                    y = (size.height * 0.48f).coerceIn(
                        radius + edgePadding,
                        (size.height - radius * 0.65f).coerceAtLeast(radius + edgePadding)
                    )
                )
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(diameter, diameter)

                // 1. Grey background track (270° open at the bottom, thick rounded stroke)
                drawArc(
                    color = trackColor,
                    startAngle = GAUGE_START_ANGLE_DEG,
                    sweepAngle = GAUGE_TOTAL_SWEEP_DEG,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // 2. Filled gradient arc following the needle
                val activeSweep = GAUGE_TOTAL_SWEEP_DEG * displayFraction
                if (activeSweep > 0.5f) {
                    // Buffered sweep gradient rotated by 135° so the 0° rounded cap stays pure startColor
                    val activeBrush = Brush.sweepGradient(
                        colorStops = arrayOf(
                            0.00f to arcStartColor,
                            0.75f to arcEndColor,
                            0.88f to arcEndColor,
                            0.95f to arcStartColor,
                            1.00f to arcStartColor
                        ),
                        center = center
                    )
                    rotate(degrees = GAUGE_START_ANGLE_DEG, pivot = center) {
                        drawArc(
                            brush = activeBrush,
                            startAngle = 0f,
                            sweepAngle = activeSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }

                // 3. Scale ticks and evenly spaced scale marks (0..1000 Mbps or converted MB/s)
                val segmentCount = GAUGE_SCALE_MBPS.size - 1
                val tickOuterR = radius - strokePx * 0.58f
                val majorTickLen = 7.dp.toPx()
                val minorTickLen = 4.dp.toPx()
                val labelRadius = (tickOuterR - majorTickLen - 16.dp.toPx()).coerceAtLeast(radius * 0.48f)

                for (i in 0 until segmentCount) {
                    // Minor midpoint tick between adjacent major marks
                    val minorFrac = (i + 0.5f) / segmentCount.toFloat()
                    val minorAngleRad = (GAUGE_START_ANGLE_DEG + GAUGE_TOTAL_SWEEP_DEG * minorFrac) * (PI / 180.0)
                    val cosM = cos(minorAngleRad).toFloat()
                    val sinM = sin(minorAngleRad).toFloat()
                    drawLine(
                        color = if (minorFrac <= displayFraction) arcStartColor.copy(alpha = 0.65f) else tickInactiveColor,
                        start = Offset(center.x + (tickOuterR - minorTickLen) * cosM, center.y + (tickOuterR - minorTickLen) * sinM),
                        end = Offset(center.x + tickOuterR * cosM, center.y + tickOuterR * sinM),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                for (i in GAUGE_SCALE_MBPS.indices) {
                    val markFrac = i.toFloat() / segmentCount.toFloat()
                    val angleRad = (GAUGE_START_ANGLE_DEG + GAUGE_TOTAL_SWEEP_DEG * markFrac) * (PI / 180.0)
                    val cosA = cos(angleRad).toFloat()
                    val sinA = sin(angleRad).toFloat()
                    val isPassed = markFrac <= displayFraction + 0.008f

                    drawLine(
                        color = if (isPassed) arcStartColor else tickInactiveColor,
                        start = Offset(center.x + (tickOuterR - majorTickLen) * cosA, center.y + (tickOuterR - majorTickLen) * sinA),
                        end = Offset(center.x + tickOuterR * cosA, center.y + tickOuterR * sinA),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    val layoutResult = measuredLabels[i]
                    val lx = center.x + labelRadius * cosA - layoutResult.size.width / 2f
                    val ly = center.y + labelRadius * sinA - layoutResult.size.height / 2f
                    drawText(
                        textLayoutResult = layoutResult,
                        color = if (isPassed) labelActiveColor else labelInactiveColor,
                        topLeft = Offset(lx, ly)
                    )
                }

                // 4. Classic red needle (#E53935) with rounded tip and subtle counterweight tail
                val needleAngleDeg = GAUGE_START_ANGLE_DEG + GAUGE_TOTAL_SWEEP_DEG * displayFraction
                val tipX = center.x + (radius - strokePx * 0.56f).coerceAtLeast(24.dp.toPx())
                val tailX = center.x - 16.dp.toPx()
                val tipRadius = 2.0.dp.toPx()
                val tailHalfW = 4.4.dp.toPx()

                val needlePath = Path().apply {
                    moveTo(tailX, center.y - tailHalfW)
                    lineTo(tipX, center.y - tipRadius)
                    arcTo(
                        rect = Rect(
                            left = tipX - tipRadius,
                            top = center.y - tipRadius,
                            right = tipX + tipRadius,
                            bottom = center.y + tipRadius
                        ),
                        startAngleDegrees = -90f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false
                    )
                    lineTo(tailX, center.y + tailHalfW)
                    arcTo(
                        rect = Rect(
                            left = tailX - tailHalfW,
                            top = center.y - tailHalfW,
                            right = tailX + tailHalfW,
                            bottom = center.y + tailHalfW
                        ),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 180f,
                        forceMoveTo = false
                    )
                    close()
                }

                // Soft shadow under needle
                rotate(degrees = needleAngleDeg, pivot = Offset(center.x, center.y + 2.dp.toPx())) {
                    drawPath(
                        path = needlePath,
                        color = shadowColor
                    )
                }
                // Crisp red needle
                rotate(degrees = needleAngleDeg, pivot = center) {
                    drawPath(
                        path = needlePath,
                        color = BrandRedStart
                    )
                }

                // 5. Center pivot cap
                drawCircle(
                    color = shadowColor,
                    radius = 14.dp.toPx(),
                    center = Offset(center.x, center.y + 2.dp.toPx())
                )
                drawCircle(
                    color = capRingColor,
                    radius = 13.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = capBodyColor,
                    radius = 9.5.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = BrandRedStart,
                    radius = 4.2.dp.toPx(),
                    center = center
                )
            }
        }

        // Digital readout positioned cleanly in the open bottom of the 270° arc below the center cap
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = boxHeight * 0.56f, start = 24.dp, end = 24.dp)
        ) {
            Text(
                text = formattedValue,
                style = (if (isCompactGauge) {
                    MaterialTheme.typography.headlineLarge
                } else {
                    MaterialTheme.typography.displayMedium
                }).copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("speed_gauge_value")
            )
            Text(
                text = unitText,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isUploadArc) BrandRedStart else MaterialTheme.colorScheme.primary,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = when {
                    phase == SpeedTestPhase.ERROR -> MaterialTheme.colorScheme.errorContainer
                    isUploadArc -> BrandRedStart.copy(alpha = if (isDark) 0.22f else 0.12f)
                    phase == SpeedTestPhase.DOWNLOAD || phase == SpeedTestPhase.DONE -> {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = directionOrStatusLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = when {
                        phase == SpeedTestPhase.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                        isUploadArc -> BrandRedStart
                        phase == SpeedTestPhase.DOWNLOAD || phase == SpeedTestPhase.DONE -> {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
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
    val downloadColor = BrandBlueStart
    val uploadColor = BrandRedStart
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
