package com.example.data.local

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.example.data.crypto.VaultCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Manages E2EE local page storage in app-private vault directory and automatic
 * MediaStore JPG export to device Gallery (Pictures/ScanVault) without broad storage permissions.
 */
class LocalVaultStorage(
    private val context: Context,
    private val cryptoManager: VaultCryptoManager
) {
    private val vaultDir: File
        get() = File(context.filesDir, "vault_pages").apply { if (!exists()) mkdirs() }

    suspend fun saveEncryptedPage(
        pageId: String,
        bitmap: Bitmap,
        vaultProtected: Boolean
    ): String = withContext(Dispatchers.IO) {
        val jpegBytes = ByteArrayOutputStream().use { baos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 96, baos)
            baos.toByteArray()
        }
        val (cipherBytes, iv) = cryptoManager.encryptBytes(jpegBytes, usePassphraseIfAvailable = vaultProtected)
        val cipherUsed = cryptoManager.currentCipherName(vaultProtected)
        val file = File(vaultDir, "$pageId.svenc")
        file.outputStream().use { out ->
            val header = "${cipherUsed}|${iv.size}|".toByteArray(Charsets.UTF_8)
            out.write(header.size)
            out.write(header)
            out.write(iv)
            out.write(cipherBytes)
        }
        file.absolutePath
    }

    suspend fun loadDecryptedPageBitmap(
        pageId: String,
        fallbackEncryptedBase64: String? = null,
        fallbackIvBase64: String? = null,
        cipherUsed: String = "AES-256-GCM"
    ): Bitmap? = withContext(Dispatchers.IO) {
        val localFile = File(vaultDir, "$pageId.svenc")
        if (localFile.exists()) {
            try {
                val allBytes = localFile.readBytes()
                val headerLen = allBytes[0].toInt() and 0xFF
                val headerStr = String(allBytes, 1, headerLen, Charsets.UTF_8)
                val parts = headerStr.split("|")
                val fileCipher = parts[0]
                val ivLen = parts[1].toInt()
                val ivStart = 1 + headerLen
                val iv = allBytes.copyOfRange(ivStart, ivStart + ivLen)
                val cipherBytes = allBytes.copyOfRange(ivStart + ivLen, allBytes.size)
                val plainBytes = cryptoManager.decryptBytes(cipherBytes, iv, fileCipher)
                if (plainBytes != null) {
                    return@withContext BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
                }
            } catch (_: Exception) {
                // Fall back to Firestore encrypted copy below if local file unreadable
            }
        }

        if (!fallbackEncryptedBase64.isNullOrBlank() && !fallbackIvBase64.isNullOrBlank()) {
            return@withContext try {
                val cipherBytes = Base64.decode(fallbackEncryptedBase64, Base64.NO_WRAP)
                val iv = Base64.decode(fallbackIvBase64, Base64.NO_WRAP)
                val plainBytes = cryptoManager.decryptBytes(cipherBytes, iv, cipherUsed) ?: return@withContext null
                BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
            } catch (_: Exception) {
                null
            }
        }
        null
    }

    fun deleteLocalPage(pageId: String) {
        File(vaultDir, "$pageId.svenc").delete()
    }

    fun countEncryptedFiles(): Int = vaultDir.listFiles()?.count { it.extension == "svenc" } ?: 0

    /**
     * Automatically saves an edited high-resolution JPG directly to the Android Gallery
     * under Pictures/ScanVault using MediaStore (zero runtime permissions on Android 10+).
     */
    suspend fun saveJpgToGallery(bitmap: Bitmap, fileNamePrefix: String): Uri? = withContext(Dispatchers.IO) {
        val safeName = fileNamePrefix
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(40)
            .ifBlank { "ScanVault" }
        val displayName = "${safeName}_${System.currentTimeMillis()}.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ScanVault")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = resolver.insert(collection, values) ?: return@withContext null
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 97, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            itemUri
        } catch (_: Exception) {
            resolver.delete(itemUri, null, null)
            null
        }
    }
}
