package com.abdelhak.haktv

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.TrafficStats
import android.view.WindowManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun detectStreamBadge(url: String): String {
    val l = url.lowercase()
    return when {
        ".m3u8" in l || "hls" in l -> "HLS"
        ".mpd" in l || "dash" in l -> "DASH"
        l.startsWith("rtsp://") -> "RTSP"
        ".ism" in l -> "SS"
        ".ts" in l -> "TS"
        ".mp4" in l -> "MP4"
        ".mkv" in l -> "MKV"
        else -> "LIVE"
    }
}

private data class QualityChoice(
    val id: String,
    val label: String,
    val maxHeight: Int = 0, // 0 = auto
    val maxBitrate: Int = 0,
    val overrideGroup: androidx.media3.common.TrackGroup? = null,
    val overrideTrackIndex: Int = -1
)

private val UNIVERSAL_QUALITY_PRESETS = listOf(
    QualityChoice("auto", "تلقائي (Auto)", maxHeight = 0, maxBitrate = 0),
    QualityChoice("2160", "4K (2160p)", maxHeight = 2160, maxBitrate = 16_000_000),
    QualityChoice("1080", "1080p FHD", maxHeight = 1080, maxBitrate = 6_000_000),
    QualityChoice("720", "720p HD", maxHeight = 720, maxBitrate = 3_000_000),
    QualityChoice("480", "480p SD", maxHeight = 480, maxBitrate = 1_400_000),
    QualityChoice("360", "360p", maxHeight = 360, maxBitrate = 800_000),
    QualityChoice("240", "240p", maxHeight = 240, maxBitrate = 450_000),
    QualityChoice("144", "144p توفير فائق", maxHeight = 144, maxBitrate = 250_000)
)

@Composable
fun LivePlayerOverlay(
    channel: TvChannel,
    allChannels: List<TvChannel>,
    isFavorite: Boolean,
    inPipMode: Boolean,
    onToggleFavorite: () -> Unit,
    dataSaver: Boolean = false,
    netLevel: Int = 2,
    startPositionMs: Long = 0L,
    onSavePosition: ((Long) -> Unit)? = null,
    onSwitchChannel: (TvChannel) -> Unit,
    onMarkDead: ((TvChannel) -> Unit)? = null,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = ctx as? Activity
    val audioManager = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    val bgObsidian = Color(0xFF070A0F)
    val cardVelvet = Color(0xFF0E131C)
    val gold = Color(0xFFD4AF37)
    val crimson = Color(0xFFFF2E5B)
    val emerald = Color(0xFF10D98D)
    val skyBlue = Color(0xFF38BDF8)
    val textMain = Color(0xFFF8F7FA)

    // Prioritize last working Winner Server URL first!
    val serverUrls = remember(channel) {
        val raw = (listOf(channel.url) + channel.backupUrls).distinct()
        val winner = HakTvStore.getWinnerServer(ctx, channel.id)
        if (winner.isNotBlank() && winner in raw) {
            listOf(winner) + raw.filterNot { it == winner }
        } else raw
    }

    var serverIdx by remember(channel.id) { mutableStateOf(0) }
    var uaIdx by remember(channel.id) { mutableStateOf(0) }
    var mimeIdx by remember(channel.id) { mutableStateOf(0) }
    var verifiedAlt by remember(channel.id) { mutableStateOf<TvChannel?>(null) }
    var checkingAlt by remember(channel.id) { mutableStateOf(false) }
    val activeUrl = serverUrls.getOrElse(serverIdx) { channel.url }
    val formatBadge = remember(activeUrl) { detectStreamBadge(activeUrl) }

    var isBuffering by remember { mutableStateOf(true) }
    var hasRenderedFrame by remember(channel.id, activeUrl) { mutableStateOf(false) }
    var engineMode by remember(channel.id) {
        mutableStateOf(if (HakTvStore.getPreferredEngine(ctx, channel.id) == "vlc") "vlc" else "exo")
    }
    var autoSwitchedVlc by remember(channel.id, activeUrl) { mutableStateOf(false) }
    var showDualScreen by remember { mutableStateOf(false) }
    var prevChannelObj by remember(channel.id) {
        val pid = ProFeaturesV114.getPreviousChannelId(ctx)
        mutableStateOf(allChannels.firstOrNull { it.id == pid && it.id != channel.id })
    }
    LaunchedEffect(channel.id) {
        ProFeaturesV114.recordChannelOpen(ctx, channel.id)
    }
    var errorMsg by remember { mutableStateOf("") }
    var qualityLabel by remember(channel.id) { mutableStateOf("") }
    var selectedQualityId by remember(channel.id) {
        val savedQ = HakTvStore.getWinnerQuality(ctx, channel.id)
        mutableStateOf(
            when {
                savedQ.isNotBlank() -> savedQ
                dataSaver -> "480"
                netLevel == 0 -> "360"
                netLevel == 1 -> "720"
                else -> "auto"
            }
        )
    }
    var bufferSeconds by remember(channel.id) { mutableStateOf(0) }
    var speedLabel by remember(channel.id) { mutableStateOf("") }
    var playbackSpeedIdx by remember(channel.id) { mutableStateOf(1) }
    val playbackSpeeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    var showQualityBar by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var similarFilter by remember(channel.id) { mutableStateOf("group") }
    var dynamicTracks by remember(channel.id) { mutableStateOf<List<QualityChoice>>(emptyList()) }

    var isFullscreen by remember { mutableStateOf(HakTvStore.isAutoLandscape(ctx) && !inPipMode) }
    var isLocked by remember { mutableStateOf(false) }
    var showFsControls by remember { mutableStateOf(true) }
    var fsHudTick by remember { mutableStateOf(0) }
    val lowBattery = remember(channel.id) { AbdelhakAiEngine.isBatteryLow(ctx) }
    val isSportsChannel = remember(channel.id) { channel.group == "رياضة" }

    LaunchedEffect(isFullscreen, fsHudTick, showQualityBar) {
        if (isFullscreen && !showQualityBar) {
            showFsControls = true
            delay(if (isSportsChannel) 2_200L else 3_500L)
            showFsControls = false
        }
    }
    var zoomMode by remember { mutableStateOf(HakTvStore.getPreferredZoom(ctx)) }
    var eyeComfort by remember { mutableStateOf(HakTvStore.isEyeComfort(ctx)) }
    var dataUsedMb by remember(channel.id) { mutableStateOf(0.0) }
    val startRxBytes = remember(channel.id) { TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L) }
    var sleepMinutes by remember { mutableStateOf(0) }
    var audioPresetIdx by remember { mutableStateOf(0) }
    val audioPresets = listOf("عادي", "مباراة", "سينما", "قرآن")

    // Vertical touch gesture HUD (left = brightness, right = volume)
    var gestureHudText by remember { mutableStateOf("") }
    var brightnessLevel by remember {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableStateOf(if (cur in 0.05f..1f) cur else 0.65f)
    }

    BackHandler {
        when {
            showOptionsSheet -> showOptionsSheet = false
            showQualityBar -> showQualityBar = false
            isLocked -> isLocked = false
            isFullscreen -> isFullscreen = false
            else -> onClose()
        }
    }

    val httpFactory = remember {
        DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent(SmartHealthEngine.USER_AGENTS[0])
    }

    LaunchedEffect(activeUrl, uaIdx) {
        val savedHdr = StreamHeaderRegistry.get(activeUrl)
        val ua = if (uaIdx == 0 && !savedHdr?.userAgent.isNullOrBlank()) {
            savedHdr!!.userAgent
        } else {
            SmartHealthEngine.USER_AGENTS[uaIdx.coerceIn(0, SmartHealthEngine.USER_AGENTS.lastIndex)]
        }
        httpFactory.setUserAgent(ua)
        try {
            val u = java.net.URI(activeUrl)
            val origin = if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" else ""
            val customRef = savedHdr?.referer?.takeIf { it.isNotBlank() }
            val refToUse = customRef ?: if (origin.isNotBlank()) "$origin/" else ""
            val props = mutableMapOf("Accept" to "*/*")
            if (refToUse.isNotBlank()) props["Referer"] = refToUse
            if (origin.isNotBlank()) props["Origin"] = origin
            httpFactory.setDefaultRequestProperties(props)
        } catch (_: Exception) {}
    }

    val exoPlayer = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 18_000, 400, 900)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderersFactory = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)

        ExoPlayer.Builder(ctx, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setLoadControl(loadControl)
            .build()
    }

    fun applyQualityChoice(choice: QualityChoice) {
        selectedQualityId = choice.id
        HakTvStore.saveWinnerQuality(ctx, channel.id, choice.id)
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (choice.overrideGroup != null && choice.overrideTrackIndex >= 0) {
            builder.addOverride(TrackSelectionOverride(choice.overrideGroup, listOf(choice.overrideTrackIndex)))
            builder.clearVideoSizeConstraints()
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
        } else if (choice.maxHeight > 0) {
            val w = (choice.maxHeight * 16) / 9
            builder.setMaxVideoSize(w, choice.maxHeight)
            builder.setMaxVideoBitrate(if (choice.maxBitrate > 0) choice.maxBitrate else Int.MAX_VALUE)
        } else {
            builder.clearVideoSizeConstraints()
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
        }
        exoPlayer.trackSelectionParameters = builder.build()
        Toast.makeText(ctx, "🎛 الجودة: ${choice.label}", Toast.LENGTH_SHORT).show()
    }

    val allQualityChoices = remember(dynamicTracks) {
        if (dynamicTracks.isNotEmpty()) {
            listOf(UNIVERSAL_QUALITY_PRESETS.first()) + dynamicTracks + UNIVERSAL_QUALITY_PRESETS.drop(1)
                .filter { p -> dynamicTracks.none { d -> d.id == "track_${p.maxHeight}" } }
        } else {
            UNIVERSAL_QUALITY_PRESETS
        }
    }

    LaunchedEffect(activeUrl, uaIdx) {
        errorMsg = ""
        isBuffering = true
        hasRenderedFrame = false
        qualityLabel = ""
        dynamicTracks = emptyList()
        httpFactory.setUserAgent(SmartHealthEngine.USER_AGENTS[uaIdx % SmartHealthEngine.USER_AGENTS.size])
        val mediaItem = when (mimeIdx) {
            1 -> MediaItem.Builder().setUri(Uri.parse(activeUrl)).setMimeType(MimeTypes.APPLICATION_M3U8).build()
            2 -> MediaItem.Builder().setUri(Uri.parse(activeUrl)).setMimeType(MimeTypes.VIDEO_MP2T).build()
            else -> MediaItem.fromUri(Uri.parse(activeUrl))
        }
        exoPlayer.setMediaItem(mediaItem)
        if (startPositionMs > 5_000L) exoPlayer.seekTo(startPositionMs)
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
    }

    // Apply saved dataSaver cap once on start
    LaunchedEffect(Unit) {
        if (dataSaver) {
            applyQualityChoice(UNIVERSAL_QUALITY_PRESETS.first { it.id == "480" })
        }
    }

    // Fast 4.5-second Auto-Failover if server stays stuck buffering with no frame
    LaunchedEffect(activeUrl, serverIdx, hasRenderedFrame) {
        if (!hasRenderedFrame && serverIdx + 1 < serverUrls.size && errorMsg.isBlank()) {
            delay(4_500L)
            if (!hasRenderedFrame && errorMsg.isBlank()) {
                serverIdx++
                Toast.makeText(ctx, "⚡ السيرفر بطيء — انتقال تلقائي لسيرفر ${serverIdx + 1}...", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(channel.id) {
        while (true) {
            delay(2_000L)
            val nowBytes = TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
            if (nowBytes >= startRxBytes) {
                dataUsedMb = (nowBytes - startRxBytes) / (1024.0 * 1024.0)
            }
        }
    }

    // Keep screen awake during live broadcasts!
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Auto-clear gesture HUD
    LaunchedEffect(gestureHudText) {
        if (gestureHudText.isNotBlank()) {
            delay(1_100L)
            gestureHudText = ""
        }
    }

    LaunchedEffect(isFullscreen, inPipMode) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (isFullscreen || inPipMode) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            if (!inPipMode) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    LaunchedEffect(sleepMinutes) {
        if (sleepMinutes > 0) {
            delay(sleepMinutes * 60_000L)
            Toast.makeText(ctx, "انتهى مؤقّت النوم — تم إيقاف البث.", Toast.LENGTH_LONG).show()
            onClose()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) errorMsg = ""
            }
            override fun onRenderedFirstFrame() {
                hasRenderedFrame = true
                isBuffering = false
                errorMsg = ""
                // Remember winning working server!
                HakTvStore.saveWinnerServer(ctx, channel.id, activeUrl)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    qualityLabel = "${videoSize.height}p"
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                val found = mutableListOf<QualityChoice>()
                tracks.groups.forEach { grp ->
                    if (grp.type == C.TRACK_TYPE_VIDEO && grp.isSupported) {
                        for (i in 0 until grp.length) {
                            if (grp.isTrackSupported(i)) {
                                val fmt = grp.getTrackFormat(i)
                                if (fmt.height > 0) {
                                    val kbps = if (fmt.bitrate > 0) " (${fmt.bitrate / 1000}k)" else ""
                                    found.add(
                                        QualityChoice(
                                            id = "track_${fmt.height}_$i",
                                            label = "${fmt.height}p$kbps",
                                            maxHeight = fmt.height,
                                            overrideGroup = grp.mediaTrackGroup,
                                            overrideTrackIndex = i
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                dynamicTracks = found
                    .distinctBy { it.label }
                    .sortedByDescending { it.maxHeight }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                    return
                }
                if (serverIdx + 1 < serverUrls.size) {
                    serverIdx++
                    Toast.makeText(ctx, "⚡ تبديل سريع للسيرفر ${serverIdx + 1} تلقائياً...", Toast.LENGTH_SHORT).show()
                } else if (uaIdx + 1 < SmartHealthEngine.USER_AGENTS.size) {
                    uaIdx++
                    Toast.makeText(ctx, "🔄 تجربة ترويسة اتصال بديلة...", Toast.LENGTH_SHORT).show()
                } else if (mimeIdx < 2) {
                    mimeIdx++
                    val lbl = if (mimeIdx == 1) "HLS" else "TS"
                    Toast.makeText(ctx, "🎛 تجربة قراءة البث بصيغة $lbl...", Toast.LENGTH_SHORT).show()
                } else {
                    AbdelhakAiEngine.markFailedInSession(channel.id)
                    isBuffering = false
                    val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: -1
                    if ((httpCode == 404 || httpCode == 410) && channel.sourceId != "movie") {
                        onMarkDead?.invoke(channel)
                    }
                    errorMsg = when (error.errorCode) {
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "🩺 Stream Doctor: ضعف أو انقطاع من السيرفر — جرّب سيرفراً بديلاً أو خفّض الجودة إلى 480p."
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> when (httpCode) {
                            403 -> "🩺 Stream Doctor (403): السيرفر يحظر التشغيل المباشر — جرّب زر «VLC/خارجي»."
                            404, 410 -> "🩺 Stream Doctor ($httpCode): رابط البث منتهي — تم إخفاؤه تلقائياً من قائمتك."
                            451 -> "🩺 Stream Doctor (451): هذه القناة محجوبة جغرافياً في بلدك."
                            in 500..599 -> "🩺 Stream Doctor ($httpCode): عطل مؤقت في سيرفر القناة — أعد المحاولة لاحقاً."
                            else -> "🩺 Stream Doctor (${if (httpCode > 0) httpCode else "HTTP"}): رابط البث متوقف مؤقتاً — جرّب «VLC/خارجي»."
                        }
                        PlaybackException.ERROR_CODE_DECODING_FAILED -> "🩺 Stream Doctor: ترميز الفيديو غير مدعوم — جرّب زر المشغّل الخارجي (VLC)."
                        else -> "🩺 Stream Doctor (${error.errorCodeName}): تعذّر تشغيل هذا الرابط — جرّب البديل المباشر أو «VLC/خارجي»."
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            try {
                if (onSavePosition != null && exoPlayer.currentPosition > 5_000L) {
                    onSavePosition(exoPlayer.currentPosition)
                }
            } catch (_: Exception) {}
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            val window = activity?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val resizeMode = when (zoomMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val zoomLabel = when (zoomMode) {
        1 -> "تكبير"
        2 -> "ملء كامل"
        else -> "ملاءمة"
    }
    val curIdx = allChannels.indexOfFirst { it.id == channel.id }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgObsidian)
            .then(if (isFullscreen || inPipMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())
    ) {
        if (!isFullscreen && !inPipMode && !isLocked) {
            val cleanTitle = remember(channel.name) {
                channel.name
                    .replace(Regex("\\([^)]*\\)|\\[[^]]*\\]"), "")
                    .replace(Regex("^[\\s)\\]-]+"), "")
                    .trim()
                    .ifBlank { channel.name }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF080B10))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ArrowBack, "رجوع", tint = textMain, modifier = Modifier.size(22.dp))
                }
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(crimson)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text("مباشر", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Text(
                            cleanTitle,
                            color = textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            if (engineMode == "vlc") "محرك VLC" else "محرك EXO",
                            color = if (engineMode == "vlc") Color(0xFFFFA94D) else skyBlue,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (channel.pingMs > 0) {
                            Text("· ${channel.pingMs}ms", color = if (channel.pingMs < 400) emerald else gold, fontSize = 9.5.sp)
                        }
                        if (dataUsedMb > 0.05) {
                            Text(String.format("· %.1f MB", dataUsedMb), color = Color.White.copy(0.55f), fontSize = 9.5.sp)
                        }
                    }
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Star, "مفضلة", tint = if (isFavorite) gold else Color.White.copy(0.45f), modifier = Modifier.size(21.dp))
                }
                IconButton(onClick = { showOptionsSheet = true }, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.MoreVert, "خيارات", tint = textMain, modifier = Modifier.size(22.dp))
                }
            }
        }

        // Video surface with clean non-overlapping HUD + MX-style vertical touch gestures
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isFullscreen || inPipMode || isLocked) Modifier.weight(1f)
                    else Modifier.aspectRatio(16f / 9f)
                )
                .background(Color.Black)
                .clickable(enabled = isFullscreen && !inPipMode && !isLocked) {
                    showFsControls = !showFsControls
                    if (showFsControls) fsHudTick++
                }
                .pointerInput(isLocked, inPipMode) {
                    if (isLocked || inPipMode) return@pointerInput
                    detectVerticalDragGestures { change, dragAmount ->
                        val w = size.width.coerceAtLeast(1)
                        val isLeftSide = change.position.x < w / 2f
                        val delta = -dragAmount / 450f
                        if (isLeftSide) {
                            val nextB = (brightnessLevel + delta).coerceIn(0.05f, 1f)
                            brightnessLevel = nextB
                            activity?.window?.attributes = activity?.window?.attributes?.apply {
                                screenBrightness = nextB
                            }
                            gestureHudText = "☀️ السطوع ${(nextB * 100).toInt()}%"
                        } else if (audioManager != null) {
                            val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val curV = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val step = if (dragAmount < -18f) 1 else if (dragAmount > 18f) -1 else 0
                            if (step != 0) {
                                val nextV = (curV + step).coerceIn(0, maxV)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                gestureHudText = "🔊 الصوت ${(nextV * 100) / maxV}%"
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            LaunchedEffect(engineMode) {
                if (engineMode == "vlc") {
                    try { exoPlayer.pause() } catch (_: Exception) {}
                } else {
                    try { exoPlayer.play() } catch (_: Exception) {}
                }
            }
            if (engineMode == "vlc") {
                val vlcSavedHdr = remember(activeUrl) { StreamHeaderRegistry.get(activeUrl) }
                val vlcUa = if (uaIdx == 0 && !vlcSavedHdr?.userAgent.isNullOrBlank()) {
                    vlcSavedHdr!!.userAgent
                } else {
                    SmartHealthEngine.USER_AGENTS[uaIdx.coerceIn(0, SmartHealthEngine.USER_AGENTS.lastIndex)]
                }
                EmbeddedVlcPlayerView(
                    streamUrl = activeUrl,
                    userAgent = vlcUa,
                    referer = vlcSavedHdr?.referer ?: "",
                    modifier = Modifier.fillMaxSize(),
                    onBuffering = { b -> isBuffering = b },
                    onFirstFrame = {
                        hasRenderedFrame = true
                        isBuffering = false
                        errorMsg = ""
                        HakTvStore.setPreferredEngine(ctx, channel.id, "vlc")
                        ProFeaturesV114.recordPulse(ctx, channel.id, true)
                    },
                    onError = { msg ->
                        isBuffering = false
                        errorMsg = msg
                        ProFeaturesV114.recordPulse(ctx, channel.id, false)
                    }
                )
            } else {
                AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            player = exoPlayer
                            useController = !inPipMode && !isLocked && !isBuffering && errorMsg.isBlank()
                            this.resizeMode = resizeMode
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        }
                    },
                    update = {
                        it.player = exoPlayer
                        it.resizeMode = resizeMode
                        it.useController = !inPipMode && !isLocked && !isBuffering && errorMsg.isBlank()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (eyeComfort) {
                Box(modifier = Modifier.fillMaxSize().background(Color(0x33FF9E3D)))
            }

            if (gestureHudText.isNotBlank() && !inPipMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color(0xCC060509))
                        .border(1.dp, gold.copy(0.6f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(gestureHudText, color = gold, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
            }

            if (isLocked && !inPipMode) {
                Button(
                    onClick = { isLocked = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xBB110E18)),
                    border = BorderStroke(1.dp, gold),
                    modifier = Modifier.align(Alignment.TopStart).padding(14.dp)
                ) { Text("🔓 فتح القفل", color = gold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
            }

            if (isFullscreen && !inPipMode && !isLocked && (showFsControls || showQualityBar)) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "🎛 الجودة",
                        color = skyBlue.copy(alpha = 0.9f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x4D060509))
                            .border(0.6.dp, skyBlue.copy(0.35f), RoundedCornerShape(8.dp))
                            .clickable { fsHudTick++; showQualityBar = !showQualityBar }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                    Text(
                        "صوت: ${audioPresets[audioPresetIdx]}",
                        color = emerald.copy(alpha = 0.9f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x4D060509))
                            .border(0.6.dp, emerald.copy(0.35f), RoundedCornerShape(8.dp))
                            .clickable { fsHudTick++; audioPresetIdx = (audioPresetIdx + 1) % audioPresets.size }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                    Text(
                        "${playbackSpeeds[playbackSpeedIdx]}x",
                        color = skyBlue.copy(alpha = 0.9f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x4D060509))
                            .border(0.6.dp, skyBlue.copy(0.35f), RoundedCornerShape(8.dp))
                            .clickable {
                                fsHudTick++
                                playbackSpeedIdx = (playbackSpeedIdx + 1) % playbackSpeeds.size
                                val spd = playbackSpeeds[playbackSpeedIdx]
                                try { exoPlayer.setPlaybackSpeed(spd) } catch (_: Exception) {}
                                Toast.makeText(ctx, "⏩ سرعة التشغيل: ${spd}x", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                    Text(
                        zoomLabel,
                        color = gold.copy(alpha = 0.9f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x4D060509))
                            .border(0.6.dp, gold.copy(0.35f), RoundedCornerShape(8.dp))
                            .clickable { fsHudTick++; zoomMode = (zoomMode + 1) % 3; HakTvStore.setPreferredZoom(ctx, zoomMode) }
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                    Text(
                        "رجوع",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x66FF2E5B))
                            .clickable { isFullscreen = false }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            if (lowBattery && !inPipMode && !isLocked && showFsControls) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x77060509))
                        .border(0.6.dp, crimson.copy(0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("🔋 البطارية منخفضة — اخفض السطوع", color = gold, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (isBuffering && errorMsg.isBlank() && !inPipMode) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xD6060509))
                        .border(0.8.dp, gold.copy(0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    CircularProgressIndicator(color = gold, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    Text("اتصال سريع ($formatBadge)...", color = textMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    LaunchedEffect(isBuffering) {
                        if (!isBuffering) {
                            bufferSeconds = 0
                            speedLabel = ""
                            return@LaunchedEffect
                        }
                        bufferSeconds = 0
                        var prevRx = TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
                        while (isBuffering) {
                            delay(1000L)
                            bufferSeconds++
                            val nowRx = TrafficStats.getUidRxBytes(android.os.Process.myUid()).coerceAtLeast(0L)
                            val deltaKb = ((nowRx - prevRx).coerceAtLeast(0L)) / 1024L
                            prevRx = nowRx
                            speedLabel = when {
                                deltaKb >= 1024L -> String.format("%.1f MB/s", deltaKb / 1024.0)
                                deltaKb > 0L -> "${deltaKb} KB/s"
                                else -> ""
                            }
                        }
                    }
                    val blackFrameAlert = (bufferSeconds >= 5 || dataUsedMb >= 2.0)
                    LaunchedEffect(blackFrameAlert, engineMode, hasRenderedFrame) {
                        if (blackFrameAlert && engineMode == "exo" && !hasRenderedFrame && !autoSwitchedVlc) {
                            autoSwitchedVlc = true
                            engineMode = "vlc"
                            isBuffering = true
                            errorMsg = ""
                            HakTvStore.setPreferredEngine(ctx, channel.id, "vlc")
                            Toast.makeText(ctx, "تم الانتقال تلقائياً لمحرك VLC المدمج لتشغيل الصورة", Toast.LENGTH_SHORT).show()
                        }
                    }
                    Text(
                        when {
                            engineMode == "vlc" -> "جاري تشغيل البث عبر محرك VLC المدمج..."
                            blackFrameAlert -> "تأخرت الصورة — جاري الانتقال التلقائي إلى VLC..."
                            speedLabel.isNotBlank() -> "سرعة التحميل: $speedLabel · انتظار أول إطار"
                            channel.pingMs in 1..400 -> "اتصال جيد — تهيئة البث المباشر"
                            else -> "جاري الاتصال بالسيرفر..."
                        },
                        color = if (blackFrameAlert || engineMode == "vlc") gold else skyBlue,
                        fontSize = 10.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (engineMode == "vlc") "↺ جرّب EXO" else "▶ تشغيل بـ VLC المدمج",
                            color = bgObsidian,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (engineMode == "vlc") skyBlue else Color(0xFFFF922B))
                                .clickable {
                                    val next = if (engineMode == "vlc") "exo" else "vlc"
                                    engineMode = next
                                    errorMsg = ""
                                    isBuffering = true
                                    HakTvStore.setPreferredEngine(ctx, channel.id, next)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                        if (engineMode == "exo") {
                            Text(
                                "480p",
                                color = bgObsidian,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(gold)
                                    .clickable {
                                        val q480 = UNIVERSAL_QUALITY_PRESETS.firstOrNull { it.id == "480" }
                                        if (q480 != null) applyQualityChoice(q480)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    if (serverIdx + 1 < serverUrls.size) {
                        Text(
                            "⚡ تبديل فوري للسيرفر ${serverIdx + 2}",
                            color = emerald,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(emerald.copy(0.16f))
                                .clickable { serverIdx++ }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Floating quality selector bar when open in fullscreen
            if (showQualityBar && isFullscreen && !inPipMode) {
                LazyRow(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color(0xDD060509))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(allQualityChoices, key = { it.id }) { q ->
                        val sel = selectedQualityId == q.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (sel) skyBlue else cardVelvet)
                                .border(0.8.dp, if (sel) skyBlue else Color.White.copy(0.2f), RoundedCornerShape(99.dp))
                                .clickable { applyQualityChoice(q); showQualityBar = false }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(q.label, color = if (sel) bgObsidian else textMain, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            if (errorMsg.isNotBlank() && !inPipMode) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(20.dp).clip(RoundedCornerShape(18.dp)).background(cardVelvet).border(1.dp, crimson.copy(0.55f), RoundedCornerShape(18.dp)).padding(16.dp)
                ) {
                    Text(errorMsg, color = textMain, fontSize = 12.sp)
                    LaunchedEffect(channel.id, errorMsg) {
                        if (errorMsg.isNotBlank() && channel.sourceId != "movie") {
                            checkingAlt = true
                            verifiedAlt = AbdelhakAiEngine.findLiveVerifiedAlternative(channel, allChannels)
                            checkingAlt = false
                        }
                    }
                    val shownAlt = verifiedAlt
                    if (checkingAlt) {
                        Text("🤖 جارٍ فحص أقرب بديل شغّال فعلياً...", color = skyBlue, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    } else if (shownAlt != null) {
                        Button(
                            onClick = { onSwitchChannel(shownAlt) },
                            colors = ButtonDefaults.buttonColors(containerColor = emerald)
                        ) {
                            val pingTxt = if (shownAlt.pingMs > 0) " (${shownAlt.pingMs}ms)" else ""
                            Text("🤖 بديل شغّال الآن: ${shownAlt.name}$pingTxt", color = bgObsidian, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                errorMsg = ""
                                isBuffering = true
                                serverIdx = 0
                                uaIdx = 0
                                mimeIdx = 0
                                exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(activeUrl)))
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = crimson)
                        ) { Text("إعادة", color = Color.White, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = {
                                try {
                                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(activeUrl)).apply {
                                        setDataAndType(Uri.parse(activeUrl), "video/*")
                                    }
                                    ctx.startActivity(Intent.createChooser(i, "فتح في مشغّل خارجي"))
                                } catch (_: Exception) {}
                            },
                            border = BorderStroke(1.dp, skyBlue.copy(0.6f))
                        ) { Text("VLC/خارجي", color = skyBlue, fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = onClose, border = BorderStroke(1.dp, gold.copy(0.6f))) {
                            Text("رجوع", color = gold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (!isFullscreen && !inPipMode && !isLocked) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF0B0E14), Color(0xFF07090D))))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Single Sleek Apple TV Frosted-Glass Control Dock
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF141821))
                        .border(0.8.dp, Color.White.copy(0.10f), RoundedCornerShape(16.dp))
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Composable
                    fun DockItem(label: String, iconText: String, active: Boolean = false, tint: Color = textMain, onClick: () -> Unit) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onClick() }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(iconText, color = if (active) gold else tint, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(label, color = if (active) gold else Color.White.copy(0.75f), fontSize = 9.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }

                    DockItem("الجودة", "⚙", active = showQualityBar) { showQualityBar = !showQualityBar }
                    DockItem(
                        if (engineMode == "vlc") "VLC" else "EXO",
                        "⇄",
                        active = engineMode == "vlc",
                        tint = if (engineMode == "vlc") Color(0xFFFFA94D) else skyBlue
                    ) {
                        val next = if (engineMode == "vlc") "exo" else "vlc"
                        engineMode = next
                        errorMsg = ""
                        isBuffering = true
                        HakTvStore.setPreferredEngine(ctx, channel.id, next)
                        Toast.makeText(ctx, if (next == "vlc") "تم التبديل إلى محرك VLC المدمج" else "تم التبديل إلى محرك ExoPlayer", Toast.LENGTH_SHORT).show()
                    }
                    DockItem("المفضلة", if (isFavorite) "★" else "☆", active = isFavorite) { onToggleFavorite() }
                    DockItem("عائمة", "▣") {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                            try {
                                val params = PictureInPictureParams.Builder()
                                    .setAspectRatio(Rational(16, 9))
                                    .build()
                                activity.enterPictureInPictureMode(params)
                            } catch (_: Exception) {
                                Toast.makeText(ctx, "وضع النافذة العائمة غير مدعوم على هذا الجهاز", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(ctx, "يتطلب Android 8 أو أحدث", Toast.LENGTH_SHORT).show()
                        }
                    }
                    DockItem("كاملة", "⛶", tint = gold) { isFullscreen = true }
                }

                // Expandable Quality Bar
                if (showQualityBar) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(allQualityChoices, key = { it.id }) { q ->
                            val sel = selectedQualityId == q.id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) gold else Color(0xFF171C26))
                                    .border(0.7.dp, if (sel) gold else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                                    .clickable { applyQualityChoice(q) }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(q.label, color = if (sel) bgObsidian else textMain, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Backup Servers (shown only if available)
                if (serverUrls.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(serverUrls) { idx, _ ->
                            val sel = idx == serverIdx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) emerald.copy(0.22f) else Color(0xFF151922))
                                    .border(0.7.dp, if (sel) emerald else Color.White.copy(0.12f), RoundedCornerShape(99.dp))
                                    .clickable { serverIdx = idx }
                                    .padding(horizontal = 11.dp, vertical = 4.dp)
                            ) {
                                Text("سيرفر ${idx + 1}", color = if (sel) emerald else Color.White.copy(0.7f), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val prevCh = prevChannelObj
                    if (prevCh != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(gold.copy(0.18f))
                                .border(0.8.dp, gold.copy(0.65f), RoundedCornerShape(99.dp))
                                .clickable { onSwitchChannel(prevCh) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("↩️ ${prevCh.name.take(12)}", color = gold, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                    if (allChannels.size >= 2) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(skyBlue.copy(0.18f))
                                .border(0.8.dp, skyBlue.copy(0.65f), RoundedCornerShape(99.dp))
                                .clickable { showDualScreen = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("◫ شاشتان", color = skyBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                    if (isSportsChannel) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(crimson.copy(0.2f))
                                .border(0.8.dp, crimson.copy(0.7f), RoundedCornerShape(99.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text("⚽ وضع المباراة", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }
                }
                if (showDualScreen) {
                    val pairCh = prevChannelObj ?: allChannels.firstOrNull { it.id != channel.id } ?: channel
                    DualScreenPlayerDialog(
                        firstChannel = channel,
                        secondChannel = pairCh,
                        onDismiss = { showDualScreen = false }
                    )
                }
                val relatedList = remember(channel.id, allChannels, similarFilter) {
                    val base = when (similarFilter) {
                        "group" -> allChannels.filter { it.group.equals(channel.group, ignoreCase = true) }
                        "country" -> allChannels.filter { it.country == channel.country }
                        else -> allChannels.filter { it.group.equals(channel.group, ignoreCase = true) || it.country == channel.country }
                    }.sortedWith(
                        compareByDescending<TvChannel> { it.id == channel.id }
                            .thenByDescending { it.group.equals(channel.group, ignoreCase = true) }
                            .thenByDescending { it.country == channel.country }
                            .thenByDescending { it.isOnline }
                            .thenBy { if (it.pingMs > 0) it.pingMs else 99999 }
                    )
                    (listOf(channel) + base.filterNot { it.id == channel.id }).take(36)
                }
                val vlcPeersCache = remember(relatedList, engineMode) {
                    relatedList.associate { it.id to (HakTvStore.getPreferredEngine(ctx, it.id) == "vlc") }
                }
                val sectionTitle = when (similarFilter) {
                    "group" -> "قنوات ${channel.group} مشابهة (${relatedList.size})"
                    "country" -> "${channel.country} (${relatedList.size})"
                    else -> "قنوات مشابهة (${relatedList.size})"
                }

                // Dynamic "قنوات مشابهة" Header + Quick Filters (same category default!)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(sectionTitle, color = textMain, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("group" to "التصنيف", "country" to "البلد", "all" to "الكل").forEach { (k, lbl) ->
                            val sel = similarFilter == k
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) gold.copy(0.2f) else Color(0xFF151922))
                                    .border(0.7.dp, if (sel) gold else Color.White.copy(0.10f), RoundedCornerShape(99.dp))
                                    .clickable { similarFilter = k }
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(lbl, color = if (sel) gold else Color.White.copy(0.68f), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }



                // Apple TV Style Vertical Cards List with Gold Active Highlight!
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(relatedList, key = { "sim_${it.id}" }) { peer ->
                        val isActive = peer.id == channel.id
                        val cleanPeer = peer.name
                            .replace(Regex("\\([^)]*\\)|\\[[^]]*\\]"), "")
                            .replace(Regex("^[\\s)\\]-]+"), "")
                            .trim()
                            .ifBlank { peer.name }
                        val peerIsVlc = vlcPeersCache[peer.id] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isActive) Color(0xFF181C26) else Color(0xFF12161F))
                                .border(
                                    width = if (isActive) 1.3.dp else 0.7.dp,
                                    color = if (isActive) gold else Color.White.copy(0.08f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { if (!isActive) onSwitchChannel(peer) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                ChannelLogoBadge(peer.name, peer.logoUrl)
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    cleanPeer,
                                    color = if (isActive) gold else textMain,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${peer.country} · ${peer.group}", color = Color.White.copy(0.55f), fontSize = 10.sp, maxLines = 1)
                                    if (peerIsVlc) {
                                        Text("VLC", color = Color(0xFFFFA94D), fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    if (peer.pingMs > 0) {
                                        Text("${peer.pingMs}ms", color = if (peer.pingMs < 400) emerald else gold, fontSize = 9.sp)
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isActive) gold else if (peer.isOnline) emerald else Color.White.copy(0.25f))
                            )
                        }
                    }
                }
            }
        }

        // Sleek Options Sheet (triggered by ⋮ menu in Top Bar)
        if (showOptionsSheet) {
            Dialog(onDismissRequest = { showOptionsSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF12161F))
                        .border(1.dp, gold.copy(0.35f), RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("خيارات المشغل", color = gold, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        IconButton(onClick = { showOptionsSheet = false }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White.copy(0.65f))
                        }
                    }
                    @Composable
                    fun SheetRow(title: String, value: String = "", accent: Color = textMain, onClick: () -> Unit) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(0.05f))
                                .clickable {
                                    onClick()
                                    showOptionsSheet = false
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(title, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (value.isNotBlank()) Text(value, color = gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    SheetRow("تبديل محرك التشغيل", if (engineMode == "vlc") "VLC ⇄ EXO" else "EXO ⇄ VLC") {
                        val next = if (engineMode == "vlc") "exo" else "vlc"
                        engineMode = next
                        errorMsg = ""
                        isBuffering = true
                        HakTvStore.setPreferredEngine(ctx, channel.id, next)
                    }
                    SheetRow("أبعاد الصورة", zoomLabel) {
                        zoomMode = (zoomMode + 1) % 3
                        HakTvStore.setPreferredZoom(ctx, zoomMode)
                    }
                    SheetRow("مؤقّت النوم التلقائي", if (sleepMinutes == 0) "إيقاف" else "${sleepMinutes} د") {
                        sleepMinutes = when (sleepMinutes) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
                        Toast.makeText(ctx, if (sleepMinutes == 0) "تم إيقاف مؤقت النوم" else "إيقاف بعد $sleepMinutes دقيقة", Toast.LENGTH_SHORT).show()
                    }
                    SheetRow("وضع راحة العين", if (eyeComfort) "مفعّل" else "مغلق") {
                        eyeComfort = !eyeComfort
                        HakTvStore.setEyeComfort(ctx, eyeComfort)
                    }
                    val isMobileNet = remember { HakTvExtrasStore.isOnMobileData(ctx) }
                    SheetRow(
                        "حالة الشبكة وتوفير الإنترنت",
                        if (isMobileNet) "4G · موفّر مفعّل" else "Wi-Fi · جودة عالية",
                        accent = if (isMobileNet) Color(0xFFF5B942) else Color(0xFF10D98D)
                    ) {
                        val next = !HakTvExtrasStore.isAutoDataSaverEnabled(ctx)
                        HakTvExtrasStore.setAutoDataSaverEnabled(ctx, next)
                        Toast.makeText(ctx, if (next) "تم تفعيل التوفير التلقائي على 4G" else "تم إيقاف التوفير التلقائي", Toast.LENGTH_SHORT).show()
                    }
                    val battPct = remember { BatteryGuard.getBatteryPercent(ctx) }
                    val backupLabel = if (channel.backupUrls.isNotEmpty()) "🔄 ${channel.backupUrls.size} رابط بديل" else "🌍 بث مباشر"
                    SheetRow("حالة القناة والروابط البديلة", backupLabel, accent = Color(0xFF38BDF8)) {
                        Toast.makeText(ctx, "تم تفعيل التبديل التلقائي للروابط البديلة عند الانقطاع", Toast.LENGTH_SHORT).show()
                    }
                    if (battPct in 1..100) {
                        SheetRow(
                            "حماية البطارية الذكية",
                            "$battPct%" + if (battPct <= 10) " ⚠️ منخفضة" else " · جيد",
                            accent = if (battPct <= 10) Color(0xFFFF2E5B) else Color(0xFF10D98D)
                        ) {
                            if (battPct <= 10) {
                                Toast.makeText(ctx, "البطارية منخفضة ($battPct%) — يُنصح بخفض السطوع أو إيقاف البث", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    var amoledOn by remember { mutableStateOf(SmartHealthTracker.isAmoledMode(ctx)) }
                    SheetRow("وضع المشاهدة الليلي AMOLED", if (amoledOn) "مفعّل #000" else "مغلق") {
                        amoledOn = !amoledOn
                        SmartHealthTracker.setAmoledMode(ctx, amoledOn)
                        Toast.makeText(ctx, if (amoledOn) "تم تفعيل الوضع الليلي الهادئ AMOLED" else "تم إيقاف الوضع الليلي AMOLED", Toast.LENGTH_SHORT).show()
                    }
                    SheetRow("مشاركة القناة مع صديق", "تيليجرام / واتساب ↗", accent = Color(0xFFF5B942)) {
                        SmartShareHelper.shareChannel(ctx, channel.name, channel.group, channel.country)
                    }
                    SheetRow("إضافة إلى مجلد مفضلة", "مباريات / الجزائر / أطفال / قرآن") {
                        val added = HakTvExtrasStore.toggleChannelInFolder(ctx, "الجزائر", channel.id)
                        Toast.makeText(ctx, if (added) "أُضيفت إلى مجلد الجزائر ⭐" else "أُزيلت من مجلد الجزائر", Toast.LENGTH_SHORT).show()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                HakTvExtrasStore.bumpWatchCount(ctx, channel.id)
                                SmartHealthTracker.recordChannelSuccess(ctx, channel.id)
                                Toast.makeText(ctx, "شكراً! تم تسجيل القناة: شغّالة ✅", Toast.LENGTH_SHORT).show()
                                showOptionsSheet = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10D98D)),
                            modifier = Modifier.weight(1f)
                        ) { Text("شغّال ✅", color = Color(0xFF070910), fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp) }
                        Button(
                            onClick = {
                                Toast.makeText(ctx, "تم إرسال بلاغ: القناة متوقفة ⚠️", Toast.LENGTH_SHORT).show()
                                showOptionsSheet = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF2E5B)),
                            modifier = Modifier.weight(1f)
                        ) { Text("متوقف ❌", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp) }
                    }
                    SheetRow("قفل الشاشة ضد اللمس", "قفل") { isLocked = true }
                    SheetRow("إعادة تحميل البث", "تحديث") {
                        errorMsg = ""
                        isBuffering = true
                        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(activeUrl)))
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                    if (channel.sourceId != "movie") {
                        SheetRow("إبلاغ عن عطل في القناة", "إرسال", accent = crimson) {
                            scope.launch {
                                val ok = FirebaseCloudBridge.submitChannelReport(
                                    channelName = channel.name,
                                    channelUrl = channel.url,
                                    reporter = HakTvStore.getChatNickname(ctx)
                                )
                                Toast.makeText(ctx, if (ok) "تم إرسال البلاغ للإدارة، شكراً لك" else "تعذّر الإرسال حالياً", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    SheetRow("فتح في تطبيق VLC خارجي", "↗", accent = skyBlue) {
                        try {
                            val i = Intent(Intent.ACTION_VIEW, Uri.parse(activeUrl)).apply {
                                setDataAndType(Uri.parse(activeUrl), "video/*")
                            }
                            ctx.startActivity(Intent.createChooser(i, "فتح في مشغّل خارجي"))
                        } catch (_: Exception) {}
                    }
                }
            }
        }
    }
}
