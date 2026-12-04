package me.jstephan.iptv.ui

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import me.jstephan.iptv.AppViewModel
import me.jstephan.iptv.R
import me.jstephan.iptv.data.GuideMerge
import me.jstephan.iptv.data.GuideStore
import me.jstephan.iptv.data.PlayerEngine
import me.jstephan.iptv.model.PlaybackRequest
import me.jstephan.iptv.player.Media3Engine
import me.jstephan.iptv.player.PlaybackEngine
import me.jstephan.iptv.player.VlcEngine
import me.jstephan.iptv.model.MediaItem as Channel

/**
 * Full-screen playback with the app's own controls (the same with Media3 and VLC). Media3 first; a stream it can't play goes
 * to VLC where it stopped. Live TV: the channel's guide, zapping (up / down on the remote, Channel +/-) and the list of channels.
 * The poster beside the title (live: the programme's, with the channel's logo on it), and a Stop button.
 * Films and episodes: deferred scrubbing, progress saved every 10 s, the next episode offered 30 s before the end.
 */
@Composable
fun PlayerScreen(model: AppViewModel, request: PlaybackRequest) {
    // A channel whose stream ends (cut by the provider) is opened again, twice at most.
    var restarts by remember(request) { mutableIntStateOf(0) }
    val engine = rememberEngine(model, request, restarts)
    EngineLifecycle(model, request, engine)
    PictureInPictureWhilePlaying()
    // A Chromecast or a DLNA TV picked while playing: it goes on there, where it was.
    LaunchedEffect(model.cast.isConnected) { if (model.cast.isConnected) model.castFromPlayer(request, engine.positionMillis) }
    val ended = stringResource(R.string.stream_ended)
    LaunchedEffect(engine.hasEnded) {
        if (!engine.hasEnded) return@LaunchedEffect
        when {
            request.isLive && restarts < MAX_LIVE_RESTARTS -> restarts++
            request.isLive -> {
                model.message = ended
                model.stopPlayback()
            }
            request.nextLabel != null -> model.playNextEpisode()
            else -> model.stopPlayback()
        }
    }
    PlayerControls(model, request, engine)
}

/**
 * The engine playing [request], and the next one when it fails, where it stopped. Media3 first, VLC when chosen in Settings
 * or for a film or episode Media3 would play without its sound (MKV, AVI…). Media3 failing goes to VLC; VLC failing on such
 * a file goes to Media3 once, whose picture without the sound beats nothing; anything else stops with the reason.
 */
@Composable
private fun rememberEngine(model: AppViewModel, request: PlaybackRequest, restarts: Int): PlaybackEngine {
    val context = LocalContext.current
    val preferred = model.settings.playerEngine
    var useVlc by remember(request) { mutableStateOf(preferred == PlayerEngine.VLC || request.prefersVlc) }
    var resumeAt by remember(request) { mutableStateOf(request.startPositionMillis) }
    var media3Fallback by remember(request) { mutableStateOf(false) }
    val engine = remember(request, useVlc, restarts) {
        val start = request.copy(startPositionMillis = resumeAt)
        if (useVlc) VlcEngine(context, start) else Media3Engine(context, start)
    }
    LaunchedEffect(engine.failure) {
        val failure = engine.failure ?: return@LaunchedEffect
        when {
            media3Fallback && !useVlc && failure == PlaybackEngine.AUDIO_UNSUPPORTED -> Unit
            !useVlc && !media3Fallback -> {
                resumeAt = engine.positionMillis
                useVlc = true
            }
            useVlc && request.prefersVlc && preferred != PlayerEngine.VLC && !media3Fallback -> {
                resumeAt = engine.positionMillis
                media3Fallback = true
                useVlc = false
            }
            else -> {
                model.message = failure
                model.stopPlayback()
            }
        }
    }
    return engine
}

/** Screen kept on, system bars hidden, position polled, progress saved, playback paused with the app. */
@Composable
private fun EngineLifecycle(model: AppViewModel, request: PlaybackRequest, engine: PlaybackEngine) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(engine) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        // On stop, not on pause: picture-in-picture pauses the activity and keeps playing.
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) engine.pause() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            model.saveProgress(request, engine.positionMillis, engine.durationMillis)
            engine.release()
            insets?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(engine) {
        var ticks = 0
        while (true) {
            engine.poll()
            delay(POLL_MILLIS)
            if (++ticks % SAVE_EVERY_TICKS == 0) model.saveProgress(request, engine.positionMillis, engine.durationMillis)
        }
    }
    val client = model.client
    LaunchedEffect(engine, client) {
        client ?: return@LaunchedEffect
        // Stalker portals cut the stream of a box that stops reporting in.
        while (true) {
            delay(KEEP_ALIVE_MILLIS)
            client.keepAlive()
        }
    }
}

/** What opens over the picture beside the controls. */
private enum class PlayerPanel { NONE, CHANNELS, TRACKS }

@Composable
private fun PlayerControls(model: AppViewModel, request: PlaybackRequest, engine: PlaybackEngine) {
    var shown by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf(PlayerPanel.NONE) }
    val focus = remember { FocusRequester() }
    val touch = remember { MutableInteractionSource() }
    val poke: () -> Unit = {
        shown = true
        interaction++
    }
    LaunchedEffect(shown, interaction, engine.isPlaying, panel) {
        if (shown && engine.isPlaying && panel == PlayerPanel.NONE) {
            delay(HIDE_AFTER_MILLIS)
            shown = false
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val isTv = LocalAppLayout.current.isTv
    BackHandler {
        when {
            panel != PlayerPanel.NONE -> panel = PlayerPanel.NONE
            // TV: Back leaves the player, as Menu does on iptv for Apple TV. Phone: it hides the controls first.
            shown && !isTv -> shown = false
            else -> model.stopPlayback()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val controlsShown = shown || panel != PlayerPanel.NONE
                val code = event.nativeKeyEvent.keyCode
                // Back goes to BackHandler: taken here as "any other key", it only showed the controls, and the player
                // never closed on a TV remote.
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return@onPreviewKeyEvent false
                if (remoteKey(code, controlsShown, request, engine, model)) return@onPreviewKeyEvent true
                // Any other key shows the controls; the first press only does that.
                val wasHidden = !shown
                poke()
                wasHidden
            }
            .clickable(interactionSource = touch, indication = null) { if (shown) shown = false else poke() },
    ) {
        if (model.isInPictureInPicture) {
            // Picture-in-picture: the picture alone, the system draws its own controls.
            EngineSurface(engine, Modifier.fillMaxSize())
            return@Box
        }
        PictureAndControls(engine, shown) {
            Overlay(
                model,
                request,
                engine,
                onPoke = poke,
                onChannels = { panel = if (panel == PlayerPanel.CHANNELS) PlayerPanel.NONE else PlayerPanel.CHANNELS },
                onTracks = { panel = PlayerPanel.TRACKS },
            )
        }
        UpNext(model, request, engine, Modifier.align(Alignment.BottomEnd))
        val channel = request.channel
        when {
            panel == PlayerPanel.TRACKS -> TracksPanel(engine, Modifier.align(Alignment.CenterEnd)) { panel = PlayerPanel.NONE }
            panel == PlayerPanel.CHANNELS && channel != null -> ChannelPicker(model, channel, Modifier.align(Alignment.CenterStart)) {
                panel = PlayerPanel.NONE
                model.play(it)
            }
        }
    }
}

/** The picture full screen with the controls over it when [shown]; on a foldable in tabletop, above the fold, controls below. */
@Composable
private fun PictureAndControls(engine: PlaybackEngine, shown: Boolean, overlay: @Composable () -> Unit) {
    val tabletop = LocalAppLayout.current.tabletopFold
    if (tabletop == null) {
        Box(Modifier.fillMaxSize()) {
            EngineSurface(engine, Modifier.fillMaxSize())
            if (engine.isBuffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
            if (shown) overlay()
        }
        return
    }
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(with(density) { tabletop.startPx.toDp() })) {
        EngineSurface(engine, Modifier.fillMaxSize())
        if (engine.isBuffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
    Box(Modifier.fillMaxSize().padding(top = with(density) { tabletop.endPx.toDp() })) { overlay() }
}

/**
 * The engine's picture. Keyed by the engine: another channel (from the list, or zapping) is a new engine, and without the key
 * Compose kept the view of the previous one, so the sound changed and the picture didn't.
 */
@Composable
private fun EngineSurface(engine: PlaybackEngine, modifier: Modifier) {
    key(engine) { engine.Surface(modifier) }
}

/** The remote: Channel +/-, and up / down with the controls hidden, zap; the media keys act. False for any other key. */
private fun remoteKey(code: Int, controlsShown: Boolean, request: PlaybackRequest, engine: PlaybackEngine, model: AppViewModel): Boolean {
    val zap = when {
        !request.isLive -> 0
        code == KeyEvent.KEYCODE_CHANNEL_UP -> -1
        code == KeyEvent.KEYCODE_CHANNEL_DOWN -> 1
        controlsShown -> 0
        code == KeyEvent.KEYCODE_DPAD_UP -> -1
        code == KeyEvent.KEYCODE_DPAD_DOWN -> 1
        else -> 0
    }
    if (zap != 0) {
        model.zap(zap)
        return true
    }
    when (code) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (engine.isPlaying) engine.pause() else engine.play()
        KeyEvent.KEYCODE_MEDIA_PLAY -> engine.play()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> engine.pause()
        else -> return false
    }
    return true
}

@Composable
private fun Overlay(
    model: AppViewModel,
    request: PlaybackRequest,
    engine: PlaybackEngine,
    onPoke: () -> Unit,
    onChannels: () -> Unit,
    onTracks: () -> Unit,
) {
    // As on iptv for Apple: what plays at the bottom, above the controls, on a shade that darkens towards the bottom of
    // the screen, so it reads over any picture; Stop and Cast alone at the top.
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = controlsShade)),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Stop: back to the page the film or the channel was started from (the system's Back does the same).
            ControlButton(R.drawable.ic_close, R.string.stop_playback) { model.stopPlayback() }
            Spacer(Modifier.weight(1f))
            CastButton(model.cast)
        }
        CenterButtons(model, request, engine, onPoke)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Thumbnail(model, request)
                Column(Modifier.weight(1f)) {
                    val channel = request.channel
                    if (channel != null) {
                        LiveInfo(channel, model.guide)
                    } else {
                        Text(
                            request.title,
                            style = MaterialTheme.typography.titleLarge.copy(shadow = overPicture),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        request.subtitle?.let {
                            Text(it, color = overlaySecondary, style = MaterialTheme.typography.bodyMedium.copy(shadow = overPicture))
                        }
                    }
                }
            }
            if (!request.isLive && engine.durationMillis > 0) SeekBar(engine, onPoke)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (request.isLive) ControlButton(R.drawable.ic_list, R.string.channels, onClick = onChannels)
                if (engine.audioTracks.size > 1 || engine.subtitleTracks.isNotEmpty()) {
                    ControlButton(R.drawable.ic_audio, R.string.tracks, onClick = onTracks)
                }
                if (engine.supportsAudioDelay) AudioDelay(engine, onPoke)
            }
        }
    }
}

/**
 * Beside what plays: the film's or series' poster; live, the programme's poster (TMDB) with the channel's logo in its bottom
 * right corner, or the logo alone when the programme has no poster.
 */
@Composable
private fun Thumbnail(model: AppViewModel, request: PlaybackRequest) {
    val channel = request.channel
    val programme = channel?.let { rememberProgrammePoster(model, it) }
    val shape = RoundedCornerShape(10.dp)
    // As on iptv for Apple: a poster half again as tall as the logo tile, larger on a TV.
    val scale = when {
        LocalAppLayout.current.isTv -> TV_THUMBNAIL_SCALE
        // A phone on its side: smaller, so the poster, the programme and the controls fit the height.
        isShortWindow() -> SHORT_THUMBNAIL_SCALE
        else -> 1f
    }
    if (channel != null && programme == null) {
        Box(Modifier.size(width = 128.dp * scale, height = 72.dp * scale).clip(shape).background(Palette.Surface, shape)) {
            Artwork(channel.posterUrl, channel.name, Modifier.fillMaxSize().padding(6.dp), ContentScale.Fit)
        }
        return
    }
    Box(Modifier.size(width = 96.dp * scale, height = 144.dp * scale)) {
        Box(Modifier.fillMaxSize().clip(shape).background(Palette.Surface, shape)) {
            Artwork(programme ?: request.artworkUrl, request.title, Modifier.fillMaxSize())
        }
        if (channel != null) {
            val badge = RoundedCornerShape(6.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(width = 48.dp * scale, height = 30.dp * scale)
                    .clip(badge)
                    .background(Palette.SurfaceHigh, badge),
            ) {
                Artwork(channel.posterUrl, channel.name, Modifier.fillMaxSize().padding(2.dp), ContentScale.Fit)
            }
        }
    }
}

/** The poster of what the channel shows now, by its title in the guide; null without a guide entry or a TMDB match. */
@Composable
private fun rememberProgrammePoster(model: AppViewModel, channel: Channel): String? {
    val clock = rememberClock()
    val (now, _) = GuideMerge.schedule(rememberGuide(channel, model.guide, clock), clock)
    return rememberProgrammeExtras(model, now?.title)?.posterUrl
}

@Composable
private fun CenterButtons(model: AppViewModel, request: PlaybackRequest, engine: PlaybackEngine, onPoke: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
        if (request.isLive) {
            ControlButton(R.drawable.ic_up, R.string.previous_channel) { model.zap(-1) }
        } else {
            ControlButton(R.drawable.ic_rewind, R.string.rewind) {
                engine.seekTo((engine.positionMillis - SKIP_MILLIS).coerceAtLeast(0))
                onPoke()
            }
        }
        ControlButton(
            if (engine.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            if (engine.isPlaying) R.string.pause else R.string.play,
            large = true,
        ) {
            if (engine.isPlaying) engine.pause() else engine.play()
            onPoke()
        }
        if (request.isLive) {
            ControlButton(R.drawable.ic_down, R.string.next_channel) { model.zap(1) }
        } else {
            ControlButton(R.drawable.ic_forward, R.string.forward) {
                engine.seekTo((engine.positionMillis + SKIP_MILLIS).coerceAtMost(engine.durationMillis))
                onPoke()
            }
        }
    }
}

@Composable
private fun ControlButton(icon: Int, label: Int, large: Boolean = false, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(if (large) 72.dp else 52.dp).background(Color.Black.copy(alpha = 0.35f), MaterialTheme.shapes.extraLarge),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(label),
            tint = Color.White,
            modifier = Modifier.size(if (large) 36.dp else 24.dp),
        )
    }
}

/** The indicator follows the finger or the remote; the player seeks once it's let go. */
@Composable
private fun SeekBar(engine: PlaybackEngine, onPoke: () -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val length = engine.durationMillis.toFloat()
    val shown = dragging ?: engine.positionMillis.toFloat()
    Slider(
        value = shown.coerceIn(0f, length),
        valueRange = 0f..length,
        onValueChange = {
            dragging = it
            onPoke()
        },
        onValueChangeFinished = {
            dragging?.let { engine.seekTo(it.toLong()) }
            dragging = null
        },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(duration(shown.toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
        Text("-${duration((length - shown).toLong())}", color = Palette.TextDim, style = MaterialTheme.typography.labelMedium)
    }
}

/** −1 s to +1 s in steps of 50 ms. */
@Composable
private fun AudioDelay(engine: PlaybackEngine, onPoke: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.ic_audio), contentDescription = stringResource(R.string.audio_delay), tint = Color.White)
        ControlButton(R.drawable.ic_rewind, R.string.audio_delay) {
            engine.setAudioDelay((engine.audioDelayMillis - AUDIO_STEP_MILLIS).coerceAtLeast(-AUDIO_MAX_MILLIS))
            onPoke()
        }
        Text(stringResource(R.string.audio_delay_value, engine.audioDelayMillis.toInt()), color = Color.White)
        ControlButton(R.drawable.ic_forward, R.string.audio_delay) {
            engine.setAudioDelay((engine.audioDelayMillis + AUDIO_STEP_MILLIS).coerceAtMost(AUDIO_MAX_MILLIS))
            onPoke()
        }
    }
}

/** "Next episode" in the last 30 s; played on its own when this one ends. */
@Composable
private fun UpNext(model: AppViewModel, request: PlaybackRequest, engine: PlaybackEngine, modifier: Modifier) {
    val label = request.nextLabel ?: return
    val remaining = engine.durationMillis - engine.positionMillis
    if (engine.durationMillis <= 0 || remaining > UP_NEXT_MILLIS) return
    Row(
        modifier
            .padding(32.dp)
            .background(Palette.Text, MaterialTheme.shapes.extraLarge)
            .clickable { model.playNextEpisode() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(R.drawable.ic_skip_next), contentDescription = null, tint = Palette.Background)
        Text("${stringResource(R.string.next_episode)} · $label", color = Palette.Background, fontWeight = FontWeight.Bold)
    }
}

/** Over the controls of a channel: what's on (NOW), how far it has gone, and what comes next (NEXT), as on iptv for Apple. */
@Composable
private fun LiveInfo(channel: Channel, guide: GuideStore?) {
    val clock = rememberClock()
    val (now, after) = GuideMerge.schedule(rememberGuide(channel, guide, clock), clock)
    val shadowed = MaterialTheme.typography.bodyMedium.copy(shadow = overPicture)
    val badge = MaterialTheme.typography.labelSmall.copy(shadow = overPicture, fontWeight = FontWeight.ExtraBold)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            channel.name,
            style = MaterialTheme.typography.titleMedium.copy(shadow = overPicture),
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
        )
        now?.let { programme ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.now_label), style = badge, color = Palette.Accent)
                Text(
                    programme.title,
                    style = MaterialTheme.typography.titleSmall.copy(shadow = overPicture),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(time(programme.startMillis), style = shadowed, color = overlaySecondary)
                LinearProgressIndicator(
                    progress = { programme.progress(clock) },
                    modifier = Modifier.widthIn(max = 260.dp).weight(1f, fill = false),
                )
                Text(time(programme.endMillis), style = shadowed, color = overlaySecondary)
            }
            programme.description?.let {
                Text(it, style = shadowed, color = overlaySecondary, maxLines = 2, modifier = Modifier.widthIn(max = 560.dp))
            }
        }
        after.firstOrNull()?.let { next ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.next_label), style = badge, color = overlaySecondary)
                Text("${time(next.startMillis)}  ${next.title}", style = shadowed, color = overlaySecondary, maxLines = 1)
            }
        }
    }
}

/** Secondary text over the video: white, a little dimmed (the app's grey was lost over bright pictures). */
private val overlaySecondary = Color.White.copy(alpha = 0.88f)

/** iptv for Apple's shade behind the controls: clear at the top, darker towards the bottom where the text is. */
private val controlsShade = arrayOf(
    0f to Color.Black.copy(alpha = 0.35f),
    0.35f to Color.Transparent,
    0.6f to Color.Black.copy(alpha = 0.65f),
    1f to Color.Black.copy(alpha = 0.88f),
)

/** A soft dark halo under text over the video. */
private val overPicture = Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 1f), blurRadius = 8f)

/** H:MM:SS or M:SS. */
fun duration(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60) else "%d:%02d".format(minutes, seconds % 60)
}

private const val MAX_LIVE_RESTARTS = 2
private const val POLL_MILLIS = 500L
private const val SAVE_EVERY_TICKS = 20
private const val KEEP_ALIVE_MILLIS = 30_000L
private const val HIDE_AFTER_MILLIS = 4_000L
private const val SKIP_MILLIS = 10_000L
private const val UP_NEXT_MILLIS = 30_000L
private const val AUDIO_STEP_MILLIS = 50L
private const val AUDIO_MAX_MILLIS = 1_000L
private const val TV_THUMBNAIL_SCALE = 1.5f
private const val SHORT_THUMBNAIL_SCALE = 0.65f
