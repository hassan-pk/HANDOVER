package com.handover.core.data.asset

import android.content.Context
import com.handover.core.common.dispatchers.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Asset photo files on the device.
 *
 * - `files/outbox/<file name>`: photos waiting to be uploaded. The cache may be cleared by the
 *   system at any time, so a captured photo is copied here before it is queued.
 * - `files/asset-photos/<storage path>`: photos the server has (uploaded from here or downloaded).
 */
interface PhotoFileStore {
    /** Copies [source] (a processed photo in the cache) into the outbox directory as [fileName]. */
    suspend fun queue(source: File, fileName: String): File

    suspend fun read(path: String): ByteArray?

    /** Moves an uploaded photo out of the outbox into the photo cache. Returns the new path. */
    suspend fun promote(queuedPath: String, storagePath: String): String?

    suspend fun saveDownloaded(storagePath: String, bytes: ByteArray): String

    suspend fun delete(path: String?)

    /** Deletes every photo file (sign-out). */
    suspend fun clearAll()
}

internal class AppPhotoFileStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : PhotoFileStore {

    private val outboxDir: File get() = File(context.filesDir, "outbox").apply { mkdirs() }
    private val photoDir: File get() = File(context.filesDir, "asset-photos").apply { mkdirs() }

    override suspend fun queue(source: File, fileName: String): File = withContext(ioDispatcher) {
        val target = File(outboxDir, fileName)
        source.copyTo(target, overwrite = true)
        target
    }

    override suspend fun read(path: String): ByteArray? = withContext(ioDispatcher) {
        File(path).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun promote(queuedPath: String, storagePath: String): String? = withContext(ioDispatcher) {
        val source = File(queuedPath).takeIf { it.isFile } ?: return@withContext null
        val target = photoFile(storagePath)
        target.parentFile?.mkdirs()
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
        target.absolutePath
    }

    override suspend fun saveDownloaded(storagePath: String, bytes: ByteArray): String = withContext(ioDispatcher) {
        val target = photoFile(storagePath)
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
        target.absolutePath
    }

    override suspend fun delete(path: String?) {
        if (path == null) return
        withContext(ioDispatcher) { File(path).delete() }
    }

    override suspend fun clearAll() = withContext(ioDispatcher) {
        outboxDir.deleteRecursively()
        photoDir.deleteRecursively()
        Unit
    }

    /** Storage paths are `<org>/<asset>/<file>` of safe characters; anything else is flattened. */
    private fun photoFile(storagePath: String): File =
        File(photoDir, storagePath.split('/').joinToString(File.separator) { segment ->
            segment.replace(Regex("[^A-Za-z0-9._-]"), "_").takeUnless { it.trim('.').isEmpty() } ?: "_"
        })
}
