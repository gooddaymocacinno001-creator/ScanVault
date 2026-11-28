package com.example.data.local.db

import kotlinx.coroutines.flow.Flow

class ScanHistoryRepository(private val dao: ScanHistoryDao) {

    fun observeRecentHistory(userId: String, limit: Int = 20): Flow<List<ScanHistoryEntity>> =
        dao.observeRecentHistory(userId, limit)

    fun searchHistory(userId: String, query: String): Flow<List<ScanHistoryEntity>> =
        dao.searchHistory(userId, query)

    suspend fun recordScan(entry: ScanHistoryEntity) {
        dao.upsertHistory(entry)
    }

    suspend fun markReviewed(userId: String, documentId: String) {
        dao.markReviewed(userId, documentId, System.currentTimeMillis())
    }

    suspend fun updateSyncState(userId: String, documentId: String, synced: Boolean) {
        dao.updateSyncState(userId, documentId, synced)
    }

    suspend fun deleteByDocumentId(userId: String, documentId: String) {
        dao.deleteByDocumentId(userId, documentId)
    }

    suspend fun deleteEntry(userId: String, entryId: String) {
        dao.deleteById(userId, entryId)
    }

    suspend fun clearAll(userId: String) {
        dao.clearHistoryForUser(userId)
    }
}
