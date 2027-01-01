package com.abdelhak.haktv

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun EmbeddedVlcPlayerView(
    streamUrl: String,
    userAgent: String,
    referer: String = "",
    modifier: Modifier = Modifier,
    onBuffering: (Boolean) -> Unit = {},
    onFirstFrame: () -> Unit = {},
    onError: (String) -> Unit = {}
) {
    val ctx = LocalContext.current

    val libVlc = remember(ctx) {
        val args = ArrayList<String>().apply {
            add("--network-caching=1500")
            add("--live-caching=1500")
            add("--file-caching=900")
            add("--clock-jitter=0")
            add("--clock-synchro=0")
            add("--drop-late-frames")
            add("--skip-frames")
            if (userAgent.isNotBlank()) {
                add("--http-user-agent=$userAgent")
            }
        }
        LibVLC(ctx, args)
    }

    val mediaPlayer = remember(libVlc) {
        MediaPlayer(libVlc)
    }
    val released = remember(libVlc) { AtomicBoolean(false) }

    DisposableEffect(mediaPlayer, streamUrl) {
        mediaPlayer.setEventListener { event ->
            if (released.get()) return@setEventListener
            when (event.type) {
                MediaPlayer.Event.Opening -> onBuffering(true)
                MediaPlayer.Event.Buffering -> onBuffering(event.buffering < 99f)
                MediaPlayer.Event.Playing -> onBuffering(false)
                MediaPlayer.Event.Vout -> {
                    if (event.voutCount > 0) {
                        onBuffering(false)
                        onFirstFrame()
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    onBuffering(false)
                    onError("تعذّر تشغيل البث عبر محرك VLC المدمج")
                }
            }
        }

        try {
            val media = Media(libVlc, Uri.parse(streamUrl)).apply {
                setHWDecoderEnabled(true, false)
                addOption(":network-caching=1500")
                addOption(":live-caching=1500")
                if (userAgent.isNotBlank()) addOption(":http-user-agent=$userAgent")
                if (referer.isNotBlank()) addOption(":http-referrer=$referer")
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        } catch (e: Exception) {
            onError(e.message ?: "خطأ في تهيئة محرك VLC")
        }

        onDispose {
            // Stop on a background thread so native VLC never freezes the UI/Back button!
            try {
                mediaPlayer.setEventListener(null)
            } catch (_: Exception) {}
            if (!released.get()) {
                Thread {
                    try {
                        mediaPlayer.stop()
                    } catch (_: Exception) {}
                }.start()
            }
        }
    }

    DisposableEffect(libVlc, mediaPlayer) {
        onDispose {
            if (released.compareAndSet(false, true)) {
                try {
                    mediaPlayer.setEventListener(null)
                    mediaPlayer.detachViews()
                } catch (_: Exception) {}
                // Offload blocking native C++ stop/release off Main Thread to eliminate ANR completely
                Thread {
                    try {
                        mediaPlayer.stop()
                    } catch (_: Exception) {}
                    try {
                        mediaPlayer.release()
                    } catch (_: Exception) {}
                    try {
                        libVlc.release()
                    } catch (_: Exception) {}
                }.start()
            }
        }
    }

    AndroidView(
        factory = { context ->
            VLCVideoLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                try {
                    mediaPlayer.attachViews(this, null, false, false)
                } catch (_: Exception) {}
            }
        },
        modifier = modifier
    )
}
