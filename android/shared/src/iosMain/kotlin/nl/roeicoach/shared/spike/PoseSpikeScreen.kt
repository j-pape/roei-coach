package nl.roeicoach.shared.spike

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy
import kotlin.time.TimeSource

// HAALBAARHEIDSPROEF (fase 9b-1a), spike A: MediaPipe-pose op iOS via een Swift-brug. Wegwerpcode, alleen bereikbaar met het startargument `-spike pose`.
// Het testbeeld (iosApp/Resources/spike-person.jpg) en het model komen in CI binnen (iosApp/scripts/fetch-spike-assets.sh), niet uit git.

@OptIn(ExperimentalForeignApi::class)
private fun loadImage(path: String): ImageBitmap? {
    val data = NSData.dataWithContentsOfFile(path) ?: return null
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isEmpty()) return null
    bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
    return SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
}

@Composable
fun PoseSpikeScreen() {
    val path = remember { NSBundle.mainBundle.pathForResource("spike-person", "jpg") }
    val image = remember { path?.let { loadImage(it) } }
    var landmarks by remember { mutableStateOf<List<PoseLandmark>?>(null) }
    var status by remember { mutableStateOf("bezig...") }

    LaunchedEffect(Unit) {
        val detector = PoseBridge.detector
        if (detector == null || path == null) {
            status = "POSE_FAIL detector=${detector != null} image=${path != null}"
            println(status)
            return@LaunchedEffect
        }
        val t0 = TimeSource.Monotonic.markNow()
        val first = detector.detect(path)
        val firstMs = t0.elapsedNow().inWholeMilliseconds
        val t1 = TimeSource.Monotonic.markNow()
        val warm = detector.detect(path) // tweede keer: model is warm
        val warmMs = t1.elapsedNow().inWholeMilliseconds
        landmarks = warm ?: first
        status = if (warm != null && warm.size == 33) "POSE_OK n=${warm.size} ms=$warmMs first_ms=$firstMs" else "POSE_FAIL n=${warm?.size} first_ms=$firstMs"
        println(status)
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(status)
        if (image != null) {
            Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
                Image(bitmap = image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize()) {
                    landmarks?.forEach { lm -> drawCircle(Color.Red, radius = 6f, center = Offset(lm.x * size.width, lm.y * size.height)) }
                }
            }
        } else {
            Text("spike-person.jpg ontbreekt in de app")
        }
    }
}
