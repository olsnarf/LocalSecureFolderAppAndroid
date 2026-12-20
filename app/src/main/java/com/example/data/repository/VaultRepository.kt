package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.VaultDao
import com.example.data.local.VaultFolderEntity
import com.example.data.local.VaultItemEntity
import com.example.data.local.VaultMediaType
import com.example.data.security.VaultCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID

data class ImportSummary(
    val importedCount: Int,
    val failedCount: Int,
    /** Original URIs whose encrypted copies succeeded and were verified non-empty. */
    val importedSourceUris: List<Uri> = emptyList()
)

data class RemoveOriginalsResult(
    val deletedDirectlyCount: Int,
    val pendingMediaStoreDeleteUris: List<Uri>,
    val unsupportedCount: Int
)

class VaultRepository(
    context: Context,
    private val dao: VaultDao,
    val cryptoManager: VaultCryptoManager
) {
    private val appContext = context.applicationContext

    val allItems: Flow<List<VaultItemEntity>> = dao.observeAllItems()
    val allFolders: Flow<List<VaultFolderEntity>> = dao.observeAllFolders()

    suspend fun ensureDefaultFolders() = withContext(Dispatchers.IO) {
        if (dao.getFolderCount() == 0) {
            dao.insertFolder(VaultFolderEntity(name = "Personal", iconKey = "person"))
            dao.insertFolder(VaultFolderEntity(name = "Documents", iconKey = "badge"))
            dao.insertFolder(VaultFolderEntity(name = "Travel", iconKey = "flight"))
        }
    }

    suspend fun createFolder(name: String, iconKey: String = "folder"): Long =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim().take(40)
            require(trimmed.isNotEmpty()) { "Folder name cannot be empty" }
            dao.insertFolder(VaultFolderEntity(name = trimmed, iconKey = iconKey))
        }

    suspend fun renameFolder(folderId: Long, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim().take(40)
        if (trimmed.isNotEmpty()) {
            dao.renameFolder(folderId, trimmed)
        }
    }

    suspend fun deleteFolder(folderId: Long) = withContext(Dispatchers.IO) {
        dao.clearFolderFromItems(folderId)
        dao.deleteFolderById(folderId)
    }

    suspend fun toggleFavorite(item: VaultItemEntity) = withContext(Dispatchers.IO) {
        dao.updateFavoriteForIds(listOf(item.id), !item.isFavorite)
    }

    suspend fun setFavoriteForIds(ids: List<Long>, favorite: Boolean) =
        withContext(Dispatchers.IO) {
            if (ids.isNotEmpty()) dao.updateFavoriteForIds(ids, favorite)
        }

    suspend fun moveItemsToFolder(ids: List<Long>, targetFolderId: Long?) =
        withContext(Dispatchers.IO) {
            if (ids.isNotEmpty()) dao.moveItemsToFolder(ids, targetFolderId)
        }

    suspend fun deleteItemsPermanently(ids: List<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val items = dao.getItemsByIds(ids)
        items.forEach { item ->
            cryptoManager.deleteVaultFile(item.encryptedFileName)
            cryptoManager.deleteVaultFile(item.thumbnailFileName)
        }
        dao.deleteItemsByIds(ids)
    }

    suspend fun importMediaUris(
        uris: List<Uri>,
        targetFolderId: Long?,
        onProgress: (current: Int, total: Int) -> Unit
    ): ImportSummary = withContext(Dispatchers.IO) {
        var imported = 0
        var failed = 0
        val importedSourceUris = mutableListOf<Uri>()
        val resolver = appContext.contentResolver

        uris.forEachIndexed { index, uri ->
            onProgress(index + 1, uris.size)
            var createdEncryptedName: String? = null
            var createdThumbName: String? = null
            val result = runCatching {
                val rawMime = resolver.getType(uri) ?: "application/octet-stream"
                val isVideo = rawMime.startsWith("video/", ignoreCase = true)
                val mediaType = if (isVideo) VaultMediaType.VIDEO else VaultMediaType.PHOTO
                val displayName = queryDisplayName(uri)
                    ?: if (isVideo) "Video_${System.currentTimeMillis()}.mp4"
                    else "Photo_${System.currentTimeMillis()}.jpg"

                val (encryptedName, encryptedSize) = resolver.openInputStream(uri)?.use { stream ->
                    cryptoManager.encryptStreamToVault(stream, extension = "vlt")
                } ?: error("Cannot open selected media stream")
                createdEncryptedName = encryptedName

                // Only treat the import as verified if the encrypted payload is non-empty
                check(encryptedSize > 0L) { "Encrypted output file is empty" }

                val meta = if (isVideo) {
                    extractVideoMetadataAndThumbnail(uri)
                } else {
                    extractPhotoMetadataAndThumbnail(uri)
                }

                val thumbEncryptedName = meta.thumbnailBytes?.let { bytes ->
                    cryptoManager.encryptBytesToVault(bytes, extension = "thm")
                }
                createdThumbName = thumbEncryptedName

                val entity = VaultItemEntity(
                    displayName = displayName,
                    mediaType = mediaType,
                    mimeType = if (rawMime == "application/octet-stream") {
                        if (isVideo) "video/mp4" else "image/jpeg"
                    } else rawMime,
                    folderId = targetFolderId,
                    encryptedFileName = encryptedName,
                    thumbnailFileName = thumbEncryptedName,
                    fileSizeBytes = encryptedSize,
                    durationMs = meta.durationMs,
                    width = meta.width,
                    height = meta.height,
                    isFavorite = false,
                    addedAt = System.currentTimeMillis()
                )
                dao.insertItem(entity)
            }
            if (result.isSuccess) {
                imported++
                importedSourceUris.add(uri)
            } else {
                // Prevent orphaned ciphertext files if metadata insert or thumbnail step fails
                cryptoManager.deleteVaultFile(createdEncryptedName)
                cryptoManager.deleteVaultFile(createdThumbName)
                failed++
            }
        }

        ImportSummary(
            importedCount = imported,
            failedCount = failed,
            importedSourceUris = importedSourceUris
        )
    }

    /**
     * Attempts to remove original files from the device after their encrypted vault copies
     * have already been verified and saved.
     *
     * Strategy (zero broad storage permissions):
     * 1. For SAF document URIs supporting FLAG_SUPPORTS_DELETE, try DocumentsContract.deleteDocument.
     * 2. On Android 11+ (API 30+), resolve remaining URIs via MediaStore.getMediaUri so the caller
     *    can launch Android's official MediaStore.createDeleteRequest user-consent dialog.
     * 3. Any cloud/read-only URI that cannot be deleted is counted as [RemoveOriginalsResult.unsupportedCount].
     */
    suspend fun removeOriginalUris(uris: List<Uri>): RemoveOriginalsResult =
        withContext(Dispatchers.IO) {
            val resolver = appContext.contentResolver
            var deletedDirectly = 0
            val pendingMediaStoreUris = mutableListOf<Uri>()
            var unsupported = 0

            for (uri in uris) {
                // On API 30+, MediaStore.createDeleteRequest gives the cleanest single batch prompt
                // for media documents backed by MediaStore. Try resolving a real MediaStore URI first
                // only when DocumentsContract direct deletion isn't available or fails.
                var deleted = false

                if (DocumentsContract.isDocumentUri(appContext, uri)) {
                    val supportsDelete = querySupportsDelete(uri)
                    if (supportsDelete) {
                        deleted = runCatching {
                            DocumentsContract.deleteDocument(resolver, uri)
                        }.getOrDefault(false)
                    }
                }

                if (deleted) {
                    deletedDirectly++
                    continue
                }

                // Fallback to MediaStore.getMediaUri + createDeleteRequest (API 30+)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val mediaUri = resolveMediaStoreUri(uri)
                    if (mediaUri != null) {
                        pendingMediaStoreUris.add(mediaUri)
                        continue
                    }
                }

                unsupported++
            }

            RemoveOriginalsResult(
                deletedDirectlyCount = deletedDirectly,
                pendingMediaStoreDeleteUris = pendingMediaStoreUris,
                unsupportedCount = unsupported
            )
        }

    private fun querySupportsDelete(uri: Uri): Boolean {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    if (idx >= 0) {
                        val flags = cursor.getInt(idx)
                        (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    } else false
                } else false
            } ?: false
        }.getOrDefault(false)
    }

    private fun resolveMediaStoreUri(uri: Uri): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        // Already a standard external MediaStore URI
        if (uri.authority == MediaStore.AUTHORITY &&
            uri.path?.startsWith("/external/") == true &&
            uri.path?.contains("/picker/") != true
        ) {
            return uri
        }
        return runCatching {
            MediaStore.getMediaUri(appContext, uri)
        }.getOrNull()
    }

    suspend fun exportItemToUri(item: VaultItemEntity, destinationUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            val tempFile = File(cryptoManager.playbackCacheDir, "export_${UUID.randomUUID()}.tmp")
            try {
                cryptoManager.decryptToFile(item.encryptedFileName, tempFile)
                val outStream = appContext.contentResolver.openOutputStream(destinationUri)
                    ?: return@withContext false
                outStream.use { dest ->
                    FileInputStream(tempFile).use { src ->
                        src.copyTo(dest, bufferSize = 32 * 1024)
                    }
                }
                true
            } catch (_: Exception) {
                false
            } finally {
                if (tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }

    suspend fun loadThumbnail(thumbnailFileName: String?): Bitmap? {
        if (thumbnailFileName == null) return null
        return cryptoManager.loadThumbnailBitmap(thumbnailFileName)
    }

    suspend fun loadFullPhoto(item: VaultItemEntity): Bitmap? {
        return cryptoManager.loadFullPhotoBitmap(item.encryptedFileName)
    }

    suspend fun decryptVideoForPlayback(item: VaultItemEntity): File? =
        runCatching {
            cryptoManager.decryptVideoForPlayback(item.encryptedFileName, item.mimeType)
        }.getOrNull()

    fun scrubCaches() {
        cryptoManager.clearMemoryCaches()
        cryptoManager.clearPlaybackCache()
    }

    fun scrubPlaybackCacheOnly() {
        cryptoManager.clearPlaybackCache()
    }

    private data class MediaMeta(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L,
        val thumbnailBytes: ByteArray? = null
    )

    private fun extractPhotoMetadataAndThumbnail(uri: Uri): MediaMeta {
        val resolver = appContext.contentResolver
        var width = 0
        var height = 0
        var orientation = ExifInterface.ORIENTATION_NORMAL

        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }

        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, opts)
                width = opts.outWidth
                height = opts.outHeight
            }
        }

        val thumbBytes = runCatching {
            val sample = computeSampleSize(width, height, targetMaxPx = 420)
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                decodeBitmapSampled(stream, sample)
            } ?: return@runCatching null

            val rotated = applyExifOrientation(decoded, orientation)
            val scaled = scaleDownIfNeeded(rotated, maxDimension = 420)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (scaled != decoded && !scaled.isRecycled) scaled.recycle()
            if (rotated != decoded && rotated != scaled && !rotated.isRecycled) rotated.recycle()
            if (!decoded.isRecycled) decoded.recycle()
            out.toByteArray()
        }.getOrNull()

        val swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE

        return MediaMeta(
            width = if (swapped) height else width,
            height = if (swapped) width else height,
            durationMs = 0L,
            thumbnailBytes = thumbBytes
        )
    }

    private fun extractVideoMetadataAndThumbnail(uri: Uri): MediaMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
            )?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
            )?.toIntOrNull() ?: 0
            val frame = retriever.getFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
            val thumbBytes = frame?.let { raw ->
                val scaled = scaleDownIfNeeded(raw, maxDimension = 420)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                if (scaled != raw && !scaled.isRecycled) scaled.recycle()
                if (!raw.isRecycled) raw.recycle()
                out.toByteArray()
            }
            MediaMeta(width = width, height = height, durationMs = durationMs, thumbnailBytes = thumbBytes)
        } catch (_: Exception) {
            MediaMeta()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeBitmapSampled(stream: InputStream, sampleSize: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeStream(stream, null, opts)
    }

    private fun computeSampleSize(width: Int, height: Int, targetMaxPx: Int): Int {
        var sample = 1
        val maxDim = maxOf(width, height)
        while (maxDim / sample > targetMaxPx * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }
}
