package io.github.ichir0roie.archieves.ui.photo

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.ichir0roie.archieves.photo.CaptureError
import io.github.ichir0roie.archieves.photo.PhotoPicker
import io.github.ichir0roie.archieves.photo.PhotoSource
import io.github.ichir0roie.archieves.photo.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val TAG = "SystemPhotoSource"

/**
 * 端末のカメラのアプリと、写真の選択(Photo Picker)。
 *
 * カメラは撮った写真をアプリのファイルに書いてもらう(FileProvider で、その一枚だけ書けるようにして渡す)ので、
 * カメラの権限も写真を読む権限も要らない
 */
class SystemPhotoSource(
    private val store: PhotoStore,
) : PhotoSource {
    @Composable
    override fun rememberPicker(
        onPhoto: (File) -> Unit,
        onFailure: (CaptureError) -> Unit,
    ): PhotoPicker {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val photo by rememberUpdatedState(onPhoto)
        val failure by rememberUpdatedState(onFailure)
        // カメラを開いている間にアプリが落とされても、戻ったときに書き込み先が分かるように残す
        var pending by rememberSaveable { mutableStateOf<String?>(null) }
        val camera =
            rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
                val file = pending?.let(::File) ?: return@rememberLauncherForActivityResult
                pending = null
                // 撮らずに戻ったときは、空のファイルが残ることがある
                if (saved && file.length() > 0) photo(file) else file.delete()
            }
        val gallery =
            rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val file = withContext(Dispatchers.IO) { copy(context, uri) }
                    if (file == null) failure(CaptureError.CONVERT_FAILED) else photo(file)
                }
            }
        return remember(camera, gallery) {
            object : PhotoPicker {
                override fun takePhoto() {
                    val file = store.newCaptureFile()
                    try {
                        val target = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
                        pending = file.path
                        camera.launch(target)
                    } catch (e: ActivityNotFoundException) {
                        // カメラのアプリが無い端末
                        Log.w(TAG, "カメラを開けなかった", e)
                        pending = null
                        failure(CaptureError.NO_CAMERA)
                    }
                }

                override fun pickImage() {
                    try {
                        gallery.launch(
                            PickVisualMediaRequest
                                .Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                .build(),
                        )
                    } catch (e: ActivityNotFoundException) {
                        Log.w(TAG, "写真の選択を開けなかった", e)
                        failure(CaptureError.NO_CAMERA)
                    }
                }
            }
        }
    }

    /** 選んだ写真を、アプリのファイルに写す(選んだ写真を読めるのは、選んだ直後だけ) */
    private fun copy(
        context: Context,
        uri: Uri,
    ): File? {
        val file = store.newCaptureFile()
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
            file
        } catch (e: IOException) {
            Log.w(TAG, "選んだ写真を読めなかった", e)
            file.delete()
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "選んだ写真を読めなかった", e)
            file.delete()
            null
        }
    }
}
