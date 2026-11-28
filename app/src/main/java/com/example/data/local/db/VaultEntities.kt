package com.example.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "vault_config")
data class VaultConfigEntity(
    @PrimaryKey val id: String = "vault",
    val saltBase64: String,
    val keyVerifierHash: String,
    val kdfIterations: Long = 120000L,
    val cipherSuite: String = "AES-256-GCM",
    val autoLockEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "folders")
data class DocumentFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorHex: String = "#10B981",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "documents",
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["updatedAtMillis"])
    ]
)
data class ScannedDocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val folderId: String? = null,
    val pageCount: Int = 0,
    val encryptedOcrText: String? = null,
    val encryptedOcrIv: String? = null,
    val encryptedTitle: String? = null,
    val encryptedTitleIv: String? = null,
    val cipherUsed: String = "AES-256-GCM",
    val vaultProtected: Boolean = false,
    val ocrWordCount: Int = 0,
    val tagsCsv: String = "",
    val cloudTarget: String? = "LOCAL_VAULT",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = ScannedDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["documentId", "pageIndex"])
    ]
)
data class ScannedPageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val filterMode: String,
    val rotationDegrees: Int,
    val localFilePath: String?,
    val encryptedPageOcr: String?,
    val encryptedPageOcrIv: String?,
    val widthPx: Int,
    val heightPx: Int,
    val savedToGallery: Boolean,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)
