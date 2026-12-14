package com.example.ui.tools.video

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.core.network.NetworkMonitor
import com.example.core.video.PublicTestStream
import com.example.core.video.QualityRecommendation
import com.example.core.video.StreamLinkStatus
import com.example.core.video.VideoStreamCatalog
import com.example.data.local.VideoTestResultEntity
import com.example.data.repository.VideoHistoryRepository
import com.example.domain.model.NetworkSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VideoTestPhase {
    IDLE,
    CHECKING_LINKS,
    LOADING,
    PLAYING,
    DONE,
    ERROR
}

data class VideoTestUiState(
    val phase: VideoTestPhase = VideoTestPhase.IDLE,
    val linkStatuses: Map<String, StreamLinkStatus> =
        VideoStreamCatalog.streams.associate { it.id to StreamLinkStatus.IDLE },
    val activeStream: PublicTestStream? = null,
    val progressFraction: Float = 0f,
    val startupTimeMs: Long? = null,
    val bufferingCount: Int = 0,
    val bufferingDurationMs: Long = 0L,
    val currentBitrateMbps: Double = 0.0,
    val averageBitrateMbps: Double = 0.0,
    val maxResolutionHeight: Int = 0,
    val currentResolutionHeight: Int = 0,
    val droppedFrames: Int = 0,
    val recommendation: QualityRecommendation? = null,
    val showMobileDataDialog: Boolean = false,
    val errorMessage: String? = null,
    val noStreamsReachable: Boolean = false,
    val savedToHistory: Boolean = false
) {
    val isRunning: Boolean
        get() = phase == VideoTestPhase.CHECKING_LINKS ||
            phase == VideoTestPhase.LOADING ||
            phase == VideoTestPhase.PLAYING
}

@OptIn(UnstableApi::class)
class VideoTestViewModel(
    private val appContext: Context,
    private val networkMonitor: NetworkMonitor,
    private val videoHistoryRepository: VideoHistoryRepository
) : ViewModel() {

    val networkSnapshot: StateFlow<NetworkSnapshot> = networkMonitor.snapshot

    private val _uiState = MutableStateFlow(VideoTestUiState())
    val uiState: StateFlow<VideoTestUiState> = _uiState.asStateFlow()

    private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
    val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()

    private var testJob: Job? = null
    private var activePlayer: ExoPlayer? = null
    private var reachableQueue: MutableList<PublicTestStream> = mutableListOf()

    // Live measurement accumulators (main thread)
    private var prepareStartMs: Long = 0L
    private var firstFrameRendered: Boolean = false
    private var startupMs: Long = 0L
    private var isBufferingAfterStart: Boolean = false
    private var bufferSegmentStartMs: Long = 0L
    private var rebufferCount: Int = 0
    private var totalBufferDurationMs: Long = 0L
    private var totalDroppedFrames: Int = 0
    private var maxHeightPx: Int = 0
    private var currentHeightPx: Int = 0
    private var bitrateSamplesMbps: MutableList<Double> = mutableListOf()
    private var bandwidthEstimatesMbps: MutableList<Double> = mutableListOf()
    private var totalLoadedMediaBytes: Long = 0L
    private var totalLoadedMediaDurationMs: Long = 0L
    private var playbackStartedClockMs: Long = 0L

    fun onStartClicked() {
        if (_uiState.value.isRunning) return
        networkMonitor.refresh()
        val snap = networkMonitor.snapshot.value
        if (!snap.isConnected) {
            _uiState.update {
                it.copy(
                    phase = VideoTestPhase.ERROR,
                    noStreamsReachable = true,
                    errorMessage = null
                )
            }
            return
        }
        if (snap.type.isCellular) {
            _uiState.update { it.copy(showMobileDataDialog = true) }
        } else {
            startVideoTest()
        }
    }

    fun onConfirmMobileData() {
        _uiState.update { it.copy(showMobileDataDialog = false) }
        startVideoTest()
    }

    fun onDismissMobileData() {
        _uiState.update { it.copy(showMobileDataDialog = false) }
    }

    fun stopTest() {
        testJob?.cancel()
        testJob = null
        releasePlayer()
        _uiState.update {
            it.copy(
                phase = VideoTestPhase.IDLE,
                progressFraction = 0f,
                errorMessage = null,
                noStreamsReachable = false
            )
        }
    }

    private fun startVideoTest() {
        testJob?.cancel()
        releasePlayer()
        resetAccumulators()

        _uiState.value = VideoTestUiState(
            phase = VideoTestPhase.CHECKING_LINKS,
            linkStatuses = VideoStreamCatalog.streams.associate { it.id to StreamLinkStatus.CHECKING },
            progressFraction = 0.05f
        )

        testJob = viewModelScope.launch {
            try {
                // Step 1: Verify every public HLS/DASH test stream link loads
                val checkResults = VideoStreamCatalog.streams.map { stream ->
                    async(Dispatchers.IO) {
                        val ok = VideoStreamCatalog.verifyStreamLoads(stream)
                        _uiState.update { state ->
                            state.copy(
                                linkStatuses = state.linkStatuses + (
                                    stream.id to if (ok) StreamLinkStatus.REACHABLE else StreamLinkStatus.UNAVAILABLE
                                )
                            )
                        }
                        stream to ok
                    }
                }.awaitAll()

                val healthyStreams = checkResults.filter { it.second }.map { it.first }
                if (healthyStreams.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            phase = VideoTestPhase.ERROR,
                            noStreamsReachable = true,
                            progressFraction = 0f
                        )
                    }
                    return@launch
                }

                reachableQueue = healthyStreams.toMutableList()
                val firstStream = reachableQueue.removeAt(0)
                beginPlayback(firstStream)

                // Step 2: Run 16-second adaptive streaming observation window
                val testDurationMs = 16_000L
                val maxWaitForStartMs = 12_000L
                val startClock = SystemClock.elapsedRealtime()

                while (isActive) {
                    delay(350L)
                    val now = SystemClock.elapsedRealtime()
                    val phase = _uiState.value.phase
                    if (phase == VideoTestPhase.ERROR || phase == VideoTestPhase.DONE) {
                        return@launch
                    }

                    if (!firstFrameRendered && now - startClock > maxWaitForStartMs) {
                        // Try next reachable backup stream if initial load stalled
                        if (reachableQueue.isNotEmpty()) {
                            val nextStream = reachableQueue.removeAt(0)
                            resetAccumulators()
                            beginPlayback(nextStream)
                            continue
                        } else {
                            releasePlayer()
                            _uiState.update {
                                it.copy(
                                    phase = VideoTestPhase.ERROR,
                                    errorMessage = "Timed out while starting playback"
                                )
                            }
                            return@launch
                        }
                    }

                    val playingElapsed = if (firstFrameRendered) {
                        (now - playbackStartedClockMs).coerceAtLeast(0L)
                    } else {
                        0L
                    }

                    // Close out live buffering duration for UI readout
                    val liveBufferMs = totalBufferDurationMs + if (isBufferingAfterStart) {
                        (now - bufferSegmentStartMs).coerceAtLeast(0L)
                    } else 0L

                    val avgBitrate = computeAverageBitrateMbps()
                    val frac = if (!firstFrameRendered) {
                        0.12f
                    } else {
                        (0.15f + 0.85f * (playingElapsed.toFloat() / testDurationMs.toFloat()))
                            .coerceIn(0.15f, 1f)
                    }

                    _uiState.update { state ->
                        state.copy(
                            progressFraction = frac,
                            startupTimeMs = if (firstFrameRendered) startupMs else null,
                            bufferingCount = rebufferCount,
                            bufferingDurationMs = liveBufferMs,
                            averageBitrateMbps = avgBitrate,
                            maxResolutionHeight = maxHeightPx,
                            currentResolutionHeight = currentHeightPx,
                            droppedFrames = totalDroppedFrames
                        )
                    }

                    if (firstFrameRendered && playingElapsed >= testDurationMs) {
                        finalizeTest()
                        return@launch
                    }
                }
            } catch (_: CancellationException) {
                releasePlayer()
            } catch (e: Exception) {
                releasePlayer()
                _uiState.update {
                    it.copy(
                        phase = VideoTestPhase.ERROR,
                        errorMessage = e.message ?: "Streaming error"
                    )
                }
            }
        }
    }

    private suspend fun beginPlayback(stream: PublicTestStream): Unit = withContext(Dispatchers.Main) {
        releasePlayer()

        val trackSelector = DefaultTrackSelector(appContext).apply {
            parameters = buildUponParameters()
                // Allow ExoPlayer ABR to test up to 4K regardless of smaller phone viewport
                .setMaxVideoSize(3840, 2160)
                .setExceedRendererCapabilitiesIfNecessary(false)
                .setExceedVideoConstraintsIfNecessary(false)
                .build()
        }

        val player = ExoPlayer.Builder(appContext)
            .setTrackSelector(trackSelector)
            .build()
        player.volume = 0f
        player.repeatMode = Player.REPEAT_MODE_ONE

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val now = SystemClock.elapsedRealtime()
                when (playbackState) {
                    Player.STATE_READY -> {
                        if (!firstFrameRendered) {
                            firstFrameRendered = true
                            startupMs = (now - prepareStartMs).coerceAtLeast(1L)
                            playbackStartedClockMs = now
                            _uiState.update {
                                it.copy(
                                    phase = VideoTestPhase.PLAYING,
                                    startupTimeMs = startupMs
                                )
                            }
                        } else if (isBufferingAfterStart) {
                            totalBufferDurationMs += (now - bufferSegmentStartMs).coerceAtLeast(0L)
                            isBufferingAfterStart = false
                        }
                    }
                    Player.STATE_BUFFERING -> {
                        if (firstFrameRendered && !isBufferingAfterStart) {
                            isBufferingAfterStart = true
                            bufferSegmentStartMs = now
                            rebufferCount++
                        }
                    }
                    else -> Unit
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    currentHeightPx = videoSize.height
                    if (videoSize.height > maxHeightPx) {
                        maxHeightPx = videoSize.height
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (reachableQueue.isNotEmpty()) {
                    val fallback = reachableQueue.removeAt(0)
                    viewModelScope.launch {
                        resetAccumulators()
                        beginPlayback(fallback)
                    }
                } else {
                    releasePlayer()
                    _uiState.update {
                        it.copy(
                            phase = VideoTestPhase.ERROR,
                            errorMessage = error.errorCodeName
                        )
                    }
                }
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long
            ) {
                if (!firstFrameRendered) {
                    val now = SystemClock.elapsedRealtime()
                    firstFrameRendered = true
                    startupMs = (now - prepareStartMs).coerceAtLeast(1L)
                    playbackStartedClockMs = now
                    _uiState.update {
                        it.copy(
                            phase = VideoTestPhase.PLAYING,
                            startupTimeMs = startupMs
                        )
                    }
                }
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                if (format.height > 0) {
                    currentHeightPx = format.height
                    if (format.height > maxHeightPx) maxHeightPx = format.height
                }
                if (format.bitrate != Format.NO_VALUE && format.bitrate > 0) {
                    val mbps = format.bitrate / 1_000_000.0
                    bitrateSamplesMbps.add(mbps)
                    _uiState.update { it.copy(currentBitrateMbps = mbps) }
                }
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long
            ) {
                if (bitrateEstimate > 0L) {
                    bandwidthEstimatesMbps.add(bitrateEstimate / 1_000_000.0)
                }
            }

            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData
            ) {
                if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA && loadEventInfo.bytesLoaded > 0L) {
                    totalLoadedMediaBytes += loadEventInfo.bytesLoaded
                    val segDurationMs = (mediaLoadData.mediaEndTimeMs - mediaLoadData.mediaStartTimeMs)
                    if (segDurationMs > 0L) {
                        totalLoadedMediaDurationMs += segDurationMs
                    }
                }
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                if (droppedFrames > 0) {
                    totalDroppedFrames += droppedFrames
                }
            }
        })

        activePlayer = player
        _playerFlow.value = player

        _uiState.update {
            it.copy(
                phase = VideoTestPhase.LOADING,
                activeStream = stream
            )
        }

        prepareStartMs = SystemClock.elapsedRealtime()
        player.setMediaItem(MediaItem.fromUri(stream.url))
        player.prepare()
        player.playWhenReady = true
    }

    private suspend fun finalizeTest() {
        val now = SystemClock.elapsedRealtime()
        if (isBufferingAfterStart) {
            totalBufferDurationMs += (now - bufferSegmentStartMs).coerceAtLeast(0L)
            isBufferingAfterStart = false
        }

        val avgBitrate = computeAverageBitrateMbps()
        val estBw = if (bandwidthEstimatesMbps.isNotEmpty()) {
            bandwidthEstimatesMbps.average()
        } else {
            avgBitrate
        }
        val finalStartup = startupMs.coerceAtLeast(1L)
        val recommendation = VideoStreamCatalog.evaluateQuality(
            averageBitrateMbps = avgBitrate,
            estimatedBandwidthMbps = estBw,
            maxResolutionHeight = maxHeightPx,
            startupTimeMs = finalStartup,
            bufferingCount = rebufferCount,
            bufferingDurationMs = totalBufferDurationMs,
            droppedFrames = totalDroppedFrames
        )

        val streamName = _uiState.value.activeStream?.name ?: "Adaptive Stream"
        val snap = networkMonitor.snapshot.value

        releasePlayer()

        videoHistoryRepository.saveResult(
            VideoTestResultEntity(
                timestampMillis = System.currentTimeMillis(),
                networkType = snap.type.storageKey,
                operatorName = snap.operatorOrSsid,
                streamName = streamName,
                startupTimeMs = finalStartup,
                bufferingCount = rebufferCount,
                bufferingDurationMs = totalBufferDurationMs,
                averageBitrateMbps = avgBitrate,
                maxResolutionHeight = maxHeightPx,
                maxResolutionLabel = VideoStreamCatalog.formatResolutionLabel(maxHeightPx),
                droppedFrames = totalDroppedFrames,
                recommendedQuality = recommendation.recommendedQuality,
                rating480p = recommendation.rating480p.key,
                rating720p = recommendation.rating720p.key,
                rating1080p = recommendation.rating1080p.key,
                rating4k = recommendation.rating4k.key
            )
        )

        _uiState.update {
            it.copy(
                phase = VideoTestPhase.DONE,
                progressFraction = 1f,
                startupTimeMs = finalStartup,
                bufferingCount = rebufferCount,
                bufferingDurationMs = totalBufferDurationMs,
                averageBitrateMbps = avgBitrate,
                maxResolutionHeight = maxHeightPx,
                droppedFrames = totalDroppedFrames,
                recommendation = recommendation,
                savedToHistory = true
            )
        }
    }

    private fun computeAverageBitrateMbps(): Double {
        if (bitrateSamplesMbps.isNotEmpty()) {
            return bitrateSamplesMbps.average()
        }
        if (totalLoadedMediaBytes > 0L && totalLoadedMediaDurationMs > 0L) {
            return (totalLoadedMediaBytes * 8.0) / (totalLoadedMediaDurationMs * 1_000.0)
        }
        if (bandwidthEstimatesMbps.isNotEmpty()) {
            return bandwidthEstimatesMbps.average()
        }
        return 0.0
    }

    private fun resetAccumulators() {
        prepareStartMs = 0L
        firstFrameRendered = false
        startupMs = 0L
        isBufferingAfterStart = false
        bufferSegmentStartMs = 0L
        rebufferCount = 0
        totalBufferDurationMs = 0L
        totalDroppedFrames = 0
        maxHeightPx = 0
        currentHeightPx = 0
        bitrateSamplesMbps.clear()
        bandwidthEstimatesMbps.clear()
        totalLoadedMediaBytes = 0L
        totalLoadedMediaDurationMs = 0L
        playbackStartedClockMs = 0L
    }

    private fun releasePlayer() {
        val p = activePlayer
        activePlayer = null
        _playerFlow.value = null
        if (p != null) {
            runCatching {
                p.stop()
                p.release()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        testJob?.cancel()
        releasePlayer()
    }
}
