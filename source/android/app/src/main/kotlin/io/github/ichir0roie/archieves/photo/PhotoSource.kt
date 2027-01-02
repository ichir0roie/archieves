package io.github.ichir0roie.archieves.photo

import androidx.compose.runtime.Composable
import java.io.File

/** 写真を撮る・選ぶ口。画面に置いたもの(rememberPicker)から開く */
interface PhotoPicker {
    /** カメラで撮る */
    fun takePhoto()

    /** 端末にある写真から選ぶ */
    fun pickImage()
}

/**
 * 写真の出どころ。端末ではカメラのアプリと写真の選択、テストでは決めた写真を渡す。
 */
interface PhotoSource {
    /**
     * @param onPhoto 撮れた・選べた写真。アプリのファイル(PhotoStore.newCaptureFile)に書いてあり、受け取った側が片付ける
     * @param onFailure カメラ・写真の選択を開けなかった、選んだ写真を読めなかった
     */
    @Composable
    fun rememberPicker(
        onPhoto: (File) -> Unit,
        onFailure: (CaptureError) -> Unit,
    ): PhotoPicker
}
