package nl.roeicoach.shared.spike

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItemVideoOutput
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.addOutput
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.error
import platform.AVFoundation.status
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.QuartzCore.CACurrentMediaTime
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView

// HAALBAARHEIDSPROEF (fase 9b-1a), spike B: skelet-overlay (hier een stip en de tijd) in Compose boven een AVPlayer in een UIKitView, gelijkgetrokken
// op de speltijd. Wegwerpcode, alleen bereikbaar met het startargument `-spike overlay`. De video (iosApp/Resources/spike-overlay.mp4, 10 s, 30 fps met
// ingebrande tijd) wordt in CI met ffmpeg gemaakt (iosApp/scripts/fetch-spike-assets.sh). Het scenario logt tijdmarkeringen en `SHOT_*`-regels waarop de CI
// een schermafdruk maakt.

/** UIView met een AVPlayerLayer die bij elke layout de hele view vult (de UIKitView-`onResize` werd in 1.13 niet aangeroepen: zie docs/fase-9b-plan.md). */
@OptIn(ExperimentalForeignApi::class)
private class PlayerContainerView(player: AVPlayer) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    val playerLayer: AVPlayerLayer = AVPlayerLayer.playerLayerWithPlayer(player)

    init {
        backgroundColor = UIColor.redColor // diagnose: is de view zichtbaar of ligt Compose erover?
        layer.addSublayer(playerLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        bounds.useContents { println("LAYOUT w=${size.width} h=${size.height}") }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        playerLayer.setFrame(bounds)
        CATransaction.commit()
    }
}

/** Wacht (max. 60 s) tot de CI een schermafdruk heeft gemaakt: het bestand /tmp/spike_ack_<naam> verschijnt (de simulator deelt het bestandssysteem van de host). */
private suspend fun awaitAck(name: String) {
    val path = "/tmp/spike_ack_$name"
    repeat(600) {
        if (NSFileManager.defaultManager.fileExistsAtPath(path)) return
        delay(100)
    }
}

private fun ms(x: Double) = (x * 1000.0).toLong()

@OptIn(ExperimentalForeignApi::class)
@Composable
fun OverlaySpikeScreen() {
    val path = remember { NSBundle.mainBundle.pathForResource("spike-overlay", "mp4") }
    if (path == null) {
        Text("spike-overlay.mp4 ontbreekt in de app")
        println("OVERLAY_FAIL geen video")
        return
    }
    val player = remember { AVPlayer.playerWithURL(NSURL.fileURLWithPath(path)) }
    val output = remember { AVPlayerItemVideoOutput(pixelBufferAttributes = null).also { player.currentItem?.addOutput(it) } }
    val layerRef = remember { arrayOfNulls<AVPlayerLayer>(1) }

    // De overlay gebruikt de speltijd van elk Compose-beeld: de eenvoudigste koppeling, zoals het skelet later per beeld zou doen.
    var overlayT by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            overlayT = CMTimeGetSeconds(player.currentTime())
        }
    }

    // Scenario: afspelen met markeringen op 2, 5 en 8 s; dan pauzeren en zoeken (op 5,0 en 1,0 s) met nultolerantie.
    LaunchedEffect(Unit) {
        fun now() = CMTimeGetSeconds(player.currentTime())
        fun hostTime() = CMTimeGetSeconds(output.itemTimeForHostTime(CACurrentMediaTime()))
        fun report(tag: String) {
            val p = now()
            println("SYNC tag=$tag player_ms=${ms(p)} overlay_ms=${ms(overlayT)} diff_ms=${ms(p) - ms(overlayT)} host_item_ms=${ms(hostTime())}")
        }
        delay(500)
        player.play()
        delay(1500)
        val l = layerRef[0]
        println("LAYER ready=${l?.readyForDisplay} w=${l?.bounds?.useContents { size.width }} h=${l?.bounds?.useContents { size.height }} itemStatus=${player.currentItem?.status} error=${player.currentItem?.error}")
        for (mark in listOf(2.0, 5.0, 8.0)) {
            while (now() < mark) delay(10)
            delay(100) // een paar beelden later: de overlay heeft dan zeker minstens een keer getekend
            report("play_$mark")
            println("SHOT_PLAY_${mark.toInt()}")
            delay(1500)
        }
        player.pause()
        for (target in listOf(5.0, 1.0)) {
            var done = false
            val zero = CMTimeMakeWithSeconds(0.0, 600)
            player.seekToTime(CMTimeMakeWithSeconds(target, 600), toleranceBefore = zero, toleranceAfter = zero) { done = true }
            while (!done) delay(10)
            delay(1500) // overlay en beeld laten bijwerken
            report("seek_$target")
            println("SHOT_SEEK_${target.toInt()}")
            awaitAck("SEEK_${target.toInt()}") // de CI maakt de schermafdruk en meldt dat via een bestand; de simulator is traag, dus niet op de tijd rekenen
            delay(500)
        }
        println("OVERLAY_DONE")
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            UIKitView(
                factory = {
                    val view = PlayerContainerView(player)
                    layerRef[0] = view.playerLayer
                    view
                },
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                // stip: x loopt lineair met de speltijd over de breedte (10 s), y vast in het midden; de tijd staat er als tekst bij (hierboven)
                val x = (overlayT / 10.0).coerceIn(0.0, 1.0).toFloat() * size.width
                drawCircle(Color.Magenta, radius = 18f, center = Offset(x, size.height * 0.5f))
                drawLine(Color.Magenta, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
            }
            // de speltijd als tekst in de overlay; naast de ingebrande tijd van de video moet die gelijk zijn
            Text(
                "overlay t=${ms(overlayT) / 1000.0} s",
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).background(Color.Black).padding(4.dp),
            )
        }
    }
}
