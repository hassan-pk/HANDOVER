package com.handover.core.camera.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.handover.core.camera.R
import java.io.File

/**
 * The app's FileProvider, declared in this library's manifest with authority
 * `${applicationId}.fileprovider`. Only `cacheDir/handover/shared/` is exposed.
 */
class HandoverFileProvider : FileProvider(R.xml.handover_file_paths)

/** Writes files that may leave the app (shared or printed) and turns them into `content://` Uris. */
object ShareableFiles {
    /** `cacheDir/handover/shared`, the only directory the FileProvider exposes. */
    fun directory(context: Context): File = File(context.cacheDir, "handover/shared").apply { mkdirs() }

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    /** A `content://` Uri for [file], which must be inside [directory]. */
    fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

    /** Reduces [name] to a safe file name: letters, digits, dot, dash and underscore. */
    fun safeFileName(name: String, fallback: String = "file"): String =
        name.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(80).ifEmpty { fallback }

    /** An ACTION_SEND chooser intent granting read access to [uri]. */
    fun shareIntent(uri: Uri, mimeType: String, chooserTitle: CharSequence? = null): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
