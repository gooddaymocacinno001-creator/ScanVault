package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanHistoryDao {

    @Query(
        "SELECT * FROM scan_history " +
            "WHERE userId = :userId " +
            "ORDER BY lastReviewedAtMillis DESC, scannedAtMillis DESC " +
            "LIMIT :limit"
    )
    fun observeRecentHistory(userId: String, limit: Int = 20): Flow<List<ScanHistoryEntity>>

    @Query(
        "SELECT * FROM scan_history " +
            "WHERE userId = :userId AND (title LIKE '%' || :query || '%' OR ocrSnippet LIKE '%' || :query || '%') " +
            "ORDER BY lastReviewedAtMillis DESC, scannedAtMillis DESC"
    )
    fun searchHistory(userId: String, query: String): Flow<List<ScanHistoryEntity>>

    @Query("SELECT * FROM scan_history WHERE userId = :userId AND documentId = :documentId LIMIT 1")
    suspend fun getByDocumentId(userId: String, documentId: String): ScanHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: ScanHistoryEntity)

    @Query(
        "UPDATE scan_history " +
            "SET lastReviewedAtMillis = :reviewedAtMillis " +
            "WHERE userId = :userId AND documentId = :documentId"
    )
    suspend fun markReviewed(userId: String, documentId: String, reviewedAtMillis: Long = System.currentTimeMillis())

    @Query(
        "UPDATE scan_history " +
            "SET syncedToCloud = :synced " +
            "WHERE userId = :userId AND documentId = :documentId"
    )
    suspend fun updateSyncState(userId: String, documentId: String, synced: Boolean)

    @Query("DELETE FROM scan_history WHERE userId = :userId AND documentId = :documentId")
    suspend fun deleteByDocumentId(userId: String, documentId: String)

    @Query("DELETE FROM scan_history WHERE userId = :userId AND id = :entryId")
    suspend fun deleteById(userId: String, entryId: String)

    @Query("DELETE FROM scan_history WHERE userId = :userId")
    suspend fun clearHistoryForUser(userId: String)
}
