package com.maxstream.tv.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.maxstream.tv.core.AppSettings
import com.maxstream.tv.core.Episode
import com.maxstream.tv.core.MediaEntry
import com.maxstream.tv.core.Prefs
import com.maxstream.tv.data.CatalogRepository
import com.maxstream.tv.subtitle.LoadedSubtitle
import com.maxstream.tv.subtitle.SubtitleRepository
import com.maxstream.tv.subtitle.SubtitleResult
import com.maxstream.tv.subtitle.SubtitleTimeline
import com.maxstream.tv.ui.MaxElectricCyan
import com.maxstream.tv.ui.MaxMutedText
import com.maxstream.tv.ui.MaxNavySurface
import com.maxstream.tv.ui.MaxRoyalPurple
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Retains downloaded cues over configuration changes, not the Activity or ExoPlayer. */
class PlayerSubtitleState : ViewModel() {
    var loaded by mutableStateOf<LoadedSubtitle?>(null)
    var timeline: SubtitleTimeline? = null
    fun apply(value: LoadedSubtitle?) {
        loaded = value
        timeline = value?.let { SubtitleTimeline(it.cues) }
    }
}

private enum class PlayerDialog { AUDIO, TEXT, SEARCH, SETTINGS, ACCOUNT, CHANNELS }

private data class NavigationTarget(val entry: MediaEntry, val episode: Episode? = null)
private val LocalPlayerAccent = compositionLocalOf { MaxElectricCyan }

@UnstableApi
@AndroidEntryPoint
class PlayerActivity : ComponentActivity() {
    @Inject lateinit var prefs: Prefs
    @Inject lateinit var subtitles: SubtitleRepository
    @Inject lateinit var catalog: CatalogRepository
    private val subtitleState: PlayerSubtitleState by viewModels()
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var session: MediaSession? = null
    private var videoView: PlayerView? = null
    private var tracks by mutableStateOf(Tracks.EMPTY)
    private var positionMs by mutableStateOf(0L)
    private var durationMs by mutableStateOf(0L)
    private var bufferedMs by mutableStateOf(0L)
    private var playing by mutableStateOf(false)
    private var buffering by mutableStateOf(false)
    private var playbackError by mutableStateOf<String?>(null)
    private var controlsVisible by mutableStateOf(true)
    private var seekBarOnly by mutableStateOf(false)
    private var dialog by mutableStateOf<PlayerDialog?>(null)
    private var busy by mutableStateOf(false)
    private var subtitleMessage by mutableStateOf("")
    private var results by mutableStateOf<List<SubtitleResult>>(emptyList())
    private var searchTitle by mutableStateOf("")
    private var requestJob: Job? = null
    private var desiredPlay = true
    private var resumePosition = 0L
    private var lastInteraction = 0L
    private var audioChoice: Pair<androidx.media3.common.TrackGroup, Int>? = null
    private var textChoice: Pair<androidx.media3.common.TrackGroup, Int>? = null
    private var embeddedOff = false
    private var externalDispatched = false
    private val streamUrl get() = intent.getStringExtra(EXTRA_URL).orEmpty()
    private val initialTitle get() = intent.getStringExtra(EXTRA_TITLE).orEmpty()
    private val isLive get() = intent.getBooleanExtra(EXTRA_LIVE, false)
    private val isSeries get() = intent.getStringExtra(EXTRA_KIND).equals("SERIES", ignoreCase = true)
    private var currentTitle by mutableStateOf("")
    private var currentUrl by mutableStateOf("")
    private var currentTmdbId = 0
    private var currentImdbId = ""
    private var currentSeason = 0
    private var currentEpisode = 0
    private var currentTarget: NavigationTarget? = null
    private var navigationTargets by mutableStateOf<List<NavigationTarget>>(emptyList())
    private var navigationIndex by mutableStateOf(-1)
    private var navigationJob: Job? = null
    private var liveListClosedByBack = false
    private val arabic get() = prefs.settings.value.language == "ar"
    private fun label(ar: String, en: String) = if (arabic) ar else en

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        resumePosition = savedInstanceState?.getLong("position") ?: 0L
        if (resumePosition == 0L && !isLive) {
            val savedId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
            resumePosition = prefs.watch.value.firstOrNull { it.subscriptionId == intent.getStringExtra(EXTRA_SUBSCRIPTION).orEmpty() &&
                it.kind == intent.getStringExtra(EXTRA_KIND).orEmpty() && it.itemId == savedId }?.positionMs ?: 0L
        }
        desiredPlay = savedInstanceState?.getBoolean("play", true) ?: true
        embeddedOff = savedInstanceState?.getBoolean("embedded_off", false) ?: false
        currentTitle = initialTitle
        currentUrl = streamUrl
        currentTmdbId = intent.getIntExtra(EXTRA_TMDB, 0)
        currentImdbId = intent.getStringExtra(EXTRA_IMDB).orEmpty()
        currentSeason = intent.getIntExtra(EXTRA_SEASON, 0)
        currentEpisode = intent.getIntExtra(EXTRA_EPISODE, 0)
        searchTitle = currentTitle
        touchControls()
        loadNavigation()
        if (prefs.settings.value.externalPlayer && savedInstanceState == null && openExternal()) {
            externalDispatched = true
            finish()
            return
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    dialog != null -> {
                        dialog = null
                        liveListClosedByBack = isLive
                        touchControls()
                    }
                    isLive -> finishLivePlayer()
                    controlsVisible && playing -> { controlsVisible = false; seekBarOnly = false }
                    else -> finish()
                }
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    player?.let {
                        positionMs = it.currentPosition.coerceAtLeast(0)
                        durationMs = it.duration.takeIf { d -> d > 0 && d != C.TIME_UNSET } ?: 0L
                        bufferedMs = it.bufferedPosition.coerceAtLeast(0)
                        playing = it.isPlaying
                        buffering = it.playbackState == Player.STATE_BUFFERING
                        if (it.isPlaying && dialog == null && System.currentTimeMillis() - lastInteraction > if (isLive) 3000 else 6500) {
                            controlsVisible = false
                            seekBarOnly = false
                        }
                    }
                    delay(100)
                }
            }
        }
        setContent {
            val settings by prefs.settings.collectAsState()
            CompositionLocalProvider(
                LocalLayoutDirection provides if (settings.language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalPlayerAccent provides com.maxstream.tv.ui.accent(settings)
            ) {
                MaterialTheme { PlayerScreen() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!externalDispatched && !isFinishing) createPlayer()
    }

    override fun onResume() {
        super.onResume()
        player?.playWhenReady = desiredPlay
    }

    override fun onPause() {
        player?.let { desiredPlay = it.playWhenReady; it.pause() }
        saveCurrentWatch()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }

    override fun onStop() {
        saveCurrentWatch()
        requestJob?.cancel()
        navigationJob?.cancel()
        busy = false
        releasePlayer()
        super.onStop()
    }

    override fun onDestroy() {
        requestJob?.cancel()
        navigationJob?.cancel()
        saveCurrentWatch()
        releasePlayer()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("position", player?.currentPosition ?: resumePosition)
        outState.putBoolean("play", player?.playWhenReady ?: desiredPlay)
        outState.putBoolean("embedded_off", embeddedOff)
        saveCurrentWatch()
        super.onSaveInstanceState(outState)
    }

    private fun saveCurrentWatch() {
        if (currentUrl.isBlank()) return
        val target = currentTarget?.entry
        val subscriptionId = target?.subscriptionId ?: intent.getStringExtra(EXTRA_SUBSCRIPTION).orEmpty()
        val kind = target?.kind ?: intent.getStringExtra(EXTRA_KIND).orEmpty()
        val itemId = target?.id ?: intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        if (subscriptionId.isBlank() || kind.isBlank() || itemId.isBlank()) return
        val current = player?.currentPosition ?: resumePosition
        val duration = player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET } ?: durationMs
        prefs.saveWatch(com.maxstream.tv.core.WatchRecord(
            subscriptionId = subscriptionId, kind = kind, itemId = itemId,
            positionMs = current.coerceAtLeast(0), durationMs = duration.coerceAtLeast(0)
        ))
    }

    private fun createPlayer() {
        if (player != null) return
        val uri = Uri.parse(currentUrl)
        if (currentUrl.isBlank() || uri.scheme?.lowercase() !in setOf("http", "https", "content", "file", "android.resource")) {
            playbackError = label("رابط تشغيل غير صالح أو بروتوكول غير مدعوم", "Invalid playback URL or unsupported protocol")
            return
        }
        val settings = prefs.settings.value
        val buffer = settings.bufferSeconds.coerceIn(5, 120) * 1000
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(buffer, maxOf(buffer, 50_000), 1500, 3000).build()
        val exo = ExoPlayer.Builder(this).setLoadControl(load).build()
        exo.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        exo.setHandleAudioBecomingNoisy(true)
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, settings.maxVideoHeight.takeIf { it > 0 } ?: Int.MAX_VALUE)
            .setPreferredTextLanguage(settings.subtitleLanguage.ifBlank { "ar" })
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, embeddedOff || subtitleState.loaded != null).build()
        audioChoice?.let { exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(it.first, it.second)).build() }
        textChoice?.let { exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(it.first, it.second)).build() }
        exo.addListener(object : Player.Listener {
            override fun onTracksChanged(value: Tracks) { tracks = value }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) playbackError = null
                if (playbackState == Player.STATE_ENDED) { controlsVisible = true; desiredPlay = false }
            }
            override fun onPlayerError(error: PlaybackException) {
                playbackError = label("تعذر تشغيل المصدر", "Unable to play source") + " (${error.errorCodeName})"
                controlsVisible = true
            }
        })
        player = exo
        session = MediaSession.Builder(this, exo).build()
        exo.setMediaItem(MediaItem.Builder().setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(currentTitle).build()).build())
        if (resumePosition > 0 && !isLive) exo.seekTo(resumePosition)
        exo.playWhenReady = desiredPlay
        exo.prepare()
    }

    private fun releasePlayer() {
        val old = player ?: return
        resumePosition = old.currentPosition.coerceAtLeast(0)
        session?.release()
        session = null
        videoView?.player = null
        old.release()
        player = null
        tracks = Tracks.EMPTY
        playing = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finishLivePlayer() {
        if (isLive) setResult(RESULT_OK, Intent().putExtra(RESULT_LIVE_ITEM_ID,
            currentTarget?.entry?.id ?: intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()))
        finish()
    }

    private fun loadNavigation() {
        val subscriptionId = intent.getStringExtra(EXTRA_SUBSCRIPTION).orEmpty()
        val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        if (subscriptionId.isBlank() || kind.isBlank() || itemId.isBlank()) return
        navigationJob?.cancel()
        navigationJob = lifecycleScope.launch {
            runCatching {
                val entry = catalog.entry(subscriptionId, kind, itemId) ?: return@runCatching
                currentTarget = NavigationTarget(entry, null)
                navigationTargets = when {
                    isLive -> catalog.entries(subscriptionId, "LIVE").map { NavigationTarget(it) }
                    kind == "VOD" -> catalog.entries(subscriptionId, "VOD").map { NavigationTarget(it) }
                    kind == "SERIES" -> catalog.episodes(entry).map { NavigationTarget(entry, it) }
                    else -> emptyList()
                }
                navigationIndex = navigationTargets.indexOfFirst { target ->
                    if (kind == "SERIES") target.episode?.season == currentSeason && target.episode.number == currentEpisode
                    else target.entry.id == itemId
                }
                if (navigationIndex < 0 && navigationTargets.isNotEmpty()) navigationIndex = 0
            }
        }
    }

    private fun navigate(delta: Int) {
        if (navigationTargets.size < 2) {
            touchControls()
            return
        }
        val targetIndex = navigationIndex + delta
        if (targetIndex !in navigationTargets.indices) {
            touchControls()
            subtitleMessage = label("لا توجد قناة أو حلقة أخرى", "There is no next or previous item")
            return
        }
        switchTo(navigationTargets[targetIndex], targetIndex)
    }

    private fun switchTo(target: NavigationTarget, targetIndex: Int) {
        lifecycleScope.launch {
            saveCurrentWatch()
            busy = true
            try {
                val url = catalog.playbackUrl(target.entry, target.episode)
                navigationIndex = targetIndex
                currentTarget = target
                currentUrl = url
                currentTitle = target.episode?.title ?: target.entry.title
                currentTmdbId = target.episode?.tmdbId?.takeIf { it > 0 } ?: target.entry.tmdbId
                currentImdbId = target.entry.imdbId
                currentSeason = target.episode?.season ?: 0
                currentEpisode = target.episode?.number ?: 0
                searchTitle = currentTitle
                subtitleState.apply(null)
                subtitleMessage = ""
                playbackError = null
                resumePosition = 0L
                desiredPlay = true
                player?.setMediaItem(MediaItem.Builder().setUri(Uri.parse(url))
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(currentTitle).build()).build())
                player?.prepare()
                player?.playWhenReady = true
                touchControls()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                playbackError = label("تعذر تشغيل العنصر التالي", "Unable to play the selected item")
                controlsVisible = true
            } finally { busy = false }
        }
    }

    private fun touchControls() { lastInteraction = System.currentTimeMillis(); controlsVisible = true; seekBarOnly = false }
    private fun togglePlay() { touchControls(); player?.let { desiredPlay = !it.playWhenReady; it.playWhenReady = desiredPlay } }
    private fun seek(delta: Long, revealControls: Boolean = true) {
        if (revealControls) {
            lastInteraction = System.currentTimeMillis()
            controlsVisible = false
            seekBarOnly = false
        }
        player?.let {
            if (!it.isCurrentMediaItemSeekable) return
            val end = it.duration.takeIf { d -> d > 0 && d != C.TIME_UNSET } ?: Long.MAX_VALUE
            it.seekTo((it.currentPosition + delta).coerceIn(0, end))
        }
    }
    private fun retry() {
        touchControls()
        if (player == null) createPlayer() else {
            playbackError = null
            player?.prepare()
            desiredPlay = true
            player?.play()
        }
    }
    private fun openExternal(): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(currentUrl), "video/*")
                .putExtra(Intent.EXTRA_TITLE, currentTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (_: ActivityNotFoundException) {
            subtitleMessage = label("لا يوجد مشغل خارجي؛ سيُستخدم المشغل الداخلي", "No external player found; using native playback")
            false
        } catch (_: SecurityException) {
            subtitleMessage = label("تعذر منح المشغل الخارجي الوصول إلى المصدر", "External player cannot access this source")
            false
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (isLive && dialog == null && event.repeatCount == 0 &&
                event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
                finishLivePlayer()
                return true
            }
            if (isLive && dialog == null && event.repeatCount == 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> { navigate(-1); return true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { navigate(1); return true }
                }
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (event.repeatCount == 0) togglePlay(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { desiredPlay = true; player?.play(); touchControls(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { desiredPlay = false; player?.pause(); touchControls(); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { if (!isLive) navigate(1) else seek(15_000); return true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (!isLive) navigate(-1) else seek(-15_000); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seek(15_000); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seek(-15_000); return true }
            }
            if (dialog == null && !controlsVisible) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { seek(-15_000); return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { seek(15_000); return true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { touchControls(); return true }
                }
            } else if (event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
                lastInteraction = System.currentTimeMillis()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun beginRequest(block: suspend () -> Unit) {
        requestJob?.cancel()
        requestJob = lifecycleScope.launch {
            busy = true
            subtitleMessage = ""
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                subtitleMessage = if (e is com.maxstream.tv.subtitle.SubtitleException || e is IllegalArgumentException)
                    e.message.orEmpty() else label("تعذر تنفيذ طلب الترجمة؛ حاول مجدداً", "Subtitle request failed; please retry")
            } finally { busy = false }
        }
    }

    private fun searchSubtitles() = beginRequest {
        results = subtitles.search(searchTitle, currentTmdbId, currentImdbId, currentSeason, currentEpisode)
        if (results.isEmpty()) subtitleMessage = label("لم يُعثر على ترجمة. جرّب تغيير العنوان أو اللغة.", "No subtitles found. Try another title or language.")
    }

    private fun applySubtitle(result: SubtitleResult) = beginRequest {
        val loaded = subtitles.download(result)
        // Apply only an overlay. The same player continues at the same time: no setMediaItem/prepare/seek.
        subtitleState.apply(loaded)
        subtitleMessage = loaded.quotaNotice
        dialog = null
        touchControls()
    }

    @Composable
    private fun PlayerScreen() {
        val settings by prefs.settings.collectAsState()
        val external = subtitleState.loaded
        val cue = subtitleState.timeline?.textAt(positionMs, settings.subtitleOffsetMs).orEmpty()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { context -> PlayerView(context).apply {
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = false
                    videoView = this
                } },
                update = { view ->
                    videoView = view
                    view.player = player
                    view.subtitleView?.apply {
                        visibility = if (external == null) View.VISIBLE else View.GONE
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, settings.subtitleSize.coerceIn(14f, 60f))
                        setBottomPaddingFraction(subtitleBottomPadding(settings.subtitlePosition))
                        setApplyEmbeddedStyles(false)
                        setApplyEmbeddedFontSizes(false)
                        setStyle(CaptionStyleCompat(subtitleAndroidColor(settings.subtitleColor), AndroidColor.TRANSPARENT,
                            AndroidColor.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, AndroidColor.BLACK, null))
                    }
                    player?.let { exo ->
                        val height = settings.maxVideoHeight.takeIf { it > 0 } ?: Int.MAX_VALUE
                        val disableText = embeddedOff || external != null
                        if (exo.trackSelectionParameters.maxVideoHeight != height ||
                            exo.trackSelectionParameters.preferredTextLanguages.firstOrNull() != settings.subtitleLanguage ||
                            exo.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) != disableText) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setMaxVideoSize(Int.MAX_VALUE, height).setPreferredTextLanguage(settings.subtitleLanguage)
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disableText).build()
                        }
                    }
                }, modifier = Modifier.fillMaxSize()
            )
            // Keep the video fully visible. Player controls and text use their own
            // local surfaces, so no global top/bottom dimming is needed here.
            if (cue.isNotBlank() && external != null) {
                val subtitleAlignment = when (settings.subtitlePosition.uppercase()) {
                    "TOP" -> Alignment.TopCenter
                    "CENTER" -> Alignment.Center
                    else -> Alignment.BottomCenter
                }
                val subtitlePositionPadding = when (settings.subtitlePosition.uppercase()) {
                    "TOP" -> Modifier.padding(top = 92.dp)
                    "CENTER" -> Modifier
                    else -> Modifier.padding(bottom = if (controlsVisible) 160.dp else 42.dp)
                }
                Text(cue, modifier = Modifier.align(subtitleAlignment).then(subtitlePositionPadding).padding(horizontal = 36.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color(subtitleAndroidColor(settings.subtitleColor)), fontSize = settings.subtitleSize.coerceIn(14f, 60f).sp,
                    textAlign = TextAlign.Center, style = TextStyle(textDirection = TextDirection.ContentOrRtl,
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .85f),
                            androidx.compose.ui.geometry.Offset(1.5f, 1.5f), 3f)))
            }
            if (buffering) Text(label("جارٍ التخزين المؤقت…", "Buffering…"), Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = .8f)).padding(16.dp), color = Color.White)
            playbackError?.let { message ->
                Column(Modifier.align(Alignment.Center).background(Color(0xE6222633), RoundedCornerShape(14.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(message, color = Color.White)
                    TvAction(label("إعادة المحاولة", "Retry"), ::retry, initialFocus = true)
                    TvAction(label("القنوات / رجوع", "Channels / Back"), { if (isLive) dialog = PlayerDialog.CHANNELS else finish() })
                }
            }
            if (controlsVisible) {
                if (isLive) LiveTitleOverlay() else PlayerControls(settings)
            }
            when (dialog) {
                PlayerDialog.AUDIO -> TrackDialog(C.TRACK_TYPE_AUDIO)
                PlayerDialog.TEXT -> TrackDialog(C.TRACK_TYPE_TEXT)
                PlayerDialog.SEARCH -> SearchDialog()
                PlayerDialog.SETTINGS -> SettingsDialog(settings)
                PlayerDialog.ACCOUNT -> AccountDialog()
                PlayerDialog.CHANNELS -> ChannelDialog()
                null -> Unit
            }
        }
    }

    private fun subtitleBottomPadding(position: String): Float = when (position.uppercase()) {
        "TOP" -> .82f
        "CENTER" -> .46f
        else -> .08f
    }

    @Composable
    private fun LiveTitleOverlay() {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
                Text(currentTitle, modifier = Modifier.align(Alignment.TopStart)
                    .background(Color(0xB80B1222), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White,
                    fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.ContentOrRtl))
            }
        }
    }

    @Composable
    private fun LivePlayerControls() {
        val channelsFocus = remember { FocusRequester() }
        val accent = com.maxstream.tv.ui.accent(prefs.settings.value)
        LaunchedEffect(controlsVisible, dialog, playbackError) {
            if (dialog == null && playbackError == null) runCatching { channelsFocus.requestFocus() }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                PlayerHeader(live = true)
                Column(Modifier.fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(MaxNavySurface, Color(0xF21C2540))), RoundedCornerShape(18.dp))
                    .border(1.dp, accent.copy(alpha = .25f), RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label("تحكم البث المباشر", "LIVE TV CONTROLS"), color = accent, fontSize = 12.sp)
                        Text(label("أعلى / أسفل لتبديل القناة · رجوع للقائمة", "Up / Down to switch · Back for channels"),
                            color = MaxMutedText, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvAction(label("القنوات", "Channels"), { dialog = PlayerDialog.CHANNELS; liveListClosedByBack = false },
                            modifier = Modifier.focusRequester(channelsFocus))
                        TvAction(label("السابقة", "Previous"), { navigate(-1) })
                        TvAction(label("التالية", "Next"), { navigate(1) })
                        TvAction(if (playing) label("إيقاف مؤقت", "Pause") else label("تشغيل", "Play"), ::togglePlay)
                        TvAction(label("الصوت", "Audio"), { dialog = PlayerDialog.AUDIO })
                        TvAction(label("المسارات", "Tracks"), { dialog = PlayerDialog.TEXT })
                        TvAction(label("خروج من المشغل", "Exit player"), ::finish)
                    }
                }
            }
        }
    }

    @Composable
    private fun PlayerControls(settings: AppSettings) {
        val playFocus = remember { FocusRequester() }
        val progressFocus = remember { FocusRequester() }
        var progressFocused by remember { mutableStateOf(false) }
        var progressWidthPx by remember { mutableStateOf(1f) }
        val accent = com.maxstream.tv.ui.accent(settings)
        LaunchedEffect(controlsVisible, dialog, playbackError) {
            if (dialog == null && playbackError == null) runCatching { playFocus.requestFocus() }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                if (!seekBarOnly) PlayerHeader(live = false)
                Column(Modifier.fillMaxWidth()
                    .background(Color(0xB80B1222), RoundedCornerShape(24.dp))
                    .border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(time(positionMs), color = Color.White, fontSize = 12.sp)
                        Text(label("تقديم وترجيع 15 ثانية", "15-second seek"), color = MaxMutedText, fontSize = 11.sp)
                        Text(if (durationMs > 0) "-${time((durationMs - positionMs).coerceAtLeast(0))}" else "--:--", color = Color.White, fontSize = 12.sp)
                    }
                    if (durationMs > 0) Box(Modifier.fillMaxWidth().height(16.dp)
                        .focusRequester(progressFocus).focusable()
                        .onFocusChanged { progressFocused = it.hasFocus }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> { player?.seekTo((positionMs - 15_000L).coerceAtLeast(0L)); true }
                                Key.DirectionRight -> { player?.seekTo((positionMs + 15_000L).coerceAtMost(durationMs)); true }
                                Key.DirectionDown -> { playFocus.requestFocus(); true }
                                else -> false
                            }
                        }
                        .onSizeChanged { progressWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(durationMs) {
                            detectDragGestures { change, _ ->
                                val fraction = (change.position.x / progressWidthPx).coerceIn(0f, 1f)
                                player?.seekTo((durationMs * fraction).toLong())
                            }
                        }) {
                        Box(Modifier.fillMaxWidth().height(if (progressFocused) 8.dp else 6.dp).align(Alignment.Center)
                            .background(if (progressFocused) Color.White.copy(alpha = .28f) else Color(0xFF344058), RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidth((bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f))
                                .fillMaxHeight().background(MaxRoyalPurple.copy(alpha = .5f), RoundedCornerShape(4.dp)))
                            Box(Modifier.fillMaxWidth((positionMs.toFloat() / durationMs).coerceIn(0f, 1f))
                                .fillMaxHeight().background(accent, RoundedCornerShape(4.dp)))
                        }
                    }
                    if (!seekBarOnly) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                            PlayerCircleAction("‹", label("رجوع", "Back"), ::finish, small = true)
                            PlayerCircleAction("↶", "15", { seek(-15_000) })
                            PlayerCircleAction(if (playing) "Ⅱ" else "▶", label("تشغيل أو إيقاف مؤقت", "Play / pause"), ::togglePlay,
                                modifier = Modifier.focusRequester(playFocus).onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                        progressFocus.requestFocus()
                                        true
                                    } else false
                                }, primary = true)
                            PlayerCircleAction("↷", "15", { seek(15_000) })
                            if (isSeries && navigationTargets.size > 1) {
                                PlayerCircleAction("|‹", label("الحلقة السابقة", "Previous episode"), { navigate(-1) }, small = true)
                                PlayerCircleAction("›|", label("الحلقة التالية", "Next episode"), { navigate(1) }, small = true)
                            }
                            PlayerCircleAction("⚙", label("الإعدادات", "Settings"), { dialog = PlayerDialog.SETTINGS }, small = true)
                            PlayerCircleAction("CC", label("ترجمة أونلاين", "Online subtitles"), {
                                dialog = PlayerDialog.SEARCH
                                searchSubtitles()
                            }, small = true)
                            PlayerCircleAction("≡", label("مسارات الترجمة", "Subtitle tracks"), { dialog = PlayerDialog.TEXT }, small = true)
                            PlayerCircleAction("♫", label("الصوت", "Audio"), { dialog = PlayerDialog.AUDIO }, small = true)
                        }
                    }
                    if (subtitleMessage.isNotBlank()) Text(subtitleMessage, color = Color(0xFFFFD166), maxLines = 2, fontSize = 13.sp)
                    subtitleState.loaded?.let { Text("${it.name} · ${settings.subtitleOffsetMs} ms", color = Color.LightGray, maxLines = 1, fontSize = 12.sp) }
                }
            }
        }
    }

    @Composable
    private fun PlayerCircleAction(symbol: String, description: String, onClick: () -> Unit,
        modifier: Modifier = Modifier, small: Boolean = false, primary: Boolean = false) {
        val shape = RoundedCornerShape(50)
        var focused by remember { mutableStateOf(false) }
        val accent = LocalPlayerAccent.current
        Button(onClick = onClick,
            modifier = modifier.size(if (primary) 58.dp else if (small) 42.dp else 50.dp)
                .onFocusChanged { focused = it.isFocused }
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = .18f), shape),
            shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
            colors = ButtonDefaults.colors(containerColor = if (primary) accent else Color(0xAA0A1222),
                contentColor = if (primary) Color(0xFF07111F) else Color.White,
                focusedContainerColor = Color.White, focusedContentColor = Color(0xFF07111F)),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(symbol, fontSize = if (primary) 23.sp else if (small) 18.sp else 21.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    textAlign = TextAlign.Center)
            }
        }
    }

    @Composable
    private fun PlayerHeader(live: Boolean) {
        val accent = com.maxstream.tv.ui.accent(prefs.settings.value)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("NOW PLAYING · MAX STREAM", color = accent, fontSize = 10.sp)
                Text(currentTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 25.sp, style = TextStyle(textDirection = TextDirection.ContentOrRtl))
                Text(if (live) label("بث مباشر", "LIVE TV") else if (isSeries) label("مسلسل · حلقة", "SERIES · EPISODE") else label("فيلم", "MOVIE"),
                    color = MaxMutedText, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayerBadge(if (live) "LIVE" else "FHD", accent)
                PlayerBadge("H.264", Color.White.copy(alpha = .78f))
                PlayerBadge("STEREO", Color.White.copy(alpha = .78f))
            }
        }
    }

    @Composable
    private fun PlayerBadge(text: String, color: Color) {
        Text(text, color = color, fontSize = 10.sp,
            modifier = Modifier.background(Color(0xA80A1222), RoundedCornerShape(8.dp))
                .border(1.dp, color.copy(alpha = .42f), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp, vertical = 6.dp))
    }

    @Composable
    private fun ChannelDialog() {
        // Compose the channel list lazily; eagerly composing thousands of buttons
        // could freeze or crash the Activity when Back opened the old dialog.
        Dialog(onDismissRequest = { liveListClosedByBack = isLive; dialog = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier.widthIn(min = 520.dp, max = 980.dp).heightIn(max = 720.dp)
                    .background(Color(0xF2182435), RoundedCornerShape(18.dp)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(label("القنوات", "Channels"), color = Color.White, fontSize = 24.sp)
                Text(label("اضغط الرجوع مرة أخرى لإغلاق القائمة", "Press Back again to close the list"), color = Color.LightGray)
                if (navigationTargets.isEmpty()) {
                    Text(label("جارٍ تحميل القنوات…", "Loading channels…"), color = Color.LightGray)
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        itemsIndexed(navigationTargets, key = { index, target -> "${target.entry.id}:$index" }) { index, target ->
                            TvAction("${if (index == navigationIndex) "✓ " else ""}${index + 1}. ${target.entry.title}", {
                                if (index != navigationIndex) switchTo(target, index) else touchControls()
                                dialog = null
                            }, initialFocus = index == navigationIndex)
                        }
                    }
                }
                TvAction(label("إغلاق", "Close"), { dialog = null })
            }
        }
    }

    @Composable
    private fun TrackDialog(type: Int) {
        TvDialog(label(if (type == C.TRACK_TYPE_AUDIO) "مسارات الصوت" else "مسارات الترجمة",
            if (type == C.TRACK_TYPE_AUDIO) "Audio tracks" else "Subtitle tracks"), { dialog = null }, label("إغلاق", "Close")) {
            TvAction(label("تلقائي", "Automatic"), {
                if (type == C.TRACK_TYPE_TEXT) { subtitleState.apply(null); embeddedOff = false; textChoice = null } else audioChoice = null
                player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(type).setTrackTypeDisabled(type, false).build() }
                dialog = null
            }, initialFocus = true)
            if (type == C.TRACK_TYPE_TEXT) {
                TvAction(label("إيقاف الترجمة", "Subtitles off"), {
                    subtitleState.apply(null); embeddedOff = true; textChoice = null
                    player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(type).setTrackTypeDisabled(type, true).build() }
                    dialog = null
                })
                subtitleState.loaded?.let { Text("${label("ترجمة خارجية", "External subtitle")}: ${it.name}", color = Color.Cyan) }
            }
            var available = false
            tracks.groups.filter { it.type == type }.forEach { group ->
                for (index in 0 until group.length) {
                    if (!group.isTrackSupported(index)) continue
                    available = true
                    val format = group.getTrackFormat(index)
                    val description = listOfNotNull(format.label?.takeIf(String::isNotBlank),
                        format.language?.takeIf(String::isNotBlank),
                        if (format.channelCount > 0) "${format.channelCount}ch" else null,
                        format.sampleMimeType).joinToString(" · ")
                    val selected = group.isTrackSelected(index) && (type != C.TRACK_TYPE_TEXT || subtitleState.loaded == null)
                    TvAction("${if (selected) "✓ " else ""}${description.ifBlank { "Track ${index + 1}" }}", {
                        if (type == C.TRACK_TYPE_TEXT) {
                            subtitleState.apply(null); embeddedOff = false; textChoice = group.mediaTrackGroup to index
                        } else audioChoice = group.mediaTrackGroup to index
                        player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build() }
                        dialog = null
                    })
                }
            }
            if (!available) Text(label("لا توجد مسارات متاحة بعد", "No supported tracks available yet"), color = Color.LightGray)
        }
    }

    @Composable
    private fun SearchDialog() {
        TvDialog(label("البحث عن ترجمة — OpenSubtitles", "Find subtitles — OpenSubtitles"), { dialog = null }, label("إغلاق", "Close")) {
            TvField(label("عنوان الفيلم / المسلسل", "Movie / series title"), searchTitle, { searchTitle = it }, initialFocus = true)
            Text("${label("اللغة", "Language")}: ${prefs.settings.value.subtitleLanguage} · S$currentSeason E$currentEpisode", color = Color.LightGray)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction(if (busy) label("جارٍ الطلب…", "Working…") else label("بحث", "Search"), ::searchSubtitles, !busy)
                TvAction(label("الإعدادات / المفتاح", "Settings / API key"), { dialog = PlayerDialog.SETTINGS })
                TvAction(label("الحساب (اختياري)", "Account (optional)"), { dialog = PlayerDialog.ACCOUNT })
            }
            Text(label("المفتاح وUser-Agent مطلوبان. الحساب اختياري وفق حصص المزود؛ التنزيل يستهلك الحصة.",
                "API key and registered User-Agent are required. Account is optional, subject to provider quotas; downloads consume quota."),
                color = Color.LightGray, fontSize = 14.sp)
            if (subtitleMessage.isNotBlank()) Text(subtitleMessage, color = Color(0xFFFFD166))
            results.forEach { result ->
                TvAction("${result.language} · ${result.release.ifBlank { result.fileName }}${if (result.hearingImpaired) " · HI" else ""}\n${result.fileName} · ${result.downloads}",
                    { applySubtitle(result) }, !busy)
            }
        }
    }

    @Composable
    private fun SettingsDialog(settings: AppSettings) {
        var key by remember { mutableStateOf(settings.subtitleKey) }
        var language by remember { mutableStateOf(settings.subtitleLanguage) }
        var offset by remember(settings.subtitleOffsetMs) { mutableStateOf(settings.subtitleOffsetMs.toString()) }
        var agent by remember { mutableStateOf(subtitles.account().userAgent) }
        var validation by remember { mutableStateOf("") }
        TvDialog(label("إعدادات الترجمة", "Subtitle settings"), { dialog = null }, label("إغلاق", "Close")) {
            TvAction(label("العودة للبحث", "Return to search"), { dialog = PlayerDialog.SEARCH }, initialFocus = true)
            Text(label("الإزاحة الموجبة تؤخر الترجمة؛ السالبة تقدمها. التغيير مباشر.", "Positive offset delays captions; negative advances them. Changes apply live."), color = Color.LightGray)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction("−500 ms", { prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs - 500).coerceIn(-600_000, 600_000)) } })
                Text("${settings.subtitleOffsetMs} ms", color = Color.White, modifier = Modifier.padding(12.dp))
                TvAction("+500 ms", { prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs + 500).coerceIn(-600_000, 600_000)) } })
                TvAction("0 ms", { prefs.updateSettings { it.copy(subtitleOffsetMs = 0) } })
            }
            TvField(label("إزاحة بالمللي ثانية (±600000)", "Offset milliseconds (±600000)"), offset, { value ->
                offset = value.take(8)
                value.toLongOrNull()?.takeIf { it in -600_000..600_000 }?.let { new -> prefs.updateSettings { it.copy(subtitleOffsetMs = new) } }
            }, keyboardType = KeyboardType.Number)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction(label("تصغير", "Smaller"), { prefs.updateSettings { it.copy(subtitleSize = (it.subtitleSize - 2).coerceIn(14f, 60f)) } })
                Text("${settings.subtitleSize.toInt()} sp", color = Color.White, modifier = Modifier.padding(12.dp))
                TvAction(label("تكبير", "Larger"), { prefs.updateSettings { it.copy(subtitleSize = (it.subtitleSize + 2).coerceIn(14f, 60f)) } })
            }
            Text(label("موقع الترجمة على الشاشة", "Subtitle position"), color = Color.LightGray, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("BOTTOM" to label("أسفل", "Bottom"), "CENTER" to label("وسط", "Center"), "TOP" to label("أعلى", "Top"))
                    .forEach { (value, title) ->
                        TvAction("${if (settings.subtitlePosition == value) "✓ " else ""}$title",
                            { prefs.updateSettings { it.copy(subtitlePosition = value) } })
                    }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("WHITE", "YELLOW", "CYAN", "GREEN").forEach { color ->
                    TvAction("${if (settings.subtitleColor == color) "✓ " else ""}$color", { prefs.updateSettings { it.copy(subtitleColor = color) } })
                }
            }
            TvField(label("OpenSubtitles API Key", "OpenSubtitles API key"), key, { key = it }, secret = true)
            TvField(label("لغة الترجمة (ar / en …)", "Subtitle language (ar / en …)"), language, { language = it.take(16) })
            TvField("User-Agent", agent, { agent = it.take(160) })
            Text(label("يجب أن يطابق User-Agent اسم التطبيق المسجل لدى OpenSubtitles. الإعدادات تُحفظ محلياً؛ المفتاح والرمز مشفران.",
                "User-Agent should match your OpenSubtitles registered application. Settings persist locally; key and token are encrypted."), color = Color.LightGray, fontSize = 14.sp)
            TvAction(label("حفظ المفتاح واللغة وUser-Agent", "Save key, language and User-Agent"), {
                try {
                    require(language.matches(Regex("[a-z]{2,3}(?:-[A-Za-z]{2,4})?"))) { "Use a subtitle language code, e.g. ar or en" }
                    require(key.trim().all { it.code in 33..126 }) { "Invalid API key" }
                    subtitles.saveUserAgent(agent)
                    prefs.updateSettings { it.copy(subtitleKey = key.trim(), subtitleLanguage = language.trim()) }
                    validation = label("تم الحفظ", "Saved")
                } catch (e: IllegalArgumentException) { validation = e.message.orEmpty() }
            })
            if (validation.isNotBlank()) Text(validation, color = Color(0xFFFFD166))
            TvAction(label("الحساب (اختياري)", "Account (optional)"), { dialog = PlayerDialog.ACCOUNT })
            TvAction(label("إزالة الترجمة الخارجية والعودة للمضمّنة", "Remove external and restore embedded captions"), {
                subtitleState.apply(null); embeddedOff = false
                player?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build() }
            })
            Text(label("حجم التخزين والجودة القصوى يطبقان من الإعدادات الرئيسية. تغيير حجم التخزين يتطلب إعادة فتح المشغل.",
                "Buffer and maximum quality use main settings. Buffer-size changes apply when reopening playback."), color = Color.LightGray, fontSize = 13.sp)
        }
    }

    @Composable
    private fun AccountDialog() {
        var account by remember { mutableStateOf(subtitles.account()) }
        var username by remember { mutableStateOf(account.username) }
        var password by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        TvDialog(label("حساب OpenSubtitles — اختياري", "OpenSubtitles account — optional"), { dialog = null }, label("إغلاق", "Close")) {
            TvAction(label("العودة للبحث", "Return to search"), { dialog = PlayerDialog.SEARCH }, initialFocus = true)
            Text(if (account.hasToken) label("رمز حساب محفوظ", "Account token saved") else label("وضع مفتاح API بدون حساب", "Anonymous API-key mode"), color = Color.Cyan)
            TvField(label("اسم المستخدم", "Username"), username, { username = it.take(200) })
            TvField(label("كلمة المرور", "Password"), password, { password = it.take(500) }, secret = true)
            TvAction(label("تسجيل الدخول", "Sign in"), { beginRequest {
                try { subtitles.login(username, password); account = subtitles.account(); subtitleMessage = label("تم تسجيل الدخول", "Signed in") }
                finally { password = "" }
            } }, !busy)
            TvField(label("أو رمز Bearer موجود", "Or an existing bearer token"), token, { token = it.take(8192) }, secret = true)
            TvAction(label("حفظ الرمز", "Save token"), {
                try { subtitles.saveToken(token); token = ""; account = subtitles.account(); subtitleMessage = label("تم حفظ الرمز", "Token saved") }
                catch (e: IllegalArgumentException) { subtitleMessage = e.message.orEmpty() }
            }, !busy)
            TvAction(label("تسجيل الخروج / استخدام المفتاح فقط", "Sign out / API key only"), {
                subtitles.logout(); account = subtitles.account(); password = ""; token = ""
            }, !busy)
            if (busy) Text(label("جارٍ الاتصال…", "Connecting…"), color = Color.White)
            if (subtitleMessage.isNotBlank()) Text(subtitleMessage, color = Color(0xFFFFD166))
            Text(label("لا تُخزن كلمة المرور. قد تنتهي صلاحية الرمز؛ سجّل الدخول مجدداً. الحصص تعتمد على حسابك وسياسة OpenSubtitles.",
                "Passwords are not stored. Tokens can expire; sign in again if needed. Quotas depend on your account and OpenSubtitles policy."), color = Color.LightGray, fontSize = 14.sp)
        }
    }

    companion object {
        private const val EXTRA_URL = "player.url"
        private const val EXTRA_TITLE = "player.title"
        private const val EXTRA_TMDB = "player.tmdb"
        private const val EXTRA_IMDB = "player.imdb"
        private const val EXTRA_LIVE = "player.live"
        private const val EXTRA_SEASON = "player.season"
        private const val EXTRA_EPISODE = "player.episode"
        private const val EXTRA_SUBSCRIPTION = "player.subscription"
        private const val EXTRA_KIND = "player.kind"
        private const val EXTRA_ITEM_ID = "player.item_id"
        const val RESULT_LIVE_ITEM_ID = "player.result_live_item_id"
        fun intent(context: Context, url: String, title: String, tmdbId: Int = 0, imdbId: String = "", live: Boolean = false, season: Int = 0, episode: Int = 0,
            subscriptionId: String = "", kind: String = "", itemId: String = ""): Intent =
            Intent(context, PlayerActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_TMDB, tmdbId).putExtra(EXTRA_IMDB, imdbId).putExtra(EXTRA_LIVE, live)
                .putExtra(EXTRA_SEASON, season).putExtra(EXTRA_EPISODE, episode)
                .putExtra(EXTRA_SUBSCRIPTION, subscriptionId).putExtra(EXTRA_KIND, kind).putExtra(EXTRA_ITEM_ID, itemId)
                .apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }
}

@Composable
private fun TvAction(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier, initialFocus: Boolean = false) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val accent = LocalPlayerAccent.current
    val shape = RoundedCornerShape(9.dp)
    if (initialFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Button(onClick = onClick, enabled = enabled,
        modifier = modifier.then(if (initialFocus) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(0xFF35445D), shape),
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        colors = ButtonDefaults.colors(containerColor = Color(0xFF20314B), contentColor = Color(0xFFE7EDF7),
            focusedContainerColor = accent, focusedContentColor = Color(0xFF07111F)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
            style = TextStyle(textDirection = TextDirection.ContentOrRtl))
    }
}

@Composable
private fun TvDialog(title: String, onDismiss: () -> Unit, closeLabel: String, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(max = 920.dp).fillMaxWidth(.9f).heightIn(max = 640.dp)
            .background(Color(0xE60B1628), RoundedCornerShape(22.dp))
            .border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(22.dp)).padding(24.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp)
            content()
            TvAction(closeLabel, onDismiss)
        }
    }
}

@Composable
private fun TvField(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false, initialFocus: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    if (initialFocus) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    LaunchedEffect(focused) {
        if (!focused) {
            editing = false
            keyboard?.hide()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Color.LightGray, fontSize = 14.sp)
        BasicTextField(value = value, onValueChange = onChange, readOnly = !editing, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(Color.Cyan),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
            modifier = Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged { focused = it.isFocused }
                .pointerInput(Unit) {
                    detectTapGestures {
                        editing = true
                        keyboard?.show()
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (focused && event.type == KeyEventType.KeyDown && (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                        editing = true
                        keyboard?.show()
                        true
                    } else false
                }
                .border(2.dp, if (focused) Color.Cyan else Color(0xFF536174), RoundedCornerShape(8.dp)).padding(14.dp))
    }
}

private fun subtitleAndroidColor(value: String): Int = when (value.uppercase()) {
    "YELLOW" -> AndroidColor.YELLOW
    "CYAN" -> AndroidColor.CYAN
    "GREEN" -> AndroidColor.GREEN
    else -> AndroidColor.WHITE
}
private fun time(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    val rest = seconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(java.util.Locale.US, hours, minutes, rest)
    else "%02d:%02d".format(java.util.Locale.US, minutes, rest)
}
