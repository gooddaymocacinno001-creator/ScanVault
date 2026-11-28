package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ScanHistoryEntity::class,
        VaultConfigEntity::class,
        DocumentFolderEntity::class,
        ScannedDocumentEntity::class,
        ScannedPageEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ScanVaultDatabase : RoomDatabase() {
    abstract fun scanHistoryDao(): ScanHistoryDao
    abstract fun localVaultDao(): LocalVaultDao

    companion object {
        @Volatile
        private var INSTANCE: ScanVaultDatabase? = null

        fun getInstance(context: Context): ScanVaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScanVaultDatabase::class.java,
                    "scanvault_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
