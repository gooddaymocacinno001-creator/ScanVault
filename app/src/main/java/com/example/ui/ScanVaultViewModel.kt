package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.crypto.VaultCryptoManager
import com.example.data.local.LocalVaultStorage
import com.example.data.local.PreferencesManager
import com.example.data.local.UserPreferences
import com.example.data.local.db.LocalPagePayload
import com.example.data.local.db.OfflineVaultRepository
import com.example.data.local.db.ScanHistoryEntity
import com.example.data.local.db.ScanHistoryRepository
import com.example.data.model.CloudProvider
import com.example.data.model.CropCorners
import com.example.data.model.DecryptedDocumentItem
import com.example.data.model.DocumentFolder
import com.example.data.model.FilterMode
import com.example.data.model.ScannedDocument
import com.example.data.model.ScannedPage
import com.example.data.model.ThemeMode
import com.example.data.model.UiState
import com.example.data.model.VaultSecurityConfig
import com.example.data.processing.DocumentExporter
import com.example.data.processing.ImageProcessor
import com.example.data.processing.OcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs

data class BatchPageDraft(
    val id: String = "bp_${UUID.randomUUID().toString().take(8)}",
    val sourceFilePath: String,
    val thumbnailBitmap: Bitmap,
    val corners: CropCorners? = null,
    val filterMode: FilterMode = FilterMode.MAGIC_COLOR,
    val sourcePreRotationDegrees: Int = 0,
    val rotationDegrees: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val ocrText: String = ""
)

data class EditorDraft(
    val sourceBitmap: Bitmap,
    val workingBitmap: Bitmap,
    val croppedStraightenedBitmap: Bitmap? = null,
    val corners: CropCorners = CropCorners(),
    val filterMode: FilterMode = FilterMode.MAGIC_COLOR,
    val rotationDegrees: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val ocrText: String = "",
    val autoStraightenedDegrees: Float = 0f,
    val isProcessing: Boolean = false,
    val targetDocumentId: String? = null,
    val editingPageId: String? = null,
    val existingPageIndex: Int = 0
)

data class ExportPayload(
    val file: File,
    val mimeType: String,
    val documentId: String,
    val title: String
)

data class SavedJpgPayload(
    val uri: Uri,
    val title: String,
    val count: Int = 1
)

class ScanVaultViewModel(
    private val repository: OfflineVaultRepository,
    private val scanHistoryRepository: ScanHistoryRepository,
    private val cryptoManager: VaultCryptoManager,
    private val localStorage: LocalVaultStorage,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    val recentScanHistory: StateFlow<List<ScanHistoryEntity>> =
        scanHistoryRepository.observeRecentHistory(LOCAL_USER_ID, limit = 15)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<UserPreferences> = preferencesManager.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserPreferences())

    private val _vaultUnlockedEpoch = MutableStateFlow(0)
    val vaultUnlockedEpoch: StateFlow<Int> = _vaultUnlockedEpoch.asStateFlow()

    val vaultConfig: StateFlow<VaultSecurityConfig?> = repository.observeVaultConfig()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing vault config", error)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val folders: StateFlow<List<DocumentFolder>> = repository.observeFolders()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing folders", error)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val rawDocuments: StateFlow<UiState<List<ScannedDocument>>> =
        repository.observeDocuments()
            .map<List<ScannedDocument>, UiState<List<ScannedDocument>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing documents", error)
                emit(UiState.Error(error.message ?: "Gagal memuat dokumen lokal"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val documentsState: StateFlow<UiState<List<DecryptedDocumentItem>>> =
        combine(rawDocuments, vaultConfig, _vaultUnlockedEpoch) { state, _, _ ->
            when (state) {
                is UiState.Loading -> UiState.Loading
                is UiState.Error -> UiState.Error(state.message)
                is UiState.Success -> {
                    val decryptedList = state.data.map { doc ->
                        val locked = doc.vaultProtected && doc.cipherUsed == "AES-256-GCM" && !cryptoManager.hasActivePassphraseKey()
                        val displayTitle = if (!doc.encryptedTitle.isNullOrBlank() && !doc.encryptedTitleIv.isNullOrBlank()) {
                            cryptoManager.decryptString(doc.encryptedTitle, doc.encryptedTitleIv, doc.cipherUsed)
                                ?: "Terkunci (E2EE)"
                        } else {
                            doc.title
                        }
                        val decryptedOcr = if (!doc.encryptedOcrText.isNullOrBlank() && !doc.encryptedOcrIv.isNullOrBlank()) {
                            cryptoManager.decryptString(doc.encryptedOcrText, doc.encryptedOcrIv, doc.cipherUsed) ?: ""
                        } else {
                            ""
                        }
                        DecryptedDocumentItem(
                            document = doc,
                            displayTitle = displayTitle,
                            ocrText = decryptedOcr,
                            lockedByPassphrase = locked
                        )
                    }
                    UiState.Success(decryptedList)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _selectedFolderId = MutableStateFlow<String?>(null)
    val selectedFolderId: StateFlow<String?> = _selectedFolderId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _editorDraft = MutableStateFlow<EditorDraft?>(null)
    val editorDraft: StateFlow<EditorDraft?> = _editorDraft.asStateFlow()

    private val _batchPages = MutableStateFlow<List<BatchPageDraft>>(emptyList())
    val batchPages: StateFlow<List<BatchPageDraft>> = _batchPages.asStateFlow()

    private val _activeBatchIndex = MutableStateFlow(0)
    val activeBatchIndex: StateFlow<Int> = _activeBatchIndex.asStateFlow()

    private val _isBatchCaptureMode = MutableStateFlow(true)
    val isBatchCaptureMode: StateFlow<Boolean> = _isBatchCaptureMode.asStateFlow()

    private val _batchTargetDocumentId = MutableStateFlow<String?>(null)

    private val _selectedDocumentPages = MutableStateFlow<List<ScannedPage>>(emptyList())
    val selectedDocumentPages: StateFlow<List<ScannedPage>> = _selectedDocumentPages.asStateFlow()

    private val _pageBitmaps = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val pageBitmaps: StateFlow<Map<String, Bitmap>> = _pageBitmaps.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _savedJpgPayload = MutableStateFlow<SavedJpgPayload?>(null)
    val savedJpgPayload: StateFlow<SavedJpgPayload?> = _savedJpgPayload.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var pagesObserverJob: Job? = null
    private var filterJob: Job? = null

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun dismissSavedJpgPopup() {
        _savedJpgPayload.value = null
    }

    fun showStatus(message: String) {
        _statusMessage.value = message
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectFolderFilter(folderId: String?) {
        _selectedFolderId.value = folderId
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesManager.setThemeMode(mode)
        }
    }

    fun setAutoSaveGallery(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoSaveGallery(enabled)
        }
    }

    fun setConnectedExportTree(provider: CloudProvider, uri: Uri?) {
        viewModelScope.launch {
            when (provider) {
                CloudProvider.GOOGLE_DRIVE -> preferencesManager.setGoogleDriveTreeUri(uri?.toString())
                CloudProvider.DROPBOX -> preferencesManager.setDropboxTreeUri(uri?.toString())
                CloudProvider.LOCAL_VAULT -> Unit
            }
            if (uri != null) {
                _statusMessage.value = "Folder ekspor ${provider.displayName} terhubung secara lokal."
            }
        }
    }

    fun setupOrUpdateVaultPassphrase(passphrase: String, autoLock: Boolean = true) {
        viewModelScope.launch {
            if (passphrase.length < 4) {
                _statusMessage.value = "Kata sandi brankas minimal 4 karakter."
                return@launch
            }
            _isBusy.value = true
            try {
                val derived = cryptoManager.deriveNewPassphraseKey(passphrase)
                preferencesManager.cacheVaultVerifier(derived.saltBase64, derived.keyVerifierHash)
                repository.saveVaultConfig(
                    saltBase64 = derived.saltBase64,
                    keyVerifierHash = derived.keyVerifierHash,
                    kdfIterations = derived.iterations.toLong(),
                    autoLockEnabled = autoLock
                )
                _vaultUnlockedEpoch.value++
                _statusMessage.value = "Kunci E2EE AES-256-GCM lokal aktif."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun unlockVault(passphrase: String): Boolean {
        val localCfg = vaultConfig.value
        val prefs = preferences.value
        val salt = localCfg?.saltBase64 ?: prefs.offlineSaltBase64
        val verifier = localCfg?.keyVerifierHash ?: prefs.offlineVerifierHash
        val iterations = localCfg?.kdfIterations?.toInt() ?: 120_000

        if (salt.isNullOrBlank() || verifier.isNullOrBlank()) {
            _statusMessage.value = "Brankas belum memiliki kata sandi."
            return false
        }
        val ok = cryptoManager.unlockWithPassphrase(passphrase, salt, verifier, iterations)
        if (ok) {
            _vaultUnlockedEpoch.value++
            _statusMessage.value = "Brankas E2EE berhasil dibuka."
        } else {
            _statusMessage.value = "Kata sandi brankas salah."
        }
        return ok
    }

    fun lockVault() {
        cryptoManager.lockPassphraseKey()
        _pageBitmaps.value = emptyMap()
        _vaultUnlockedEpoch.value++
        _statusMessage.value = "Brankas E2EE dikunci."
    }

    fun isVaultPassphraseConfigured(): Boolean {
        val localCfg = vaultConfig.value
        val prefs = preferences.value
        return localCfg != null || (!prefs.offlineSaltBase64.isNullOrBlank() && !prefs.offlineVerifierHash.isNullOrBlank())
    }

    fun isPassphraseUnlocked(): Boolean = cryptoManager.hasActivePassphraseKey()

    fun keyFingerprint(): String = cryptoManager.keyFingerprint()

    fun countEncryptedLocalFiles(): Int = localStorage.countEncryptedFiles()

    fun openDocumentPages(documentId: String) {
        viewModelScope.launch {
            scanHistoryRepository.markReviewed(LOCAL_USER_ID, documentId)
        }
        pagesObserverJob?.cancel()
        pagesObserverJob = viewModelScope.launch {
            repository.observePages(documentId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing pages", error)
                }
                .collect { pages ->
                    _selectedDocumentPages.value = pages
                    loadBitmapsForPages(pages)
                }
        }
    }

    fun refreshPageBitmapsForCurrentDoc() {
        viewModelScope.launch {
            loadBitmapsForPages(_selectedDocumentPages.value)
        }
    }

    private suspend fun loadBitmapsForPages(pages: List<ScannedPage>) {
        val currentDoc = (documentsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.document.id == pages.firstOrNull()?.documentId }?.document
        val cipherUsed = currentDoc?.cipherUsed ?: if (cryptoManager.hasActivePassphraseKey()) "AES-256-GCM" else "DEVICE_KEYSTORE"

        val loaded = mutableMapOf<String, Bitmap>()
        pages.forEach { page ->
            val bmp = localStorage.loadDecryptedPageBitmap(
                pageId = page.id,
                fallbackEncryptedBase64 = null,
                fallbackIvBase64 = null,
                cipherUsed = cipherUsed
            )
            if (bmp != null) {
                loaded[page.id] = bmp
            }
        }
        _pageBitmaps.value = loaded
    }

    fun setBatchCaptureMode(enabled: Boolean) {
        _isBatchCaptureMode.value = enabled
    }

    fun addCameraFileToBatch(filePath: String) {
        viewModelScope.launch {
            if (_batchPages.value.size >= MAX_BATCH_PAGES) {
                _statusMessage.value = "Maksimal $MAX_BATCH_PAGES halaman per sesi batch."
                return@launch
            }
            val thumb = ImageProcessor.decodeScaledBitmapFromFile(filePath, 280)
            if (thumb != null) {
                val item = BatchPageDraft(
                    sourceFilePath = filePath,
                    thumbnailBitmap = thumb
                )
                _batchPages.value = _batchPages.value + item
            } else {
                _statusMessage.value = "Gagal membaca gambar hasil kamera."
            }
        }
    }

    fun addGalleryUrisToBatch(
        context: Context,
        uris: List<Uri>,
        targetDocumentId: String? = null,
        openImmediately: Boolean = false,
        onReadyToEdit: () -> Unit = {}
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val remainingCapacity = (MAX_BATCH_PAGES - _batchPages.value.size).coerceAtLeast(0)
                if (remainingCapacity == 0) {
                    _statusMessage.value = "Maksimal $MAX_BATCH_PAGES halaman per sesi batch."
                    return@launch
                }
                val urisToProcess = uris.take(remainingCapacity)
                val addedItems = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "batch_sources").apply { if (!exists()) mkdirs() }
                    urisToProcess.mapNotNull { uri ->
                        try {
                            val outFile = File(dir, "gal_${UUID.randomUUID().toString().take(10)}.jpg")
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                outFile.outputStream().use { out -> input.copyTo(out) }
                            } ?: return@mapNotNull null
                            val thumb = ImageProcessor.decodeScaledBitmapFromFile(outFile.absolutePath, 280)
                                ?: return@mapNotNull null
                            BatchPageDraft(
                                sourceFilePath = outFile.absolutePath,
                                thumbnailBitmap = thumb
                            )
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                if (addedItems.isEmpty()) {
                    _statusMessage.value = "Gagal membuka gambar dari galeri."
                    return@launch
                }
                _batchPages.value = _batchPages.value + addedItems
                if (uris.size > remainingCapacity) {
                    _statusMessage.value = "Sebagian foto dilewati (batas $MAX_BATCH_PAGES halaman per batch)."
                }
                if (openImmediately) {
                    beginBatchReviewInternal(targetDocumentId, onReadyToEdit)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun removeBatchPageAt(index: Int, onBecameEmptyInEditor: () -> Unit = {}) {
        val list = _batchPages.value.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _batchPages.value = list

        if (_editorDraft.value != null) {
            if (list.isEmpty()) {
                clearEditorDraft()
                onBecameEmptyInEditor()
            } else {
                val nextIndex = index.coerceAtMost(list.lastIndex)
                _activeBatchIndex.value = nextIndex
                viewModelScope.launch {
                    loadBatchItemIntoEditor(list[nextIndex], _batchTargetDocumentId.value)
                }
            }
        }
    }

    fun beginBatchReview(targetDocumentId: String? = null, onReady: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                beginBatchReviewInternal(targetDocumentId, onReady)
            } finally {
                _isBusy.value = false
            }
        }
    }

    private suspend fun beginBatchReviewInternal(targetDocumentId: String?, onReady: () -> Unit) {
        val list = _batchPages.value
        if (list.isEmpty()) {
            _statusMessage.value = "Ambil minimal 1 halaman terlebih dahulu."
            return
        }
        _batchTargetDocumentId.value = targetDocumentId
        _activeBatchIndex.value = 0
        loadBatchItemIntoEditor(list[0], targetDocumentId)
        onReady()
    }

    fun selectBatchPage(index: Int) {
        val list = _batchPages.value
        if (index !in list.indices || index == _activeBatchIndex.value) return
        persistActiveDraftIntoBatch()
        _activeBatchIndex.value = index
        val targetDocId = _batchTargetDocumentId.value
        val nextItem = _batchPages.value[index]
        viewModelScope.launch {
            loadBatchItemIntoEditor(nextItem, targetDocId)
        }
    }

    fun applyCurrentFilterToAllBatchPages() {
        persistActiveDraftIntoBatch()
        val current = _editorDraft.value ?: return
        val updated = _batchPages.value.map { page ->
            page.copy(
                filterMode = current.filterMode,
                brightness = current.brightness,
                contrast = current.contrast
            )
        }
        _batchPages.value = updated
        _statusMessage.value = "Filter ${current.filterMode.label} diterapkan ke ${updated.size} halaman."
    }

    private suspend fun loadBatchItemIntoEditor(item: BatchPageDraft, targetDocumentId: String?) {
        val decoded = ImageProcessor.decodeScaledBitmapFromFile(item.sourceFilePath, 3200)
        if (decoded == null) {
            _statusMessage.value = "Gagal memuat halaman batch."
            return
        }
        val source = ImageProcessor.rotateBitmap(decoded, item.sourcePreRotationDegrees)
        val detectedCorners = item.corners ?: ImageProcessor.detectDocumentCorners(source)
        val (warped, angle) = ImageProcessor.perspectiveCropAndStraighten(source, detectedCorners)
        val rotated = ImageProcessor.rotateBitmap(warped, item.rotationDegrees)
        val preview = ImageProcessor.applyEnhancement(rotated, item.filterMode, item.brightness, item.contrast)
        _editorDraft.value = EditorDraft(
            sourceBitmap = source,
            workingBitmap = preview,
            croppedStraightenedBitmap = warped,
            corners = detectedCorners,
            filterMode = item.filterMode,
            rotationDegrees = item.rotationDegrees,
            brightness = item.brightness,
            contrast = item.contrast,
            ocrText = item.ocrText,
            autoStraightenedDegrees = angle,
            targetDocumentId = targetDocumentId
        )
    }

    private fun persistActiveDraftIntoBatch() {
        val draft = _editorDraft.value ?: return
        val list = _batchPages.value.toMutableList()
        val idx = _activeBatchIndex.value
        if (idx !in list.indices) return
        val thumb = scaleBitmapForThumbnail(draft.workingBitmap, 260)
        list[idx] = list[idx].copy(
            thumbnailBitmap = thumb,
            corners = draft.corners,
            filterMode = draft.filterMode,
            rotationDegrees = draft.rotationDegrees,
            brightness = draft.brightness,
            contrast = draft.contrast,
            ocrText = draft.ocrText
        )
        _batchPages.value = list
    }

    private fun scaleBitmapForThumbnail(bitmap: Bitmap, maxDim: Int): Bitmap {
        val scale = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
        if (scale >= 1f) return bitmap
        val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    fun openImageUriForEditing(
        context: Context,
        uri: Uri,
        targetDocumentId: String? = null,
        onReady: () -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                _batchPages.value = emptyList()
                _activeBatchIndex.value = 0
                _batchTargetDocumentId.value = targetDocumentId
                val bmp = ImageProcessor.decodeScaledBitmapFromUri(context, uri, 3200)
                if (bmp != null) {
                    startEditingBitmap(bmp, targetDocumentId = targetDocumentId)
                    onReady()
                } else {
                    _statusMessage.value = "Gagal membuka gambar dari galeri."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun openCameraFileForEditing(
        filePath: String,
        targetDocumentId: String? = null,
        onReady: () -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                _batchPages.value = emptyList()
                _activeBatchIndex.value = 0
                _batchTargetDocumentId.value = targetDocumentId
                val bmp = ImageProcessor.decodeScaledBitmapFromFile(filePath, 3200)
                if (bmp != null) {
                    startEditingBitmap(bmp, targetDocumentId = targetDocumentId)
                    onReady()
                } else {
                    _statusMessage.value = "Gagal memuat hasil foto."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun openExistingPageForEditing(page: ScannedPage, onReady: () -> Unit) {
        val bmp = _pageBitmaps.value[page.id]
        if (bmp == null) {
            _statusMessage.value = "Buka kunci E2EE terlebih dahulu untuk mengedit halaman ini."
            return
        }
        _batchPages.value = emptyList()
        _activeBatchIndex.value = 0
        _batchTargetDocumentId.value = page.documentId
        _editorDraft.value = EditorDraft(
            sourceBitmap = bmp,
            workingBitmap = bmp,
            croppedStraightenedBitmap = bmp,
            corners = CropCorners(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
            filterMode = FilterMode.fromRaw(page.filterMode),
            rotationDegrees = 0,
            targetDocumentId = page.documentId,
            editingPageId = page.id,
            existingPageIndex = page.pageIndex.toInt()
        )
        onReady()
    }

    suspend fun startEditingBitmap(bitmap: Bitmap, targetDocumentId: String? = null) {
        val detected = ImageProcessor.detectDocumentCorners(bitmap)
        _editorDraft.value = EditorDraft(
            sourceBitmap = bitmap,
            workingBitmap = bitmap,
            croppedStraightenedBitmap = null,
            corners = detected,
            filterMode = FilterMode.MAGIC_COLOR,
            autoStraightenedDegrees = 0f,
            targetDocumentId = targetDocumentId
        )
    }

    fun updateDraftCorners(corners: CropCorners) {
        val current = _editorDraft.value ?: return
        _editorDraft.value = current.copy(
            corners = ImageProcessor.sanitizeCorners(corners),
            croppedStraightenedBitmap = null
        )
    }

    fun rotateDraftSource90() {
        val current = _editorDraft.value ?: return
        filterJob?.cancel()
        viewModelScope.launch {
            _editorDraft.value = current.copy(isProcessing = true)
            val rotatedSource = ImageProcessor.rotateBitmap(current.sourceBitmap, 90)
            val rotatedWorking = ImageProcessor.rotateBitmap(current.workingBitmap, 90)
            val rotatedCorners = ImageProcessor.rotateCornersClockwise90(current.corners)
            _editorDraft.value = current.copy(
                sourceBitmap = rotatedSource,
                workingBitmap = rotatedWorking,
                croppedStraightenedBitmap = null,
                corners = rotatedCorners,
                isProcessing = false
            )
            val list = _batchPages.value.toMutableList()
            val idx = _activeBatchIndex.value
            if (idx in list.indices) {
                val thumb = scaleBitmapForThumbnail(rotatedWorking, 260)
                list[idx] = list[idx].copy(
                    thumbnailBitmap = thumb,
                    corners = rotatedCorners,
                    sourcePreRotationDegrees = (list[idx].sourcePreRotationDegrees + 90) % 360
                )
                _batchPages.value = list
            }
        }
    }

    fun applyCropAndFilter(
        filterMode: FilterMode? = null,
        brightness: Float? = null,
        contrast: Float? = null,
        rotateDelta: Int = 0
    ) {
        val current = _editorDraft.value ?: return
        val nextFilter = filterMode ?: current.filterMode
        val nextBrightness = brightness ?: current.brightness
        val nextContrast = contrast ?: current.contrast
        val nextRotation = ((current.rotationDegrees + rotateDelta) % 360 + 360) % 360

        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            _editorDraft.value = current.copy(
                filterMode = nextFilter,
                brightness = nextBrightness,
                contrast = nextContrast,
                rotationDegrees = nextRotation,
                isProcessing = true
            )
            val cachedBase = current.croppedStraightenedBitmap
            val (straightened, angle) = if (cachedBase != null) {
                cachedBase to current.autoStraightenedDegrees
            } else {
                ImageProcessor.perspectiveCropAndStraighten(current.sourceBitmap, current.corners)
            }
            val rotated = ImageProcessor.rotateBitmap(straightened, nextRotation)
            val enhanced = ImageProcessor.applyEnhancement(rotated, nextFilter, nextBrightness, nextContrast)
            val latest = _editorDraft.value ?: return@launch
            _editorDraft.value = latest.copy(
                workingBitmap = enhanced,
                croppedStraightenedBitmap = straightened,
                filterMode = nextFilter,
                brightness = nextBrightness,
                contrast = nextContrast,
                rotationDegrees = nextRotation,
                autoStraightenedDegrees = angle,
                isProcessing = false
            )
            persistActiveDraftIntoBatch()
        }
    }

    fun runOcrOnCurrentDraft() {
        val current = _editorDraft.value ?: return
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            _editorDraft.value = current.copy(isProcessing = true)
            val cachedBase = current.croppedStraightenedBitmap
            val (straightened, angle) = if (cachedBase != null) {
                cachedBase to current.autoStraightenedDegrees
            } else {
                ImageProcessor.perspectiveCropAndStraighten(current.sourceBitmap, current.corners)
            }
            val rotated = ImageProcessor.rotateBitmap(straightened, current.rotationDegrees)
            val enhanced = ImageProcessor.applyEnhancement(
                rotated,
                current.filterMode,
                current.brightness,
                current.contrast
            )
            val res = OcrEngine.extractText(enhanced)
            val extracted = res.getOrNull()?.fullText.orEmpty()
            val latest = _editorDraft.value ?: return@launch
            _editorDraft.value = latest.copy(
                workingBitmap = enhanced,
                croppedStraightenedBitmap = straightened,
                ocrText = extracted,
                autoStraightenedDegrees = angle,
                isProcessing = false
            )
            persistActiveDraftIntoBatch()
            _statusMessage.value = if (extracted.isNotBlank()) {
                "OCR berhasil mengekstrak ${res.getOrNull()?.wordCount ?: 0} kata."
            } else {
                "Tidak ada teks terdeteksi pada gambar."
            }
        }
    }

    fun updateDraftOcrText(text: String) {
        val current = _editorDraft.value ?: return
        _editorDraft.value = current.copy(ocrText = text)
        persistActiveDraftIntoBatch()
    }

    fun clearEditorDraft(context: Context? = null) {
        _editorDraft.value = null
        _batchPages.value = emptyList()
        _activeBatchIndex.value = 0
        _batchTargetDocumentId.value = null
        if (context != null) {
            File(context.cacheDir, "batch_sources").deleteRecursively()
        }
    }

    /**
     * Saves either a single edited page or an entire multi-page batch session offline:
     * 1. Runs perspective crop + auto-straighten + filter + rotation per page
     * 2. Runs offline ML Kit OCR per page
     * 3. Encrypts high-res JPEG locally with AES-256-GCM (.svenc)
     * 4. Automatically saves edited JPGs to Android Gallery (Pictures/ScanVault)
     * 5. Saves document metadata & encrypted OCR into Room SQLite
     * 6. Optionally generates a single combined multi-page PDF immediately
     */
    fun saveEditedPage(
        context: Context,
        documentTitle: String,
        folderId: String?,
        vaultProtected: Boolean,
        generatePdfImmediately: Boolean = false,
        onSaved: (documentId: String, generatedPdf: ExportPayload?) -> Unit
    ) {
        val batchSnapshot = _batchPages.value
        if (batchSnapshot.isNotEmpty() && _editorDraft.value?.editingPageId == null) {
            saveBatchPagesInternal(
                context = context,
                documentTitle = documentTitle,
                folderId = folderId,
                vaultProtected = vaultProtected,
                generatePdfImmediately = generatePdfImmediately,
                onSaved = onSaved
            )
            return
        }

        val draft = _editorDraft.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            _editorDraft.value = draft.copy(isProcessing = true)
            try {
                val (straightened, _) = ImageProcessor.perspectiveCropAndStraighten(
                    draft.sourceBitmap,
                    draft.corners
                )
                val rotated = ImageProcessor.rotateBitmap(straightened, draft.rotationDegrees)
                val finalBitmap = ImageProcessor.applyEnhancement(
                    rotated,
                    draft.filterMode,
                    draft.brightness,
                    draft.contrast
                )

                val pageOcr = if (draft.ocrText.isNotBlank()) {
                    draft.ocrText
                } else {
                    OcrEngine.extractText(finalBitmap).getOrNull()?.fullText.orEmpty()
                }

                val useVaultKey = vaultProtected && cryptoManager.hasActivePassphraseKey()
                val cipherUsed = cryptoManager.currentCipherName(useVaultKey)

                val pageId = draft.editingPageId ?: "pg_${UUID.randomUUID().toString().take(12)}"
                val localPath = localStorage.saveEncryptedPage(pageId, finalBitmap, useVaultKey)

                val autoSave = preferences.value.autoSaveGallery
                val galleryUri = if (autoSave) {
                    localStorage.saveJpgToGallery(finalBitmap, documentTitle)
                } else null

                val encryptedPageOcr = if (pageOcr.isNotBlank()) {
                    cryptoManager.encryptString(pageOcr, useVaultKey)
                } else null

                val targetDocId = draft.targetDocumentId
                if (targetDocId == null) {
                    val newDocId = "doc_${UUID.randomUUID().toString().take(12)}"
                    val cleanTitle = documentTitle.trim().ifBlank { "Dokumen Pindaian" }
                    val encryptedDocOcr = if (pageOcr.isNotBlank()) {
                        cryptoManager.encryptString(pageOcr, useVaultKey)
                    } else null
                    val encryptedTitle = if (useVaultKey) {
                        cryptoManager.encryptString(cleanTitle, true)
                    } else null
                    val publicTitle = if (useVaultKey) "Dokumen Terenkripsi" else cleanTitle
                    val wordCount = if (pageOcr.isBlank()) 0 else pageOcr.split(Regex("\\s+")).size

                    val payload = LocalPagePayload(
                        pageId = pageId,
                        pageIndex = 0,
                        filterMode = draft.filterMode,
                        rotationDegrees = draft.rotationDegrees,
                        localFilePath = localPath,
                        encryptedPageOcr = encryptedPageOcr?.ciphertextBase64,
                        encryptedPageOcrIv = encryptedPageOcr?.ivBase64,
                        widthPx = finalBitmap.width,
                        heightPx = finalBitmap.height,
                        savedToGallery = galleryUri != null
                    )

                    repository.createDocumentWithPages(
                        documentId = newDocId,
                        title = publicTitle,
                        folderId = folderId,
                        encryptedOcrText = encryptedDocOcr?.ciphertextBase64,
                        encryptedOcrIv = encryptedDocOcr?.ivBase64,
                        encryptedTitle = encryptedTitle?.ciphertextBase64,
                        encryptedTitleIv = encryptedTitle?.ivBase64,
                        cipherUsed = cipherUsed,
                        vaultProtected = useVaultKey,
                        ocrWordCount = wordCount,
                        tags = listOf("scan"),
                        pages = listOf(payload)
                    )
                    scanHistoryRepository.recordScan(
                        ScanHistoryEntity(
                            id = newDocId,
                            userId = LOCAL_USER_ID,
                            documentId = newDocId,
                            pageId = pageId,
                            title = publicTitle,
                            ocrSnippet = if (useVaultKey) "[Terenkripsi E2EE]" else pageOcr.take(160),
                            filterMode = draft.filterMode.name,
                            pageCount = 1,
                            ocrWordCount = wordCount,
                            localFilePath = localPath,
                            savedToGallery = galleryUri != null,
                            syncedToCloud = false
                        )
                    )

                    val generatedPdf = if (generatePdfImmediately) {
                        val pdfFile = DocumentExporter.generatePdfFile(
                            context = context,
                            title = cleanTitle,
                            pages = listOf(finalBitmap),
                            ocrText = pageOcr
                        )
                        ExportPayload(pdfFile, "application/pdf", newDocId, cleanTitle)
                    } else null

                    clearEditorDraft(context)
                    if (galleryUri != null) {
                        _savedJpgPayload.value = SavedJpgPayload(galleryUri, cleanTitle, 1)
                    }
                    _statusMessage.value = if (galleryUri != null) {
                        "Dokumen disimpan lokal & JPG otomatis masuk Galeri!"
                    } else {
                        "Dokumen terenkripsi berhasil disimpan secara offline."
                    }
                    onSaved(newDocId, generatedPdf)
                } else {
                    val existingPages = _selectedDocumentPages.value
                    val isNew = draft.editingPageId == null
                    val pageIndex = if (isNew) existingPages.size else draft.existingPageIndex
                    val newCount = if (isNew) existingPages.size + 1 else existingPages.size

                    val currentDocItem = (documentsState.value as? UiState.Success)?.data
                        ?.firstOrNull { it.document.id == targetDocId }
                    val combinedOcr = buildString {
                        val existingText = currentDocItem?.ocrText.orEmpty()
                        if (existingText.isNotBlank() && isNew) {
                            append(existingText)
                            if (pageOcr.isNotBlank()) {
                                append("\n\n--- Halaman ${pageIndex + 1} ---\n")
                                append(pageOcr)
                            }
                        } else if (pageOcr.isNotBlank()) {
                            append(pageOcr)
                        } else {
                            append(existingText)
                        }
                    }.trim()

                    val encDocOcr = if (combinedOcr.isNotBlank()) {
                        cryptoManager.encryptString(combinedOcr, useVaultKey)
                    } else null
                    val wordCount = if (combinedOcr.isBlank()) 0 else combinedOcr.split(Regex("\\s+")).size

                    val payload = LocalPagePayload(
                        pageId = pageId,
                        pageIndex = pageIndex,
                        filterMode = draft.filterMode,
                        rotationDegrees = draft.rotationDegrees,
                        localFilePath = localPath,
                        encryptedPageOcr = encryptedPageOcr?.ciphertextBase64,
                        encryptedPageOcrIv = encryptedPageOcr?.ivBase64,
                        widthPx = finalBitmap.width,
                        heightPx = finalBitmap.height,
                        savedToGallery = galleryUri != null
                    )

                    repository.upsertPageAndUpdateDocument(
                        documentId = targetDocId,
                        page = payload,
                        newPageCount = newCount,
                        encryptedOcrText = encDocOcr?.ciphertextBase64,
                        encryptedOcrIv = encDocOcr?.ivBase64,
                        ocrWordCount = wordCount
                    )
                    scanHistoryRepository.recordScan(
                        ScanHistoryEntity(
                            id = targetDocId,
                            userId = LOCAL_USER_ID,
                            documentId = targetDocId,
                            pageId = pageId,
                            title = currentDocItem?.displayTitle ?: documentTitle.ifBlank { "Dokumen Pindaian" },
                            ocrSnippet = if (useVaultKey) "[Terenkripsi E2EE]" else combinedOcr.take(160),
                            filterMode = draft.filterMode.name,
                            pageCount = newCount,
                            ocrWordCount = wordCount,
                            localFilePath = localPath,
                            savedToGallery = galleryUri != null,
                            syncedToCloud = false
                        )
                    )
                    clearEditorDraft(context)
                    if (galleryUri != null) {
                        _savedJpgPayload.value = SavedJpgPayload(
                            galleryUri,
                            currentDocItem?.displayTitle ?: documentTitle.ifBlank { "Dokumen Pindaian" },
                            1
                        )
                    }
                    _statusMessage.value = if (galleryUri != null) {
                        "Halaman diperbarui & JPG otomatis disimpan ke Galeri!"
                    } else {
                        "Halaman berhasil diperbarui."
                    }
                    onSaved(targetDocId, null)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun saveBatchPagesInternal(
        context: Context,
        documentTitle: String,
        folderId: String?,
        vaultProtected: Boolean,
        generatePdfImmediately: Boolean,
        onSaved: (documentId: String, generatedPdf: ExportPayload?) -> Unit
    ) {
        persistActiveDraftIntoBatch()
        val items = _batchPages.value
        if (items.isEmpty()) return

        val currentDraft = _editorDraft.value
        val targetDocId = currentDraft?.targetDocumentId ?: _batchTargetDocumentId.value

        viewModelScope.launch {
            _isBusy.value = true
            if (currentDraft != null) {
                _editorDraft.value = currentDraft.copy(isProcessing = true)
            }
            try {
                val useVaultKey = vaultProtected && cryptoManager.hasActivePassphraseKey()
                val cipherUsed = cryptoManager.currentCipherName(useVaultKey)
                val autoSave = preferences.value.autoSaveGallery
                val cleanTitle = documentTitle.trim().ifBlank { "Batch Pindaian" }

                val existingPages = if (targetDocId != null) _selectedDocumentPages.value else emptyList()
                val startIndex = existingPages.size

                val payloads = mutableListOf<LocalPagePayload>()
                val pdfBitmaps = mutableListOf<Bitmap>()
                val ocrBuilder = StringBuilder()
                var firstPageId = ""
                var firstLocalPath: String? = null
                var anySavedGallery = false
                var firstGalleryUri: Uri? = null

                items.forEachIndexed { idx, item ->
                    val decodedSrc = ImageProcessor.decodeScaledBitmapFromFile(item.sourceFilePath, 3200)
                        ?: item.thumbnailBitmap
                    val src = ImageProcessor.rotateBitmap(decodedSrc, item.sourcePreRotationDegrees)
                    val corners = item.corners ?: ImageProcessor.detectDocumentCorners(src)
                    val (straightened, _) = ImageProcessor.perspectiveCropAndStraighten(src, corners)
                    val rotated = ImageProcessor.rotateBitmap(straightened, item.rotationDegrees)
                    val finalBitmap = ImageProcessor.applyEnhancement(
                        rotated,
                        item.filterMode,
                        item.brightness,
                        item.contrast
                    )

                    val pageOcr = if (item.ocrText.isNotBlank()) {
                        item.ocrText
                    } else {
                        OcrEngine.extractText(finalBitmap).getOrNull()?.fullText.orEmpty()
                    }
                    if (pageOcr.isNotBlank()) {
                        if (ocrBuilder.isNotEmpty()) ocrBuilder.append("\n\n")
                        if (items.size > 1 || existingPages.isNotEmpty()) {
                            ocrBuilder.append("--- Halaman ${startIndex + idx + 1} ---\n")
                        }
                        ocrBuilder.append(pageOcr)
                    }

                    val pageId = "pg_${UUID.randomUUID().toString().take(12)}"
                    val localPath = localStorage.saveEncryptedPage(pageId, finalBitmap, useVaultKey)
                    if (idx == 0) {
                        firstPageId = pageId
                        firstLocalPath = localPath
                    }

                    val galleryUri = if (autoSave) {
                        localStorage.saveJpgToGallery(finalBitmap, "${cleanTitle}_hal${startIndex + idx + 1}")
                    } else null
                    if (galleryUri != null) {
                        anySavedGallery = true
                        if (firstGalleryUri == null) firstGalleryUri = galleryUri
                    }

                    val encryptedPageOcr = if (pageOcr.isNotBlank()) {
                        cryptoManager.encryptString(pageOcr, useVaultKey)
                    } else null

                    payloads.add(
                        LocalPagePayload(
                            pageId = pageId,
                            pageIndex = startIndex + idx,
                            filterMode = item.filterMode,
                            rotationDegrees = item.rotationDegrees,
                            localFilePath = localPath,
                            encryptedPageOcr = encryptedPageOcr?.ciphertextBase64,
                            encryptedPageOcrIv = encryptedPageOcr?.ivBase64,
                            widthPx = finalBitmap.width,
                            heightPx = finalBitmap.height,
                            savedToGallery = galleryUri != null
                        )
                    )

                    if (generatePdfImmediately) {
                        pdfBitmaps.add(scaleBitmapForThumbnail(finalBitmap, 2000))
                    }
                }

                val batchOcrText = ocrBuilder.toString().trim()

                if (targetDocId == null) {
                    val newDocId = "doc_${UUID.randomUUID().toString().take(12)}"
                    val encryptedDocOcr = if (batchOcrText.isNotBlank()) {
                        cryptoManager.encryptString(batchOcrText, useVaultKey)
                    } else null
                    val encryptedTitle = if (useVaultKey) {
                        cryptoManager.encryptString(cleanTitle, true)
                    } else null
                    val publicTitle = if (useVaultKey) "Dokumen Terenkripsi" else cleanTitle
                    val wordCount = if (batchOcrText.isBlank()) 0 else batchOcrText.split(Regex("\\s+")).size
                    val tags = if (payloads.size > 1) listOf("scan", "batch") else listOf("scan")

                    repository.createDocumentWithPages(
                        documentId = newDocId,
                        title = publicTitle,
                        folderId = folderId,
                        encryptedOcrText = encryptedDocOcr?.ciphertextBase64,
                        encryptedOcrIv = encryptedDocOcr?.ivBase64,
                        encryptedTitle = encryptedTitle?.ciphertextBase64,
                        encryptedTitleIv = encryptedTitle?.ivBase64,
                        cipherUsed = cipherUsed,
                        vaultProtected = useVaultKey,
                        ocrWordCount = wordCount,
                        tags = tags,
                        pages = payloads
                    )

                    scanHistoryRepository.recordScan(
                        ScanHistoryEntity(
                            id = newDocId,
                            userId = LOCAL_USER_ID,
                            documentId = newDocId,
                            pageId = firstPageId,
                            title = publicTitle,
                            ocrSnippet = if (useVaultKey) "[Terenkripsi E2EE]" else batchOcrText.take(160),
                            filterMode = items.first().filterMode.name,
                            pageCount = payloads.size,
                            ocrWordCount = wordCount,
                            localFilePath = firstLocalPath,
                            savedToGallery = anySavedGallery,
                            syncedToCloud = false
                        )
                    )

                    val generatedPdf = if (generatePdfImmediately && pdfBitmaps.isNotEmpty()) {
                        val pdfFile = DocumentExporter.generatePdfFile(
                            context = context,
                            title = cleanTitle,
                            pages = pdfBitmaps,
                            ocrText = batchOcrText
                        )
                        ExportPayload(pdfFile, "application/pdf", newDocId, cleanTitle)
                    } else null

                    clearEditorDraft(context)
                    if (anySavedGallery && firstGalleryUri != null) {
                        _savedJpgPayload.value = SavedJpgPayload(firstGalleryUri, cleanTitle, payloads.size)
                    }
                    _statusMessage.value = buildString {
                        append("${payloads.size} halaman diproses menjadi 1 dokumen lokal")
                        if (generatedPdf != null) append(" & 1 file PDF siap")
                        if (anySavedGallery) append(" (JPG masuk Galeri)")
                        append(".")
                    }
                    onSaved(newDocId, generatedPdf)
                } else {
                    val currentDocItem = (documentsState.value as? UiState.Success)?.data
                        ?.firstOrNull { it.document.id == targetDocId }
                    val combinedOcr = buildString {
                        val existingText = currentDocItem?.ocrText.orEmpty()
                        if (existingText.isNotBlank()) append(existingText)
                        if (batchOcrText.isNotBlank()) {
                            if (isNotEmpty()) append("\n\n")
                            append(batchOcrText)
                        }
                    }.trim()

                    val encDocOcr = if (combinedOcr.isNotBlank()) {
                        cryptoManager.encryptString(combinedOcr, useVaultKey)
                    } else null
                    val wordCount = if (combinedOcr.isBlank()) 0 else combinedOcr.split(Regex("\\s+")).size
                    val newCount = existingPages.size + payloads.size

                    repository.appendPagesToDocument(
                        documentId = targetDocId,
                        newPages = payloads,
                        newPageCount = newCount,
                        encryptedOcrText = encDocOcr?.ciphertextBase64,
                        encryptedOcrIv = encDocOcr?.ivBase64,
                        ocrWordCount = wordCount
                    )

                    scanHistoryRepository.recordScan(
                        ScanHistoryEntity(
                            id = targetDocId,
                            userId = LOCAL_USER_ID,
                            documentId = targetDocId,
                            pageId = firstPageId,
                            title = currentDocItem?.displayTitle ?: cleanTitle,
                            ocrSnippet = if (useVaultKey) "[Terenkripsi E2EE]" else combinedOcr.take(160),
                            filterMode = items.first().filterMode.name,
                            pageCount = newCount,
                            ocrWordCount = wordCount,
                            localFilePath = firstLocalPath,
                            savedToGallery = anySavedGallery,
                            syncedToCloud = false
                        )
                    )

                    val generatedPdf = if (generatePdfImmediately && pdfBitmaps.isNotEmpty()) {
                        val existingBmps = existingPages.mapNotNull { _pageBitmaps.value[it.id] }
                        val allPdfBmps = (existingBmps + pdfBitmaps).map { scaleBitmapForThumbnail(it, 1450) }
                        val docTitle = currentDocItem?.displayTitle ?: cleanTitle
                        val pdfFile = DocumentExporter.generatePdfFile(
                            context = context,
                            title = docTitle,
                            pages = allPdfBmps,
                            ocrText = combinedOcr
                        )
                        ExportPayload(pdfFile, "application/pdf", targetDocId, docTitle)
                    } else null

                    clearEditorDraft(context)
                    _statusMessage.value = "${payloads.size} halaman ditambahkan ke dokumen."
                    onSaved(targetDocId, generatedPdf)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun createFolder(name: String, colorHex: String) {
        viewModelScope.launch {
            repository.createFolder(name, colorHex)
            _statusMessage.value = "Folder '$name' dibuat."
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            repository.deleteFolder(folderId)
            if (_selectedFolderId.value == folderId) {
                _selectedFolderId.value = null
            }
        }
    }

    fun renameOrMoveDocument(documentId: String, newTitle: String, folderId: String?, tags: List<String>) {
        viewModelScope.launch {
            repository.updateDocumentMetadata(documentId, newTitle, folderId, tags)
            _statusMessage.value = "Info dokumen diperbarui."
        }
    }

    fun updateDocumentOcrText(documentItem: DecryptedDocumentItem, updatedOcrText: String) {
        viewModelScope.launch {
            val useVaultKey = documentItem.document.vaultProtected && cryptoManager.hasActivePassphraseKey()
            val enc = if (updatedOcrText.isNotBlank()) {
                cryptoManager.encryptString(updatedOcrText, useVaultKey)
            } else null
            val wordCount = if (updatedOcrText.isBlank()) 0 else updatedOcrText.split(Regex("\\s+")).size
            repository.updateDocumentOcr(
                documentId = documentItem.document.id,
                pageCount = documentItem.document.pageCount.toInt(),
                encryptedOcrText = enc?.ciphertextBase64,
                encryptedOcrIv = enc?.ivBase64,
                ocrWordCount = wordCount
            )
            _statusMessage.value = "Teks OCR terenkripsi disimpan."
        }
    }

    fun extractOcrForAllPages(documentItem: DecryptedDocumentItem) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val pages = _selectedDocumentPages.value
                val bitmaps = _pageBitmaps.value
                val sb = StringBuilder()
                pages.forEachIndexed { idx, page ->
                    val bmp = bitmaps[page.id]
                    if (bmp != null) {
                        val txt = OcrEngine.extractText(bmp).getOrNull()?.fullText.orEmpty()
                        if (txt.isNotBlank()) {
                            if (sb.isNotEmpty()) sb.append("\n\n")
                            if (pages.size > 1) sb.append("--- Halaman ${idx + 1} ---\n")
                            sb.append(txt)
                        }
                    }
                }
                val combined = sb.toString().trim()
                if (combined.isNotBlank()) {
                    updateDocumentOcrText(documentItem, combined)
                } else {
                    _statusMessage.value = "Tidak ada teks terbaca pada halaman dokumen."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun movePage(documentId: String, fromIndex: Int, toIndex: Int) {
        val pages = _selectedDocumentPages.value.toMutableList()
        if (fromIndex !in pages.indices || toIndex !in pages.indices) return
        val moved = pages.removeAt(fromIndex)
        pages.add(toIndex, moved)
        viewModelScope.launch {
            repository.reorderPages(pages.map { it.id })
        }
    }

    fun deletePage(documentItem: DecryptedDocumentItem, pageId: String) {
        val remaining = _selectedDocumentPages.value.filter { it.id != pageId }
        viewModelScope.launch {
            localStorage.deleteLocalPage(pageId)
            val useVaultKey = documentItem.document.vaultProtected && cryptoManager.hasActivePassphraseKey()
            val enc = if (documentItem.ocrText.isNotBlank()) {
                cryptoManager.encryptString(documentItem.ocrText, useVaultKey)
            } else null
            val wordCount = if (documentItem.ocrText.isBlank()) 0 else documentItem.ocrText.split(Regex("\\s+")).size
            repository.deletePageAndReindex(
                documentId = documentItem.document.id,
                pageIdToDelete = pageId,
                remainingPageIdsInOrder = remaining.map { it.id },
                encryptedOcrText = enc?.ciphertextBase64,
                encryptedOcrIv = enc?.ivBase64,
                ocrWordCount = wordCount
            )
            _statusMessage.value = "Halaman dihapus."
        }
    }

    fun deleteDocument(documentId: String) {
        viewModelScope.launch {
            val pages = repository.getPagesOnce(documentId)
            pages.forEach { localStorage.deleteLocalPage(it.id) }
            scanHistoryRepository.deleteByDocumentId(LOCAL_USER_ID, documentId)
            repository.deleteDocument(documentId)
            _statusMessage.value = "Dokumen terenkripsi dihapus dari perangkat."
        }
    }

    fun clearScanHistory() {
        viewModelScope.launch {
            scanHistoryRepository.clearAll(LOCAL_USER_ID)
            _statusMessage.value = "Riwayat pindaian lokal dibersihkan."
        }
    }

    fun exportDocument(
        context: Context,
        documentItem: DecryptedDocumentItem,
        asDocx: Boolean,
        onReady: (ExportPayload) -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val pages = repository.getPagesOnce(documentItem.document.id)
                val bitmaps = pages.mapNotNull { page ->
                    _pageBitmaps.value[page.id] ?: localStorage.loadDecryptedPageBitmap(
                        pageId = page.id,
                        fallbackEncryptedBase64 = null,
                        fallbackIvBase64 = null,
                        cipherUsed = documentItem.document.cipherUsed
                    )
                }
                if (bitmaps.isEmpty() && documentItem.ocrText.isBlank()) {
                    _statusMessage.value = "Buka kunci brankas atau tambahkan halaman sebelum ekspor."
                    return@launch
                }
                val file = if (asDocx) {
                    DocumentExporter.generateDocxFile(
                        context = context,
                        title = documentItem.displayTitle,
                        pages = bitmaps,
                        ocrText = documentItem.ocrText
                    )
                } else {
                    DocumentExporter.generatePdfFile(
                        context = context,
                        title = documentItem.displayTitle,
                        pages = bitmaps,
                        ocrText = documentItem.ocrText
                    )
                }
                val mime = if (asDocx) {
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                } else {
                    "application/pdf"
                }
                onReady(ExportPayload(file, mime, documentItem.document.id, documentItem.displayTitle))
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun syncExportToConnectedFolder(
        context: Context,
        provider: CloudProvider,
        payload: ExportPayload
    ) {
        viewModelScope.launch {
            val treeStr = when (provider) {
                CloudProvider.GOOGLE_DRIVE -> preferences.value.googleDriveTreeUri
                CloudProvider.DROPBOX -> preferences.value.dropboxTreeUri
                CloudProvider.LOCAL_VAULT -> null
            }
            if (treeStr.isNullOrBlank()) {
                _statusMessage.value = "Pilih folder ${provider.displayName} terlebih dahulu."
                return@launch
            }
            _isBusy.value = true
            try {
                val ok = DocumentExporter.writeFileToTreeUri(
                    context = context,
                    treeUri = Uri.parse(treeStr),
                    fileName = payload.file.name,
                    mimeType = payload.mimeType,
                    sourceFile = payload.file
                )
                if (ok) {
                    repository.updateExportTarget(payload.documentId, provider.name)
                    _statusMessage.value = "Berhasil diekspor ke folder ${provider.displayName}!"
                } else {
                    _statusMessage.value = "Gagal menulis ke folder ${provider.displayName}. Coba hubungkan ulang."
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun markExportTarget(documentId: String, provider: CloudProvider) {
        viewModelScope.launch {
            repository.updateExportTarget(documentId, provider.name)
        }
    }

    fun saveJpgPageToGalleryNow(bitmap: Bitmap, title: String) {
        viewModelScope.launch {
            val uri = localStorage.saveJpgToGallery(bitmap, title)
            if (uri != null) {
                _savedJpgPayload.value = SavedJpgPayload(uri, title, 1)
                _statusMessage.value = "JPG disimpan ke Galeri (Pictures/ScanVault)."
            } else {
                _statusMessage.value = "Gagal menyimpan JPG ke Galeri."
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pagesObserverJob?.cancel()
    }

    private companion object {
        const val TAG = "ScanVaultVM"
        const val LOCAL_USER_ID = "local_vault"
        const val MAX_BATCH_PAGES = 40
    }
}
