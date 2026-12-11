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

/** The Android implementation of [PlatformActions]: toast, clipboard and the share sheet with a FileProvider URI (as the player and the erg screens always did). */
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

/** The video layer on Android: the Media3 `PlayerSurface` on a TextureView (as before in the player and the crew screen). */
val androidVideoSurface: @Composable (VideoPlayer, Modifier) -> Unit = { player, modifier ->
    val exo = (player as? ExoVideoPlayer)?.exo
    if (exo != null) PlayerSurface(player = exo, modifier = modifier, surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
    else Box(modifier.background(Color.Black))
}

/** Bluetooth permission and state on Android: `ErgPermissions` with the system dialogs (ask permission, turn Bluetooth on); afterwards `onResult` triggers scanning again. */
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
