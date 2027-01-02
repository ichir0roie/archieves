package io.github.ichir0roie.archieves.ui.match

import android.content.Context
import android.util.Log
import androidx.compose.runtime.staticCompositionLocalOf
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val TAG = "MatchScanner"

sealed interface ScanResult {
    /** @property text QR に書いてあった文字 */
    data class Read(
        val text: String,
    ) : ScanResult

    /** 読まずに閉じた */
    data object Cancelled : ScanResult

    /** 読み取りの画面を出せない(Google Play 開発者サービスが無い・読み取りの部品をまだ入れられていない) */
    data object Unavailable : ScanResult
}

/** QR を一つ読む。テストは偽物を LocalMatchScanner に渡す */
fun interface MatchScanner {
    /** @param context アプリのものでよい(読み取りの画面は、別のタスクで開く) */
    suspend fun scan(context: Context): ScanResult
}

/**
 * Google の読み取りの画面で読む。カメラは Google Play 開発者サービスの側で開くので、アプリは
 * カメラの権限を持たない
 */
object GmsMatchScanner : MatchScanner {
    override suspend fun scan(context: Context): ScanResult =
        suspendCancellableCoroutine { continuation ->
            val options =
                GmsBarcodeScannerOptions
                    .Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
            GmsBarcodeScanning
                .getClient(context, options)
                .startScan()
                .addOnSuccessListener { barcode ->
                    // 文字でない QR(rawValue が無い)は、試合の QR ではないものとして扱わせる
                    continuation.resume(ScanResult.Read(barcode.rawValue.orEmpty()))
                }.addOnCanceledListener { continuation.resume(ScanResult.Cancelled) }
                .addOnFailureListener { e ->
                    Log.w(TAG, "QR の読み取りを始められなかった", e)
                    continuation.resume(ScanResult.Unavailable)
                }
        }
}

val LocalMatchScanner = staticCompositionLocalOf<MatchScanner> { GmsMatchScanner }
