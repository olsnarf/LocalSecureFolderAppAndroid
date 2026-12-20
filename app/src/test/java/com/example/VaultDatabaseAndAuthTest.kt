package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VaultDatabase
import com.example.data.local.VaultFolderEntity
import com.example.data.local.VaultItemEntity
import com.example.data.local.VaultMediaType
import com.example.data.security.PinAuthManager
import com.example.data.security.PinVerifyResult
import com.example.data.security.RecoveryVerifyResult
import com.example.data.security.RemoveOriginalsMode
import com.example.data.security.VaultPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultDatabaseAndAuthTest {

    private lateinit var context: Context
    private lateinit var db: VaultDatabase
    private lateinit var prefs: VaultPreferences
    private lateinit var authManager: PinAuthManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = VaultPreferences(context)
        authManager = PinAuthManager(prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun manifest_disablesBackupAndRequestsZeroStorageOrInternetPermissions() {
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertEquals(
            "Expected allowBackup to be false for private vault app",
            0,
            appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP
        )

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        val forbidden = setOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_MEDIA",
            "android.permission.INTERNET"
        )
        val intersection = requested.intersect(forbidden)
        assertTrue("Unexpected forbidden permissions: $intersection", intersection.isEmpty())
    }

    @Test
    fun roomDao_supportsFolderAndItemLifecycle() = runBlocking {
        val dao = db.vaultDao()

        val folderId = dao.insertFolder(VaultFolderEntity(name = "Private", iconKey = "person"))
        val otherFolderId = dao.insertFolder(VaultFolderEntity(name = "Receipts", iconKey = "badge"))
        assertEquals(2, dao.getFolderCount())

        dao.renameFolder(folderId, "Personal Vault")
        assertTrue(dao.observeAllFolders().first().any { it.id == folderId && it.name == "Personal Vault" })

        val itemId1 = dao.insertItem(
            VaultItemEntity(
                displayName = "photo_1.jpg",
                mediaType = VaultMediaType.PHOTO,
                mimeType = "image/jpeg",
                folderId = folderId,
                encryptedFileName = "a.vlt",
                thumbnailFileName = "a.thm",
                fileSizeBytes = 2048L
            )
        )
        val itemId2 = dao.insertItem(
            VaultItemEntity(
                displayName = "video_1.mp4",
                mediaType = VaultMediaType.VIDEO,
                mimeType = "video/mp4",
                folderId = folderId,
                encryptedFileName = "b.vlt",
                thumbnailFileName = null,
                fileSizeBytes = 8192L,
                durationMs = 12_000L
            )
        )

        dao.updateFavoriteForIds(listOf(itemId1), true)
        assertTrue(dao.getItemsByIds(listOf(itemId1)).single().isFavorite)

        dao.moveItemsToFolder(listOf(itemId2), otherFolderId)
        assertEquals(otherFolderId, dao.getItemsByIds(listOf(itemId2)).single().folderId)

        dao.clearFolderFromItems(folderId)
        dao.deleteFolderById(folderId)
        assertEquals(null, dao.getItemsByIds(listOf(itemId1)).single().folderId)

        dao.deleteItemsByIds(listOf(itemId1, itemId2))
        assertTrue(dao.observeAllItems().first().isEmpty())
    }

    @Test
    fun pinAuth_hashesVerifiesAndEnforcesExponentialCooldown() = runBlocking {
        authManager.setPin("4829")
        assertEquals(PinVerifyResult.Success, authManager.verifyPin("4829"))

        // 4 wrong attempts warn without locking out
        repeat(4) { i ->
            val result = authManager.verifyPin("0000")
            assertTrue("Expected WrongPin on attempt ${i + 1}, got $result", result is PinVerifyResult.WrongPin)
            assertEquals(4 - i, (result as PinVerifyResult.WrongPin).attemptsRemainingBeforeCooldown)
        }

        // 5th wrong attempt triggers 30s cooldown
        val locked = authManager.verifyPin("0000")
        assertTrue("Expected LockedOut on 5th failed attempt", locked is PinVerifyResult.LockedOut)
        assertTrue((locked as PinVerifyResult.LockedOut).remainingSeconds in 25L..30L)

        // Even the right PIN is blocked during cooldown
        val blockedEvenIfRight = authManager.verifyPin("4829")
        assertTrue(blockedEvenIfRight is PinVerifyResult.LockedOut)
    }

    @Test
    fun recoveryCode_verifiesCaseInsensitivelyAndIsRateLimited() = runBlocking {
        prefs.resetFailedAttempts()
        val code = authManager.generateAndSaveRecoveryCode()
        assertEquals(9, code.length)
        assertEquals('-', code[4])

        // Wrong recovery attempts share brute-force lockout protection
        repeat(4) { i ->
            val result = authManager.verifyRecoveryCode("ZZZZ-ZZZZ")
            assertTrue(result is RecoveryVerifyResult.InvalidCode)
            assertEquals(4 - i, (result as RecoveryVerifyResult.InvalidCode).attemptsRemainingBeforeCooldown)
        }
        val locked = authManager.verifyRecoveryCode("ZZZZ-ZZZZ")
        assertTrue(locked is RecoveryVerifyResult.LockedOut)

        // Reset lockout and verify valid code in lowercase without hyphen
        prefs.resetFailedAttempts()
        val normalizedInput = code.replace("-", "").lowercase()
        assertEquals(RecoveryVerifyResult.Success, authManager.verifyRecoveryCode(normalizedInput))
    }

    @Test
    fun preferences_persistSecurityAndImportSettingsSafely() = runBlocking {
        prefs.setRemoveOriginalsMode(RemoveOriginalsMode.ALWAYS)
        prefs.setBlockScreenshots(false)
        prefs.setAutoLockDelayMs(60_000L)
        prefs.setGridColumns(99) // Must clamp to 4
        prefs.setThemeMode(ThemeMode.LIGHT)

        val snap = prefs.getSnapshot()
        assertEquals(RemoveOriginalsMode.ALWAYS, snap.removeOriginalsMode)
        assertFalse(snap.blockScreenshots)
        assertEquals(60_000L, snap.autoLockDelayMs)
        assertEquals(4, snap.gridColumns)
        assertEquals(ThemeMode.LIGHT, snap.themeMode)
    }
}
