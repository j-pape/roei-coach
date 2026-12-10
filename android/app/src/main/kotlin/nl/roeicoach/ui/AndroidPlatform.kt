package nl.roeicoach.ui

import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import nl.roeicoach.erg.BluetoothAccess
import nl.roeicoach.erg.ErgBlock
import nl.roeicoach.erg.ErgPermissions
import nl.roeicoach.gallery.ExoVideoPlayer
import nl.roeicoach.gallery.VideoPlayer
import java.io.File

/** De Android-invulling van [PlatformActions]: toast, klembord en het deelmenu met een FileProvider-URI (zoals de speler en de erg-schermen dat altijd deden). */
class AndroidPlatformActions(private val context: Context) : PlatformActions {
    override fun toast(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }

    override fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun shareFile(path: String, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(path))
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}

/** De videolaag op Android: de Media3-`PlayerSurface` op een TextureView (zoals voorheen in de speler en het ploegscherm). */
val androidVideoSurface: @Composable (VideoPlayer, Modifier) -> Unit = { player, modifier ->
    val exo = (player as? ExoVideoPlayer)?.exo
    if (exo != null) PlayerSurface(player = exo, modifier = modifier, surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
    else Box(modifier.background(Color.Black))
}

/** Bluetooth-toestemming en -toestand op Android: `ErgPermissions` met de systeemvensters (toestemming vragen, Bluetooth aanzetten); daarna roept `onResult` het zoeken opnieuw aan. */
@Composable
fun rememberAndroidBluetoothAccess(onResult: () -> Unit): BluetoothAccess {
    val ctx = LocalContext.current
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onResult() }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    return remember(ctx, enableBt, askPerms) {
        object : BluetoothAccess {
            override fun check(): ErgBlock? = ErgPermissions.check(ctx)
            override fun message(b: ErgBlock): String = ErgPermissions.message(ctx, b)
            override fun request(b: ErgBlock) {
                when (b) {
                    ErgBlock.NO_PERMISSION -> askPerms.launch(ErgPermissions.required())
                    ErgBlock.BLUETOOTH_OFF -> enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    else -> {}
                }
            }
        }
    }
}
