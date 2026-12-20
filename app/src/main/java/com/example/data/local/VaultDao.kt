package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAt DESC")
    fun observeAllItems(): Flow<List<VaultItemEntity>>

    @Query("SELECT * FROM vault_folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAllFolders(): Flow<List<VaultFolderEntity>>

    @Query("SELECT COUNT(*) FROM vault_folders")
    suspend fun getFolderCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: VaultItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: VaultFolderEntity): Long

    @Query("UPDATE vault_folders SET name = :newName WHERE id = :folderId")
    suspend fun renameFolder(folderId: Long, newName: String)

    @Query("UPDATE vault_items SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderFromItems(folderId: Long)

    @Query("DELETE FROM vault_folders WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: Long)

    @Query("UPDATE vault_items SET isFavorite = :isFavorite WHERE id IN (:ids)")
    suspend fun updateFavoriteForIds(ids: List<Long>, isFavorite: Boolean)

    @Query("UPDATE vault_items SET folderId = :targetFolderId WHERE id IN (:ids)")
    suspend fun moveItemsToFolder(ids: List<Long>, targetFolderId: Long?)

    @Query("SELECT * FROM vault_items WHERE id IN (:ids)")
    suspend fun getItemsByIds(ids: List<Long>): List<VaultItemEntity>

    @Query("DELETE FROM vault_items WHERE id IN (:ids)")
    suspend fun deleteItemsByIds(ids: List<Long>)
}
