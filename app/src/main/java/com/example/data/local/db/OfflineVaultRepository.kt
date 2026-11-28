package com.example.data.local.db

import com.example.data.model.DocumentFolder
import com.example.data.model.FilterMode
import com.example.data.model.ScannedDocument
import com.example.data.model.ScannedPage
import com.example.data.model.VaultSecurityConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class LocalPagePayload(
    val pageId: String,
    val pageIndex: Int,
    val filterMode: FilterMode,
    val rotationDegrees: Int,
    val localFilePath: String?,
    val encryptedPageOcr: String?,
    val encryptedPageOcrIv: String?,
    val widthPx: Int,
    val heightPx: Int,
    val savedToGallery: Boolean
)

class OfflineVaultRepository(
    private val dao: LocalVaultDao
) {
    fun observeDocuments(): Flow<List<ScannedDocument>> =
        dao.observeDocuments().map { list -> list.map { it.toDomain() } }

    fun observeFolders(): Flow<List<DocumentFolder>> =
        dao.observeFolders().map { list -> list.map { it.toDomain() } }

    fun observePages(documentId: String): Flow<List<ScannedPage>> =
        dao.observePages(documentId).map { list -> list.map { it.toDomain() } }

    fun observeVaultConfig(): Flow<VaultSecurityConfig?> =
        dao.observeVaultConfig().map { it?.toDomain() }

    suspend fun getPagesOnce(documentId: String): List<ScannedPage> =
        dao.getPagesOnce(documentId).map { it.toDomain() }

    suspend fun saveVaultConfig(
        saltBase64: String,
        keyVerifierHash: String,
        kdfIterations: Long,
        autoLockEnabled: Boolean
    ) {
        val now = System.currentTimeMillis()
        dao.upsertVaultConfig(
            VaultConfigEntity(
                id = "vault",
                saltBase64 = saltBase64,
                keyVerifierHash = keyVerifierHash,
                kdfIterations = kdfIterations.coerceIn(100_000L, 500_000L),
                cipherSuite = "AES-256-GCM",
                autoLockEnabled = autoLockEnabled,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
    }

    suspend fun createFolder(name: String, colorHex: String = "#10B981"): String {
        val cleanName = name.trim().take(50).ifBlank { "Folder Baru" }
        val id = "fld_${UUID.randomUUID().toString().take(10)}"
        val now = System.currentTimeMillis()
        dao.upsertFolder(
            DocumentFolderEntity(
                id = id,
                name = cleanName,
                colorHex = colorHex.take(10),
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        return id
    }

    suspend fun deleteFolder(folderId: String) {
        dao.deleteFolderAndClearDocs(folderId)
    }

    suspend fun createDocumentWithPages(
        documentId: String,
        title: String,
        folderId: String?,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        encryptedTitle: String?,
        encryptedTitleIv: String?,
        cipherUsed: String,
        vaultProtected: Boolean,
        ocrWordCount: Int,
        tags: List<String>,
        pages: List<LocalPagePayload>
    ) {
        val now = System.currentTimeMillis()
        val docEntity = ScannedDocumentEntity(
            id = documentId,
            title = title.trim().take(120).ifBlank { "Dokumen Pindaian" },
            folderId = folderId,
            pageCount = pages.size,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            encryptedTitle = encryptedTitle,
            encryptedTitleIv = encryptedTitleIv,
            cipherUsed = cipherUsed,
            vaultProtected = vaultProtected,
            ocrWordCount = ocrWordCount,
            tagsCsv = tags.joinToString(","),
            cloudTarget = "LOCAL_VAULT",
            createdAtMillis = now,
            updatedAtMillis = now
        )
        val pageEntities = pages.map { p -> p.toEntity(documentId, now) }
        dao.createDocumentWithPages(docEntity, pageEntities)
    }

    suspend fun upsertPageAndUpdateDocument(
        documentId: String,
        page: LocalPagePayload,
        newPageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        val now = System.currentTimeMillis()
        dao.upsertPageAndUpdateDocument(
            documentId = documentId,
            page = page.toEntity(documentId, now),
            newPageCount = newPageCount,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    suspend fun appendPagesToDocument(
        documentId: String,
        newPages: List<LocalPagePayload>,
        newPageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        val now = System.currentTimeMillis()
        dao.appendPagesToDocument(
            documentId = documentId,
            newPages = newPages.map { it.toEntity(documentId, now) },
            newPageCount = newPageCount,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    suspend fun updateDocumentMetadata(
        documentId: String,
        title: String,
        folderId: String?,
        tags: List<String>
    ) {
        dao.updateDocumentMetadata(
            documentId = documentId,
            title = title.trim().take(120).ifBlank { "Dokumen Pindaian" },
            folderId = folderId,
            tagsCsv = tags.joinToString(",")
        )
    }

    suspend fun updateDocumentOcr(
        documentId: String,
        pageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        dao.updateDocumentStatsAndOcr(
            documentId = documentId,
            pageCount = pageCount,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    suspend fun updateExportTarget(documentId: String, target: String) {
        dao.updateExportTarget(documentId, target)
    }

    suspend fun deletePageAndReindex(
        documentId: String,
        pageIdToDelete: String,
        remainingPageIdsInOrder: List<String>,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        dao.deletePageAndReindex(
            documentId = documentId,
            pageIdToDelete = pageIdToDelete,
            remainingPageIdsInOrder = remainingPageIdsInOrder,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    suspend fun reorderPages(orderedPageIds: List<String>) {
        dao.reorderPages(orderedPageIds)
    }

    suspend fun deleteDocument(documentId: String) {
        dao.deleteDocumentById(documentId)
    }

    private fun LocalPagePayload.toEntity(documentId: String, now: Long) = ScannedPageEntity(
        id = pageId,
        documentId = documentId,
        pageIndex = pageIndex,
        filterMode = filterMode.name,
        rotationDegrees = ((rotationDegrees % 360) + 360) % 360,
        localFilePath = localFilePath,
        encryptedPageOcr = encryptedPageOcr,
        encryptedPageOcrIv = encryptedPageOcrIv,
        widthPx = widthPx,
        heightPx = heightPx,
        savedToGallery = savedToGallery,
        createdAtMillis = now,
        updatedAtMillis = now
    )

    private fun VaultConfigEntity.toDomain() = VaultSecurityConfig(
        id = id,
        saltBase64 = saltBase64,
        keyVerifierHash = keyVerifierHash,
        kdfIterations = kdfIterations,
        cipherSuite = cipherSuite,
        autoLockEnabled = autoLockEnabled,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )

    private fun DocumentFolderEntity.toDomain() = DocumentFolder(
        id = id,
        name = name,
        colorHex = colorHex,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )

    private fun ScannedDocumentEntity.toDomain() = ScannedDocument(
        id = id,
        title = title,
        folderId = folderId,
        pageCount = pageCount.toLong(),
        encryptedOcrText = encryptedOcrText,
        encryptedOcrIv = encryptedOcrIv,
        encryptedTitle = encryptedTitle,
        encryptedTitleIv = encryptedTitleIv,
        cipherUsed = cipherUsed,
        vaultProtected = vaultProtected,
        ocrWordCount = ocrWordCount.toLong(),
        tags = tagsCsv.split(",").filter { it.isNotBlank() },
        cloudTarget = cloudTarget,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )

    private fun ScannedPageEntity.toDomain() = ScannedPage(
        id = id,
        documentId = documentId,
        pageIndex = pageIndex.toLong(),
        filterMode = filterMode,
        rotationDegrees = rotationDegrees.toLong(),
        localFilePath = localFilePath,
        encryptedPageOcr = encryptedPageOcr,
        encryptedPageOcrIv = encryptedPageOcrIv,
        widthPx = widthPx.toLong(),
        heightPx = heightPx.toLong(),
        savedToGallery = savedToGallery,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}
