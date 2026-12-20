package com.example.data.security

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages AES-256-GCM encryption/decryption of vault media files and thumbnails
 * using a hardware-backed (when available) master key stored in Android Keystore.
 *
 * File format:
 *   [1 byte: ivLength (12)] [ivLength bytes: random IV] [ciphertext + 128-bit GCM auth tag]
 */
class VaultCryptoManager(context: Context) {

    private val appContext = context.applicationContext

    val vaultMediaDir: File = File(appContext.filesDir, "vault_media").apply {
        if (!exists()) mkdirs()
        // Defense-in-depth marker against media scanners
        val noMedia = File(this, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
    }

    val playbackCacheDir: File = File(appContext.cacheDir, "vault_playback").apply {
        if (!exists()) mkdirs()
    }

    private val thumbnailCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(4 * 1024, 32 * 1024)
    ) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return (bitmap.byteCount / 1024).coerceAtLeast(1)
        }
    }

    @Synchronized
    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun resolveSafeFile(baseDir: File, fileName: String): File {
        val sanitized = File(fileName).name
        val candidate = File(baseDir, sanitized)
        val baseCanonical = baseDir.canonicalPath + File.separator
        val candidateCanonical = candidate.canonicalPath
        require(candidateCanonical.startsWith(baseCanonical)) {
            "Resolved vault path escapes base directory"
        }
        return candidate
    }

    /**
     * Encrypts [inputStream] into a new file in [vaultMediaDir] using chunked AES-256-GCM.
     * Returns pair of (encryptedFileName, encryptedSizeBytes).
     */
    suspend fun encryptStreamToVault(
        inputStream: InputStream,
        extension: String = "vlt"
    ): Pair<String, Long> = withContext(Dispatchers.IO) {
        val fileName = "${UUID.randomUUID()}.$extension"
        val outFile = resolveSafeFile(vaultMediaDir, fileName)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv

        var success = false
        try {
            FileOutputStream(outFile).use { fos ->
                fos.write(iv.size)
                fos.write(iv)

                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    val encryptedChunk = cipher.update(buffer, 0, read)
                    if (encryptedChunk != null && encryptedChunk.isNotEmpty()) {
                        fos.write(encryptedChunk)
                    }
                }
                val finalBlock = cipher.doFinal()
                if (finalBlock != null && finalBlock.isNotEmpty()) {
                    fos.write(finalBlock)
                }
                fos.fd.sync()
            }
            success = true
            Pair(fileName, outFile.length())
        } finally {
            if (!success && outFile.exists()) {
                outFile.delete()
            }
        }
    }

    /**
     * Encrypts raw bytes (e.g. a JPEG thumbnail) into [vaultMediaDir].
     */
    suspend fun encryptBytesToVault(
        plainBytes: ByteArray,
        extension: String = "thm"
    ): String = withContext(Dispatchers.IO) {
        val fileName = "${UUID.randomUUID()}.$extension"
        val outFile = resolveSafeFile(vaultMediaDir, fileName)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)

        var success = false
        try {
            FileOutputStream(outFile).use { fos ->
                fos.write(iv.size)
                fos.write(iv)
                fos.write(ciphertext)
                fos.fd.sync()
            }
            success = true
            fileName
        } finally {
            if (!success && outFile.exists()) {
                outFile.delete()
            }
        }
    }

    /**
     * Decrypts a small/medium encrypted file completely into memory (never writes plaintext to disk).
     */
    suspend fun decryptToBytes(fileName: String): ByteArray = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(vaultMediaDir, fileName)
        FileInputStream(file).use { fis ->
            val ivLen = fis.read()
            require(ivLen in 12..16) { "Invalid encrypted file header" }
            val iv = ByteArray(ivLen)
            readFully(fis, iv)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))

            val output = ByteArrayOutputStream()
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            while (true) {
                val read = fis.read(buffer)
                if (read == -1) break
                val chunk = cipher.update(buffer, 0, read)
                if (chunk != null && chunk.isNotEmpty()) {
                    output.write(chunk)
                }
            }
            val finalBlock = cipher.doFinal()
            if (finalBlock != null && finalBlock.isNotEmpty()) {
                output.write(finalBlock)
            }
            output.toByteArray()
        }
    }

    /**
     * Decrypts an encrypted file into an app-private stream output (used for SAF export or
     * ephemeral video playback). Verifies the GCM tag before returning.
     */
    suspend fun decryptToFile(
        encryptedFileName: String,
        destinationFile: File
    ): File = withContext(Dispatchers.IO) {
        val srcFile = resolveSafeFile(vaultMediaDir, encryptedFileName)
        var verified = false
        try {
            FileInputStream(srcFile).use { fis ->
                val ivLen = fis.read()
                require(ivLen in 12..16) { "Invalid encrypted file header" }
                val iv = ByteArray(ivLen)
                readFully(fis, iv)

                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))

                FileOutputStream(destinationFile).use { fos ->
                    val buffer = ByteArray(STREAM_BUFFER_SIZE)
                    while (true) {
                        val read = fis.read(buffer)
                        if (read == -1) break
                        val chunk = cipher.update(buffer, 0, read)
                        if (chunk != null && chunk.isNotEmpty()) {
                            fos.write(chunk)
                        }
                    }
                    val finalBlock = cipher.doFinal()
                    if (finalBlock != null && finalBlock.isNotEmpty()) {
                        fos.write(finalBlock)
                    }
                }
            }
            verified = true
            destinationFile
        } finally {
            if (!verified && destinationFile.exists()) {
                destinationFile.delete()
            }
        }
    }

    /**
     * Decrypts a video into a temporary playback file strictly inside [playbackCacheDir].
     */
    suspend fun decryptVideoForPlayback(
        encryptedFileName: String,
        mimeType: String
    ): File {
        val ext = when {
            mimeType.contains("webm", ignoreCase = true) -> "webm"
            mimeType.contains("3gpp", ignoreCase = true) -> "3gp"
            mimeType.contains("quicktime", ignoreCase = true) -> "mov"
            else -> "mp4"
        }
        val tempFile = resolveSafeFile(playbackCacheDir, "play_${UUID.randomUUID()}.$ext")
        return decryptToFile(encryptedFileName, tempFile)
    }

    /**
     * Decrypts a thumbnail strictly in memory with LRU caching.
     */
    suspend fun loadThumbnailBitmap(thumbnailFileName: String): Bitmap? {
        thumbnailCache.get(thumbnailFileName)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = decryptToBytes(thumbnailFileName)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bitmap != null) {
                    thumbnailCache.put(thumbnailFileName, bitmap)
                }
                bitmap
            }.getOrNull()
        }
    }

    /**
     * Decrypts a full-resolution photo strictly in memory, downsampling only if excessively large
     * so pinch-to-zoom remains crisp without risking OOM on high-megapixel images.
     */
    suspend fun loadFullPhotoBitmap(
        encryptedFileName: String,
        maxDimensionPx: Int = 2400
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = decryptToBytes(encryptedFileName)
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            } finally {
                bytes.fill(0)
            }
        }.getOrNull()
    }

    fun deleteVaultFile(fileName: String?) {
        if (fileName.isNullOrBlank()) return
        thumbnailCache.remove(fileName)
        runCatching {
            val file = resolveSafeFile(vaultMediaDir, fileName)
            if (file.exists()) file.delete()
        }
    }

    fun clearMemoryCaches() {
        thumbnailCache.evictAll()
    }

    /**
     * Overwrites length metadata / removes all ephemeral decrypted playback files immediately.
     */
    fun clearPlaybackCache() {
        runCatching {
            playbackCacheDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    runCatching {
                        FileOutputStream(file).use { it.write(ByteArray(0)) }
                    }
                    file.delete()
                }
            }
        }
    }

    private fun readFully(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val read = input.read(dest, offset, dest.size - offset)
            require(read != -1) { "Unexpected end of encrypted stream" }
            offset += read
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val largest = maxOf(width, height)
        while (largest / sample > maxDim) {
            sample *= 2
        }
        return sample
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "vaultlock_master_aes_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val STREAM_BUFFER_SIZE = 32 * 1024
    }
}
