package com.rush.flashcards.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom in-app vector icon artwork styled with the smooth, continuously curved
 * silhouette and rounded stroke geometry of the RUSH adaptive launcher icon,
 * rendered directly as standalone glyphs without enclosing square boxes or tiles.
 */
object RushIcons {

    /**
     * Smoothly curved layered flashcard stack glyph for the Flashcards study format.
     */
    val Flashcards: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushFlashcards",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 4.2f)
                horizontalLineTo(17.2f)
                curveTo(19.0f, 4.2f, 20.2f, 5.4f, 20.2f, 7.2f)
                verticalLineTo(15.2f)
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.2f, 7.4f)
                horizontalLineTo(14.6f)
                curveTo(16.5f, 7.4f, 17.6f, 8.5f, 17.6f, 10.4f)
                verticalLineTo(17.2f)
                curveTo(17.6f, 19.1f, 16.5f, 20.2f, 14.6f, 20.2f)
                horizontalLineTo(7.2f)
                curveTo(5.3f, 20.2f, 4.2f, 19.1f, 4.2f, 17.2f)
                verticalLineTo(10.4f)
                curveTo(4.2f, 8.5f, 5.3f, 7.4f, 7.2f, 7.4f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(7.8f, 12.2f)
                horizontalLineTo(14.0f)
                moveTo(7.8f, 15.6f)
                horizontalLineTo(11.8f)
            }
        }.build()
    }

    /**
     * Smoothly curved choice-list and check glyph for the Multiple Choice study format.
     */
    val MultipleChoice: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushMultipleChoice",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(6.2f, 5.2f)
                curveTo(7.3f, 5.2f, 8.2f, 6.1f, 8.2f, 7.2f)
                curveTo(8.2f, 8.3f, 7.3f, 9.2f, 6.2f, 9.2f)
                curveTo(5.1f, 9.2f, 4.2f, 8.3f, 4.2f, 7.2f)
                curveTo(4.2f, 6.1f, 5.1f, 5.2f, 6.2f, 5.2f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(11.2f, 7.2f)
                horizontalLineTo(19.4f)
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.4f, 12.3f)
                lineTo(5.9f, 13.8f)
                lineTo(8.6f, 10.9f)
                moveTo(11.2f, 12.4f)
                horizontalLineTo(19.4f)
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(6.2f, 15.8f)
                curveTo(7.2f, 15.8f, 8.0f, 16.6f, 8.0f, 17.6f)
                curveTo(8.0f, 18.6f, 7.2f, 19.4f, 6.2f, 19.4f)
                curveTo(5.2f, 19.4f, 4.4f, 18.6f, 4.4f, 17.6f)
                curveTo(4.4f, 16.6f, 5.2f, 15.8f, 6.2f, 15.8f)
                close()
                moveTo(11.2f, 17.6f)
                horizontalLineTo(17.4f)
            }
        }.build()
    }

    /**
     * Smooth curved loop/clock glyph for Recall spaced-repetition mode.
     */
    val Recall: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushRecall",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(18.6f, 9.2f)
                curveTo(17.5f, 6.4f, 14.9f, 4.6f, 11.8f, 4.6f)
                curveTo(7.7f, 4.6f, 4.5f, 7.9f, 4.5f, 12.0f)
                curveTo(4.5f, 16.1f, 7.7f, 19.4f, 11.8f, 19.4f)
                curveTo(15.2f, 19.4f, 18.0f, 17.2f, 18.9f, 14.1f)
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15.4f, 9.4f)
                horizontalLineTo(19.1f)
                verticalLineTo(5.7f)
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11.8f, 8.4f)
                verticalLineTo(12.2f)
                lineTo(14.3f, 13.7f)
            }
        }.build()
    }

    /**
     * Smooth curved bolt glyph for Cram mode.
     */
    val Cram: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushCram",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13.2f, 3.8f)
                curveTo(13.2f, 3.8f, 6.4f, 11.4f, 6.0f, 12.1f)
                curveTo(5.6f, 12.8f, 6.1f, 13.5f, 6.9f, 13.5f)
                horizontalLineTo(11.4f)
                lineTo(10.5f, 20.2f)
                curveTo(10.5f, 20.2f, 17.5f, 12.5f, 17.9f, 11.8f)
                curveTo(18.3f, 11.1f, 17.8f, 10.4f, 17.0f, 10.4f)
                horizontalLineTo(12.5f)
                lineTo(13.2f, 3.8f)
                close()
            }
        }.build()
    }

    /**
     * Smoothly curved folder glyph matching adaptive icon curvature.
     */
    val DeckFolder: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushDeckFolder",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.8f, 8.2f)
                curveTo(3.8f, 6.4f, 4.9f, 5.4f, 6.7f, 5.4f)
                horizontalLineTo(9.4f)
                curveTo(10.3f, 5.4f, 10.9f, 5.8f, 11.5f, 6.5f)
                lineTo(12.3f, 7.4f)
                curveTo(12.8f, 7.9f, 13.3f, 8.2f, 14.1f, 8.2f)
                horizontalLineTo(17.3f)
                curveTo(19.1f, 8.2f, 20.2f, 9.3f, 20.2f, 11.1f)
                verticalLineTo(16.1f)
                curveTo(20.2f, 17.9f, 19.1f, 19.0f, 17.3f, 19.0f)
                horizontalLineTo(6.7f)
                curveTo(4.9f, 19.0f, 3.8f, 17.9f, 3.8f, 16.1f)
                verticalLineTo(8.2f)
                close()
            }
        }.build()
    }

    /**
     * Rounded document-and-card archive glyph representing native `.rush` packages.
     */
    val RushArchive: ImageVector by lazy {
        ImageVector.Builder(
            name = "RushArchive",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.0f, 3.8f)
                horizontalLineTo(14.2f)
                lineTo(18.6f, 8.2f)
                verticalLineTo(17.4f)
                curveTo(18.6f, 19.2f, 17.5f, 20.2f, 15.7f, 20.2f)
                horizontalLineTo(7.0f)
                curveTo(5.2f, 20.2f, 4.1f, 19.2f, 4.1f, 17.4f)
                verticalLineTo(6.6f)
                curveTo(4.1f, 4.8f, 5.2f, 3.8f, 7.0f, 3.8f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(14.0f, 3.9f)
                verticalLineTo(8.3f)
                horizontalLineTo(18.4f)
                moveTo(8.0f, 12.6f)
                horizontalLineTo(14.6f)
                moveTo(8.0f, 16.0f)
                horizontalLineTo(12.2f)
            }
        }.build()
    }
}
