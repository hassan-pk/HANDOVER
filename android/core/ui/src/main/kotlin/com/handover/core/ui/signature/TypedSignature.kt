package com.handover.core.ui.signature

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation

/**
 * A name typed in place of a drawn signature. The picture has the same size as a drawing and goes
 * the same way (receipt PDF, web, app), so the picture itself says that it was typed.
 */
internal object TypedSignature {
    const val MAX_LENGTH = 80

    /** A name has at least one letter, in any script. Spaces, dots and invisible characters are none. */
    fun isName(text: CharSequence): Boolean = text.codePoints().anyMatch(Character::isLetter)

    /**
     * Sets [name] in plain type, as large as fits on up to three lines, above [caption]. The system
     * typeface is used because it falls back to a font for every script.
     */
    fun draw(canvas: Canvas, name: String, caption: String) {
        val unit = canvas.height / SignatureExport.HEIGHT.toFloat()
        val padding = SignatureExport.PADDING * unit
        val width = (canvas.width - 2 * padding).toInt()
        val captionLayout = layout(caption, width, CAPTION_SIZE * unit, Typeface.DEFAULT, CAPTION_COLOR)
        val room = canvas.height - 2 * padding - captionLayout.height
        var size = NAME_SIZE * unit
        var nameLayout = layout(name, width, size, Typeface.DEFAULT_BOLD, Color.BLACK)
        while (size > MIN_NAME_SIZE * unit && !nameLayout.fits(name, room)) {
            size -= SIZE_STEP * unit
            nameLayout = layout(name, width, size, Typeface.DEFAULT_BOLD, Color.BLACK)
        }
        canvas.withTranslation(padding, padding + (room - nameLayout.height).coerceAtLeast(0f) / 2) { nameLayout.draw(this) }
        canvas.withTranslation(padding, canvas.height - padding - captionLayout.height) { captionLayout.draw(this) }
    }

    /** Low enough, and no word broken over two lines. */
    private fun StaticLayout.fits(name: String, room: Float): Boolean =
        height <= room && lineCount <= MAX_LINES && name.split(' ').all { Layout.getDesiredWidth(it, paint) <= width }

    private fun layout(text: String, width: Int, size: Float, face: Typeface, ink: Int): StaticLayout {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = face
            color = ink
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
    }

    private const val NAME_SIZE = 120f
    private const val MIN_NAME_SIZE = 40f
    private const val SIZE_STEP = 4f
    private const val MAX_LINES = 3

    /** The receipt PDF prints the picture at 16 %: this is 9 pt there. */
    private const val CAPTION_SIZE = 56f
    private val CAPTION_COLOR = Color.rgb(0x40, 0x4A, 0x66)
}
