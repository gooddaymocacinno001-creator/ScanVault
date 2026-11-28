package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "scanvault_prefs")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val autoSaveGallery: Boolean = true,
    val googleDriveTreeUri: String? = null,
    val dropboxTreeUri: String? = null,
    val offlineSaltBase64: String? = null,
    val offlineVerifierHash: String? = null
)

class PreferencesManager(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_SAVE_GALLERY = booleanPreferencesKey("auto_save_gallery")
        val GOOGLE_DRIVE_TREE_URI = stringPreferencesKey("google_drive_tree_uri")
        val DROPBOX_TREE_URI = stringPreferencesKey("dropbox_tree_uri")
        val OFFLINE_SALT = stringPreferencesKey("offline_salt")
        val OFFLINE_VERIFIER = stringPreferencesKey("offline_verifier")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val mode = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.DARK
        UserPreferences(
            themeMode = mode,
            autoSaveGallery = prefs[Keys.AUTO_SAVE_GALLERY] ?: true,
            googleDriveTreeUri = prefs[Keys.GOOGLE_DRIVE_TREE_URI],
            dropboxTreeUri = prefs[Keys.DROPBOX_TREE_URI],
            offlineSaltBase64 = prefs[Keys.OFFLINE_SALT],
            offlineVerifierHash = prefs[Keys.OFFLINE_VERIFIER]
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoSaveGallery(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SAVE_GALLERY] = enabled }
    }

    suspend fun setGoogleDriveTreeUri(uriString: String?) {
        context.dataStore.edit {
            if (uriString == null) it.remove(Keys.GOOGLE_DRIVE_TREE_URI)
            else it[Keys.GOOGLE_DRIVE_TREE_URI] = uriString
        }
    }

    suspend fun setDropboxTreeUri(uriString: String?) {
        context.dataStore.edit {
            if (uriString == null) it.remove(Keys.DROPBOX_TREE_URI)
            else it[Keys.DROPBOX_TREE_URI] = uriString
        }
    }

    suspend fun cacheVaultVerifier(saltBase64: String, verifierHash: String) {
        context.dataStore.edit {
            it[Keys.OFFLINE_SALT] = saltBase64
            it[Keys.OFFLINE_VERIFIER] = verifierHash
        }
    }
}
