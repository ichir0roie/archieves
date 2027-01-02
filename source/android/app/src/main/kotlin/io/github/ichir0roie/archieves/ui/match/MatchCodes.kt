package io.github.ichir0roie.archieves.ui.match

import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale

// 試合の id(参加のコード)と、共有の URL。Web の lib/score/match.ts と同じ決まり

/**
 * 試合の id(参加のコード)。「開催日-作った人の id-試合の番号-ランダムな 8 字」(API の
 * app/core/match_codes.py)。前に作った試合は 8 字だけのコードなので、英数字をハイフンでつないだもの
 * なら受けて、あるかどうかは API に任せる
 */
private val MATCH_ID_PATTERN = Regex("^[0-9A-Z]+(?:-[0-9A-Z]+)*$")
private val MATCH_ID_LENGTHS = 8..64

/** 試合のタイトル・内容の長さ。API の app/core/matches.py と揃える */
const val MATCH_TITLE_MAX_LENGTH = 100
const val MATCH_DESCRIPTION_MAX_LENGTH = 2000

/** 試合の画面で、試合の id を受けるクエリ(?id=)。共有の URL・QR もこれ */
private const val MATCH_ID_PARAM = "id"

private val WHITESPACE = Regex("\\s")
private val URL_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

/**
 * 打ち込まれた試合の id を読む。読めなければ null。
 * 打ち写しの揺れ(小文字・全角・空白)は許す。ハイフンはコードの区切りなので残す
 */
fun parseMatchId(text: String?): String? {
    if (text == null) return null
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(WHITESPACE, "").uppercase(Locale.ROOT)
    return normalized.takeIf { it.length in MATCH_ID_LENGTHS && MATCH_ID_PATTERN.matches(it) }
}

/**
 * QR から読んだ・貼り付けた文字を試合の id にする。参加の URL(?id=<コード>)でも、コードだけでも受ける。
 * URL の場所(どのサーバーか)は見ない。手元・本番のどちらで作った QR でも、コードは同じ試合を指すため
 */
fun matchIdFromQr(text: String): String? {
    val trimmed = text.trim()
    if (!URL_SCHEME.containsMatchIn(trimmed)) return parseMatchId(trimmed)
    val query = trimmed.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
    val value =
        query
            .split('&')
            .firstOrNull { it.substringBefore('=') == MATCH_ID_PARAM }
            ?.substringAfter('=', missingDelimiterValue = "")
            ?: return null
    return try {
        parseMatchId(URLDecoder.decode(value, "UTF-8"))
    } catch (_: IllegalArgumentException) {
        // % の後ろが 16 進でない
        null
    }
}

/**
 * 試合の画面(概要・参加・QR・結果)の URL。共有する文と QR の中身で、Web が作るものと同じ
 * (端末のカメラや Web で開ける)
 */
fun matchShareUrl(
    siteUrl: String,
    matchId: String,
): String = "${siteUrl.trimEnd('/')}/match?$MATCH_ID_PARAM=$matchId"
