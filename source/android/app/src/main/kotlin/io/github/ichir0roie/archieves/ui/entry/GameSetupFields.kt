package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.recentPlaces
import io.github.ichir0roie.archieves.core.score.ARROW_COLORS
import io.github.ichir0roie.archieves.core.score.BOW_TYPES
import io.github.ichir0roie.archieves.core.score.BOW_TYPE_MAX_LENGTH
import io.github.ichir0roie.archieves.core.score.CALM
import io.github.ichir0roie.archieves.core.score.COMPOUND_BOW
import io.github.ichir0roie.archieves.core.score.DEFAULT_TARGET_TYPE
import io.github.ichir0roie.archieves.core.score.DISTANCE_PRESETS_M
import io.github.ichir0roie.archieves.core.score.GameConditions
import io.github.ichir0roie.archieves.core.score.INDOOR
import io.github.ichir0roie.archieves.core.score.MAX_ARROW_DIAMETER_MM
import io.github.ichir0roie.archieves.core.score.MAX_DISTANCE_M
import io.github.ichir0roie.archieves.core.score.MAX_END_SIZE
import io.github.ichir0roie.archieves.core.score.MAX_GAME_SIZE
import io.github.ichir0roie.archieves.core.score.MAX_ROUND_SIZE
import io.github.ichir0roie.archieves.core.score.MAX_TARGET_SIZE_CM
import io.github.ichir0roie.archieves.core.score.MIN_ARROW_DIAMETER_MM
import io.github.ichir0roie.archieves.core.score.MIN_DISTANCE_M
import io.github.ichir0roie.archieves.core.score.MIN_TARGET_SIZE_CM
import io.github.ichir0roie.archieves.core.score.PLACE_MAX_LENGTH
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.SetupMinSizes
import io.github.ichir0roie.archieves.core.score.TARGET_TYPES
import io.github.ichir0roie.archieves.core.score.VENUES
import io.github.ichir0roie.archieves.core.score.WEATHERS
import io.github.ichir0roie.archieves.core.score.WIND_DIRECTIONS
import io.github.ichir0roie.archieves.core.score.WIND_SPEEDS
import io.github.ichir0roie.archieves.core.score.customTargetType
import io.github.ichir0roie.archieves.core.score.isInnerTenBow
import io.github.ichir0roie.archieves.core.score.targetSizeCm
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.IntegerDialog
import io.github.ichir0roie.archieves.ui.IntegerField
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.TextDialog
import io.github.ichir0roie.archieves.ui.intIn
import io.github.ichir0roie.archieves.ui.sight.SightMarkLine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val ARROW_DIAMETERS = MIN_ARROW_DIAMETER_MM..MAX_ARROW_DIAMETER_MM

/** 欄の値を、画面の作り直しをまたいで残すための形 */
@Serializable
private data class FormValues(
    val bowType: String,
    val distanceM: Int,
    val targetType: String,
    val endSize: String,
    val roundSize: String,
    val gameSize: String,
    val arrowDiameter: String,
    val allIn: Boolean,
    val nockColor: String?,
    val fletchColor: String?,
    val place: String,
    val conditions: GameConditions,
)

/**
 * ゲームの設定の欄の値。数は文字のまま持ち、読めない間は決定させない(打ちかけの空や範囲外も、そのまま
 * 見せて直させる)
 */
@Stable
class SetupForm private constructor(
    values: FormValues,
) {
    constructor(setup: RoundSetup) : this(
        FormValues(
            bowType = setup.bowType,
            distanceM = setup.distanceM,
            targetType = setup.targetType,
            endSize = setup.endSize.toString(),
            roundSize = setup.roundSize.toString(),
            gameSize = setup.gameSize.toString(),
            arrowDiameter = setup.arrowDiameterMm.toString(),
            allIn = setup.allIn,
            nockColor = setup.nockColor,
            fletchColor = setup.fletchColor,
            place = setup.place.orEmpty(),
            conditions = setup.conditions,
        ),
    )

    var bowType by mutableStateOf(values.bowType)
    var distanceM by mutableIntStateOf(values.distanceM)
    var targetType by mutableStateOf(values.targetType)
    val endSize = TextFieldState(values.endSize)
    val roundSize = TextFieldState(values.roundSize)
    val gameSize = TextFieldState(values.gameSize)
    val arrowDiameter = TextFieldState(values.arrowDiameter)
    var allIn by mutableStateOf(values.allIn)
    var nockColor by mutableStateOf(values.nockColor)
    var fletchColor by mutableStateOf(values.fletchColor)
    val place = TextFieldState(values.place)
    var conditions by mutableStateOf(values.conditions)

    /** 試合の数を欄に当てる */
    fun setSizes(
        endSize: Int,
        roundSize: Int,
        gameSize: Int,
    ) {
        this.endSize.setTextAndPlaceCursorAtEnd(endSize.toString())
        this.roundSize.setTextAndPlaceCursorAtEnd(roundSize.toString())
        this.gameSize.setTextAndPlaceCursorAtEnd(gameSize.toString())
    }

    fun endSizes(min: SetupMinSizes): IntRange = min.endSize..MAX_END_SIZE

    fun roundSizes(min: SetupMinSizes): IntRange = min.roundSize..MAX_ROUND_SIZE

    fun gameSizes(min: SetupMinSizes): IntRange = min.gameSize..MAX_GAME_SIZE

    /** 欄の値を設定に読む。読めない欄があれば null */
    fun parse(min: SetupMinSizes = SetupMinSizes()): RoundSetup? {
        return RoundSetup(
            bowType = bowType,
            distanceM = distanceM,
            targetType = targetType,
            endSize = endSize.intIn(endSizes(min)) ?: return null,
            roundSize = roundSize.intIn(roundSizes(min)) ?: return null,
            gameSize = gameSize.intIn(gameSizes(min)) ?: return null,
            arrowDiameterMm = arrowDiameter.intIn(ARROW_DIAMETERS) ?: return null,
            allIn = allIn,
            nockColor = nockColor,
            fletchColor = fletchColor,
            place = place.text.toString().trim().ifEmpty { null },
            conditions = conditions,
        )
    }

    private fun values() =
        FormValues(
            bowType = bowType,
            distanceM = distanceM,
            targetType = targetType,
            endSize = endSize.text.toString(),
            roundSize = roundSize.text.toString(),
            gameSize = gameSize.text.toString(),
            arrowDiameter = arrowDiameter.text.toString(),
            allIn = allIn,
            nockColor = nockColor,
            fletchColor = fletchColor,
            place = place.text.toString(),
            conditions = conditions,
        )

    companion object {
        val Saver: Saver<SetupForm, String> =
            Saver(
                save = { Json.encodeToString(FormValues.serializer(), it.values()) },
                restore = { SetupForm(Json.decodeFromString(FormValues.serializer(), it)) },
            )
    }
}

@Composable
fun rememberSetupForm(initial: RoundSetup): SetupForm = rememberSaveable(saver = SetupForm.Saver) { SetupForm(initial) }

/** 出す欄。試合に参加するとき、数の欄と人ごとに選ぶ欄を別の区画に分けて出すのに使う */
enum class SetupPart {
    ALL,

    /** 人ごとに選ぶ欄(弓・距離・的・矢の直径・インサイドアウト・色・場所と天気と風) */
    GEAR,

    /** 矢・エンド・ラウンドの数と合計 */
    SIZES,
}

/** 「その他」を入れている欄 */
private enum class OtherField {
    BOW,
    DISTANCE,
    TARGET,
}

fun bowLabelRes(bowType: String): Int? =
    when (bowType) {
        "recurve" -> R.string.bow_recurve
        COMPOUND_BOW -> R.string.bow_compound
        "barebow" -> R.string.bow_barebow
        else -> null
    }

/** 弓の種類の表示名。その他で入れた名前は、そのまま出す */
@Composable
fun bowLabel(bowType: String): String = bowLabelRes(bowType)?.let { stringResource(it) } ?: bowType

@Composable
fun targetLabel(targetType: String): String =
    if (targetType == DEFAULT_TARGET_TYPE) stringResource(R.string.setup_target_standard, targetType) else targetType

/**
 * ゲームの設定の欄(弓・距離・的・矢とエンドとラウンドの数・矢の直径・インサイドアウト・色・場所と天気と風)。
 * 始める前の設定の画面と、記入画面のゲームの設定で使う。
 *
 * @param minSizes 数の欄の下限。記録の途中のゲームでは、記録した数より小さくできない
 * @param sizesFixed 試合に参加するとき。矢・エンド・ラウンドの数は試合のものにし、変えさせない
 * @param recording 記入の途中のゲームの設定。ほかの画面へ行くボタンを出さない
 * @param onRegisterNockColor 矢の色登録を開く
 */
@Composable
fun GameSetupFields(
    form: SetupForm,
    minSizes: SetupMinSizes = SetupMinSizes(),
    sizesFixed: Boolean = false,
    part: SetupPart = SetupPart.ALL,
    recording: Boolean = false,
    onRegisterNockColor: (() -> Unit)? = null,
) {
    var other by rememberSaveable { mutableStateOf<OtherField?>(null) }
    val showGear = part != SetupPart.SIZES
    val showSizes = part != SetupPart.GEAR
    val sizeHints = !sizesFixed

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (showGear) {
            Field(
                label = stringResource(R.string.setup_bow_type),
                hint = if (isInnerTenBow(form.bowType)) stringResource(R.string.setup_inner_ten_hint) else null,
            ) {
                Choices(
                    options = BOW_TYPES.map { it to bowLabel(it) },
                    selected = form.bowType,
                    onSelect = { form.bowType = it },
                    otherValue = form.bowType,
                    onOther = { other = OtherField.BOW },
                )
            }
            Field(stringResource(R.string.setup_distance)) {
                Choices(
                    options = DISTANCE_PRESETS_M.map { it to stringResource(R.string.setup_distance_value, it) },
                    selected = form.distanceM,
                    onSelect = { form.distanceM = it },
                    otherValue = stringResource(R.string.setup_distance_value, form.distanceM),
                    onOther = { other = OtherField.DISTANCE },
                )
                SightMarkLine(
                    bowType = form.bowType,
                    distanceM = form.distanceM,
                    withLink = !recording,
                )
            }
            Field(stringResource(R.string.setup_target_type)) {
                Choices(
                    options = TARGET_TYPES.map { it to targetLabel(it) },
                    selected = form.targetType,
                    onSelect = { form.targetType = it },
                    otherValue = form.targetType,
                    onOther = { other = OtherField.TARGET },
                )
            }
        }
        if (showSizes) {
            IntegerField(
                label = stringResource(R.string.setup_end_size),
                state = form.endSize,
                range = form.endSizes(minSizes),
                hint = if (sizeHints) stringResource(R.string.setup_end_size_hint) else null,
                enabled = !sizesFixed,
            )
            IntegerField(
                label = stringResource(R.string.setup_round_size),
                state = form.roundSize,
                range = form.roundSizes(minSizes),
                hint = if (sizeHints) stringResource(R.string.setup_round_size_hint) else null,
                enabled = !sizesFixed,
            )
            IntegerField(
                label = stringResource(R.string.setup_game_size),
                state = form.gameSize,
                range = form.gameSizes(minSizes),
                hint = if (sizeHints) stringResource(R.string.setup_game_size_hint) else null,
                enabled = !sizesFixed,
            )
            val ends = form.endSize.intIn(form.endSizes(minSizes))
            val rounds = form.roundSize.intIn(form.roundSizes(minSizes))
            val games = form.gameSize.intIn(form.gameSizes(minSizes))
            if (ends != null && rounds != null && games != null) {
                Text(
                    text = pluralStringResource(R.plurals.setup_summary, ends * rounds * games, ends * rounds * games, ends, rounds, games),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showGear) {
            IntegerField(
                label = stringResource(R.string.setup_arrow_diameter),
                state = form.arrowDiameter,
                range = ARROW_DIAMETERS,
                hint = stringResource(R.string.setup_arrow_diameter_hint),
            )
            Field(
                label = null,
                hint = stringResource(R.string.setup_all_in_hint),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().toggleable(form.allIn, role = Role.Checkbox) { form.allIn = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 押す所は行の全体
                    Checkbox(
                        checked = form.allIn,
                        onCheckedChange = null,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Text(stringResource(R.string.setup_all_in))
                }
            }
            NockColorField(form.nockColor, onRegisterNockColor)
            FletchColorField(
                value = form.fletchColor,
                onChange = { form.fletchColor = it },
            )
            ConditionFields(form)
        }
    }

    when (other) {
        OtherField.BOW ->
            TextDialog(
                title = stringResource(R.string.setup_bow_other),
                label = stringResource(R.string.setup_bow_name),
                initial = form.bowType.takeIf { it !in BOW_TYPES }.orEmpty(),
                maxLength = BOW_TYPE_MAX_LENGTH,
                singleLine = true,
                confirmLabel = stringResource(R.string.ok),
                canSave = { it.isNotBlank() },
                onDismiss = { other = null },
                onSave = {
                    form.bowType = it.trim()
                    other = null
                },
            )
        OtherField.DISTANCE ->
            IntegerDialog(
                title = stringResource(R.string.setup_distance_other),
                label = stringResource(R.string.setup_distance),
                initial = form.distanceM.takeIf { it !in DISTANCE_PRESETS_M },
                range = MIN_DISTANCE_M..MAX_DISTANCE_M,
                onDismiss = { other = null },
                onSubmit = {
                    form.distanceM = it
                    other = null
                },
            )
        OtherField.TARGET ->
            IntegerDialog(
                title = stringResource(R.string.setup_target_other),
                label = stringResource(R.string.setup_target_size),
                initial = targetSizeCm(form.targetType).toInt().takeIf { form.targetType !in TARGET_TYPES },
                range = MIN_TARGET_SIZE_CM..MAX_TARGET_SIZE_CM,
                onDismiss = { other = null },
                onSubmit = {
                    form.targetType = customTargetType(it)
                    other = null
                },
            )
        null -> Unit
    }
}

/** "#rrggbb" の色。読めなければ null */
fun hexColor(hex: String): Color? =
    hex
        .removePrefix("#")
        .takeIf { it.length == 6 }
        ?.toLongOrNull(16)
        ?.let { Color(0xFF000000 or it) }

/** ノックの色の欄。登録した色を出し、「矢の色登録」で矢の写真から測り直す。写真モードは、これが無いと始められない */
@Composable
private fun NockColorField(
    value: String?,
    onRegister: (() -> Unit)?,
) {
    Field(
        label = stringResource(R.string.setup_nock_color),
        hint = stringResource(R.string.setup_nock_color_hint),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val color = value?.let(::hexColor)
            if (value != null && color != null) {
                val description = stringResource(R.string.setup_nock_color_registered, value)
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .semantics { contentDescription = description },
                )
            } else {
                Text(
                    text = stringResource(R.string.setup_nock_color_unregistered),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onRegister != null) {
                OutlinedButton(onClick = onRegister) { Text(stringResource(R.string.setup_nock_color_register)) }
            }
        }
    }
}

/** 羽根の色の名前(API の ArrowColor)と、画面に出す色・表示名 */
private val FLETCH_COLORS: Map<String, Pair<Color, Int>> =
    mapOf(
        "white" to (Color(0xFFFFFFFF) to R.string.color_white),
        "black" to (Color(0xFF1A1A1A) to R.string.color_black),
        "red" to (Color(0xFFE53935) to R.string.color_red),
        "orange" to (Color(0xFFFF7A1A) to R.string.color_orange),
        "yellow" to (Color(0xFFF4E81C) to R.string.color_yellow),
        "green" to (Color(0xFF6DFF3A) to R.string.color_green),
        "blue" to (Color(0xFF2F6FE0) to R.string.color_blue),
        "purple" to (Color(0xFF8A3FD1) to R.string.color_purple),
        "pink" to (Color(0xFFFF4FA8) to R.string.color_pink),
    )

/** 羽根の色を、色の丸を並べて選ぶ。選ばない(null)こともできる */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FletchColorField(
    value: String?,
    onChange: (String?) -> Unit,
) {
    Field(
        label = stringResource(R.string.setup_fletch_color),
        hint = stringResource(R.string.setup_arrow_color_hint),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = value == null,
                onClick = { onChange(null) },
                label = { Text(stringResource(R.string.setup_arrow_color_none)) },
            )
            for (name in ARROW_COLORS) {
                val (color, label) = FLETCH_COLORS.getValue(name)
                val description = stringResource(label)
                val isSelected = value == name
                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.RadioButton) { onChange(name) }
                            .semantics {
                                contentDescription = description
                                selected = isSelected
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    // 選んだ色は、外に輪を付ける
                    if (isSelected) Box(Modifier.size(44.dp).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape))
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                }
            }
        }
    }
}

/** 場所と天気の値から、表示名の文言へ。入力の欄と、統計の絞り込みが同じ並びで使う */
val VENUE_LABELS = mapOf("outdoor" to R.string.venue_outdoor, INDOOR to R.string.venue_indoor)
val WEATHER_LABELS =
    mapOf(
        "sunny" to R.string.weather_sunny,
        "cloudy" to R.string.weather_cloudy,
        "rain" to R.string.weather_rain,
        "snow" to R.string.weather_snow,
    )
val WIND_SPEED_LABELS =
    mapOf(
        CALM to R.string.wind_calm,
        "light" to R.string.wind_light,
        "moderate" to R.string.wind_moderate,
        "strong" to R.string.wind_strong,
    )
val WIND_DIRECTION_LABELS =
    mapOf(
        "head" to R.string.wind_head,
        "tail" to R.string.wind_tail,
        "left" to R.string.wind_left,
        "right" to R.string.wind_right,
        "shifting" to R.string.wind_shifting,
    )

/** 風の一言。強さと向きのどちらかだけでも出す。どちらも無ければ null */
@Composable
private fun windText(conditions: GameConditions): String? {
    val speed = WIND_SPEED_LABELS[conditions.windSpeed]?.let { stringResource(it) }
    val direction = WIND_DIRECTION_LABELS[conditions.windDirection]?.let { stringResource(it) }
    return if (speed != null && direction != null) stringResource(R.string.wind_value, speed, direction) else speed ?: direction
}

/** 場所・屋内外・天気・風を一行にした文。どれも無ければ null */
@Composable
fun conditionsText(
    place: String?,
    conditions: GameConditions,
): String? =
    listOfNotNull(
        place?.ifBlank { null },
        VENUE_LABELS[conditions.venue]?.let { stringResource(it) },
        WEATHER_LABELS[conditions.weather]?.let { stringResource(it) },
        windText(conditions),
    ).ifEmpty { null }?.joinToString(stringResource(R.string.condition_separator))

/** 選ばなくてもよい択一。選んだボタンをもう一度押すと、選んでいない状態に戻る */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionalChoice(
    label: String,
    options: List<String>,
    labels: Map<String, Int>,
    value: String?,
    onChange: (String?) -> Unit,
    hint: String? = null,
) {
    Field(label, hint) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                FilterChip(
                    selected = option == value,
                    onClick = { onChange(if (option == value) null else option) },
                    label = { Text(stringResource(labels.getValue(option))) },
                )
            }
        }
    }
}

/**
 * ゲームをした場所と、屋内外・天気・風。書かなくても始められるので、閉じた一行にしておき、
 * 見出しの横に今の値だけを出す
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionFields(form: SetupForm) {
    val app = LocalApp.current
    var opened by rememberSaveable { mutableStateOf(false) }
    // ゲームは API を叩かずに始められるようにしてあるので、候補は欄を開いたときに初めて読む。
    // 候補が読めなくても、打ち込めば足りるので知らせない
    var places by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(opened) {
        if (!opened || places.isNotEmpty()) return@LaunchedEffect
        val read = app.calls.attempt("場所の候補を読めなかった") { app.api.recentPlaces() }
        if (read is Attempt.Done) places = read.value
    }

    fun choose(next: GameConditions) {
        form.conditions = next.withoutMeaningless()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val toggle = stringResource(if (opened) R.string.setup_conditions_close else R.string.setup_conditions_open)
        val summary = conditionsText(form.place.text.toString().trim(), form.conditions) ?: stringResource(R.string.not_set)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = toggle) { opened = !opened }
                    .semantics { stateDescription = summary },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setup_conditions),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (opened) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
            )
        }
        AnimatedVisibility(opened) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.setup_conditions_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    state = form.place,
                    label = { Text(stringResource(R.string.term_place)) },
                    supportingText = { Text(stringResource(R.string.setup_place_hint)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    inputTransformation = InputTransformation.maxLengthTrim(PLACE_MAX_LENGTH),
                    modifier = Modifier.fillMaxWidth(),
                )
                val typed = form.place.text.toString().trim()
                // 選んだ場所と同じ文字のときは、別の場所に選び直せるよう全部を出す
                val narrowed = if (typed in places) places else places.filter { typed in it }
                if (narrowed.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (place in narrowed.take(8)) {
                            SuggestionChip(
                                onClick = { form.place.setTextAndPlaceCursorAtEnd(place) },
                                label = { Text(place) },
                            )
                        }
                    }
                }
                OptionalChoice(
                    label = stringResource(R.string.term_venue),
                    options = VENUES,
                    labels = VENUE_LABELS,
                    value = form.conditions.venue,
                    onChange = { choose(form.conditions.copy(venue = it)) },
                )
                if (form.conditions.venue != INDOOR) {
                    OptionalChoice(
                        label = stringResource(R.string.term_weather),
                        options = WEATHERS,
                        labels = WEATHER_LABELS,
                        value = form.conditions.weather,
                        onChange = { choose(form.conditions.copy(weather = it)) },
                    )
                    OptionalChoice(
                        label = stringResource(R.string.term_wind_speed),
                        options = WIND_SPEEDS,
                        labels = WIND_SPEED_LABELS,
                        value = form.conditions.windSpeed,
                        onChange = { choose(form.conditions.copy(windSpeed = it)) },
                    )
                    if (form.conditions.windSpeed != CALM) {
                        OptionalChoice(
                            label = stringResource(R.string.term_wind_direction),
                            options = WIND_DIRECTIONS,
                            labels = WIND_DIRECTION_LABELS,
                            value = form.conditions.windDirection,
                            onChange = { choose(form.conditions.copy(windDirection = it)) },
                            hint = stringResource(R.string.setup_wind_direction_hint),
                        )
                    }
                }
            }
        }
    }
}
