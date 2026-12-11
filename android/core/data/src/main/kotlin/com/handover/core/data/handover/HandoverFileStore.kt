package com.handover.core.data.handover

import android.content.Context
import com.handover.core.common.dispatchers.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Handover evidence on the device.
 *
 * - `files/handover-evidence/<folder>/`: photos and signatures of one draft or response. They
 *   stay after the upload as the local copy of the evidence, so the person who took a photo never
 *   downloads it again. The cache may be cleared by the system, so photos are copied here first.
 * - `cache/handover/shared/`: receipts to open or share. The app's FileProvider exposes only this
 *   directory (see `:core:camera` `ShareableFiles`).
 */
interface HandoverFileStore {
    /** Copies a processed photo into [folder] under a new unique name. Returns the new path. */
    suspend fun keepPhoto(folder: String, source: File): String

    /** Writes a signature PNG into [folder] as [fileName]. Returns its path. */
    suspend fun writeSignature(folder: String, fileName: String, png: ByteArray): String

    /** Writes evidence downloaded from the server into [folder] as [fileName]. Returns its path. */
    suspend fun writeEvidence(folder: String, fileName: String, bytes: ByteArray): String

    /** The path of [fileName] in [folder] when that file exists. */
    suspend fun existing(folder: String, fileName: String): String?

    suspend fun read(path: String): ByteArray?

    suspend fun exists(path: String): Boolean

    suspend fun delete(path: String?)

    suspend fun deleteFolder(folder: String)

    /** Writes a file that may be opened by another app or shared. */
    suspend fun writeShared(fileName: String, bytes: ByteArray): File

    /** Deletes every evidence file (sign-out). */
    suspend fun clearAll()
}

internal class AppHandoverFileStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : HandoverFileStore {

    private val root: File get() = File(context.filesDir, "handover-evidence")
    private val sharedDir: File get() = File(context.cacheDir, "handover/shared").apply { mkdirs() }

    private fun folder(name: String): File = File(root, safe(name)).apply { mkdirs() }

    override suspend fun keepPhoto(folder: String, source: File): String = withContext(ioDispatcher) {
        val target = File(folder(folder), "${UUID.randomUUID()}.jpg")
        source.copyTo(target, overwrite = true)
        target.absolutePath
    }

    override suspend fun writeSignature(folder: String, fileName: String, png: ByteArray): String = withContext(ioDispatcher) {
        val target = File(folder(folder), safe(fileName))
        target.writeBytes(png)
        target.absolutePath
    }

    override suspend fun writeEvidence(folder: String, fileName: String, bytes: ByteArray): String = withContext(ioDispatcher) {
        val target = File(folder(folder), safe(fileName))
        target.writeBytes(bytes)
        target.absolutePath
    }

    override suspend fun existing(folder: String, fileName: String): String? = withContext(ioDispatcher) {
        File(File(root, safe(folder)), safe(fileName)).takeIf { it.isFile }?.absolutePath
    }

    override suspend fun read(path: String): ByteArray? = withContext(ioDispatcher) {
        File(path).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun exists(path: String): Boolean = withContext(ioDispatcher) { File(path).isFile }

    override suspend fun delete(path: String?) {
        if (path == null) return
        withContext(ioDispatcher) { File(path).delete() }
    }

    override suspend fun deleteFolder(folder: String) = withContext(ioDispatcher) {
        File(root, safe(folder)).deleteRecursively()
        Unit
    }

    override suspend fun writeShared(fileName: String, bytes: ByteArray): File = withContext(ioDispatcher) {
        File(sharedDir, safe(fileName)).apply { writeBytes(bytes) }
    }

    override suspend fun clearAll() = withContext(ioDispatcher) {
        root.deleteRecursively()
        Unit
    }

    private fun safe(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').ifEmpty { "_" }
}
