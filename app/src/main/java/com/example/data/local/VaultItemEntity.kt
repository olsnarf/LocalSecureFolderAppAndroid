package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class VaultMediaType {
    PHOTO,
    VIDEO
}

@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val mediaType: VaultMediaType,
    val mimeType: String,
    val folderId: Long? = null,
    val encryptedFileName: String,
    val thumbnailFileName: String? = null,
    val fileSizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)
