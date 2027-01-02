package io.github.ichir0roie.archieves.ui.menu

import android.text.format.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

// 今日のメニューの本文の読み方(Web の lib/todayMenu.ts と同じ決まり)

sealed interface MenuBlock {
    data class Paragraph(
        val text: String,
    ) : MenuBlock

    data class Bullets(
        val items: List<String>,
    ) : MenuBlock
}

/** GOAL は目立たせ、FLOW は射つ順の番号を付ける */
enum class MenuSectionKind { GOAL, FLOW, OTHER }

/** @property heading 見出しより前に書かれた文なら null */
data class MenuSection(
    val heading: String?,
    val kind: MenuSectionKind,
    val blocks: List<MenuBlock>,
)

// AI への書き方の指示(source/back/app/agent/today_menu.md・records.md)の見出しと揃える
private val KIND_BY_HEADING =
    mapOf(
        "今日の目標" to MenuSectionKind.GOAL,
        "練習の流れ" to MenuSectionKind.FLOW,
    )

private val HEADING = Regex("^【(.+)】$")

/**
 * 今日のメニューの本文(【見出し】と「・」の箇条書き)を、見出しごとに分ける。
 * 本人の AI は違う形でも書けるので、読み取れない行は捨てずに文として残す
 */
fun parseTodayMenu(body: String): List<MenuSection> {
    val sections = mutableListOf<MenuSection>()
    var heading: String? = null
    var blocks = mutableListOf<MenuBlock>()

    fun close() {
        sections += MenuSection(heading, KIND_BY_HEADING[heading] ?: MenuSectionKind.OTHER, blocks)
    }

    for (rawLine in body.lines()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue

        val nextHeading = HEADING.find(line)?.groupValues?.get(1)
        if (nextHeading != null) {
            if (heading != null || blocks.isNotEmpty()) close()
            heading = nextHeading
            blocks = mutableListOf()
            continue
        }

        val last = blocks.lastOrNull()
        if (line.startsWith("・")) {
            val item = line.drop(1).trim()
            if (last is MenuBlock.Bullets) {
                blocks[blocks.lastIndex] = MenuBlock.Bullets(last.items + item)
            } else {
                blocks += MenuBlock.Bullets(listOf(item))
            }
        } else if (last is MenuBlock.Paragraph) {
            blocks[blocks.lastIndex] = MenuBlock.Paragraph("${last.text}\n$line")
        } else {
            blocks += MenuBlock.Paragraph(line)
        }
    }
    close()
    return sections
}

/** 一覧に出す一行。目標の一つ目か、無ければ本文の初めの文 */
fun menuSummary(body: String): String {
    val sections = parseTodayMenu(body)
    val section = sections.firstOrNull { it.kind == MenuSectionKind.GOAL } ?: sections.first()
    return when (val block = section.blocks.firstOrNull()) {
        null -> section.heading.orEmpty()
        is MenuBlock.Bullets -> block.items.first()
        is MenuBlock.Paragraph -> block.text
    }
}

/**
 * 練習の流れの一項目を、距離と本数(最初の文)と、その補足に分ける。
 *
 * @return 補足が無ければ second は空
 */
fun splitFlowStep(item: String): Pair<String, String> {
    val end = item.indexOf('。')
    if (end == -1) return item to ""
    return item.take(end) to item.drop(end + 1).trim()
}

/** メニューの日付(yyyy-MM-dd)を、曜日を付けて出す(「1月2日(土)」「Sat, January 2」)。読めなければそのまま返す */
fun formatMenuDate(
    menuDate: String,
    locale: Locale,
): String =
    try {
        val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMdEEE")
        DateTimeFormatter.ofPattern(pattern, locale).format(LocalDate.parse(menuDate))
    } catch (_: DateTimeParseException) {
        menuDate
    } catch (_: IllegalArgumentException) {
        // 端末の言語の書式に、java.time が読めない記号が入っていた
        menuDate
    }
