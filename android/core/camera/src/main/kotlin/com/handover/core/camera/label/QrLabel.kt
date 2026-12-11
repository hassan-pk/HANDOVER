package com.handover.core.camera.label

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.handover.core.camera.R
import com.handover.core.camera.qr.QrCodeGenerator
import com.handover.core.camera.qr.QrPayload
import com.handover.core.camera.share.ShareableFiles
import com.handover.core.common.dispatchers.IoDispatcher
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

/**
 * An on-screen asset label: QR code, asset name and tag, always black on white so it can be scanned
 * from the screen in dark mode too. [qrContent] is normally `QrPayload.assetUri(token)`.
 */
@Composable
fun QrLabel(
    qrContent: String,
    assetName: String,
    assetTag: String,
    modifier: Modifier = Modifier,
    qrSize: Dp = 200.dp,
) {
    val sizePx = with(LocalDensity.current) { qrSize.roundToPx() }.coerceAtLeast(64)
    val bitmap = remember(qrContent, sizePx) { QrCodeGenerator.bitmap(qrContent, sizePx).asImageBitmap() }
    val description = stringResource(R.string.camera_qr_label_description, assetName, assetTag)
    Column(
        modifier
            .background(Color.White, MaterialTheme.shapes.medium)
            .border(1.dp, Color.LightGray, MaterialTheme.shapes.medium)
            .padding(Spacing.lg)
            .clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Image(bitmap, contentDescription = null, filterQuality = FilterQuality.None, modifier = Modifier.size(qrSize))
        Text(
            assetName,
            color = Color.Black,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(qrSize),
        )
        Text(assetTag, color = Color.DarkGray, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}

/** Draws printable labels with plain Android graphics (no UI needed), e.g. for share or print. */
object QrLabelRenderer {
    const val DEFAULT_WIDTH_PX = 600

    /**
     * Renders a [widthPx]-wide label: QR code with its quiet zone, then the asset name (up to two lines,
     * ellipsised) and the tag in monospace. White background, black text.
     */
    fun render(qrContent: String, assetName: String, assetTag: String, widthPx: Int = DEFAULT_WIDTH_PX): Bitmap {
        require(widthPx >= 200) { "Label is too narrow to scan" }
        val padding = widthPx / 20
        val qrSize = widthPx - 2 * padding
        val textWidth = widthPx - 2 * padding

        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = widthPx / 14f
            typeface = Typeface.DEFAULT_BOLD
        }
        val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.DKGRAY
            textSize = widthPx / 18f
            typeface = Typeface.MONOSPACE
        }
        val nameLayout = StaticLayout.Builder.obtain(assetName, 0, assetName.length, namePaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val tagLayout = StaticLayout.Builder.obtain(assetTag, 0, assetTag.length, tagPaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(1)
            .setEllipsize(TextUtils.TruncateAt.MIDDLE)
            .build()

        val gap = padding / 2
        val height = padding + qrSize + gap + nameLayout.height + gap / 2 + tagLayout.height + padding
        val label = createBitmap(widthPx, height)
        val canvas = Canvas(label)
        canvas.drawColor(android.graphics.Color.WHITE)

        val qr = QrCodeGenerator.bitmap(qrContent, qrSize)
        canvas.drawBitmap(qr, null, Rect(padding, padding, padding + qrSize, padding + qrSize), null)
        qr.recycle()

        canvas.withTranslation(padding.toFloat(), (padding + qrSize + gap).toFloat()) {
            nameLayout.draw(this)
            translate(0f, (nameLayout.height + gap / 2).toFloat())
            tagLayout.draw(this)
        }
        return label
    }
}

/**
 * Writes asset labels to `cacheDir/handover/shared/` and returns FileProvider `content://` Uris ready
 * for [ShareableFiles.shareIntent] or the print framework.
 */
class QrLabelExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /** A PNG of the label for [token]. */
    suspend fun exportPng(token: String, assetName: String, assetTag: String): Uri = withContext(ioDispatcher) {
        val file = labelFile(assetTag, "png")
        val bitmap = QrLabelRenderer.render(QrPayload.assetUri(token), assetName, assetTag)
        try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        ShareableFiles.uriFor(context, file)
    }

    /**
     * A one-page PDF with the label centred at [labelWidthInches] wide, which print dialogs and label
     * printers handle well.
     */
    suspend fun exportPdf(
        token: String,
        assetName: String,
        assetTag: String,
        labelWidthInches: Float = 2f,
    ): Uri = withContext(ioDispatcher) {
        val file = labelFile(assetTag, "pdf")
        // Render at 300 dpi for sharp print output; PDF units are points (1/72 in).
        val bitmap = QrLabelRenderer.render(QrPayload.assetUri(token), assetName, assetTag, (labelWidthInches * 300).toInt())
        val margin = 18 // 0.25 in
        val labelW = labelWidthInches * POINTS_PER_INCH
        val labelH = labelW * bitmap.height / bitmap.width
        val document = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder((labelW + 2 * margin).toInt(), (labelH + 2 * margin).toInt(), 1).create()
            val page = document.startPage(pageInfo)
            val dest = RectF(margin.toFloat(), margin.toFloat(), margin + labelW, margin + labelH)
            page.canvas.drawBitmap(bitmap, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
            document.finishPage(page)
            FileOutputStream(file).use { document.writeTo(it) }
        } finally {
            document.close()
            bitmap.recycle()
        }
        ShareableFiles.uriFor(context, file)
    }

    private fun labelFile(assetTag: String, extension: String): File =
        File(ShareableFiles.directory(context), "label-${ShareableFiles.safeFileName(assetTag, "asset")}.$extension")

    private companion object {
        const val POINTS_PER_INCH = 72f
    }
}

@Preview
@Composable
private fun QrLabelPreview() = HandoverTheme {
    QrLabel(QrPayload.assetUri("Xy7_k2Lm9QpR4tVw8zA1bC"), "MacBook Pro 14\" (2024)", "LAP-0042")
}
