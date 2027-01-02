package io.github.ichir0roie.archieves.photo

import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.EndPhotoRead
import io.github.ichir0roie.archieves.api.downloadPhotoFile
import io.github.ichir0roie.archieves.api.savePhotoAnalysis
import io.github.ichir0roie.archieves.api.startDisplayUpload
import io.github.ichir0roie.archieves.api.uploadPhotoBytes
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

// 置き場にある写真を、端末で処理し直して結果を API に書く。Web の source/front/src/lib/photo/storedPhoto.ts と揃える。
//
// - 手で的を合わせ直したとき(4 点で補正し直す)
// - 元の写真を送り終えたのに結果を書けていない写真(別の端末で撮った・端末の控えが消えた)

/**
 * 置き場の元の写真を、端末のファイルに読む。読んであればそれを返す(的を合わせる画面で見せたあと、
 * 同じものを処理し直す)。送り待ちの写真と違って無くなっても読み直せるので、キャッシュに置く
 *
 * @param cacheDir 写真のキャッシュのフォルダ
 */
suspend fun ArchievesApi.storedOriginal(
    photo: EndPhotoRead,
    cacheDir: File,
): File {
    val file = File(cacheDir, "original-${photo.id}")
    if (withContext(Dispatchers.IO) { file.exists() }) return file
    // 読みかけのファイルを、読み終えたものとして使わない
    val reading = File(cacheDir, "${file.name}.part")
    withContext(Dispatchers.IO) { cacheDir.mkdirs() }
    downloadPhotoFile(photo.originalUrl, reading)
    if (!withContext(Dispatchers.IO) { reading.renameTo(file) }) throw IOException("could not keep the photo")
    return file
}

/**
 * 置き場の元の写真を処理し、表示の画像を送って、結果を書く。できなければ投げる
 *
 * @param analyze 写真を処理する(PhotoQueue.analyzeStored。端末の写真と同じく一枚ずつ)
 */
suspend fun ArchievesApi.reanalyzeStoredPhoto(
    photo: EndPhotoRead,
    options: AnalyzeOptions,
    cacheDir: File,
    analyze: suspend (File, AnalyzeOptions) -> AnalyzedPhoto,
): EndPhotoRead {
    val result = analyze(storedOriginal(photo, cacheDir), options)
    val target = startDisplayUpload(photo.id, result.display.size)
    uploadPhotoBytes(target.uploadUrl, target.uploadHeaders, result.display)
    return savePhotoAnalysis(photo.id, result.analysis.toWrite(target.displayKey))
}
