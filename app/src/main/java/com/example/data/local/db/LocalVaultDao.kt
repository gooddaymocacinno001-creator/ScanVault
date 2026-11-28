package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalVaultDao {

    @Query("SELECT * FROM vault_config WHERE id = 'vault' LIMIT 1")
    fun observeVaultConfig(): Flow<VaultConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVaultConfig(config: VaultConfigEntity)

    @Query("SELECT * FROM folders ORDER BY LOWER(name) ASC")
    fun observeFolders(): Flow<List<DocumentFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: DocumentFolderEntity)

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: String)

    @Query("UPDATE documents SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderFromDocuments(folderId: String)

    @Query("SELECT * FROM documents ORDER BY updatedAtMillis DESC, createdAtMillis DESC")
    fun observeDocuments(): Flow<List<ScannedDocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :documentId LIMIT 1")
    suspend fun getDocumentById(documentId: String): ScannedDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: ScannedDocumentEntity)

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: String)

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex ASC")
    fun observePages(documentId: String): Flow<List<ScannedPageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex ASC")
    suspend fun getPagesOnce(documentId: String): List<ScannedPageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: ScannedPageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPages(pages: List<ScannedPageEntity>)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: String)

    @Query("UPDATE pages SET pageIndex = :newIndex, updatedAtMillis = :updatedAt WHERE id = :pageId")
    suspend fun updatePageIndex(pageId: String, newIndex: Int, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE documents SET title = :title, folderId = :folderId, tagsCsv = :tagsCsv, updatedAtMillis = :updatedAt " +
            "WHERE id = :documentId"
    )
    suspend fun updateDocumentMetadata(
        documentId: String,
        title: String,
        folderId: String?,
        tagsCsv: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE documents SET pageCount = :pageCount, encryptedOcrText = :encryptedOcrText, " +
            "encryptedOcrIv = :encryptedOcrIv, ocrWordCount = :ocrWordCount, updatedAtMillis = :updatedAt " +
            "WHERE id = :documentId"
    )
    suspend fun updateDocumentStatsAndOcr(
        documentId: String,
        pageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE documents SET cloudTarget = :target, updatedAtMillis = :updatedAt WHERE id = :documentId")
    suspend fun updateExportTarget(
        documentId: String,
        target: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Transaction
    suspend fun createDocumentWithPages(
        document: ScannedDocumentEntity,
        pages: List<ScannedPageEntity>
    ) {
        upsertDocument(document)
        upsertPages(pages)
    }

    @Transaction
    suspend fun upsertPageAndUpdateDocument(
        documentId: String,
        page: ScannedPageEntity,
        newPageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        upsertPage(page)
        updateDocumentStatsAndOcr(
            documentId = documentId,
            pageCount = newPageCount,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    @Transaction
    suspend fun appendPagesToDocument(
        documentId: String,
        newPages: List<ScannedPageEntity>,
        newPageCount: Int,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        upsertPages(newPages)
        updateDocumentStatsAndOcr(
            documentId = documentId,
            pageCount = newPageCount,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount
        )
    }

    @Transaction
    suspend fun deletePageAndReindex(
        documentId: String,
        pageIdToDelete: String,
        remainingPageIdsInOrder: List<String>,
        encryptedOcrText: String?,
        encryptedOcrIv: String?,
        ocrWordCount: Int
    ) {
        deletePageById(pageIdToDelete)
        val now = System.currentTimeMillis()
        remainingPageIdsInOrder.forEachIndexed { idx, pid ->
            updatePageIndex(pid, idx, now)
        }
        updateDocumentStatsAndOcr(
            documentId = documentId,
            pageCount = remainingPageIdsInOrder.size,
            encryptedOcrText = encryptedOcrText,
            encryptedOcrIv = encryptedOcrIv,
            ocrWordCount = ocrWordCount,
            updatedAt = now
        )
    }

    @Transaction
    suspend fun reorderPages(orderedPageIds: List<String>) {
        val now = System.currentTimeMillis()
        orderedPageIds.forEachIndexed { idx, pageId ->
            updatePageIndex(pageId, idx, now)
        }
    }

    @Transaction
    suspend fun deleteFolderAndClearDocs(folderId: String) {
        clearFolderFromDocuments(folderId)
        deleteFolderById(folderId)
    }
}
