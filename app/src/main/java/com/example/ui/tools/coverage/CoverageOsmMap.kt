package com.example.ui.tools.coverage

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.core.coverage.CoverageDisplayMode
import com.example.core.coverage.CoverageGridCell
import com.example.core.coverage.CoverageMapPoint
import com.example.core.coverage.CoveragePointSource
import com.example.core.coverage.SignalQualityTier
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.io.File
import kotlin.math.hypot

data class MapCenterTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double = 15.0,
    val requestId: Long = System.currentTimeMillis()
)

@Composable
fun CoverageOsmMap(
    points: List<CoverageMapPoint>,
    gridCells: List<CoverageGridCell>,
    displayMode: CoverageDisplayMode,
    centerTarget: MapCenterTarget?,
    onSelectPoint: (CoverageMapPoint) -> Unit,
    onSelectCell: (CoverageGridCell) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        configureOsmdroid(context.applicationContext)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            controller.setZoom(14.0)
            // Neutral default starting view until user centers or readings load
            controller.setCenter(GeoPoint(30.0444, 31.2357))
        }
    }

    val coverageOverlay = remember {
        CoverageDataOverlay(
            onPointTapped = onSelectPoint,
            onCellTapped = onSelectCell
        )
    }

    val lastAppliedCenterId = remember { LongArray(1) { -1L } }
    val hasAutoCenteredOnData = remember { BooleanArray(1) { false } }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = {
            if (!mapView.overlays.contains(coverageOverlay)) {
                mapView.overlays.add(coverageOverlay)
            }
            mapView
        },
        update = { view ->
            coverageOverlay.updateData(
                newPoints = points,
                newCells = gridCells,
                newMode = displayMode,
                onPointTapped = onSelectPoint,
                onCellTapped = onSelectCell
            )

            if (centerTarget != null && centerTarget.requestId != lastAppliedCenterId[0]) {
                lastAppliedCenterId[0] = centerTarget.requestId
                hasAutoCenteredOnData[0] = true
                view.controller.setZoom(centerTarget.zoom)
                view.controller.animateTo(GeoPoint(centerTarget.latitude, centerTarget.longitude))
            } else if (!hasAutoCenteredOnData[0] && points.isNotEmpty()) {
                hasAutoCenteredOnData[0] = true
                val first = points.first()
                view.controller.setZoom(15.0)
                view.controller.setCenter(GeoPoint(first.latitude, first.longitude))
            }

            view.invalidate()
        },
        modifier = modifier
    )
}

private fun configureOsmdroid(appContext: Context) {
    runCatching {
        val config = Configuration.getInstance()
        config.userAgentValue =
            "PSpeed/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID}; Android ${Build.VERSION.RELEASE})"
        val baseDir = File(appContext.cacheDir, "osmdroid")
        val tileDir = File(baseDir, "tiles")
        baseDir.mkdirs()
        tileDir.mkdirs()
        config.osmdroidBasePath = baseDir
        config.osmdroidTileCache = tileDir
    }
}

private class CoverageDataOverlay(
    private var onPointTapped: (CoverageMapPoint) -> Unit,
    private var onCellTapped: (CoverageGridCell) -> Unit
) : Overlay() {

    private var points: List<CoverageMapPoint> = emptyList()
    private var cells: List<CoverageGridCell> = emptyList()
    private var mode: CoverageDisplayMode = CoverageDisplayMode.POINTS

    private val screenPoint = Point()
    private val nwScreen = Point()
    private val seScreen = Point()
    private val rect = RectF()

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AndroidColor.WHITE
    }
    private val speedRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AndroidColor.rgb(47, 91, 234)
    }
    private val cellFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    fun updateData(
        newPoints: List<CoverageMapPoint>,
        newCells: List<CoverageGridCell>,
        newMode: CoverageDisplayMode,
        onPointTapped: (CoverageMapPoint) -> Unit,
        onCellTapped: (CoverageGridCell) -> Unit
    ) {
        this.points = newPoints
        this.cells = newCells
        this.mode = newMode
        this.onPointTapped = onPointTapped
        this.onCellTapped = onCellTapped
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val projection = mapView.projection
        val density = mapView.resources.displayMetrics.density

        if (mode == CoverageDisplayMode.GRID) {
            cellBorderPaint.strokeWidth = 1.5f * density
            val corner = 4f * density
            for (cell in cells) {
                projection.toPixels(GeoPoint(cell.northLat, cell.westLon), nwScreen)
                projection.toPixels(GeoPoint(cell.southLat, cell.eastLon), seScreen)
                val left = minOf(nwScreen.x, seScreen.x).toFloat()
                val right = maxOf(nwScreen.x, seScreen.x).toFloat()
                val top = minOf(nwScreen.y, seScreen.y).toFloat()
                val bottom = maxOf(nwScreen.y, seScreen.y).toFloat()

                // Ensure zoomed-out grid squares remain clearly visible
                val minSide = 8f * density
                val cx = (left + right) / 2f
                val cy = (top + bottom) / 2f
                val halfW = maxOf((right - left) / 2f, minSide / 2f)
                val halfH = maxOf((bottom - top) / 2f, minSide / 2f)
                rect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)

                val baseColor = tierColor(cell.tier)
                cellFillPaint.color = withAlpha(baseColor, 138)
                cellBorderPaint.color = withAlpha(baseColor, 225)
                canvas.drawRoundRect(rect, corner, corner, cellFillPaint)
                canvas.drawRoundRect(rect, corner, corner, cellBorderPaint)
            }
        } else {
            val coreRadius = 7.5f * density
            val haloRadius = 14f * density
            strokePaint.strokeWidth = 2f * density
            speedRingPaint.strokeWidth = 2.2f * density

            // Draw oldest first so newest readings sit cleanly on top
            for (i in points.indices.reversed()) {
                val pt = points[i]
                projection.toPixels(GeoPoint(pt.latitude, pt.longitude), screenPoint)
                val x = screenPoint.x.toFloat()
                val y = screenPoint.y.toFloat()

                val baseColor = tierColor(pt.tier)
                haloPaint.color = withAlpha(baseColor, 68)
                corePaint.color = baseColor

                canvas.drawCircle(x, y, haloRadius, haloPaint)
                canvas.drawCircle(x, y, coreRadius, corePaint)
                canvas.drawCircle(x, y, coreRadius, strokePaint)

                if (pt.source == CoveragePointSource.SPEED_TEST) {
                    canvas.drawCircle(x, y, coreRadius + 3f * density, speedRingPaint)
                }
            }
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val projection = mapView.projection
        val density = mapView.resources.displayMetrics.density
        val tapX = e.x
        val tapY = e.y

        if (mode == CoverageDisplayMode.GRID) {
            var bestCell: CoverageGridCell? = null
            var bestDist = 36f * density
            for (cell in cells) {
                projection.toPixels(GeoPoint(cell.centerLat, cell.centerLon), screenPoint)
                val dist = hypot((screenPoint.x - tapX).toDouble(), (screenPoint.y - tapY).toDouble()).toFloat()
                if (dist < bestDist) {
                    bestDist = dist
                    bestCell = cell
                }
            }
            if (bestCell != null) {
                onCellTapped(bestCell)
                return true
            }
        } else {
            var bestPoint: CoverageMapPoint? = null
            var bestDist = 32f * density
            for (pt in points) {
                projection.toPixels(GeoPoint(pt.latitude, pt.longitude), screenPoint)
                val dist = hypot((screenPoint.x - tapX).toDouble(), (screenPoint.y - tapY).toDouble()).toFloat()
                if (dist < bestDist) {
                    bestDist = dist
                    bestPoint = pt
                }
            }
            if (bestPoint != null) {
                onPointTapped(bestPoint)
                return true
            }
        }
        return false
    }

    private fun tierColor(tier: SignalQualityTier): Int = when (tier) {
        SignalQualityTier.STRONG -> AndroidColor.rgb(46, 158, 91)   // Green
        SignalQualityTier.MEDIUM -> AndroidColor.rgb(229, 142, 38)  // Orange
        SignalQualityTier.WEAK -> AndroidColor.rgb(229, 57, 53)     // Red
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        AndroidColor.argb(alpha, AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))
}
