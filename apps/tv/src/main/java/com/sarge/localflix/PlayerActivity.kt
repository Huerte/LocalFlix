package com.sarge.localflix

import com.sarge.localflix.presentation.view.useFocusInk
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.sarge.localflix.data.subtitle.OnlineSubtitleRepositoryImpl
import com.sarge.localflix.databinding.ActivityPlayerBinding
import com.sarge.localflix.presentation.dialog.OnlineSubtitleOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Native video player (ExoPlayer) for the LocalFlix TV app. Opened by MainActivity when the web page calls
 * LocalFlixTV.play(). Returns the final position to MainActivity, which passes it back to the page so the web
 * UI stores the resume point exactly like it does for its own player.
 *
 * Two playback modes:
 *   DIRECT     GET /media/<id>      Range requests, so seeking is native. Subtitles are side-loaded WebVTT tracks.
 *   TRANSCODE  GET /transcode/<id>?start=<s>&audio=<n>   ffmpeg converts to H.264/AAC on the fly. The stream cannot
 *              seek, so every seek / audio change restarts it at a new start time. Because the stream starts at 0,
 *              "movie time" = offsetMs + player position, and subtitles are drawn by us from the cue list.
 * We start in DIRECT (fast, no work for the server). Only when that fails, and the server has ffmpeg, we climb a ladder:
 *   1. REPACK   (video_copy=1) the video is passed through, only the sound is converted. Cheap; fixes broken indexes,
 *               bad timestamps and sound the TV cannot decode.
 *   2. CONVERT  full conversion to H.264/AAC. ffmpeg drops damaged frames instead of stopping.
 *   3. SKIP     a converted stream that still dies mid-movie continues 10 s later (at most 3 times).
 * Only after all of that do we show a message.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : FragmentActivity() {

    private lateinit var b: ActivityPlayerBinding
    private lateinit var req: PlayRequest
    private var player: ExoPlayer? = null
    private val ui = Handler(Looper.getMainLooper())

    // ── playback state that must survive onStop/onStart ───────────────────────
    private var transcoding = false
    private var triedTranscode = false
    private var copyVideoTranscode = false
    private var skips = 0                  // damaged spots skipped in CONVERT mode
    private var offsetMs = 0L              // movie time at which the current transcode stream starts (0 when direct)
    private var resumeMs = 0L              // movie time to start from
    private var wantPlay = true
    private var audioIdx = 0               // transcode: which audio track ffmpeg maps
    private var lastPosMs = 0L             // last known movie time (also used after the player is released)
    private var ended = false
    private var pendingSeekMs = -1L        // target of a seek that has not been committed yet
    private var resultNextId: String? = null
    private var resultSet = false
    private var askedResume = false       // the "Resume / Start over" question is asked once per opening
    private var saveTicks = 0

    // ── lost connection to the laptop ─────────────────────────────────────────
    // While the buffer lasts the movie simply keeps playing. When it runs dry and the laptop does not answer,
    // the player waits ("Connection lost") and continues from the same spot as soon as the laptop is back.
    private var reconnecting = false
    private var reconnectJob: Job? = null
    private var reconnectSince = 0L        // when the laptop was lost (SystemClock.elapsedRealtime)
    private var checkingError = false      // an error is being examined: is it the file, or the laptop?
    private var netRetries = 0             // quick retries after a network hiccup while the laptop is still there

    // ── subtitles ─────────────────────────────────────────────────────────────
    // Tracks the player offers: the movie's own ones first, then any file picked with "Browse subtitle files".
    private val subs = ArrayList<SubTrack>()
    private var subChoice = -1             // index into subs, -1 = off
    private var userTurnedSubsOff = false  // true only when the user explicitly chose "Off"
    private var appliedSub = Int.MIN_VALUE // direct mode: what is currently applied to ExoPlayer
    private var cues: List<Cue> = emptyList()
    private var cuesFor = -2
    private var cueJob: Job? = null
    private val onlineSubRepo by lazy { OnlineSubtitleRepositoryImpl() }
    private val localFallbackCues = HashMap<String, List<Cue>>()
    private var subSizePct = 100           // subtitle size in percent (Settings menu)
    private var subPosPct = 8              // distance of the subtitles from the bottom edge, in % of the screen height
    private var subColor = Color.WHITE
    private var subBg = "outline"          // outline | box | none
    private var fitMode = "contain"        // contain (fit to screen) | cover (fill, crop edges)
    private var subOffsetMs = 0L           // subtitle sync: + = subtitles appear later, - = earlier (remembered per movie)

    // ── playback speed ────────────────────────────────────────────────────────
    private var speed = 1f

    // ── UI state ──────────────────────────────────────────────────────────────
    private var controlsOn = false
    private var menuOn = false
    private var dialogOn = false
    private var menuOpener: View? = null
    private var dialogCancel: (() -> Unit)? = null

    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    // ── lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent.getStringExtra(EXTRA_REQUEST)
        req = try { PlayRequest.parse(raw ?: "") } catch (e: Exception) { finish(); return }
        subs.addAll(req.subtitles)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        hideSystemUi()
        b.seekBar.setOnFocusChangeListener { _, has -> styleSeek(has) }
        b.timeText.alpha = 0.75f
        for (v in listOf<View>(b.btnBack, b.bBack10, b.bPlay, b.bFwd10, b.bSubs, b.bAudio, b.bAspect, b.bSet))
            v.stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(this, R.animator.focus_scale)

        resumeMs = (req.startSeconds * 1000).toLong()
        // Only when Android recreates the player (it killed it in the background) is req.startSeconds out of date:
        // then continue where the user stopped. On a normal opening the request wins, so "Start Over" (0) stays 0.
        if (savedInstanceState != null) ResumeStore.load(this, req.id)?.let { resumeMs = (it * 1000).toLong() }
        lastPosMs = resumeMs
        // Subtitles turn ON automatically when available unless the user explicitly turned them off.
        userTurnedSubsOff = !prefs.getBoolean(KEY_SUBS_ON, true)
        if (!userTurnedSubsOff && subs.isNotEmpty()) {
            val want = prefs.getString(KEY_SUB_LABEL, "")
            subChoice = subs.indexOfFirst { it.label == want }.let { if (it >= 0) it else 0 }
        }
        updateCcButton()
        refreshAudioButtonVisibility()

        speed = prefs.getFloat(KEY_SPEED, 1f)
        subSizePct = prefs.getInt(KEY_SUB_SIZE, 100)
        subPosPct = prefs.getInt(KEY_SUB_POS, 8)
        subColor = prefs.getInt(KEY_SUB_COLOR, Color.WHITE)
        subBg = prefs.getString(KEY_SUB_BG, "outline") ?: "outline"
        fitMode = prefs.getString(KEY_FIT, "contain") ?: "contain"
        b.root.clipChildren = true
        b.root.addOnLayoutChangeListener { _, l, t, r, bot, ol, ot, or2, ob ->
            if (r - l != or2 - ol || bot - t != ob - ot) applyVideoGeometry()
        }
        setFit(fitMode, announce = false)
        subOffsetMs = prefs.getLong(KEY_SUB_OFFSET + req.id, 0L)

        // Same title block as the web player: title, then "year · 1080p · MKV".
        b.titleText.text = req.title
        b.subTitleText.text = listOfNotNull(
            if (req.year > 0) req.year.toString() else null,
            if (req.height > 0) "${req.height}p" else null,
            req.ext.ifEmpty { null }
        ).joinToString("  ·  ")
        b.subTitleText.visibility = if (b.subTitleText.text.isEmpty()) View.GONE else View.VISIBLE
        b.playerView.subtitleView?.visibility = View.GONE
        b.exoSubtitles.apply {
            setApplyEmbeddedStyles(false)
            setStyle(CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null))
        }
        applySubtitleLook()

        b.bPlay.setOnClickListener { togglePlay() }
        b.bBack10.setOnClickListener { seekBy(-10_000) }
        b.bFwd10.setOnClickListener { seekBy(10_000) }
        b.bSubs.setOnClickListener { openSubtitleMenu() }
        b.bAudio.setOnClickListener { openAudioMenu() }
        b.bAspect.setOnClickListener { cycleAspect() }
        // The pills turn white under the remote, so their icons have to turn dark with the text.
        listOf(b.bSubs, b.bAudio, b.bAspect).forEach { it.useFocusInk() }
        b.bSet.setOnClickListener { openSettingsMenu() }
        b.btnBack.setOnClickListener { finishWithResult(null) }
    }

    override fun onStart() {
        super.onStart()
        if (!::req.isInitialized) return
        // Coming back after Home while waiting for the laptop: keep waiting (the banner is still on screen).
        if (reconnecting) { startReconnectLoop(true); ui.post(tick); return }
        // First start, or coming back after Home / another app: continue where we were.
        if (player == null && !dialogOn) {
            if (req.askResume && !askedResume && resumeMs > 10_000) { askedResume = true; promptResume() }
            else startPlayback(resumeMs, transcoding)
        }
        ui.post(tick)
    }

    override fun onStop() {
        super.onStop()
        if (!::req.isInitialized) return
        closeSync()
        stopHold()
        reconnectJob?.cancel()
        captureState()
        persistResume()
        releasePlayer()
        ui.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Result for MainActivity (-> LF.onNativePlayerClosed): id, seconds, finished, nextId. */
    override fun finish() {
        if (::req.isInitialized && !resultSet) {
            resultSet = true
            captureState()
            persistResume()
            setResult(RESULT_OK, Intent()
                .putExtra(RESULT_ID, req.id)
                .putExtra(RESULT_SECONDS, lastPosMs / 1000.0)
                .putExtra(RESULT_FINISHED, ended)
                .putExtra(RESULT_NEXT_ID, resultNextId))
        }
        super.finish()
    }

    private fun finishWithResult(nextId: String?) {
        resultNextId = nextId
        finish()
    }

    /**
     * "Continue watching": shown when the movie opens with a saved position and the user did not pick a start time
     * (e.g. Play on the home screen). Resume is focused, so one press of OK continues where they stopped.
     */
    private fun promptResume() {
        val pos = resumeMs
        val dur = durationMs()
        val text = "You stopped at ${fmt(pos)}" + if (dur > 0) " of ${fmt(dur)}." else "."
        showDialog("Continue watching?", text,
            "Resume from ${fmt(pos)}", { startPlayback(pos, transcoding) },
            "Start over", { resumeMs = 0; lastPosMs = 0; startPlayback(0, transcoding) }) { finishWithResult(null) }
    }

    /** Saves the watch position natively (see ResumeStore) so it survives Home, power-off or a crash. */
    private fun persistResume() {
        val pos = lastPosMs / 1000.0
        val dur = durationMs() / 1000.0
        val watched = ended || (dur > 0 && pos > dur - 45)
        if (!watched && pos < 5) return
        ResumeStore.save(this, req.id, pos, dur, watched)
    }

    private fun hideSystemUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // ── player ────────────────────────────────────────────────────────────────

    /** (Re)creates the ExoPlayer at [positionMs] (movie time). [transcode] chooses the mode. */
    private fun startPlayback(positionMs: Long, transcode: Boolean) {
        releasePlayer()
        transcoding = transcode
        ended = false
        pendingSeekMs = -1L
        resumeMs = positionMs
        b.spinner.visibility = View.VISIBLE

        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = exo
        b.playerView.player = exo

        if (transcode) {
            offsetMs = positionMs
            val copyParam = if (copyVideoTranscode) "&video_copy=1" else ""
            val url = "${req.transcodeUrl}?start=${String.format(Locale.US, "%.2f", positionMs / 1000.0)}&audio=$audioIdx$copyParam"
            // Fragmented MP4 over HTTP: tell ExoPlayer the type, there is no file name to sniff.
            exo.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.VIDEO_MP4).build())
            loadCuesIfNeeded()
        } else {
            offsetMs = 0
            // Open the raw container directly without side-loading HTTP .vtt tracks into ExoPlayer:
            // side-loaded .vtt timed out after 8 s on MKV embedded extraction and collided with MKV native tracks.
            // Native container tracks (SRT, ASS, PGS, VobSub) now stream directly at 0 ms delay via MatroskaExtractor,
            // while external .srt files load via our 130 s JSON cue fetcher.
            exo.setMediaItem(MediaItem.fromUri(req.streamUrl), positionMs)
            loadCuesIfNeeded()
        }
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        appliedSub = Int.MIN_VALUE

        exo.setPlaybackSpeed(speed)
        exo.addListener(listener)
        exo.playWhenReady = wantPlay
        exo.prepare()
        applyVideoGeometry()
        updateUi()
    }

    private fun releasePlayer() {
        player?.let {
            wantPlay = it.playWhenReady
            it.removeListener(listener)
            b.playerView.player = null
            it.release()
        }
        player = null
        b.exoSubtitles.setCues(emptyList())
    }

    private fun captureState() {
        val p = player
        lastPosMs = logicalPos()
        resumeMs = lastPosMs
        if (p != null) wantPlay = p.playWhenReady
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            b.spinner.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
            ui.removeCallbacks(stallCheck)
            if (state == Player.STATE_BUFFERING) ui.postDelayed(stallCheck, STALL_MS)
            if (state == Player.STATE_READY) netRetries = 0
            if (state == Player.STATE_ENDED) onEnded()
            updatePlayButton()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            updatePlayButton()
            if (!playWhenReady) { saveBrief(); if (!menuOn && !dialogOn && !syncOn) showControls(if (currentFocus == null) b.bPlay else null) }   // paused: keep controls up
            else scheduleHide()
        }

        override fun onPlayerError(error: PlaybackException) = onPlayError(error)

        override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)

        override fun onVideoSizeChanged(videoSize: VideoSize) = applyVideoGeometry()

        override fun onCues(cueGroup: CueGroup) {
            b.exoSubtitles.setCues(if (ownCues() || subChoice < 0) emptyList() else cueGroup.cues)
        }
    }

    private fun saveBrief() { lastPosMs = logicalPos() }

    /** True while a safer way to play is left: DIRECT -> REPACK -> CONVERT. */
    private fun canTranscode() = req.ffmpeg && (!transcoding || copyVideoTranscode)

    /**
     * Climbs one step of the ladder at the current position. From DIRECT the default is REPACK (cheap);
     * from REPACK it is CONVERT. [copyVideo] = false jumps straight to CONVERT (the TV cannot decode the video at all).
     */
    private fun fallbackToTranscode(copyVideo: Boolean = !transcoding) {
        triedTranscode = true
        copyVideoTranscode = copyVideo
        showMsg(if (copyVideo) "Fixing this video for the TV..." else "Converting for this TV...", 6000)
        startPlayback(logicalPos(), true)
    }

    /** CONVERT mode died in the middle of the movie: a damaged spot. Continue a little later instead of stopping. */
    private fun skipDamagedPart(): Boolean {
        if (!transcoding || copyVideoTranscode || skips >= 3 || logicalPos() < 1_000) return false
        skips++
        showMsg("Skipped a damaged part of the video", 4000)
        startPlayback(logicalPos() + 10_000, true)
        return true
    }

    /**
     * Something went wrong. Before blaming the file (or converting it), find out whether the laptop is still there.
     * Gone -> wait for it. There but a network hiccup -> quietly try again. Otherwise it really is the file.
     */
    private fun onPlayError(error: PlaybackException) {
        if (reconnecting || checkingError) return
        checkingError = true
        b.spinner.visibility = View.VISIBLE
        lifecycleScope.launch {
            val alive = serverAlive()
            checkingError = false
            if (isFinishing || isDestroyed || player == null || reconnecting) return@launch
            when {
                !alive -> connectionLost()
                isNetworkError(error) && netRetries < 3 -> {
                    netRetries++
                    val pos = logicalPos()
                    delay(1500)
                    if (!isFinishing && !isDestroyed && !reconnecting && !dialogOn) startPlayback(pos, transcoding)
                }
                else -> handlePlayError(error)
            }
        }
    }

    private fun isNetworkError(e: PlaybackException) = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        else -> false
    }

    private fun handlePlayError(error: PlaybackException) {
        if (canTranscode()) { fallbackToTranscode(); return }
        if (skipDamagedPart()) return
        val why = when {
            transcoding -> "LocalFlix could not read this file, even after converting it. It may be damaged, or locked by the app that downloaded it (some movie apps lock their downloads so they only play inside that app)."
            !req.ffmpeg -> "This TV cannot play this file, and the LocalFlix server cannot convert it. Update LocalFlix on the server: the Windows app and the phone app convert such files by themselves."
            else -> "This TV cannot play this file."
        }
        val pos = logicalPos()
        showDialog("This video cannot be played", why + "\n\n(" + (error.errorCodeName) + ")",
            "Try again", { startPlayback(pos, transcoding) }, "Close", { finishWithResult(null) }) { finishWithResult(null) }
    }

    private fun exoAudioEntries(): List<Pair<Tracks.Group, Int>> {
        val out = ArrayList<Pair<Tracks.Group, Int>>()
        player?.currentTracks?.groups
            ?.filter { it.type == C.TRACK_TYPE_AUDIO }
            ?.forEach { g ->
                for (i in 0 until g.length) out.add(g to i)
            }
        return out
    }

    private fun refreshAudioButtonVisibility() {
        val totalAudioTracks = maxOf(req.audio.size, exoAudioEntries().size)
        val shouldShow = totalAudioTracks > 1
        if (!shouldShow && b.bAudio.isFocused) {
            b.bSubs.requestFocus()
        }
        b.bAudio.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun exoTextEntries(): List<Pair<Tracks.Group, Int>> {
        val out = ArrayList<Pair<Tracks.Group, Int>>()
        player?.currentTracks?.groups
            ?.filter { it.type == C.TRACK_TYPE_TEXT }
            ?.forEach { g ->
                for (i in 0 until g.length) {
                    if (g.isTrackSupported(i)) out.add(g to i)
                }
            }
        return out
    }

    /** Discovers in-container MKV/MP4 subtitle tracks (including PGS, VobSub, ASS, SRT when unprobed) and auto-selects if enabled. */
    private fun syncContainerSubtitles() {
        if (transcoding) return
        val nativeTracks = exoTextEntries()
        if (nativeTracks.isEmpty()) return

        val probedEmbeddedCount = subs.count { "/api/embedded-subtitle/" in it.url }
        nativeTracks.forEachIndexed { idx, (g, trackIdx) ->
            val exoUrl = "exo://text/$idx"
            if (subs.any { it.url == exoUrl }) return@forEachIndexed
            val fmt = g.getTrackFormat(trackIdx)
            val mime = fmt.sampleMimeType.orEmpty()
            val isBitmapSub = mime == MimeTypes.APPLICATION_PGS ||
                mime == MimeTypes.APPLICATION_VOBSUB ||
                mime == MimeTypes.APPLICATION_DVBSUBS
            // Add when the server didn't probe embedded tracks (e.g. phone without ffprobe) or when the track is bitmap (PGS/VobSub)
            if (probedEmbeddedCount == 0 || isBitmapSub || idx >= probedEmbeddedCount) {
                val lang = fmt.language.orEmpty()
                val langName = if (lang.isNotBlank()) {
                    runCatching { Locale(lang).getDisplayLanguage(Locale.ENGLISH) }.getOrNull().orEmpty()
                } else ""
                val baseLabel = fmt.label?.takeIf { it.isNotBlank() }
                    ?: langName.takeIf { it.isNotBlank() }
                    ?: "Embedded ${idx + 1}"
                val suffix = when (mime) {
                    MimeTypes.APPLICATION_PGS -> " (PGS)"
                    MimeTypes.APPLICATION_VOBSUB -> " (DVD)"
                    else -> ""
                }
                subs.add(SubTrack(baseLabel + suffix, lang, exoUrl))
            }
        }

        if (!userTurnedSubsOff && subChoice < 0 && subs.isNotEmpty()) {
            val want = prefs.getString(KEY_SUB_LABEL, "")
            subChoice = subs.indexOfFirst { it.label == want }.let { if (it >= 0) it else 0 }
            updateCcButton()
        }
    }

    /** Looks for tracks the TV cannot decode (e.g. only an unsupported audio track) and applies the subtitle choice. */
    private fun onTracks(tracks: Tracks) {
        refreshAudioButtonVisibility()

        if (transcoding) return
        fun unsupported(type: Int): Boolean {
            val groups = tracks.groups.filter { it.type == type }
            return groups.isNotEmpty() && groups.none { g -> (0 until g.length).any { i -> g.isTrackSupported(i) } }
        }
        val unVideo = unsupported(C.TRACK_TYPE_VIDEO)
        val unAudio = unsupported(C.TRACK_TYPE_AUDIO)
        if ((unVideo || unAudio) && canTranscode()) {
            fallbackToTranscode(copyVideo = !unVideo && unAudio)
            return
        }
        syncContainerSubtitles()
        applySubtitle()
        loadCuesIfNeeded()
    }

    private fun onEnded() {
        val dur = durationMs()
        // Stopped long before the end: either the laptop went away (wait for it) or, in converted mode, ffmpeg died.
        if (dur > 0 && logicalPos() < dur - 20_000 && !reconnecting) {
            val pos = logicalPos()
            lifecycleScope.launch {
                val alive = serverAlive()
                if (isFinishing || isDestroyed || player == null || reconnecting) return@launch
                when {
                    !alive -> connectionLost()
                    transcoding && skipDamagedPart() -> Unit
                    transcoding -> showDialog("Playback stopped early", "The conversion stopped before the end of the movie.",
                        "Continue from here", { startPlayback(pos, true) }, "Close", { finishWithResult(null) }) { finishWithResult(null) }
                    else -> completeEnded()
                }
            }
            return
        }
        completeEnded()
    }

    private fun completeEnded() {
        ended = true
        if (req.nextId != null) {
            showDialog("Up next", req.nextTitle ?: "Next episode",
                "Play now", { finishWithResult(req.nextId) }, "Cancel", { finishWithResult(null) }) { finishWithResult(null) }
        } else {
            finishWithResult(null)
        }
    }

    // ── lost connection: wait for the laptop, then continue from the same spot ─

    /** True when the LocalFlix server answers. Uses cheap /api/ping with fallback to /api/info. */
    private suspend fun serverAlive(): Boolean = withContext(Dispatchers.IO) {
        try {
            val base = serverBase()
            try {
                JSONObject(Http.getText("$base/api/ping", 2000, 2500)).optString("name") == "LocalFlix"
            } catch (e: Exception) {
                JSONObject(Http.getText("$base/api/info", 2500, 3000)).optString("name") == "LocalFlix"
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Buffering for a while: is the Wi-Fi just slow, or is the laptop gone? */
    private val stallCheck = object : Runnable {
        override fun run() {
            val self = this
            val p = player ?: return
            if (p.playbackState != Player.STATE_BUFFERING || reconnecting || dialogOn) return
            lifecycleScope.launch {
                if (isFinishing || isDestroyed || reconnecting) return@launch
                val alive = serverAlive()
                if (player?.playbackState != Player.STATE_BUFFERING || reconnecting) return@launch
                if (!alive) connectionLost()
                else ui.postDelayed(self, STALL_MS)      // slow, but the laptop is there: keep waiting, keep checking
            }
        }
    }

    private fun connectionLost() {
        if (reconnecting || isFinishing || isDestroyed) return
        closeMenu()
        ui.removeCallbacks(stallCheck)
        captureState()              // remember the movie time and whether it was playing
        persistResume()
        releasePlayer()
        closeSync()
        reconnecting = true
        reconnectSince = SystemClock.elapsedRealtime()
        hideDialog()
        hideControls()
        b.bigPlay.visibility = View.GONE
        showWaiting()
        startReconnectLoop(false)
    }

    /**
     * No dialog while the laptop is away: a dialog that has to be closed (and that comes back) ruins a TV screen.
     * Instead one quiet banner + spinner stays up, we retry in the background and the movie continues by itself.
     * Back leaves the player. After GIVE_UP_MS without the laptop we leave quietly (the position is already saved).
     */
    private fun showWaiting() {
        ui.removeCallbacks(hideMsg)
        b.msgText.text = "Reconnecting to LocalFlix..."
        b.msgText.visibility = View.VISIBLE
        b.spinner.visibility = View.VISIBLE
    }

    private fun startReconnectLoop(immediately: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = lifecycleScope.launch {
            var wait = RECONNECT_MS
            if (!immediately) delay(wait)
            while (true) {
                if (serverAlive()) { onReconnected(); return@launch }
                if (SystemClock.elapsedRealtime() - reconnectSince > GIVE_UP_MS) {
                    stopReconnect(); finishWithResult(null); return@launch      // quietly back to the app, no dialog
                }
                wait = (wait * 3 / 2).coerceAtMost(RECONNECT_MAX_MS)            // 3 s, 4.5 s ... up to 10 s
                delay(wait)
            }
        }
    }

    private fun stopReconnect() {
        reconnecting = false
        reconnectJob?.cancel()
    }

    private fun onReconnected() {
        reconnecting = false
        netRetries = 0
        hideDialog()
        b.spinner.visibility = View.VISIBLE        // startPlayback keeps it up until the first frame
        showMsg("Connected again", 2500)
        startPlayback(lastPosMs, transcoding)      // same movie, same time, same mode
    }

    // ── time helpers ──────────────────────────────────────────────────────────

    /** Current position in the MOVIE (not in the stream). */
    private fun logicalPos(): Long {
        if (pendingSeekMs >= 0) return pendingSeekMs
        val p = player ?: return lastPosMs
        return offsetMs + p.currentPosition
    }

    private fun durationMs(): Long {
        if (req.durationSeconds > 0) return (req.durationSeconds * 1000).toLong()
        val d = player?.duration ?: C.TIME_UNSET
        return if (d != C.TIME_UNSET && d > 0) offsetMs + d else 0L
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
    }

    // ── seeking ───────────────────────────────────────────────────────────────

    /**
     * Seeks are collected for 0.5 s and then applied once. That makes holding Left/Right smooth, and in transcode
     * mode it avoids restarting ffmpeg for every key repeat.
     */
    private fun seekBy(deltaMs: Long) {
        val dur = durationMs()
        var t = logicalPos() + deltaMs
        if (t < 0) t = 0
        if (dur > 0 && t > dur - 1000) t = (dur - 1000).coerceAtLeast(0)
        pendingSeekMs = t
        if (!controlsOn) showControls(null) else scheduleHide()
        renderSeek()
        ui.removeCallbacks(commitSeek)
        ui.postDelayed(commitSeek, 450)
    }

    /** Left/Right on the remote. Holding the key gives bigger steps (10 s, then 30 s, then 60 s). */
    private var lastScrubAt = 0L
    private fun seekStep(direction: Int, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        if (repeat == 0) { lastScrubAt = now; seekBy(direction * 10_000L); return }      // one press = 10 s
        // Held: move continuously. The speed follows how long the key has been down, and the movie length
        // (a 3 hour film must not take a minute to cross), instead of jumping in coarse steps.
        val dt = (now - lastScrubAt).coerceIn(0L, 120L)
        lastScrubAt = now
        val dur = durationMs()
        val base = when { repeat < 8 -> 30.0; repeat < 24 -> 60.0; repeat < 48 -> 120.0; else -> 240.0 }
        val rate = if (dur > 0) maxOf(base, dur / 1000.0 / 90.0 * (if (repeat >= 24) 1.0 else 0.0)) else base   // seconds per second
        seekBy((direction * rate * dt).toLong())
    }

    /** Key let go: apply the move now instead of waiting out the pause, so the picture follows the finger. */
    private fun seekReleased() {
        if (pendingSeekMs < 0) return
        ui.removeCallbacks(commitSeek)
        ui.postDelayed(commitSeek, 120)
    }

    /** Cheap redraw for seeking: only the bar, the dot, the bubble and the time. */
    private fun renderSeek() {
        val dur = durationMs()
        val pos = logicalPos()
        val frac = if (dur > 0) (pos.toDouble() / dur).coerceIn(0.0, 1.0).toFloat() else 0f
        b.seekProgress.progress = (frac * 1000).toInt()
        b.timeText.text = if (dur > 0) "${fmt(pos)} / ${fmt(dur)}" else fmt(pos)
        placeSeekMarkers(frac, pos)
    }

    private fun placeSeekMarkers(frac: Float, pos: Long) {
        val w = b.seekProgress.width
        if (w <= 0) return
        val x = w * frac
        b.seekThumb.translationX = x - b.seekThumb.width / 2f
        val bub = b.seekBubble
        bub.text = fmt(pos)
        val bw = if (bub.width > 0) bub.width else dp(70)
        bub.translationX = (x - bw / 2f).coerceIn(0f, (w - bw).toFloat().coerceAtLeast(0f))
    }

    /** The remote is on the seek bar: it thickens, the dot and the time bubble appear. No frame. */
    private fun styleSeek(focused: Boolean) {
        b.seekProgress.animate().scaleY(if (focused) 2.0f else 1f).setDuration(120).start()
        val s = if (focused) 1f else 0f
        b.seekThumb.animate().scaleX(s).scaleY(s).setDuration(120).start()
        b.seekBubble.animate().alpha(s).setDuration(120).start()
        b.timeText.animate().alpha(if (focused) 1f else 0.75f).setDuration(120).start()
    }

    private val commitSeek = Runnable {
        val t = pendingSeekMs
        pendingSeekMs = -1L
        val exo = player ?: return@Runnable
        if (t < 0) return@Runnable
        ended = false
        if (transcoding) startPlayback(t, true) else exo.seekTo(t)
    }

    private fun togglePlay() {
        val exo = player ?: return
        if (exo.playbackState == Player.STATE_ENDED) { exo.seekTo(0); exo.play(); return }
        if (exo.playWhenReady) exo.pause() else exo.play()
    }

    // ── subtitles ─────────────────────────────────────────────────────────────

    private fun selectSubtitle(index: Int) {
        subChoice = index
        userTurnedSubsOff = index < 0
        val ed = prefs.edit().putBoolean(KEY_SUBS_ON, index >= 0)
        if (index >= 0 && index in subs.indices) ed.putString(KEY_SUB_LABEL, subs[index].label)
        ed.apply()
        appliedSub = Int.MIN_VALUE
        if (!transcoding) applySubtitle()
        loadCuesIfNeeded()
        if (index < 0 || !ownCues()) b.subText.visibility = View.GONE
        if (index < 0 || ownCues()) b.exoSubtitles.setCues(emptyList())
        updateCcButton()
        refreshAudioButtonVisibility()
        drawCue()
    }

    private fun updateCcButton() {
        b.bSubs.text = if (subChoice >= 0) "CC ✓" else "CC"
    }

    /**
     * Resolves [choice] to an in-container ExoPlayer text/bitmap track when playing directly with 0.0 s offset.
     * Lets MKV embedded SRT, ASS, PGS, and VobSub tracks appear instantaneously without waiting for server ffmpeg extraction.
     */
    private fun nativeExoMatchFor(choice: Int): Pair<Tracks.Group, Int>? {
        if (transcoding || choice !in subs.indices) return null
        val s = subs[choice]
        val nativeList = exoTextEntries()
        if (nativeList.isEmpty()) return null

        if (s.url.startsWith("exo://text/")) {
            val idx = s.url.removePrefix("exo://text/").toIntOrNull() ?: return null
            return nativeList.getOrNull(idx)
        }
        if ("/api/embedded-subtitle/" in s.url && subOffsetMs == 0L) {
            val embeddedSubs = subs.filter { "/api/embedded-subtitle/" in it.url }
            val ord = embeddedSubs.indexOf(s)
            val textNative = nativeList.filter { (g, i) ->
                val mime = g.getTrackFormat(i).sampleMimeType.orEmpty()
                mime != MimeTypes.APPLICATION_PGS &&
                    mime != MimeTypes.APPLICATION_VOBSUB &&
                    mime != MimeTypes.APPLICATION_DVBSUBS
            }
            if (ord in textNative.indices) return textNative[ord]
            if (s.lang.isNotBlank()) {
                textNative.firstOrNull { (g, i) ->
                    g.getTrackFormat(i).language.equals(s.lang, ignoreCase = true)
                }?.let { return it }
            }
        }
        return null
    }

    /** Direct mode: turn the chosen in-container MKV/MP4 subtitle track on/off in ExoPlayer. */
    private fun applySubtitle() {
        val exo = player ?: return
        val match = nativeExoMatchFor(subChoice)
        val params = exo.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (match == null) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            b.exoSubtitles.setCues(emptyList())
        } else {
            val (group, trackIndex) = match
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        }
        exo.trackSelectionParameters = params.build()
        appliedSub = subChoice
    }

    /** Loads JSON cues from the server for sidecar .srt files, transcoded streams, or delayed embedded tracks. */
    private fun loadCuesIfNeeded(force: Boolean = false) {
        if (subChoice < 0 || subChoice >= subs.size) { cueJob?.cancel(); cues = emptyList(); cuesFor = -1; return }
        if ((!force && !ownCues()) || cuesFor == subChoice) return
        val chosen = subs[subChoice]
        if (chosen.url.startsWith("exo://")) return
        cueJob?.cancel()
        val memFallback = localFallbackCues[chosen.url]
        if (chosen.url.startsWith("local://") && memFallback != null) {
            cues = memFallback
            cuesFor = subChoice
            drawCue()
            return
        }
        cues = emptyList()
        cuesFor = subChoice
        val url = chosen.url.removeSuffix(".vtt")
        if ("/api/embedded-subtitle/" in url) {
            showMsg("Extracting embedded subtitles...", 3000)
        }
        cueJob = lifecycleScope.launch {
            try {
                cues = withContext(Dispatchers.IO) { parseCues(Http.getText(url, 4000, 130_000)) }
                drawCue()
            } catch (e: Exception) {
                if (memFallback != null && memFallback.isNotEmpty()) {
                    cues = memFallback
                    drawCue()
                } else {
                    cuesFor = -2
                    showMsg("Could not load that subtitle.")
                }
            }
        }
    }

    /**
     * True when we draw subtitle lines via our JSON cue overlay (b.subText):
     * sidecar .srt files, OpenSubtitles downloads, transcoded streams, or delayed embedded tracks.
     */
    private fun ownCues(): Boolean = subChoice in subs.indices && nativeExoMatchFor(subChoice) == null

    /** Subtitle sync. Positive = subtitles later (delay), negative = earlier. Saved per movie. */
    private fun applyOffset(ms: Long) {
        val was = ownCues()
        subOffsetMs = ms.coerceIn(-60_000L, 60_000L)
        // Only when we switch between ExoPlayer's subtitles and ours does anything heavy happen.
        if (was != ownCues()) {
            loadCuesIfNeeded()
            if (!transcoding) { appliedSub = Int.MIN_VALUE; applySubtitle() }
        }
        onOffsetUi?.invoke()
        drawCue()
    }

    private fun commitOffset() { prefs.edit().putLong(KEY_SUB_OFFSET + req.id, subOffsetMs).apply() }

    private fun offsetText(ms: Long): String =
        if (ms == 0L) "0.0s" else String.format(Locale.US, "%+.1fs", ms / 1000.0)

    /** Draw the line(s) active at the current movie time (shifted by the sync offset). */
    private fun drawCue() {
        if (!ownCues() || subChoice < 0 || cues.isEmpty()) {
            if (b.subText.visibility != View.GONE) b.subText.visibility = View.GONE
            return
        }
        val t = (logicalPos() - subOffsetMs) / 1000.0
        // cues are sorted by start; look at the last few that started before now
        var lo = 0; var hi = cues.size - 1; var idx = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (cues[mid].start <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1 }
        val sb = StringBuilder()
        var i = idx
        while (i >= 0 && i > idx - 3) {
            if (cues[i].end > t) sb.insert(0, if (sb.isEmpty()) cues[i].text else cues[i].text + "\n")
            i--
        }
        val txt = sb.toString()
        if (txt.isEmpty()) { b.subText.visibility = View.GONE; return }
        if (b.subText.text.toString() != txt) b.subText.text = txt
        b.subText.visibility = View.VISIBLE
    }

    // ── menus (subtitles / audio) ─────────────────────────────────────────────

    /** [keep] = the pick opens another screen inside the same panel, so the panel must not be closed first. */
    private class MenuEntry(val label: String, val checked: Boolean, val keep: Boolean = false, val header: Boolean = false,
                            val sub: String = "", val tail: Boolean = false, val onPick: () -> Unit)

    private fun openSubtitleMenu() {
        val items = ArrayList<MenuEntry>()
        items.add(MenuEntry("Off", subChoice < 0) { selectSubtitle(-1) })
        subs.forEachIndexed { i, s -> items.add(MenuEntry(s.label, subChoice == i) { selectSubtitle(i) }) }
        // Always listed, with the reason when it can't be used yet.
        val file = subs.getOrNull(subChoice)?.url?.takeIf { "/api/subtitle/" in it }
        val why = when { subChoice < 0 -> "Choose a subtitle first"; file == null -> "For subtitle files on the server"; else -> "" }
        items.add(MenuEntry("Timing", false, header = true) {})
        val off = if (subChoice < 0) "Choose a subtitle first" else offsetText(subOffsetMs)
        items.add(MenuEntry("Adjust timing", false, keep = true, tail = subChoice >= 0, sub = off) { if (subChoice >= 0) openSync() else showMsg(off) })
        items.add(MenuEntry("Auto-sync to the speech", false, keep = why.isNotEmpty(),
            sub = why.ifEmpty { if (syncing) "Listening to the movie..." else "Also works when scenes were cut" }) { file?.let { autoSync(it) } ?: showMsg(why) })
        items.add(MenuEntry("Add subtitles", false, header = true) {})
        items.add(MenuEntry("Search online (OpenSubtitles)", false, tail = true) { openOnlineSubtitleSearch() })
        items.add(MenuEntry("Server subtitle folder", false, keep = true, tail = true) { openSubtitleBrowser() })
        items.add(MenuEntry("Customize", false, header = true) {})
        items.add(MenuEntry("Appearance", false, keep = true, tail = true,
            sub = "Size $subSizePct%  ·  Position $subPosPct%") { openAppearanceMenu() })
        openMenu("Subtitles", items, b.bSubs)
    }

    private var syncing = false

    /** The server listens to the whole movie and saves a fitted copy of the subtitle. Playback goes on meanwhile. */
    private fun autoSync(url: String) {
        if (syncing) return
        syncing = true
        showMsg("Listening to the movie. This takes a minute or two.")
        val sid = url.substringAfterLast('/').removeSuffix(".vtt")
        val target = serverBase() + "/api/subtitle-sync/" + req.id + "/" + sid
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { JSONObject(Http.postText(target, readMs = 20 * 60_000)) } }
            syncing = false
            val saved = result.getOrNull()
            val tracks = saved?.optJSONArray("tracks")
            val track = tracks?.let { all -> (0 until all.length()).map { all.getJSONObject(it) }.firstOrNull { it.optString("name") == saved.optString("saved") } }
            if (track == null) {
                showMsg(result.exceptionOrNull()?.message ?: "Could not sync this subtitle.")
                return@launch
            }
            val fitted = SubTrack(track.optString("label"), track.optString("lang"), serverBase() + "/api/subtitle/" + track.getString("id") + ".vtt")
            var i = subs.indexOfFirst { it.url == fitted.url }
            if (i < 0) { subs.add(fitted); i = subs.lastIndex }
            applyOffset(0L)
            commitOffset()
            cuesFor = -2
            selectSubtitle(i)
            showMsg("Subtitle synced")
        }
    }

    private fun openOnlineSubtitleSearch() {
        val wasPlaying = player?.playWhenReady == true
        player?.pause()
        OnlineSubtitleOverlay.show(
            activity = this,
            scope = lifecycleScope,
            repository = onlineSubRepo,
            serverBaseUrl = serverBase(),
            movieId = req.id,
            initialQuery = req.title,
            movieYear = req.year.takeIf { it > 0 },
            onSubtitleInstalled = { res ->
                val track = res.track ?: SubTrack(
                    label = res.displayLabel,
                    lang = "",
                    url = "local://online_${System.currentTimeMillis()}",
                )
                if (res.fallbackCues.isNotEmpty()) {
                    localFallbackCues[track.url] = res.fallbackCues
                }
                var idx = subs.indexOfFirst { it.url == track.url }
                if (idx < 0) {
                    subs.add(track)
                    idx = subs.lastIndex
                }
                cuesFor = -2
                selectSubtitle(idx)
                showMsg("CC: ${track.label}")
            },
            onDismissed = {
                if (wasPlaying && !isFinishing && !isDestroyed) {
                    player?.play()
                }
                if (controlsOn) b.bSubs.requestFocus()
            },
        )
    }

    // ── press-and-hold buttons (+ / -) ─────────────────────────────────────────

    /** What a + / - button does: [step] once per tick, [end] when the key is released (save). */
    private class Hold(val step: (Int) -> Unit, val end: () -> Unit, val interval: Long)
    private class HoldKey(val dir: Int, val hold: Hold)

    private val holdables = HashMap<View, HoldKey>()   // focusable + / - buttons of the open panel
    private var holdDir = 0
    // ── subtitle timing: + / value / - over the running movie ─────────────────

    private var syncOn = false

    private fun openSync() {
        closeMenu()
        hideControls()
        loadCuesIfNeeded(true)          // fetch the lines now so the first step shows up at once
        syncOn = true
        onOffsetUi = ::showOffset
        showOffset()
        b.syncPlus.setOnClickListener { delayHold.step(1); delayHold.end() }      // touch / mouse
        b.syncMinus.setOnClickListener { delayHold.step(-1); delayHold.end() }
        b.syncPanel.alpha = 0f
        b.syncPanel.translationX = dp(24).toFloat()
        b.syncPanel.visibility = View.VISIBLE
        b.syncPanel.animate().alpha(1f).translationX(0f).setDuration(160).start()
    }

    private fun showOffset() {
        b.syncValue.text = offsetText(subOffsetMs)
        b.syncState.text = when {
            subOffsetMs >= 60_000L -> "Latest possible"
            subOffsetMs <= -60_000L -> "Earliest possible"
            subOffsetMs > 0 -> "Subtitles later"
            subOffsetMs < 0 -> "Subtitles sooner"
            else -> "No change"
        }
    }

    private fun closeSync() {
        if (!syncOn) return
        stopHold()
        commitOffset()
        syncOn = false
        onOffsetUi = null
        b.syncPlus.isPressed = false
        b.syncMinus.isPressed = false
        b.syncPanel.animate().cancel()
        b.syncPanel.visibility = View.GONE
    }

    /** Up / Down change the delay (hold to keep going), Left / Right still seek, OK closes. */
    private fun syncKey(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val dir = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1
                (if (dir > 0) b.syncPlus else b.syncMinus).isPressed = down
                if (down) { if (e.repeatCount == 0) startHold(delayHold, dir) } else if (holdDir == dir) stopHold()
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                if (down) seekBy(if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -10_000L else 10_000L)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                // Closes on release, so the release doesn't reach the player as a pause.
                if (!down) closeSync()
            else -> return false
        }
        return true
    }

    private var holdCur: Hold? = null
    private var onOffsetUi: (() -> Unit)? = null        // the open panel shows the delay: refresh it
    private var onStyleUi: (() -> Unit)? = null         // the open panel shows size / position / colour: refresh it

    private val delayHold = Hold({ d -> applyOffset(subOffsetMs + d * 100L) }, { commitOffset() }, 70)
    private val sizeHold = Hold({ d -> subSizePct = (subSizePct + d * 10).coerceIn(50, 250); applySubtitleLook(); onStyleUi?.invoke() }, { saveLook() }, 130)
    private val posHold = Hold({ d -> subPosPct = (subPosPct + d * 2).coerceIn(2, 40); applySubtitleLook(); onStyleUi?.invoke() }, { saveLook() }, 130)

    /**
     * Pressing OK once moves one step; HOLDING OK keeps stepping until the key is released (the stepping is driven
     * by our own timer, not by the remote's key-repeat, which differs from TV to TV). The value is saved on release.
     */
    private val holdTick = object : Runnable {
        override fun run() {
            val h = holdCur ?: return
            h.step(holdDir)
            ui.postDelayed(this, h.interval)
        }
    }

    private fun startHold(h: Hold, dir: Int) {
        stopHold()
        holdCur = h
        holdDir = dir
        h.step(dir)                                   // first press = exactly one step
        ui.postDelayed(holdTick, 400)                 // then, if still held, keep going
    }

    private fun stopHold() {
        val h = holdCur ?: return
        holdCur = null
        holdDir = 0
        ui.removeCallbacks(holdTick)
        h.end()
    }

    // ── subtitle appearance: size / position / delay / colour / background ──────

    private val subColors = listOf(0xFFFFFFFF.toInt() to "White", 0xFFFFE14D.toInt() to "Yellow", 0xFF66E0FF.toInt() to "Cyan", 0xFF7DFF9B.toInt() to "Green")
    private val subBgs = listOf("outline" to "Outline only", "box" to "Dark box", "none" to "None")

    private fun saveLook() {
        prefs.edit().putInt(KEY_SUB_SIZE, subSizePct).putInt(KEY_SUB_POS, subPosPct)
            .putInt(KEY_SUB_COLOR, subColor).putString(KEY_SUB_BG, subBg).apply()
    }

    private fun stepBtn(text: String, dir: Int, hold: Hold): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        useFocusInk()
        setBackgroundResource(R.drawable.bg_step)
        stateListAnimator = null
        minWidth = 0; minHeight = 0; minimumWidth = dp(56); minimumHeight = dp(48)
        setPadding(0, 0, 0, 0)
        setOnClickListener { hold.step(dir); hold.end() }          // touch / mouse; the remote is handled in dispatchKeyEvent
        holdables[this] = HoldKey(dir, hold)
    }

    /** "Label      [-]  value  [+]". Returns the [-] button. The value text is refreshed through [refresh]. */
    private fun addStepper(label: String, hold: Hold, value: () -> String, refresh: MutableList<() -> Unit>): Button {
        val valueView = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(Color.WHITE)
            minWidth = dp(84)
            text = value()
        }
        val minus = stepBtn("-", -1, hold)
        val plus = stepBtn("+", 1, hold)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(3), dp(2), dp(3)) }
        row.addView(TextView(this).apply { text = label; setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); setTextColor(Color.WHITE) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(minus, LinearLayout.LayoutParams(dp(56), dp(48)))
        row.addView(valueView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(plus, LinearLayout.LayoutParams(dp(56), dp(48)))
        b.menuList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        refresh.add { valueView.text = value() }
        return minus
    }

    /** A colour dot. The remote's position is a white ring with a gap around it; the chosen colour has a dark centre. */
    private fun swatchBackground(color: Int): android.graphics.drawable.Drawable {
        fun oval(fill: Int, ring: Int? = null) = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(fill)
            if (ring != null) setStroke(dp(3), ring)
        }
        fun swatch(focused: Boolean, chosen: Boolean): android.graphics.drawable.Drawable {
            val dot = oval(color)
            val frame = oval(Color.TRANSPARENT, if (focused) Color.WHITE else null)
            val layers = if (chosen) arrayOf(frame, dot, oval(ContextCompat.getColor(this, R.color.bg))) else arrayOf(frame, dot)
            return android.graphics.drawable.LayerDrawable(layers).apply {
                setLayerInset(1, dp(6), dp(6), dp(6), dp(6))
                if (chosen) setLayerInset(2, dp(15), dp(15), dp(15), dp(15))
            }
        }
        val focus = android.R.attr.state_focused
        val chosen = android.R.attr.state_selected
        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(focus, chosen), swatch(focused = true, chosen = true))
            addState(intArrayOf(focus), swatch(focused = true, chosen = false))
            addState(intArrayOf(chosen), swatch(focused = false, chosen = true))
            addState(intArrayOf(), swatch(focused = false, chosen = false))
        }
    }

    /** Same screen as the web player's "Appearance and timing". Everything updates in place so the focus never jumps. */
    private fun openAppearanceMenu() {
        beginMenu("Appearance", b.bSubs)
        menuBackTo = { openSubtitleMenu() }
        val refresh = ArrayList<() -> Unit>()
        val all = { refresh.forEach { it() } }
        onStyleUi = all

        val first = addStepper("Size", sizeHold, { "$subSizePct%" }, refresh)
        addStepper("Position", posHold, { "$subPosPct%" }, refresh)

        // Colour
        val swRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(6), dp(8), dp(6)) }
        swRow.addView(TextView(this).apply { text = "Color"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); setTextColor(Color.WHITE) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val swatches = ArrayList<Pair<Int, View>>()
        for ((c, name) in subColors) {
            val v = View(this).apply {
                contentDescription = name
                isFocusable = true
                isClickable = true
                background = swatchBackground(c)
                isSelected = subColor == c
                setOnClickListener { subColor = c; saveLook(); applySubtitleLook(); all() }
            }
            swatches.add(c to v)
            swRow.addView(v, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(10) })
        }
        refresh.add { swatches.forEach { (c, v) -> v.isSelected = subColor == c } }
        b.menuList.addView(swRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

        // Background
        b.menuList.addView(TextView(this).apply {
            text = "BACKGROUND"; textSize = 13f; letterSpacing = 0.08f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.muted))
            setPadding(dp(10), dp(12), dp(8), dp(6))
        })
        for ((key, label) in subBgs) {
            val btn = menuButton(label, subBg == key, withCheck = true).apply {
                setOnClickListener { subBg = key; saveLook(); applySubtitleLook(); all() }
            }
            refresh.add { applyCheck(btn, subBg == key) }
            b.menuList.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        }
        val reset = menuButton("Reset to defaults", false, withCheck = true).apply {
            setOnClickListener {
                subSizePct = 100; subPosPct = 8; subColor = Color.WHITE; subBg = "outline"
                saveLook(); applySubtitleLook(); all()
            }
        }
        b.menuList.addView(reset, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (subChoice < 0) showMsg("Turn a subtitle on to see the change.")
        showMenu(first)
    }

    // ── subtitle file browser (files in the server's subtitle folder) ─────────

    private var browseJob: Job? = null
    private var browseSearchRun: Runnable? = null

    private fun serverBase(): String = try {
        val u = java.net.URI(req.streamUrl)
        "${u.scheme}://${u.authority}"
    } catch (e: Exception) {
        ""
    }

    private fun menuNote(text: String) = TextView(this).apply {
        this.text = text; setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.muted)); textSize = 17f; setPadding(dp(8), dp(10), dp(8), dp(10))
    }

    /** Same panel as the subtitle list: a search box plus the subtitle files the server knows about. */
    private fun openSubtitleBrowser() {
        beginMenu("Subtitle files", b.bSubs)
        menuBackTo = { openSubtitleMenu() }
        val search = EditText(this).apply {
            hint = "Search subtitle files..."
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.white))
            setHintTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.muted))
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(14), 0, dp(14), 0)
            minimumHeight = dp(50)
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        b.menuList.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { bottomMargin = dp(8) })
        b.menuList.addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        fun load(q: String) {
            browseJob?.cancel()
            results.removeAllViews()
            results.addView(menuNote("Loading..."))
            browseJob = lifecycleScope.launch {
                try {
                    val txt = withContext(Dispatchers.IO) {
                        Http.getText(serverBase() + "/api/subtitle-library?q=" + URLEncoder.encode(q, "UTF-8"), 4000, 15_000)
                    }
                    val arr = JSONArray(txt)
                    results.removeAllViews()
                    if (arr.length() == 0) {
                        results.addView(menuNote(if (q.isEmpty()) "No subtitle files found. Set the subtitle folder in the LocalFlix settings."
                                                 else "No files match that search."))
                    }
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val name = o.optString("name"); val lang = o.optString("lang"); val ext = o.optString("ext")
                        val detail = listOf(lang, ext.uppercase()).filter { it.isNotEmpty() }.joinToString(" · ")
                        val btn = menuButton(name + if (detail.isNotEmpty()) "   ($detail)" else "", false).apply {
                            setOnClickListener {
                                pickLibrarySubtitle(SubTrack(name.replace(Regex("\\.[^.]+$"), ""), lang, serverBase() + "/api/subtitle/" + o.getString("id") + ".vtt"))
                            }
                        }
                        results.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    results.removeAllViews()
                    results.addView(menuNote("Could not read the subtitle folder from the server."))
                }
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) {
                browseSearchRun?.let { ui.removeCallbacks(it) }
                val r = Runnable { load(s?.toString()?.trim() ?: "") }
                browseSearchRun = r
                ui.postDelayed(r, 350)
            }
        })
        search.setOnEditorActionListener { v, _, _ ->
            hideIme(v)
            (results.getChildAt(0) as? Button)?.requestFocus()
            true
        }
        load("")
        showMenu(search)
        // Bring up the on-screen keyboard on TVs where focusing an EditText does not automatically show it
        search.postDelayed({
            if (search.hasFocus() || search.requestFocus()) {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
                search.postDelayed({ imm.showSoftInput(search, 0) }, 350)
            }
        }, 80)
    }

    private fun pickLibrarySubtitle(t: SubTrack) {
        var i = subs.indexOfFirst { it.url == t.url }
        if (i < 0) { subs.add(t); i = subs.lastIndex }
        closeMenu()
        selectSubtitle(i)
        showMsg("Subtitles: " + t.label)
    }

    private fun hideIme(v: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun openAudioMenu() {
        val items = ArrayList<MenuEntry>()
        val exo = player
        val exoTracks = exoAudioEntries()
        val useProbedList = transcoding || (req.audio.size > exoTracks.size && req.ffmpeg)

        if (useProbedList && req.audio.isNotEmpty()) {
            req.audio.forEach { a ->
                val detail = listOf(a.codec.uppercase(), channelsText(a.channels)).filter { it.isNotEmpty() }.joinToString("  ·  ")
                val isCurrent = if (transcoding) {
                    a.n == audioIdx
                } else {
                    val selectedIdx = exoTracks.indexOfFirst { (g, i) -> g.isTrackSelected(i) }.coerceAtLeast(0)
                    a.n == selectedIdx
                }
                items.add(MenuEntry(a.label + if (detail.isNotEmpty()) "   ($detail)" else "", isCurrent) {
                    if (!isCurrent) {
                        audioIdx = a.n
                        if (!transcoding) copyVideoTranscode = true
                        startPlayback(logicalPos(), true)
                        showMsg("Audio: ${a.label}")
                    }
                })
            }
        } else if (exo != null) {
            exoTracks.forEachIndexed { idx, (g, trackIndex) ->
                val f = g.getTrackFormat(trackIndex)
                val probed = req.audio.getOrNull(idx)
                val name = f.label
                    ?: f.language?.let { Locale(it).getDisplayLanguage(Locale.ENGLISH).takeIf { s -> s.isNotBlank() } }
                    ?: probed?.label
                    ?: "Track ${idx + 1}"
                val codecStr = (f.sampleMimeType ?: "").substringAfter('/').uppercase().ifEmpty { probed?.codec?.uppercase().orEmpty() }
                val chCount = if (f.channelCount > 0) f.channelCount else (probed?.channels ?: 0)
                val detail = listOf(codecStr, channelsText(chCount)).filter { it.isNotEmpty() }.joinToString("  ·  ")
                val selected = g.isTrackSelected(trackIndex)
                items.add(MenuEntry(name + if (detail.isNotEmpty()) "   ($detail)" else "", selected) {
                    if (g.isTrackSupported(trackIndex)) {
                        audioIdx = idx
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, trackIndex))
                            .build()
                        showMsg("Audio: $name")
                    } else if (req.ffmpeg) {
                        audioIdx = idx
                        copyVideoTranscode = true
                        startPlayback(logicalPos(), true)
                        showMsg("Audio: $name")
                    } else {
                        showMsg("Track format unsupported on this TV")
                    }
                })
            }
        }
        openMenu("Audio", items, b.bAudio)
    }

    /** The web player's "Playback": speed and picture. The panel stays open so the change can be seen. */
    private fun openSettingsMenu(focus: String? = null) {
        val items = ArrayList<MenuEntry>()
        items.add(MenuEntry("Speed", false, header = true) {})
        for (x in floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) {
            val name = if (x == 1f) "Normal" else if (x % 1f == 0f) "${x.toInt()}x" else "${x}x"
            items.add(MenuEntry(name, speed == x, keep = true) {
                speed = x
                prefs.edit().putFloat(KEY_SPEED, x).apply()
                player?.setPlaybackSpeed(x)
                openSettingsMenu(name)
            })
        }
        items.add(MenuEntry("Picture", false, header = true) {})
        items.add(MenuEntry("Original Fit", fitMode == "contain", keep = true) { setFit("contain"); openSettingsMenu("Original Fit") })
        items.add(MenuEntry("Zoom (crop black bars)", fitMode == "cover", keep = true) { setFit("cover"); openSettingsMenu("Zoom (crop black bars)") })
        items.add(MenuEntry("Cinema 116%", fitMode == "zoom116", keep = true) { setFit("zoom116"); openSettingsMenu("Cinema 116%") })
        items.add(MenuEntry("Stretch full screen", fitMode == "fill", keep = true) { setFit("fill"); openSettingsMenu("Stretch full screen") })
        items.add(MenuEntry("Classic 4:3", fitMode == "ratio43", keep = true) { setFit("ratio43"); openSettingsMenu("Classic 4:3") })
        openMenu("Playback", items, b.bSet, focus ?: items.firstOrNull { !it.header && it.checked }?.label)
    }

    private fun setFit(mode: String, announce: Boolean = true) {
        fitMode = mode
        prefs.edit().putString(KEY_FIT, mode).apply()
        updateAspectButtonLabel()
        applyVideoGeometry()
        if (announce) {
            val desc = when (mode) {
                "cover" -> "Picture: Zoom (Crop Bars)"
                "zoom116" -> "Picture: Cinema 116%"
                "fill" -> "Picture: Stretch"
                "ratio43" -> "Picture: 4:3"
                else -> "Picture: Original Fit"
            }
            showMsg(desc, 1800)
        }
    }

    /**
     * Sizes PlayerView's physical SurfaceView bounds so every aspect mode visibly works on all hardware decoders,
     * including 1920x1080 (16:9) video files that have baked-in 21:9 letterbox black bars.
     */
    private fun applyVideoGeometry() {
        val sw = b.root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val sh = b.root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        if (sw <= 0 || sh <= 0) return

        val screenAr = sw.toFloat() / sh.toFloat()
        val vs = player?.videoSize
        val vw = vs?.width ?: 0
        val vh = vs?.height ?: 0
        val par = (vs?.pixelWidthHeightRatio ?: 1f).takeIf { it > 0f && !it.isNaN() } ?: 1f
        val videoAr = if (vw > 0 && vh > 0) (vw * par) / vh.toFloat() else screenAr
        val isSixteenNineFrame = abs(videoAr - screenAr) <= 0.06f

        val (fitW, fitH) = if (videoAr > screenAr) {
            sw to (sw / videoAr).roundToInt().coerceAtLeast(1)
        } else {
            (sh * videoAr).roundToInt().coerceAtLeast(1) to sh
        }

        val (targetW, targetH) = when (fitMode) {
            "cover" -> {
                if (isSixteenNineFrame) {
                    // 16:9 encoded frame (often has baked-in 2.39:1 black bars): uniform 1.33x cinema crop
                    (sw * 1.33f).roundToInt() to (sh * 1.33f).roundToInt()
                } else if (videoAr > screenAr) {
                    (sh * videoAr).roundToInt() to sh
                } else {
                    sw to (sw / videoAr).roundToInt()
                }
            }
            "zoom116" -> {
                (fitW * 1.16f).roundToInt() to (fitH * 1.16f).roundToInt()
            }
            "fill" -> {
                if (isSixteenNineFrame) {
                    // Vertical 1.33x stretch removes baked-in top/bottom black bars without cropping sides
                    sw to (sh * 1.33f).roundToInt()
                } else {
                    sw to sh
                }
            }
            "ratio43" -> {
                (sh * 4f / 3f).roundToInt() to sh
            }
            else -> fitW to fitH
        }

        b.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
        val lp = (b.playerView.layoutParams as? android.widget.FrameLayout.LayoutParams)
            ?: android.widget.FrameLayout.LayoutParams(targetW, targetH, Gravity.CENTER)
        if (lp.width != targetW || lp.height != targetH || lp.gravity != Gravity.CENTER) {
            lp.width = targetW
            lp.height = targetH
            lp.gravity = Gravity.CENTER
            b.playerView.layoutParams = lp
        }
    }

    private fun updateAspectButtonLabel() {
        b.bAspect.text = when (fitMode) {
            "cover" -> "Zoom"
            "zoom116" -> "Cinema"
            "fill" -> "Stretch"
            "ratio43" -> "4:3"
            else -> "Fit"
        }
    }

    private fun cycleAspect() {
        val next = when (fitMode) {
            "contain" -> "cover"
            "cover" -> "zoom116"
            "zoom116" -> "fill"
            "fill" -> "ratio43"
            else -> "contain"
        }
        setFit(next, announce = true)
    }

    private fun channelsText(ch: Int) = when { ch <= 0 -> ""; ch == 1 -> "Mono"; ch == 2 -> "Stereo"; ch == 6 -> "5.1"; ch == 8 -> "7.1"; else -> "$ch ch" }

    private var menuBackTo: (() -> Unit)? = null     // Back inside a sub screen (appearance, sync, file browser) returns here

    /** [withCheck] = row of a choice list: a red tick column on the left (blank when not chosen) so labels line up. */
    private fun menuButton(text: CharSequence, checked: Boolean, withCheck: Boolean = false): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        useFocusInk(tintIcon = false)
        setBackgroundResource(R.drawable.bg_menu_item)
        stateListAnimator = null
        minimumHeight = dp(50)
        setPadding(dp(14), dp(4), dp(14), dp(4))
        if (withCheck) applyCheck(this, checked)
    }

    private fun applyCheck(btn: Button, on: Boolean) {
        btn.setCompoundDrawablesRelativeWithIntrinsicBounds(if (on) R.drawable.ic_check_red else R.drawable.ic_check_blank, 0, 0, 0)
        btn.compoundDrawablePadding = dp(16)
    }

    /** Clears the panel for new content. Used by every screen inside it. */
    private fun beginMenu(title: String, opener: View) {
        stopHold()
        holdables.clear()
        onStyleUi = null; onOffsetUi = null
        browseJob?.cancel()
        menuBackTo = null
        menuOpener = opener
        b.menuTitle.text = title
        b.menuList.removeAllViews()
    }

    private fun showMenu(focus: View?) {
        menuOn = true
        ui.removeCallbacks(hideRunnable)
        b.menuPanel.visibility = View.VISIBLE
        updateBigPlay()
        focus?.requestFocus()
    }

    private fun openMenu(title: String, items: List<MenuEntry>, opener: View, focusLabel: String? = null) {
        beginMenu(title, opener)
        var firstBtn: View? = null; var checkedBtn: View? = null; var labelBtn: View? = null
        if (items.isEmpty()) b.menuList.addView(menuNote("Nothing to choose from."))
        for (e in items) {
            if (e.header) {      // a section title: not focusable
                b.menuList.addView(TextView(this).apply {
                    text = e.label.uppercase(Locale.getDefault()); textSize = 13f; letterSpacing = 0.08f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.muted))
                    setPadding(dp(10), dp(12), dp(8), dp(6))
                })
                continue
            }
            val label: CharSequence = if (e.sub.isNotEmpty()) SpannableStringBuilder(e.label).apply {
                append("\n")
                val st = length
                append(e.sub)
                setSpan(RelativeSizeSpan(0.8f), st, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(ContextCompat.getColor(this@PlayerActivity, R.color.muted)), st, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else e.label
            val btn = menuButton(label, e.checked, withCheck = true).apply {
                setOnClickListener { if (!e.keep) closeMenu(); e.onPick() }
            }
            if (e.tail) {
                btn.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_check_blank, 0, R.drawable.ic_chev_right, 0)
                btn.useFocusInk()     // the arrow too; these rows have no red tick to keep
            }
            b.menuList.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
            if (firstBtn == null) firstBtn = btn
            if (e.checked) checkedBtn = btn
            if (focusLabel != null && e.label == focusLabel) labelBtn = btn
        }
        showMenu(labelBtn ?: checkedBtn ?: firstBtn)    // the asked-for row, else the current choice, else the first row
    }

    private fun closeMenu() {
        stopHold()
        holdables.clear()
        onStyleUi = null; onOffsetUi = null
        browseJob?.cancel()
        menuBackTo = null
        browseSearchRun?.let { ui.removeCallbacks(it) }
        hideIme(b.menuPanel)
        menuOn = false
        b.menuPanel.visibility = View.GONE
        menuOpener?.requestFocus()
        updateBigPlay()
        scheduleHide()
    }

    // ── dialog (next episode / errors) ────────────────────────────────────────

    private fun showDialog(title: String, text: String, aLabel: String, aAction: () -> Unit,
                           bLabel: String?, bAction: (() -> Unit)?, onCancel: () -> Unit) {
        closeSync()
        hideControls()
        menuOn = false; b.menuPanel.visibility = View.GONE
        dialogOn = true
        b.bigPlay.visibility = View.GONE
        dialogCancel = onCancel
        b.dialogTitle.text = title
        b.dialogText.text = text
        b.dialogBtnA.text = aLabel
        b.dialogBtnA.setOnClickListener { hideDialog(); aAction() }
        if (bLabel != null && bAction != null) {
            b.dialogBtnB.visibility = View.VISIBLE
            b.dialogBtnB.text = bLabel
            b.dialogBtnB.setOnClickListener { hideDialog(); bAction() }
        } else b.dialogBtnB.visibility = View.GONE
        b.dialogPanel.visibility = View.VISIBLE
        b.dialogBtnA.requestFocus()
    }

    private fun hideDialog() {
        dialogOn = false
        dialogCancel = null
        b.dialogPanel.visibility = View.GONE
    }

    // ── controls ──────────────────────────────────────────────────────────────

    private val hideRunnable = Runnable { if (player?.playWhenReady == true && !menuOn && !dialogOn && pendingSeekMs < 0) hideControls() }

    /** Shows the controls and (optionally) puts the focus ring on [focus]. */
    private fun showControls(focus: View?) {
        if (syncOn) return          // adjusting the timing: keep the picture clear
        controlsOn = true
        b.controls.visibility = View.VISIBLE
        applySubtitleLook()
        if (focus != null) focus.requestFocus()
        scheduleHide()
        updateUi()
    }

    private fun hideControls() {
        controlsOn = false
        ui.removeCallbacks(hideRunnable)
        b.controls.visibility = View.GONE        // a hidden view loses focus automatically
        applySubtitleLook()
    }

    private fun scheduleHide() {
        ui.removeCallbacks(hideRunnable)
        ui.postDelayed(hideRunnable, 4000)
    }

    private fun showMsg(text: String, ms: Long = 3500) {
        b.msgText.text = text
        b.msgText.visibility = View.VISIBLE
        ui.removeCallbacks(hideMsg)
        ui.postDelayed(hideMsg, ms)
    }
    private val hideMsg = Runnable { b.msgText.visibility = View.GONE }

    private fun updatePlayButton() {
        val playing = player?.playWhenReady == true && player?.playbackState != Player.STATE_ENDED
        b.bPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        b.bPlay.contentDescription = if (playing) "Pause" else "Play"
        updateBigPlay()
    }

    /** The big centre play button of the web player: only while paused and nothing else is on top. */
    private fun updateBigPlay() {
        val exo = player
        val paused = exo != null && !exo.playWhenReady && exo.playbackState == Player.STATE_READY
        b.bigPlay.visibility = if (paused && !menuOn && !dialogOn) View.VISIBLE else View.GONE
    }

    // ── subtitle look / position ──────────────────────────────────────────────

    /** Size, position, colour and background chosen in "Appearance"; subtitles sit full-screen in front of controls and never clip to video bounds. */
    private fun applySubtitleLook() {
        val f = subSizePct / 100f
        val bgColor = if (subBg == "box") 0xB3000000.toInt() else Color.TRANSPARENT
        val edge = if (subBg == "outline") CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val baseFraction = (subPosPct / 100f).coerceIn(0.03f, 0.40f)
        val ctrlLiftPx = if (controlsOn) dp(156) else 0
        val effectiveFraction = (baseFraction + ctrlLiftPx.toFloat() / screenH).coerceIn(0.03f, 0.65f)

        b.playerView.subtitleView?.visibility = View.GONE
        b.exoSubtitles.apply {
            setStyle(CaptionStyleCompat(subColor, bgColor, Color.TRANSPARENT, edge, Color.BLACK, null))
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.15f * f)
            setBottomPaddingFraction(effectiveFraction)
            translationY = 0f
        }
        // Converted-stream subtitles (drawn by us) follow the exact same bottom clearance.
        b.subText.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f * f)
            setTextColor(subColor)
            setShadowLayer(if (subBg == "outline") 6f else 0f, 0f, 0f, Color.BLACK)
            background = if (subBg == "box") android.graphics.drawable.GradientDrawable().apply { setColor(bgColor); cornerRadius = dp(6).toFloat() } else null
            setPadding(dp(14), dp(4), dp(14), dp(4))
            (layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
                it.width = android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                it.bottomMargin = (screenH * baseFraction).toInt() + ctrlLiftPx
                layoutParams = it
            }
            translationY = 0f
        }
    }

    /** Runs 4x a second: seek bar, time text, converted-stream subtitles. */
    private val tick = object : Runnable {
        override fun run() {
            updateUi()
            if (++saveTicks % 20 == 0 && player != null && !dialogOn) persistResume()    // every ~5 s while open
            ui.postDelayed(this, 250)
        }
    }

    private fun updateUi() {
        val pos = logicalPos()
        if (pendingSeekMs < 0) lastPosMs = pos
        if (controlsOn) {
            val dur = durationMs()
            b.seekProgress.progress = if (dur > 0) (pos * 1000 / dur).toInt().coerceIn(0, 1000) else 0
            val buf = player?.bufferedPosition ?: 0L
            b.seekProgress.secondaryProgress = if (dur > 0) ((offsetMs + buf) * 1000 / dur).toInt().coerceIn(0, 1000) else 0
            b.timeText.text = if (dur > 0) "${fmt(pos)} / ${fmt(dur)}" else fmt(pos)
            placeSeekMarkers(if (dur > 0) (pos.toDouble() / dur).coerceIn(0.0, 1.0).toFloat() else 0f, pos)
        }
        drawCue()
    }

    // ── remote keys ───────────────────────────────────────────────────────────
    //   Back          close menu -> hide controls -> close player
    //   Left / Right  seek -10 s / +10 s (hold = bigger steps); with controls up and focus on a button they move focus
    //   Up / Down     show the controls, then move focus between seek bar and buttons
    //   OK            hidden: play/pause.  visible: press the focused button
    //   Media keys    play, pause, play/pause, rewind, fast-forward, next, previous, stop

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN

        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.action == KeyEvent.ACTION_UP) onBackKey()
            return true
        }
        if (reconnecting) {
            // Always let volume keys through to the system — the user must still be able to adjust TV volume.
            if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
                return super.dispatchKeyEvent(e)
            }
            return true      // waiting for the server: nothing else to press (no controls, no player)
        }

        // Media keys work in every state.
        when (k) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down) { player?.play() }; return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down) { player?.pause() }; return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (down && e.repeatCount == 0) togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) seekStep(-1, e.repeatCount); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) seekStep(1, e.repeatCount); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down && e.repeatCount == 0 && req.nextId != null) finishWithResult(req.nextId); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (down && e.repeatCount == 0) seekBy(-logicalPos()); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (down) finishWithResult(null); return true }
        }

        if (syncOn) return syncKey(e) || super.dispatchKeyEvent(e)

        // Panels with + / - buttons (size, position): holding OK keeps stepping until the key is released.
        if (menuOn) {
            val okKey = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A
            val hk = currentFocus?.let { holdables[it] }
            if (okKey && hk != null) {
                if (down) { if (e.repeatCount == 0) startHold(hk.hold, hk.dir) }   // key-repeat events are ignored: our timer does the repeating
                else stopHold()
                return true
            }
            if (down && holdDir != 0) stopHold()      // any other key ends a hold
        }

        // Menu or dialog open: the remote is locked to the active panel.
        // Arrows at the first/last item do nothing instead of escaping to the controls behind.
        if (dialogOn || menuOn) {
            if (FocusTrap.blocks(e, currentFocus, if (dialogOn) b.dialogPanel else b.menuPanel)) return true
            return super.dispatchKeyEvent(e)
        }

        val isOk = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A
        val isDir = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN

        if (!controlsOn) {
            // Controls hidden: the remote is a plain player remote.
            when {
                k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) { if (!controlsOn) showControls(b.seekBar); seekStep(if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, e.repeatCount) } else seekReleased()
                    return true
                }
                k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down && e.repeatCount == 0) showControls(b.bPlay)
                    return true
                }
                isOk -> { if (down && e.repeatCount == 0) togglePlay(); return true }
            }
            return super.dispatchKeyEvent(e)
        }

        // Controls visible
        if (down && (isDir || isOk)) scheduleHide()
        val f = currentFocus
        // Controls up but nothing focused (opened by a seek): the first press lands on Play.
        if (f == null && (isDir || isOk)) { if (down) b.bPlay.requestFocus(); return true }
        if (f === b.seekBar) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) seekStep(if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, e.repeatCount) else seekReleased()
                return true
            }
            if (isOk) { if (down && e.repeatCount == 0) togglePlay(); return true }
            // Up -> back button, Down -> play button: the layout's nextFocus attributes do that
        } else if (f === b.btnBack) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_UP) return true
            if (isOk && e.repeatCount > 0) return true               // a held OK must not close the player twice
        } else if (f != null) {
            val bottomControls = listOf<View>(b.bBack10, b.bPlay, b.bFwd10, b.bSubs, b.bAudio, b.bAspect, b.bSet)
                .filter { it.visibility == View.VISIBLE }
            val idx = bottomControls.indexOf(f)
            if (idx >= 0) {
                when (k) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> return true
                    KeyEvent.KEYCODE_DPAD_UP -> { if (down) b.seekBar.requestFocus(); return true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (down && idx > 0) bottomControls[idx - 1].requestFocus()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down && idx < bottomControls.lastIndex) bottomControls[idx + 1].requestFocus()
                        return true
                    }
                }
            } else if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private fun onBackKey() {
        when {
            reconnecting -> { stopReconnect(); finishWithResult(null) }
            dialogOn -> dialogCancel?.invoke()
            syncOn -> closeSync()
            menuOn -> { val back = menuBackTo; if (back != null) back() else closeMenu() }
            controlsOn -> hideControls()
            else -> finishWithResult(null)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_REQUEST = "request"
        private const val STALL_MS = 8_000L        // buffering this long: check whether the laptop is still there
        private const val RECONNECT_MS = 3_000L    // first retry delay after the laptop was lost
        private const val RECONNECT_MAX_MS = 10_000L   // retry delay never grows beyond this
        private const val GIVE_UP_MS = 15 * 60_000L    // laptop gone this long: leave the player quietly
        const val RESULT_ID = "id"
        const val RESULT_SECONDS = "seconds"
        const val RESULT_FINISHED = "finished"
        const val RESULT_NEXT_ID = "nextId"
        private const val PREFS = "localflix_player"
        private const val KEY_SUBS_ON = "subs_on"
        private const val KEY_SUB_LABEL = "sub_label"
        private const val KEY_SPEED = "speed"
        private const val KEY_SUB_SIZE = "sub_size"
        private const val KEY_SUB_POS = "sub_pos"
        private const val KEY_SUB_COLOR = "sub_color"
        private const val KEY_SUB_BG = "sub_bg"
        private const val KEY_FIT = "fit_mode"
        private const val KEY_SUB_OFFSET = "sub_offset_"
    }
}
