package com.example.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scan_history",
    indices = [
        Index(value = ["userId", "lastReviewedAtMillis"]),
        Index(value = ["documentId"])
    ]
)
data class ScanHistoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val documentId: String,
    val pageId: String,
    val title: String,
    val ocrSnippet: String,
    val filterMode: String,
    val pageCount: Int,
    val ocrWordCount: Int,
    val localFilePath: String?,
    val savedToGallery: Boolean,
    val syncedToCloud: Boolean,
    val scannedAtMillis: Long = System.currentTimeMillis(),
    val lastReviewedAtMillis: Long = System.currentTimeMillis()
)
