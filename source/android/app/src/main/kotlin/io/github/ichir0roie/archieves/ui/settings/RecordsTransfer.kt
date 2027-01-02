package io.github.ichir0roie.archieves.ui.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.IMPORT_SOURCE_ARCHIEVES
import io.github.ichir0roie.archieves.api.IMPORT_SOURCE_MYTARGETS
import io.github.ichir0roie.archieves.api.ImportResult
import io.github.ichir0roie.archieves.api.ImportSource
import io.github.ichir0roie.archieves.api.exportRecords
import io.github.ichir0roie.archieves.api.importRecords
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

private const val TAG = "RecordsTransfer"

// API がエクスポートのファイルに付ける種類(app/api/v1/endpoints/exports.py)
private const val SQLITE_MIME_TYPE = "application/vnd.sqlite3"

enum class SaveResult {
    SAVED,

    /** 本人が保存先を選ばずに閉じた */
    CANCELLED,
    FAILED,
}

/**
 * 本人が選んだファイル。
 *
 * @property name ファイルの名前。拡張子で、どのアプリのファイルかを API が確かめる
 * @property open 中身を読む。読めなければ IOException・SecurityException
 */
class PickedDocument(
    val name: String,
    val open: () -> InputStream,
)

/** 端末のファイルの出し入れ。本人に、保存先・取り込むファイルを OS の窓で選んでもらう。テストは偽物に替える */
interface Documents {
    /** 保存先を選んでもらい、source の中身を書く */
    suspend fun save(
        suggestedName: String,
        source: File,
    ): SaveResult

    /** 取り込むファイルを選んでもらう。選ばずに閉じたら null */
    suspend fun pick(): PickedDocument?
}

/** テストが偽物を渡す所。null なら OS の窓(Storage Access Framework)を使う */
val LocalDocuments = staticCompositionLocalOf<Documents?> { null }

/**
 * OS の窓でファイルを選んでもらう。窓を開いている間に画面が作り直されても(向きを変えたときなど)、
 * 選んだ結果を受け取れるよう、画面ごとの状態として持つ
 */
class SystemDocuments(
    private val resolver: ContentResolver,
) : ViewModel(),
    Documents {
    sealed interface Request {
        data class Create(
            val suggestedName: String,
        ) : Request

        data object Open : Request
    }

    /** これから開く窓。開いたら null に戻す(作り直された画面が、同じ窓をもう一度開かないように) */
    val request = MutableStateFlow<Request?>(null)
    private var answer: CompletableDeferred<Uri?>? = null

    fun launched() {
        request.value = null
    }

    /** @param uri 本人が選んだ所。選ばずに閉じたら null */
    fun answered(uri: Uri?) {
        answer?.complete(uri)
        answer = null
    }

    private suspend fun ask(asked: Request): Uri? {
        val deferred = CompletableDeferred<Uri?>()
        answer?.complete(null)
        answer = deferred
        request.value = asked
        return deferred.await()
    }

    override suspend fun save(
        suggestedName: String,
        source: File,
    ): SaveResult {
        val uri = ask(Request.Create(suggestedName)) ?: return SaveResult.CANCELLED
        return withContext(Dispatchers.IO) {
            try {
                val output = resolver.openOutputStream(uri) ?: throw FileNotFoundException(uri.toString())
                output.use { source.inputStream().use { input -> input.copyTo(it) } }
                SaveResult.SAVED
            } catch (e: IOException) {
                Log.w(TAG, "選んだ所に書けなかった", e)
                SaveResult.FAILED
            } catch (e: SecurityException) {
                Log.w(TAG, "選んだ所に書けなかった", e)
                SaveResult.FAILED
            }
        }
    }

    override suspend fun pick(): PickedDocument? {
        val uri = ask(Request.Open) ?: return null
        val name = withContext(Dispatchers.IO) { displayName(uri) }
        return PickedDocument(name) { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) }
    }

    private fun displayName(uri: Uri): String =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "選んだファイルの名前を読めなかった", e)
            null
        } ?: uri.lastPathSegment.orEmpty()
}

/** 画面で使うファイルの出し入れ。OS の窓を開く口を、この画面に結ぶ */
@Composable
fun rememberDocuments(): Documents {
    LocalDocuments.current?.let { return it }
    val resolver = LocalContext.current.applicationContext.contentResolver
    val documents = viewModel(key = "documents") { SystemDocuments(resolver) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SQLITE_MIME_TYPE), documents::answered)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), documents::answered)
    val request by documents.request.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val asked = request ?: return@LaunchedEffect
        documents.launched()
        try {
            when (asked) {
                is SystemDocuments.Request.Create -> create.launch(asked.suggestedName)
                // .db・.sqlite は、端末やアプリによって種類の名前が違うので、種類では絞らない
                SystemDocuments.Request.Open -> open.launch(arrayOf("*/*"))
            }
        } catch (e: ActivityNotFoundException) {
            // ファイルを選ぶ窓を持たない端末
            Log.w(TAG, "ファイルを選ぶ窓を開けなかった", e)
            documents.answered(null)
        }
    }
    return documents
}

/**
 * @property file 取り込むファイル。選ぶまで null
 * @property result 取り込んだ件数
 * @property resultSource result を取り込んだときのエクスポート元
 * @property failure 失敗の知らせの文
 */
data class ImportState(
    val source: ImportSource = IMPORT_SOURCE_MYTARGETS,
    val file: PickedDocument? = null,
    val uploading: Boolean = false,
    val result: ImportResult? = null,
    val resultSource: ImportSource? = null,
    val failure: Int? = null,
)

/**
 * @property message 下に短く出す知らせの文
 */
data class ExportState(
    val exporting: Boolean = false,
    val message: Int? = null,
)

/** 本人の記録のファイルを書き出す・取り込む */
class RecordsModel(
    app: AppContainer,
) : ScreenModel(app) {
    val importing = MutableStateFlow(ImportState())
    val exporting = MutableStateFlow(ExportState())

    /**
     * @param directory 書き出したファイルを、保存先が決まるまで置く所
     */
    fun export(
        documents: Documents,
        directory: File,
    ) {
        if (exporting.value.exporting) return
        exporting.value = ExportState(exporting = true)
        viewModelScope.launch {
            val file = File(directory, "export.db")
            val message =
                try {
                    withContext(Dispatchers.IO) { directory.mkdirs() }
                    when (val downloaded = app.calls.attempt("記録を書き出せなかった") { app.api.exportRecords(file) }) {
                        is Attempt.Failed -> downloaded.failure.writeMessage
                        is Attempt.Done ->
                            when (documents.save(downloaded.value, file)) {
                                SaveResult.SAVED -> R.string.settings_export_saved
                                SaveResult.CANCELLED -> null
                                SaveResult.FAILED -> R.string.settings_export_save_failed
                            }
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { file.delete() }
                }
            exporting.value = ExportState(message = message)
        }
    }

    fun exportMessageShown() = exporting.update { it.copy(message = null) }

    fun chooseSource(source: ImportSource) {
        if (importing.value.uploading) return
        // 選んだファイルが別の種類のものになるので、選び直してもらう
        importing.value = ImportState(source = source)
    }

    fun chooseFile(documents: Documents) {
        if (importing.value.uploading) return
        viewModelScope.launch {
            val picked = documents.pick() ?: return@launch
            importing.update { ImportState(source = it.source, file = picked) }
        }
    }

    /**
     * @param directory 選んだファイルを、送る間だけ写しておく所
     */
    fun upload(directory: File) {
        val current = importing.value
        val picked = current.file ?: return
        if (current.uploading) return
        importing.value = current.copy(uploading = true, result = null, failure = null)
        viewModelScope.launch {
            val file = File(directory, "import.db")
            try {
                // 送る大きさを先に決められるよう、手元に写してから送る(選んだ所が大きさを教えないことがある)
                if (!copy(picked, file)) {
                    importing.update { it.copy(uploading = false, failure = R.string.settings_import_unreadable) }
                    return@launch
                }
                val sent = app.calls.attempt("記録を取り込めなかった") { app.api.importRecords(current.source, picked.name, file) }
                when (sent) {
                    is Attempt.Done -> {
                        importing.value = ImportState(source = current.source, result = sent.value, resultSource = current.source)
                        // 足されたゲームを、ゲームを並べる画面に読み直させる
                        app.notifyGamesChanged()
                    }
                    is Attempt.Failed ->
                        importing.update {
                            it.copy(
                                uploading = false,
                                // 400 は取り込めないファイル。選び直してもらう
                                failure = if (sent.status == 400) R.string.settings_import_rejected else sent.failure.writeMessage,
                            )
                        }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { file.delete() }
            }
        }
    }

    private suspend fun copy(
        picked: PickedDocument,
        into: File,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                into.parentFile?.mkdirs()
                picked.open().use { input -> into.outputStream().use { input.copyTo(it) } }
                true
            } catch (e: IOException) {
                Log.w(TAG, "選んだファイルを読めなかった", e)
                false
            } catch (e: SecurityException) {
                Log.w(TAG, "選んだファイルを読めなかった", e)
                false
            }
        }
}

/** 記録のファイルを一時的に置く所 */
@Composable
fun transferDirectory(): File = File(LocalContext.current.cacheDir, "records")

private val IMPORT_SOURCES =
    listOf(
        IMPORT_SOURCE_MYTARGETS to R.string.settings_import_source_mytargets,
        IMPORT_SOURCE_ARCHIEVES to R.string.settings_import_source_archieves,
    )

/** インポート。ほかのアプリ・このアプリのエクスポートのファイルを、自分の記録として取り込む */
@Composable
fun ImportPane(
    model: RecordsModel,
    documents: Documents,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val state by model.importing.collectAsStateWithLifecycle()
    val directory = transferDirectory()
    Page(
        title = stringResource(R.string.settings_import_title),
        onBack = onBack,
        snackbar = snackbar,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field(
                label = stringResource(R.string.settings_import_source),
                hint =
                    stringResource(
                        if (state.source == IMPORT_SOURCE_ARCHIEVES) {
                            R.string.settings_import_description_archieves
                        } else {
                            R.string.settings_import_description_mytargets
                        },
                    ),
            ) {
                Choices(
                    options = IMPORT_SOURCES.map { (source, label) -> source to stringResource(label) },
                    selected = state.source,
                    onSelect = model::chooseSource,
                )
            }
            state.failure?.let { ErrorText(stringResource(it)) }
            state.result?.let { result ->
                ImportSummary(
                    result = result,
                    source = state.resultSource,
                )
            }
            OutlinedButton(
                onClick = { model.chooseFile(documents) },
                enabled = !state.uploading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(state.file?.name ?: stringResource(R.string.settings_import_choose_file)) }
            Button(
                onClick = { model.upload(directory) },
                enabled = !state.uploading && state.file != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(if (state.uploading) R.string.settings_import_importing else R.string.settings_import_submit))
            }
        }
    }
}

@Composable
private fun ImportSummary(
    result: ImportResult,
    source: ImportSource?,
) {
    Panel {
        Text(
            text = stringResource(R.string.settings_import_done),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(stringResource(R.string.settings_import_summary, result.games, result.rounds, result.ends, result.points))
        // MyTargets のバックアップには入っていない
        if (source == IMPORT_SOURCE_ARCHIEVES) {
            Text(stringResource(R.string.settings_import_notes_summary, result.diaries, result.sightMarks))
        }
    }
}
