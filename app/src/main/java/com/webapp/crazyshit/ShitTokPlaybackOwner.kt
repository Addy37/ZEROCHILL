@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.webapp.crazyshit

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.net.Uri
import android.os.SystemClock
import android.os.Trace
import androidx.media3.common.*
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/** Feed-lifetime, main-thread owner. RecyclerView holders borrow surfaces, never engines. */
class ShitTokPlaybackOwner(context: Context, private val callbacks: Callbacks) {
    interface Callbacks {
        fun onLeaseChanged(url: String)
        fun onLeaseRetired(url: String)
    }
    fun interface PlayerFactory { fun create(): ExoPlayer }
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pool: PlayerPool<ExoPlayer>? = null
    private var manager: DefaultPreloadManager? = null
    private var builder: DefaultPreloadManager.Builder? = null
    private var control = PoolLoadControl()
    private val protection = ShitTokBufferProtection()
    @Volatile private var speculativeAllowed = true
    private var speculationNotification: Job? = null
    private var speculationListener: java.util.function.Consumer<Boolean>? = null
    fun setSpeculationListener(listener: java.util.function.Consumer<Boolean>) { speculationListener = listener }
    private var continuityFailureListener: java.util.function.Consumer<String>? = null
    fun setContinuityFailureListener(listener: java.util.function.Consumer<String>) { continuityFailureListener = listener }
    private var healthCheck: Job? = null
    private var bandwidthEstimate = -1L
    private val foreground = ShitTokForegroundPlayback()
    private var foregroundActive = false
    private var foregroundState = ShitTokForegroundPlayback.State.INACTIVE
    private var pressure = false
    private var healthyResourceSamples = 0
    private var swipeDeadline = 0L
    private var preservedSwipes = 0
    private var redirectedSwipes = 0
    private var neighborPrepares = 0
    private var preparedPromotions = 0

    fun setForegroundActive(active: Boolean) {
        foregroundActive = active
        if (active) leases.values.forEach { PlaybackQuality.apply(app, it.player, true) }
        if (!active) endSwipePreparation()
        publishProtection()
    }

    /** An actual pager drag can keep one existing source loading briefly. Playback stays silent. */
    fun beginSwipePreparation(lookAhead: Boolean) {
        if (swipeDeadline != 0L) return
        val current = selected?.let { leases[it] }
        if (lookAhead && permitted && speculativeAllowed && current?.renderedFrame == true
            && current.player.totalBufferedDuration >= 4_000L)
            swipeDeadline = SystemClock.elapsedRealtime() + 750L
    }

    fun preferSwipeSource(url: String?) {
        val previous = control.swipeLoad
        // Never set a new source, attach a surface or acquire a player during the gesture.
        val candidate = url?.takeIf {
            it != selected && it != parkedReturnUrl && leases[it]?.stream != null
                && leases[it]?.player?.playbackState != Player.STATE_ENDED
                && (leases[it]?.player?.totalBufferedDuration ?: 0L) < 1_500L
                && !control.preparationConstrained && !control.currentNeedsBuffer && !control.starving
                && !searchCovered && SystemClock.elapsedRealtime() < swipeDeadline
        }
        if (previous?.url == candidate) return
        control.swipeLoad = candidate?.let { SwipeLoad(it, swipeDeadline) }
        if (candidate != null) preservedSwipes++
        if (previous != null) redirectedSwipes++
        if (ShitTokPoolDiagnostics.isEnabled())
            ShitTokPoolDiagnostics.record("swipePreparation", "preserved=$preservedSwipes redirected=$redirectedSwipes")
    }

    fun endSwipePreparation() {
        swipeDeadline = 0L
        control.swipeLoad = null
    }

    private val leases = linkedMapOf<String, Lease>()
    private val positions = linkedMapOf<String, Long>()
    private val paused = mutableSetOf<String>()
    private val sources = linkedMapOf<String, MediaSource>()
    private val waitingSources = linkedMapOf<String, Pair<CrazyShitRepository.StreamInfo, Int>>()
    private val recoveryHandled = java.util.IdentityHashMap<ExoPlayer, PlaybackException>()
    private val waitingErrors = java.util.IdentityHashMap<ExoPlayer, PlaybackException>()
    private var acquisition: Job? = null
    private var epoch = 0
    private var window = emptyList<String>()
    private var selected: String? = null
    // The last preference can temporarily retain one prepared, muted engine.
    // It borrows the third pool slot from the backward vertical neighbor.
    private var parkedReturnUrl: String? = null
    private var parkedUntilMs = 0L
    private var categoryArrivalPending = false
    private class CategoryResume(val url: String, val committedAt: Long, val prepared: Boolean) {
        var attachedAt = 0L
        var decoderInitializations = 0
        var prepareCalls = 0
    }
    private var categoryResume: CategoryResume? = null

    fun timeCategoryResume(url: String, commitMs: Long, prepared: Boolean) {
        if (!ShitTokPoolDiagnostics.isEnabled() || commitMs == 0L) return
        val sample = categoryResume
        if (sample?.url != url || sample.committedAt != commitMs)
            categoryResume = CategoryResume(url, commitMs, prepared)
    }
    private var parkExpiry: Job? = null
    private var requestedPrevious: String? = null
    private var requestedNeighbors = false
    private var parkHits = 0
    private var parkEvictions = 0
    private var parkTimeouts = 0
    private val parkLifetimeMs = 20_000L
    private var immediateNext: String? = null
    private var standbyMedia: MediaItem? = null
    private var standbyExpiry: Job? = null
    private var standbyPositionMs = 0L
    private var standbyHandoffGrace: Job? = null
    private var continuityReady = false
    private var permitted = false
    private var muted = false
    private var searchCovered = false
    private data class SpeedBoost(val player: ExoPlayer, val previous: PlaybackParameters, val ended: Runnable)
    private var speedBoost: SpeedBoost? = null

    /** Temporary interaction on the current attached lease, without changing playback intent. */
    fun beginSpeedBoost(url: String, expected: ExoPlayer, ended: Runnable): Boolean {
        if (searchCovered || speedBoost != null || !canPlay(url) || leases[url]?.player !== expected ||
            leases[url]?.stream == null || !expected.isPlaying || expected.playerError != null) return false
        speedBoost = SpeedBoost(expected, expected.playbackParameters, ended)
        expected.setPlaybackSpeed(2f)
        return true
    }
    fun endSpeedBoost(expected: ExoPlayer) {
        if (speedBoost?.player === expected) endSpeedBoost()
    }
    private fun endSpeedBoost() {
        val boost = speedBoost ?: return
        speedBoost = null
        try { boost.player.playbackParameters = boost.previous } finally { boost.ended.run() }
    }
    fun setMuted(value: Boolean) {
        muted = value
        leases.forEach { (url, lease) -> lease.player.volume = if (canPlay(url) && !value) 1f else 0f }
    }
    /** Overlay policy on the existing lease. Never pause, detach or re-source the selected video. */
    fun setSearchCovered(value: Boolean) {
        if (searchCovered == value) return
        searchCovered = value
        endSwipePreparation()
        endSpeedBoost()
        if (value) {
            clearParkedReference()
            categoryArrivalPending = false
            categoryResume = null
            clearCategoryStandby()
            cancelSilentReturnPrebuffer()
            acquisition?.cancel()
            window = listOfNotNull(selected)
            immediateNext = null
            control.continuityId = null
            leases.keys.toList().filter { it != selected }.forEach { retire(it); removeSource(it) }
            waitingSources.clear()
        }
        // Coverage controls input/speculation, never the selected lease's audio intent.
        publishProtection()
        manager?.invalidate()
    }
    private var preparedLimit = 3
    private var created = 0
    private val initializedAt = SystemClock.elapsedRealtime()
    private var firstPrepare = false
    private var firstFrame = false
    private var selectedRebuffers = 0
    private var firstFrameListener: Runnable? = null
    fun setFirstFrameListener(listener: Runnable) { firstFrameListener = listener }
    private var planCount = 0
    private var testFactory: PlayerFactory? = null
    private data class Lease(val player: ExoPlayer, val token: Int,
        var stream: CrazyShitRepository.StreamInfo? = null, var view: PlayerView? = null,
        var renderedFrame: Boolean = false)

    // Called only before any engine is acquired, by decoder-free integration fixtures.
    fun setPlayerFactoryForTest(factory: PlayerFactory) { check(pool == null); testFactory = factory }

    private fun start() {
        if (pool != null) return
        if (testFactory == null) {
            // The preloader releases asynchronously on its playback looper. Keep each
            // generation bound to its own LoadControl and allocator until teardown finishes.
            val generationControl = control
            builder = DefaultPreloadManager.Builder(app) { rank ->
                if (!speculativeAllowed || generationControl.networkPaused || generationControl.currentNeedsBuffer
                    || generationControl.starving || generationControl.preparationConstrained
                    || kotlin.math.abs(rank) <= 1)
                    DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
                else DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(
                    generationControl.categoryStandbyPositionMs, 1_000)
            }.setLoadControl(generationControl)
                .setRenderersFactory(DefaultRenderersFactory(app).setEnableDecoderFallback(true))
            manager = builder!!.build()
        }
        pool = PlayerPool(3) {
            (testFactory?.create() ?: builder!!.buildExoPlayer()).also { player ->
                created++
                player.volume = 0f
                player.playWhenReady = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                PlaybackQuality.apply(app, player, true)
                player.addAnalyticsListener(object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long
                    ) {
                        categoryResume?.takeIf { selected == it.url && leases[it.url]?.player === player
                            && eventTime.windowIndex in 0 until eventTime.timeline.windowCount
                            && eventTime.timeline.getWindow(eventTime.windowIndex, androidx.media3.common.Timeline.Window())
                                .mediaItem.mediaId == it.url }?.let { it.decoderInitializations++ }
                    }

                    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime,
                        totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                        if (leases.values.any { it.player === player && selected != null && leases[selected]?.player === player })
                            bandwidthEstimate = bitrateEstimate
                    }
                })
                ShitTokPoolDiagnostics.record("create", "created=$created capacity=3")
            }
        }
    }

    /**
     * Mark the outgoing selected category clip for one short return window.
     * No new decoder or source: its existing prepared engine stays in the pool.
     * Called after the outgoing screenshot has been captured, before the queue is replaced.
     */
    fun parkSelectedForCategoryReturn(url: String?) {
        // The next selection is a category arrival even when the outgoing tab never activated.
        categoryResume = null
        categoryArrivalPending = true
        val lease = leases[url]
        if (searchCovered || pressure || preparedLimit < 3 || url == null || selected != url
            || lease?.stream == null || lease.player.playerError != null
            || lease.player.playbackState != Player.STATE_READY) {
            ShitTokPoolDiagnostics.record("categoryParkSkipped", "retainingPrevious=${parkedReturnUrl != null}")
            return
        }
        clearParkedReference()
        parkedReturnUrl = url
        parkedUntilMs = SystemClock.elapsedRealtime() + parkLifetimeMs
        control.parkedId = url
        silence(lease.player)
        // The previous surface must not outlive its RecyclerView category.
        callbacks.onLeaseRetired(url)
        lease.view?.let { PlaybackScreen.update(it, null) }
        lease.view?.player = null
        lease.view = null
        lease.renderedFrame = false
        val buffered = lease.player.totalBufferedDuration
        ShitTokPoolDiagnostics.record("categoryParked",
            "bufferedMs=$buffered expiresInMs=$parkLifetimeMs")
        parkExpiry = scope.launch {
            delay(parkLifetimeMs)
            if (parkedReturnUrl == url && SystemClock.elapsedRealtime() >= parkedUntilMs) {
                parkTimeouts++
                evictParkedReturn("expired")
                val nowSelected = selected
                if (nowSelected != null && permitted && !searchCovered) {
                    selectWindow(nowSelected, immediateNext, requestedPrevious, requestedNeighbors)
                }
            }
        }
    }

    /** Used before rebuilding the outgoing category. Does not prepare or select anything. */
    fun hasPreparedReturnLease(url: String): Boolean =
        leases[url]?.let {
            it.stream != null && it.player.playerError == null &&
                    it.player.playbackState == Player.STATE_READY
        } == true

    private fun clearParkedReference() {
        parkExpiry?.cancel()
        parkExpiry = null
        parkedReturnUrl = null
        parkedUntilMs = 0L
        control.parkedId = null
    }

    private fun evictParkedReturn(reason: String) {
        val url = parkedReturnUrl ?: return
        clearParkedReference()
        parkEvictions++
        if (url != selected) {
            retire(url)
            removeSource(url)
        }
        ShitTokPoolDiagnostics.record("categoryParkEvicted", "reason=$reason")
    }

    /** No planning on scroll-state-only changes. Reconciliation uses settled IDs only. */
    fun select(current: String, next: String?, previous: String?, neighbors: Boolean) {
        Trace.beginSection("zc.shittok.pool_select")
        try { selectWindow(current, next, previous, neighbors) } finally { Trace.endSection() }
    }
    private fun selectWindow(current: String, next: String?, previous: String?, neighbors: Boolean) {
        if (searchCovered) return
        if (parkedReturnUrl != null && SystemClock.elapsedRealtime() >= parkedUntilMs) {
            parkTimeouts++
            evictParkedReturn("expiredOnSelect")
        }
        // First selection after a preference tap is a category arrival, not a vertical swipe.
        // A subsequent change of selected clip spends the third slot on swipe continuity.
        if (selected != current && categoryResume?.url != current) categoryResume = null
        if (categoryArrivalPending) categoryArrivalPending = false
        else if (parkedReturnUrl != null && selected != null && selected != current && parkedReturnUrl != current)
            evictParkedReturn("verticalSelection")
        if (parkedReturnUrl == current) {
            // The retained engine is foreground now. It must never expire as a background lease.
            parkHits++
            ShitTokPoolDiagnostics.record("categoryParkPromoted", "bufferedMs=${leases[current]?.player?.totalBufferedDuration ?: 0L}")
            clearParkedReference()
        }
        requestedPrevious = previous
        requestedNeighbors = neighbors
        // Priority: selected, forward swipe, parked previous category, then backward swipe.
        // Backward swipe uses the third slot as soon as the user changes pages.
        val parkCandidate = parkedReturnUrl?.takeIf {
            val lease = leases[it]
            preparedLimit >= 3 && !pressure && it != current && lease?.stream != null
                    && lease.player.playerError == null
        }
        val wanted = listOfNotNull(current, next.takeIf { neighbors }, parkCandidate,
            previous.takeIf { neighbors }).distinct().take(preparedLimit)
        if (selected == current && window == wanted && pool != null) { syncAudio(); return }
        if (selected != current && hasPreparedReturnLease(current)) {
            preparedPromotions++
            ShitTokPoolDiagnostics.record("categoryPreparedLeaseSelected",
                "bufferedMs=${leases[current]?.player?.totalBufferedDuration ?: 0L}")
        }
        // A new tab invalidates any silent preparation for the previous category.
        if (selected != current) cancelSilentReturnPrebuffer()
        if (selected != current) revokeAudio()
        else leases.filterKeys { it != current }.values.forEach { silence(it.player) }
        if (selected != current) {
            bandwidthEstimate = -1L
            protection.select(current)
            control.starving = false
            control.recoveryTargetUs = 0L
            control.recoveryDeadlineMs = 0L
        }
        if (selected != current) restartCompleted(current)
        selected = current
        immediateNext = next
        if (control.continuityId != next) control.continuityId = null
        window = wanted
        planCount++
        start()
        acquisition?.cancel()
        val generation = ++epoch
        val owner = pool!!
        // Retire and yield before acquire. Detached RecyclerView views cannot grow the pool.
        leases.keys.toList().filter { it !in wanted }.forEach { retire(it) }
        sources.keys.toList().filter { it !in wanted }.forEach { removeSource(it) }
        control.currentId = current
        acquisition = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            wanted.forEach { url ->
                // Current acquisition stays immediate. Only real starvation defers neighbor creation.
                while (url != selected && control.starving && !allowsContinuityPreparation(url)) delay(120)
                if (url !in leases) {
                    val at = SystemClock.elapsedRealtime()
                    val player = owner.acquire()
                    if (pool !== owner || epoch != generation || url !in window) {
                        if (pool === owner) owner.yield(player)
                        return@launch
                    }
                    leases[url] = Lease(player, generation)
                    if (url == selected) AppPerformance.startupItem("lease", url, "")
                    player.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (!owns(url, player, generation)) return
                            if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) endSpeedBoost(player)
                            updateBufferPriority()
                            if (url == selected) AppPerformance.startupItem("player_state_$state", url, "bufferedMs=${player.totalBufferedDuration}")
                            if (state == Player.STATE_READY) ShitTokPoolDiagnostics.record("ready", url)
                            if (url == selected && state == Player.STATE_BUFFERING
                                && leases[url]?.renderedFrame == true && player.playWhenReady) selectedRebuffers++
                            if (url == selected && state == Player.STATE_READY) {
                                AppPerformance.startup("ready")
                                flushWaitingSources()
                            }
                        }
                        override fun onRenderedFirstFrame() {
                            val lease = leases[url]
                            if (lease != null && lease.player === player && lease.token == generation) {
                                lease.renderedFrame = lease.view != null
                                if (url == selected) {
                                    updateBufferPriority()
                                    val resume = categoryResume
                                    if (resume?.url == url && resume.attachedAt != 0L && lease.renderedFrame) {
                                        val now = SystemClock.elapsedRealtime()
                                        ShitTokPoolDiagnostics.record("categoryResumeFrame",
                                            "prepared=${resume.prepared} commitMs=${now - resume.committedAt}" +
                                                " afterAttachMs=${now - resume.attachedAt} prepares=${resume.prepareCalls}" +
                                                " decoderInits=${resume.decoderInitializations} paused=${url in paused}")
                                        categoryResume = null
                                    }
                                }
                                ShitTokPoolDiagnostics.record("firstFrame", url)
                                if (url == selected && !firstFrame) {
                                    firstFrame = true
                                    firstFrameListener?.run()
                                    AppPerformance.startupItem("rendered", url, "")
                                    AppPerformance.startup("frame")
                                    AppPerformance.record("ShitTok first rendered frame", SystemClock.elapsedRealtime() - initializedAt)
                                }
                            }
                        }
                        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                            if (!playWhenReady) endSpeedBoost(player)
                        }
                        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                            if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) endSpeedBoost(player)
                        }
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            if (isPlaying && (!owns(url, player, generation) || !canPlay(url))) silence(player)
                        }
                        override fun onEvents(observed: Player, events: Player.Events) {
                            if (!owns(url, player, generation)) return
                            if (events.contains(Player.EVENT_TRACKS_CHANGED))
                                PlaybackQuality.apply(app, player, true)
                            updateScreen(url)
                            observeSelected(url, player)
                        }
                        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo, reason: Int) {
                            if (url == selected && owns(url, player, generation) &&
                                (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) {
                                protection.interrupt(SystemClock.elapsedRealtime(), true)
                                publishProtection()
                            }
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            if (owns(url, player, generation)) ZeroChillDiagnostics.playback(error)
                            endSpeedBoost(player)
                            if (owns(url, player, generation)) scope.launch {
                                if (owns(url, player, generation) && !recoverDecoder(player, error)
                                    && url != selected && url == control.continuityId) {
                                    continuityFailureListener?.accept(url)
                                }
                            }
                        }
                    }.also { listeners[player] = it })
                    ShitTokPoolDiagnostics.record("acquire", "url=$url ms=${SystemClock.elapsedRealtime()-at} leases=${leases.size}")
                    callbacks.onLeaseChanged(url)
                }
            }
            syncAudio()
        }
    }
    private val listeners = java.util.IdentityHashMap<ExoPlayer, Player.Listener>()
    fun token(url: String): Int = leases[url]?.token ?: -1
    fun accepts(url: String, token: Int): Boolean = token >= 0 && leases[url]?.token == token
    private fun owns(url: String, player: ExoPlayer, token: Int) =
        leases[url]?.let { it.player === player && it.token == token } == true
    fun player(url: String): ExoPlayer? = leases[url]?.player
    fun stream(url: String): CrazyShitRepository.StreamInfo? = leases[url]?.stream
    fun isAttached(url: String, view: PlayerView): Boolean = leases[url]?.view === view
    fun hasRenderedFrame(url: String, view: PlayerView): Boolean =
        leases[url]?.let { it.view === view && it.renderedFrame } == true
    fun isUserPaused(url: String): Boolean = url in paused
    fun setUserPaused(url: String, value: Boolean) { if (value) paused.add(url) else paused.remove(url); syncAudio() }

    fun permission(visibleResumedSettled: Boolean, isMuted: Boolean) {
        if (permitted == visibleResumedSettled && muted == isMuted) return
        revokeAudio()
        permitted = visibleResumedSettled
        muted = isMuted
        control.silentReturnId = null
        control.networkPaused = !permitted
        syncAudio()
        invalidatePreloading()
        if (!permitted) { protection.interrupt(SystemClock.elapsedRealtime(), false); publishProtection() }
        ensureHealthCheck()
        flushWaitingSources()
        if (permitted) waitingErrors.toMap().forEach { (player, error) ->
            waitingErrors.remove(player)
            recoverDecoder(player, error)
        }
    }
    private fun canPlay(url: String) = permitted && url == selected && url !in paused && leases[url]?.view != null
    private fun updateScreen(url: String) {
        val lease = leases[url] ?: return
        val surface = lease.view ?: return
        if (surface.player === lease.player)
            PlaybackScreen.update(surface, if (canPlay(url)) lease.player else null)
    }
    fun revokeAudio() {
        leases.values.forEach { lease ->
            silence(lease.player)
            lease.view?.let { if (it.player === lease.player) PlaybackScreen.update(it, null) }
        }
    }
    fun syncAudio() {
        leases.forEach { (url, lease) -> if (!canPlay(url)) silence(lease.player) }
        selected?.let { url -> leases[url]?.takeIf { canPlay(url) && it.stream != null }?.let {
            it.player.volume = if (muted) 0f else 1f
            if (it.player.playbackState != Player.STATE_ENDED && !it.player.playWhenReady) it.player.play()
        } }
        leases.keys.forEach { updateScreen(it) }
        updateBufferPriority()
    }
    /** Selection owns replay: rewind an ended retained lease before any UI completion check. */
    fun restartCompleted(url: String) {
        leases[url]?.takeIf { it.player.playbackState == Player.STATE_ENDED }?.let {
            positions[url] = 0L
            it.player.seekTo(0L)
        }
    }
    fun requestPlay(url: String) {
        if (!canPlay(url)) return
        syncAudio()
        leases[url]?.takeIf { it.stream != null }?.let {
            if (!it.player.playWhenReady || it.player.playbackState == Player.STATE_ENDED) it.player.play()
        }
    }
    private fun updateBufferPriority() {
        val current = selected?.let { leases[it] }
        control.currentNeedsBuffer = current == null || current.stream == null ||
            current.player.playbackState == Player.STATE_BUFFERING || current.player.playbackState == Player.STATE_IDLE
        publishProtection()
    }
    fun allowsSpeculativeWork(): Boolean = speculativeAllowed
    fun isStarvationProtected(): Boolean = protection.isProtected()
    /** Only the feed's immediate next URL gets the recovery exception, never the previous/deep window. */
    fun setContinuityNext(url: String?) {
        val next = url?.takeIf { it == immediateNext && it in window && it != selected }
        if (control.continuityId == next) return
        control.continuityId = next
        flushWaitingSources()
    }
    fun allowsContinuityPreparation(url: String): Boolean =
        !searchCovered && permitted && !control.preparationConstrained && !control.currentNeedsBuffer
            && url == control.continuityId && url == immediateNext
    private fun observeSelected(url: String, player: ExoPlayer) {
        if (url != selected) return
        protection.observe(SystemClock.elapsedRealtime(), player.playbackState, player.isPlaying,
            player.playWhenReady, canPlay(url), url in paused, player.playerError != null,
            player.currentPosition, player.totalBufferedDuration)
        updateBufferPriority()
        ensureHealthCheck()
    }
    private fun publishProtection() {
        control.starving = protection.isProtected()
        control.recoveryTargetUs = protection.recoveryTargetMs() * 1_000L
        control.recoveryDeadlineMs = protection.recoveryDeadlineMs()
        val url = selected
        val current = url?.let { leases[it] }
        val pausedByUser = url != null && url in paused
        val waitingForFrame = foregroundActive && current?.view != null && !current.renderedFrame
        val bitrate = current?.player?.videoFormat?.bitrate ?: -1
        val limitedBandwidth = bitrate > 0 && bandwidthEstimate > 0 && bandwidthEstimate < bitrate * 3L / 2L
        control.preparationConstrained = pressure || limitedBandwidth || pausedByUser || waitingForFrame
        if (control.preparationConstrained || control.currentNeedsBuffer || control.starving)
            control.swipeLoad = null
        foregroundState = when {
            !foregroundActive || url == null -> ShitTokForegroundPlayback.State.INACTIVE
            pausedByUser -> ShitTokForegroundPlayback.State.PAUSED
            !permitted || control.currentNeedsBuffer || waitingForFrame || control.starving ->
                ShitTokForegroundPlayback.State.WAITING
            current?.player?.playbackState == Player.STATE_ENDED || current?.player?.playerError != null ->
                ShitTokForegroundPlayback.State.INACTIVE
            else -> ShitTokForegroundPlayback.State.ACTIVE
        }
        foreground.update(foregroundState, SystemClock.elapsedRealtime())
        val nextReady = !searchCovered && permitted && !control.currentNeedsBuffer && !control.preparationConstrained
        val allowed = nextReady && !control.starving
        if (speculativeAllowed == allowed && continuityReady == nextReady) return
        speculativeAllowed = allowed
        continuityReady = nextReady
        // Publish after the ownership transaction, outside RecyclerView's selection callback.
        speculationNotification?.cancel()
        speculationNotification = scope.launch {
            yield()
            speculationListener?.accept(speculativeAllowed)
            invalidatePreloading()
            flushWaitingSources()
        }
    }
    private fun ensureHealthCheck() {
        if (!permitted) { healthCheck?.cancel(); healthCheck = null; return }
        if (healthCheck?.isActive == true) return
        healthCheck = scope.launch {
            var nextResourceSample = 0L
            while (permitted) {
                delay(500)
                val now = SystemClock.elapsedRealtime()
                if (foregroundActive && now >= nextResourceSample) {
                    val constrained = withContext(Dispatchers.IO) {
                        try { deviceUnderPressure() } catch (_: SecurityException) { false }
                    }
                    updateResourcePressure(constrained)
                    nextResourceSample = now + 2_000L
                }
                selected?.let { url -> leases[url]?.let { observeSelected(url, it.player) } }
            }
        }
    }
    // Android's system-wide lowMemory flag can stay false as the app approaches
    // its own heap limit. Back off optional buffers for the last 10%, up to 16 MiB.
    private fun heapUnderPressure(limit: Long, available: Long): Boolean =
        available < minOf(limit / 10, 16L * 1024 * 1024)

    private fun deviceUnderPressure(): Boolean {
        val runtime = Runtime.getRuntime()
        val limit = runtime.maxMemory()
        if (heapUnderPressure(limit, limit - runtime.totalMemory() + runtime.freeMemory())) return true
        val power = app.getSystemService(PowerManager::class.java)
        if (power?.isPowerSaveMode == true ||
            Build.VERSION.SDK_INT >= 29 && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE)
            return true
        val manager = app.getSystemService(ActivityManager::class.java) ?: return false
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        return memory.lowMemory
    }

    private fun updateResourcePressure(constrained: Boolean) {
        if (constrained) {
            pressure = true
            healthyResourceSamples = 0
            if (standbyMedia != null || standbyHandoffGrace != null) {
                clearCategoryStandby()
                invalidatePreloading()
                ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.PLAYBACK, ZeroChillDiagnostics.Event.TRANSFER_YIELDED)
            }
            if (parkedReturnUrl != null) {
                evictParkedReturn("resourcePressure")
                // Restore the ordinary vertical window after releasing the optional return.
                selected?.takeIf { permitted }?.let {
                    selectWindow(it, immediateNext, requestedPrevious, requestedNeighbors)
                }
            }
        } else if (pressure && ++healthyResourceSamples >= 2) {
            pressure = false
        }
        publishProtection()
    }

    fun attach(url: String, view: PlayerView): ExoPlayer? {
        val lease = leases[url] ?: return null
        if (lease.view !== view) {
            if (url == selected) categoryResume?.takeIf { it.url == url }?.let {
                it.attachedAt = SystemClock.elapsedRealtime()
                ShitTokPoolDiagnostics.record("categoryResumeAttach",
                    "prepared=${it.prepared} commitMs=${it.attachedAt - it.committedAt}" +
                        " bufferedMs=${lease.player.totalBufferedDuration}")
            }
            if (url == selected) revokeAudio() else silence(lease.player)
            lease.view?.let { if (it.player === lease.player) PlaybackScreen.update(it, null) }
            Trace.beginSection("zc.shittok.surface_handoff")
            try { PlayerView.switchTargetView(lease.player, lease.view, view) } finally { Trace.endSection() }
            lease.view = view
            lease.renderedFrame = false
            ShitTokPoolDiagnostics.record("surface", url)
        }
        lease.player.volume = if (canPlay(url) && !muted) 1f else 0f
        updateScreen(url)
        if (url == selected) updateBufferPriority()
        return lease.player
    }
    fun detach(url: String, view: PlayerView) {
        val lease = leases[url] ?: return
        if (lease.view !== view) return
        silence(lease.player)
        PlaybackScreen.update(view, null)
        view.player = null
        lease.view = null
        lease.renderedFrame = false
    }
    /**
     * Buffer the already-remembered video *before* a category slide finishes.
     * Playback permission remains false: no audio or playWhenReady is granted.
     * This uses only the existing selected player's slot, not an extra decoder.
     */
    fun prebufferSelectedReturn(url: String, stream: CrazyShitRepository.StreamInfo): Boolean {
        if (permitted || searchCovered || selected != url || stream.mediaUrl.isNullOrEmpty()) return false
        val lease = leases[url] ?: return false
        control.silentReturnId = url
        control.networkPaused = false
        val ready = setSource(url, stream, lease.token, true)
        if (!ready) cancelSilentReturnPrebuffer()
        return ready
    }

    fun cancelSilentReturnPrebuffer() {
        control.silentReturnId = null
        if (!permitted) control.networkPaused = true
    }

    /** One bounded sample range on the existing shared Media3 manager. It acquires no player. */
    fun prepareCategoryStandby(url: String, stream: CrazyShitRepository.StreamInfo, positionMs: Long?) {
        val preloader = manager ?: return
        if (searchCovered || !permitted || !allowsSpeculativeWork() || selectedBufferedMs() < 4_000L
            || url in window || stream.mediaUrl.isNullOrEmpty()) return
        val item = ShitTokMediaSources.mediaItem(url, stream)
        val start = positionMs?.coerceAtLeast(0L) ?: 0L
        if (standbyMedia == item && standbyPositionMs == start) return
        // Routine unopened-feed warming must not replace a queued bookmarked return.
        if (positionMs == null && standbyPositionMs > 0L) return
        clearCategoryStandby()
        val source = ShitTokMediaSources.create(app, url, stream)
        standbyPositionMs = start
        control.categoryStandbyPositionMs = start
        preloader.add(source, 2)
        standbyMedia = source.mediaItem
        preloader.invalidate()
        standbyExpiry = scope.launch {
            delay(60_000L)
            if (standbyMedia == source.mediaItem) clearCategoryStandby()
        }
        ShitTokPoolDiagnostics.record("categorySamplesScheduled", "decoder=false startMs=$start")
    }

    /** Give Media3 a short window to consume the exact staged samples after a committed return. */
    fun holdCategoryStandbyForReturn(url: String, stream: CrazyShitRepository.StreamInfo?, positionMs: Long) {
        val previousHold = standbyHandoffGrace
        previousHold?.cancel()
        standbyHandoffGrace = null
        if (stream == null || stream.mediaUrl.isNullOrEmpty() || pressure || searchCovered
            || standbyPositionMs != positionMs || standbyMedia != ShitTokMediaSources.mediaItem(url, stream)) {
            if (previousHold != null) invalidatePreloading()
            return
        }
        standbyHandoffGrace = scope.launch {
            delay(250L)
            standbyHandoffGrace = null
            invalidatePreloading()
        }
    }

    private fun invalidatePreloading() {
        // NOT_PRELOADED calls PreloadMediaSource.clear(), including its sampled period.
        // LoadControl still gates loads during this handoff.
        if (standbyHandoffGrace == null || pressure) manager?.invalidate()
    }

    fun clearCategoryStandby() {
        standbyHandoffGrace?.cancel()
        standbyHandoffGrace = null
        standbyExpiry?.cancel()
        standbyExpiry = null
        standbyMedia?.let { manager?.remove(it) }
        standbyMedia = null
        standbyPositionMs = 0L
        control.categoryStandbyPositionMs = 0L
    }

    private fun takeCategoryStandby(url: String, stream: CrazyShitRepository.StreamInfo): MediaSource? {
        val item = standbyMedia ?: return null
        if (item != ShitTokMediaSources.mediaItem(url, stream)) return null
        if (standbyPositionMs != (positions[url] ?: 0L)) {
            clearCategoryStandby()
            return null
        }
        val source = manager?.getMediaSource(item) ?: return null
        standbyExpiry?.cancel()
        standbyExpiry = null
        standbyMedia = null
        ShitTokPoolDiagnostics.record("categorySamplesPromoted", "decoder=false startMs=$standbyPositionMs")
        standbyPositionMs = 0L
        control.categoryStandbyPositionMs = 0L
        return source
    }

    fun source(url: String, stream: CrazyShitRepository.StreamInfo, token: Int): Boolean =
        setSource(url, stream, token, false)

    private fun setSource(url: String, stream: CrazyShitRepository.StreamInfo,
                          token: Int, silentReturn: Boolean): Boolean {
        if (searchCovered) return leases[url]?.stream?.mediaUrl == stream.mediaUrl
        val lease = leases[url]
        if (lease == null || !accepts(url, token)
            || (!permitted && !(silentReturn && url == selected && control.silentReturnId == url))) {
            ShitTokPoolDiagnostics.record("staleSource", url); return false
        }
        if (lease.stream?.mediaUrl == stream.mediaUrl) { syncAudio(); return true }
        if (url != selected && !allowsSpeculativeWork() && !allowsContinuityPreparation(url)) {
            waitingSources[url] = stream to token
            ShitTokPoolDiagnostics.record("neighborDeferred", url)
            return true
        }
        waitingSources.remove(url)
        // Warming a silent next lease must not pause/restart the recovering current player.
        if (url != selected) silence(lease.player) else revokeAudio()
        if (lease.stream != null) runCatching { remember(url, if (lease.player.playbackState == Player.STATE_ENDED) 0L else lease.player.currentPosition) }
        removeSource(url)
        val mediaSource = takeCategoryStandby(url, stream) ?: ShitTokMediaSources.create(app, url, stream)
        sources[url] = mediaSource
        lease.stream = stream
        lease.renderedFrame = false
        if (url == selected) AppPerformance.startupItem("owner_source", url, "")
        lease.player.setMediaSource(mediaSource, positions[url] ?: 0L)
        ShitTokPoolDiagnostics.record("prepare", "url=$url role=${if(url==selected) "current" else "neighbor"}")
        if (url == selected && !firstPrepare) {
            firstPrepare = true
            AppPerformance.startup("prepare")
            AppPerformance.record("ShitTok first player prepare", SystemClock.elapsedRealtime() - initializedAt)
        }
        if (url != selected) neighborPrepares++
        categoryResume?.takeIf { it.url == url }?.let { it.prepareCalls++ }
        lease.player.prepare()
        callbacks.onLeaseChanged(url)
        syncAudio()
        return true
    }
    private fun flushWaitingSources() {
        if (!permitted || searchCovered) return
        waitingSources.toMap().forEach { (url, value) ->
            if (url != selected && !allowsSpeculativeWork() && !allowsContinuityPreparation(url)) return@forEach
            waitingSources.remove(url)
            if (accepts(url, value.second)) source(url, value.first, value.second)
        }
    }
    /** N +/- 2 only gets resolved links. No extra player, decoder or speculative full file. */
    fun invalidateSource(url: String) {
        waitingSources.remove(url)
        leases[url]?.let {
            runCatching { remember(url, if (it.player.playbackState == Player.STATE_ENDED) 0L else it.player.currentPosition) }
            it.renderedFrame = false
            silence(it.player); it.player.stop(); it.player.clearMediaItems(); it.stream = null
        }
        removeSource(url)
        updateBufferPriority()
    }
    fun remember(url: String, position: Long) {
        positions.remove(url); positions[url] = position.coerceAtLeast(0)
        while (positions.size > 32) positions.remove(positions.keys.first())
    }
    fun recoverDecoder(player: ExoPlayer, error: PlaybackException): Boolean {
        if (searchCovered) return false
        if (recoveryHandled[player] === error) return true
        if (error.errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || preparedLimit <= 1 || leases.size <= 1) return false
        val failed = leases.entries.firstOrNull { it.value.player === player } ?: return false
        if (failed.value.player.playerError == null) return false
        if (!permitted) { waitingErrors[player] = error; return true }
        revokeAudio()
        recoveryHandled[player] = error
        val reducedLimit = minOf(preparedLimit, leases.size) - 1
        if (parkedReturnUrl != null) evictParkedReturn("decoderPressure")
        preparedLimit = reducedLimit
        val keep = window.take(preparedLimit)
        leases.keys.toList().filter { it !in keep }.forEach { retire(it) }
        window = keep
        ShitTokPoolDiagnostics.record("decoderRecovery", "url=${failed.key} preparedLimit=$preparedLimit")
        if (failed.key in leases) {
            failed.value.player.stop()
            failed.value.player.prepare()
        }
        syncAudio()
        return true
    }
    private fun retire(url: String) {
        if (parkedReturnUrl == url) clearParkedReference()
        val lease = leases[url] ?: return
        silence(lease.player)
        runCatching { remember(url, if (lease.player.playbackState == Player.STATE_ENDED) 0L else lease.player.currentPosition) }
        callbacks.onLeaseRetired(url)
        lease.view?.let { PlaybackScreen.update(it, null) }
        lease.view?.player = null
        listeners.remove(lease.player)?.let { lease.player.removeListener(it) }
        recoveryHandled.remove(lease.player); waitingErrors.remove(lease.player)
        lease.player.stop(); lease.player.clearMediaItems()
        leases.remove(url)
        waitingSources.remove(url)
        pool?.yield(lease.player)
        ShitTokPoolDiagnostics.record("yield", url)
    }
    private fun removeSource(url: String) { sources.remove(url)?.let { manager?.remove(it.mediaItem) } }
    fun release() {
        endSwipePreparation()
        clearParkedReference()
        categoryArrivalPending = false
        categoryResume = null
        clearCategoryStandby()
        cancelSilentReturnPrebuffer()
        permission(false, muted)
        healthCheck?.cancel(); healthCheck = null
        speculationNotification?.cancel(); speculationNotification = null
        acquisition?.cancel(); epoch++
        leases.keys.toList().forEach { retire(it) }
        pool?.release(); pool = null
        manager?.release(); manager = null; builder = null; sources.clear(); waitingSources.clear()
        window = emptyList()
        immediateNext = null
        // Media3 DefaultLoadControl binds to its playback thread while any player or
        // preload state survives. The previous manager can still be releasing on that
        // thread, so never give its controller/allocator to a new builder.
        control = PoolLoadControl().apply { networkPaused = true }
        publishProtection()
        ShitTokPoolDiagnostics.record("release", "leases=0")
    }
    fun clearSession() { release(); positions.clear(); paused.clear(); selected = null; protection.select(""); publishProtection() }
    fun close() { setForegroundActive(false); release(); scope.cancel() }
    fun summary(): String = "capacity=3 preparedLimit=$preparedLimit created=$created acquired=${leases.size} " +
        "selected=$selected assignments=${leases.keys} plans=$planCount audible=${leases.values.count { it.player.playWhenReady && it.player.volume>0f }} " +
        leases.entries.joinToString { "${it.key}:buffer=${it.value.player.totalBufferedDuration}" } +
        "\n" + protection.summary(SystemClock.elapsedRealtime()) +
        " speculativeWarming=$speculativeAllowed warmingSuppressedByStarvation=${protection.isProtected()}" +
        " bandwidthEstimate=$bandwidthEstimate parked=${parkedReturnUrl != null}" +
        " foregroundState=$foregroundState muted=$muted pressure=$pressure" +
        " neighborPrepares=$neighborPrepares preparedPromotions=$preparedPromotions" +
        " swipeRetainedWork=$preservedSwipes swipeRedirectedWork=$redirectedSwipes" +
        " parkHits=$parkHits parkEvictions=$parkEvictions parkTimeouts=$parkTimeouts rebufferEvents=$selectedRebuffers" +
        selected?.let { url ->
            leases[url]?.stream?.let { " pageHost=${Uri.parse(it.pageUrl).host} mediaHost=${Uri.parse(it.mediaUrl).host}" +
                " format=${if(it.mediaUrl.contains(".m3u8", true) || it.mediaUrl.contains(".mpd", true)) "adaptive" else "direct"}" }
        }.orEmpty()

    fun selectedBufferedMs(): Long = selected?.let { leases[it]?.player?.totalBufferedDuration } ?: 0L
    fun selectedPlaybackState(): Int = selected?.let { leases[it]?.player?.playbackState } ?: Player.STATE_IDLE

    private fun silence(player: ExoPlayer) {
        endSpeedBoost(player)
        if (player.volume != 0f) player.volume = 0f
        if (player.playWhenReady) player.pause()
    }

    private data class SwipeLoad(val url: String, val until: Long)

    /** Shared playback looper and allocator; role follows promotion instead of fixed creation policy. */
    private class PoolLoadControl : DefaultLoadControl(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
        DEFAULT_MIN_BUFFER_MS, DEFAULT_MIN_BUFFER_MS, DEFAULT_MAX_BUFFER_MS, DEFAULT_MAX_BUFFER_MS,
        DEFAULT_BUFFER_FOR_PLAYBACK_MS, DEFAULT_BUFFER_FOR_PLAYBACK_MS,
        DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS, DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
        DEFAULT_TARGET_BUFFER_BYTES, true, true, 0, false) {
        @Volatile var currentId: String? = null
        @Volatile var continuityId: String? = null
        @Volatile var networkPaused = false
        @Volatile var swipeLoad: SwipeLoad? = null
        @Volatile var preparationConstrained = false
        @Volatile var silentReturnId: String? = null
        @Volatile var parkedId: String? = null
        @Volatile var categoryStandbyPositionMs = 0L
        @Volatile var currentNeedsBuffer = true
        @Volatile var starving = false
        @Volatile var recoveryTargetUs = 0L
        @Volatile var recoveryDeadlineMs = 0L
        private val loading = ConcurrentHashMap<PlayerId, Boolean>()
        override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
            val normal = super.shouldContinueLoading(parameters)
            val id = if (parameters.timeline.isEmpty) null else parameters.timeline.getWindow(0, Timeline.Window()).mediaItem.mediaId
            if (networkPaused) {
                val retained = swipeLoad ?: return false
                return !currentNeedsBuffer && !starving && !preparationConstrained
                    && id == retained.url && SystemClock.elapsedRealtime() < retained.until
                    && parameters.bufferedDurationUs < 1_500_000L
            }
            if (id == currentId) return normal
            if (preparationConstrained) return false
            // A parked player keeps already buffered bytes but never downloads in the background.
            if (id == parkedId) return false
            if (currentNeedsBuffer) return false
            // A READY recovering current retains its recovery target. Give only the immediate
            // next clip a short startup buffer; every other neighbor remains blocked.
            if (starving) return id == continuityId && parameters.bufferedDurationUs < 750_000L
            val buffered = parameters.bufferedDurationUs
            val next = if (loading[parameters.playerId] == true) buffered < 6_000_000 else buffered < 2_500_000
            loading[parameters.playerId] = next
            return next
        }
        override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
            val normal = super.shouldStartPlayback(parameters)
            val id = if (parameters.timeline.isEmpty) null else parameters.timeline.getWindow(0, Timeline.Window()).mediaItem.mediaId
            if (id != currentId || !parameters.rebuffering) return normal
            // Supported LoadControl hook, no player rebuild, pause toggle, or position reset.
            val target = if (parameters.targetLiveOffsetUs != C.TIME_UNSET)
                minOf(recoveryTargetUs, parameters.targetLiveOffsetUs / 2) else recoveryTargetUs
            return ShitTokBufferProtection.mayResume(normal, parameters.bufferedDurationUs,
                parameters.playbackSpeed, target, recoveryDeadlineMs, SystemClock.elapsedRealtime())
        }
        override fun onStopped(playerId: PlayerId) { super.onStopped(playerId); loading.remove(playerId) }
        override fun onReleased(playerId: PlayerId) { super.onReleased(playerId); loading.remove(playerId) }
    }
}
