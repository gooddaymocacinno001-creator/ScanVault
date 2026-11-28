package com.example.data.model

enum class ThemeMode(val label: String) {
    DARK("Mode Gelap"),
    LIGHT("Mode Terang"),
    SYSTEM("Ikuti Sistem")
}

enum class FilterMode(val label: String) {
    ORIGINAL("Asli"),
    MAGIC_COLOR("Magic Color"),
    GRAYSCALE("Abu-abu"),
    BW_DOCUMENT("Dokumen B&W"),
    LIGHTEN("Cerah");

    companion object {
        fun fromRaw(raw: String?): FilterMode =
            entries.firstOrNull { it.name == raw } ?: ORIGINAL
    }
}

enum class CloudProvider(val displayName: String) {
    LOCAL_VAULT("Penyimpanan Lokal"),
    GOOGLE_DRIVE("Google Drive"),
    DROPBOX("Dropbox");

    companion object {
        fun fromRaw(raw: String?): CloudProvider =
            entries.firstOrNull { it.name == raw } ?: LOCAL_VAULT
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class CropCorners(
    val topLeftX: Float = 0.06f,
    val topLeftY: Float = 0.06f,
    val topRightX: Float = 0.94f,
    val topRightY: Float = 0.06f,
    val bottomRightX: Float = 0.94f,
    val bottomRightY: Float = 0.94f,
    val bottomLeftX: Float = 0.06f,
    val bottomLeftY: Float = 0.94f
)

data class VaultSecurityConfig(
    val id: String = "vault",
    val saltBase64: String = "",
    val keyVerifierHash: String = "",
    val kdfIterations: Long = 120000L,
    val cipherSuite: String = "AES-256-GCM",
    val autoLockEnabled: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class DocumentFolder(
    val id: String = "",
    val name: String = "",
    val colorHex: String = "#10B981",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ScannedDocument(
    val id: String = "",
    val title: String = "",
    val folderId: String? = null,
    val pageCount: Long = 0L,
    val encryptedOcrText: String? = null,
    val encryptedOcrIv: String? = null,
    val encryptedTitle: String? = null,
    val encryptedTitleIv: String? = null,
    val cipherUsed: String = "AES-256-GCM",
    val vaultProtected: Boolean = false,
    val ocrWordCount: Long = 0L,
    val tags: List<String> = emptyList(),
    val cloudTarget: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ScannedPage(
    val id: String = "",
    val documentId: String = "",
    val pageIndex: Long = 0L,
    val filterMode: String = FilterMode.ORIGINAL.name,
    val rotationDegrees: Long = 0L,
    val localFilePath: String? = null,
    val encryptedPageOcr: String? = null,
    val encryptedPageOcrIv: String? = null,
    val widthPx: Long = 0L,
    val heightPx: Long = 0L,
    val savedToGallery: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class DecryptedDocumentItem(
    val document: ScannedDocument,
    val displayTitle: String,
    val ocrText: String,
    val lockedByPassphrase: Boolean
)
