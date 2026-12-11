package com.handover.feature.assets.label

import com.handover.core.camera.label.QrLabelExporter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

enum class LabelFormat(val mimeType: String) { Png("image/png"), Pdf("application/pdf") }

/** A file ready to hand to the share sheet: a `content://` Uri as a string, and its MIME type. */
data class SharedFile(val uri: String, val mimeType: String)

/** Writes a printable QR label for an asset. */
interface AssetLabelExporter {
    suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat): SharedFile
}

internal class CameraAssetLabelExporter @Inject constructor(
    private val exporter: QrLabelExporter,
) : AssetLabelExporter {
    override suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat): SharedFile {
        val uri = when (format) {
            LabelFormat.Png -> exporter.exportPng(token, assetName, assetTag)
            LabelFormat.Pdf -> exporter.exportPdf(token, assetName, assetTag)
        }
        return SharedFile(uri.toString(), format.mimeType)
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class LabelModule {
    @Binds
    abstract fun bindLabelExporter(impl: CameraAssetLabelExporter): AssetLabelExporter
}
