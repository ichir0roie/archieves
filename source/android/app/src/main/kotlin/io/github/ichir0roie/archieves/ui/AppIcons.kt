package io.github.ichir0roie.archieves.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// material-icons-core に無いアイコン。色は Icon の tint が決める

private fun commentIcon(filled: Boolean): ImageVector =
    ImageVector
        .Builder(
            name = if (filled) "CommentFilled" else "Comment",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            verticalLineTo(16f)
            horizontalLineTo(9f)
            lineTo(4f, 20f)
            close()
        }.build()

/** 吹き出し。コメントを書く */
val CommentIcon: ImageVector by lazy { commentIcon(filled = false) }

/** 塗った吹き出し。コメントが書いてある */
val CommentFilledIcon: ImageVector by lazy { commentIcon(filled = true) }
