package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.crypto.VaultCryptoManager
import com.example.data.local.LocalVaultStorage
import com.example.data.local.PreferencesManager
import com.example.data.local.db.OfflineVaultRepository
import com.example.data.local.db.ScanHistoryRepository
import com.example.data.local.db.ScanVaultDatabase
import com.example.data.model.ThemeMode
import com.example.data.model.UiState
import com.example.data.processing.DocumentExporter
import com.example.ui.ExportPayload
import com.example.ui.ScanVaultViewModel
import com.example.ui.home.DocumentsHomeScreen
import com.example.ui.scanner.CameraScannerScreen
import com.example.ui.scanner.DocumentEditorScreen
import com.example.ui.screens.OcrCloudHubScreen
import com.example.ui.screens.SecuritySettingsScreen
import com.example.ui.theme.ScanVaultTheme
import com.example.ui.viewer.DocumentDetailScreen
import kotlinx.coroutines.launch

private enum class ActiveOverlay {
    NONE,
    CAMERA_SCANNER,
    EDITOR,
    DETAIL
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppContent()
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val preferencesManager = remember(context) { PreferencesManager(context.applicationContext) }
    val prefs by preferencesManager.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = com.example.data.local.UserPreferences(themeMode = ThemeMode.DARK)
    )

    ScanVaultTheme(themeMode = prefs.themeMode) {
        ScanVaultMainApp(preferencesManager = preferencesManager)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanVaultMainApp(
    preferencesManager: PreferencesManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val viewModel: ScanVaultViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val crypto = VaultCryptoManager()
                val db = ScanVaultDatabase.getInstance(app)
                ScanVaultViewModel(
                    repository = OfflineVaultRepository(db.localVaultDao()),
                    scanHistoryRepository = ScanHistoryRepository(db.scanHistoryDao()),
                    cryptoManager = crypto,
                    localStorage = LocalVaultStorage(app, crypto),
                    preferencesManager = preferencesManager
                )
            }
        }
    )

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentScanHistory.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val documentsState by viewModel.documentsState.collectAsStateWithLifecycle()
    val selectedFolderId by viewModel.selectedFolderId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val editorDraft by viewModel.editorDraft.collectAsStateWithLifecycle()
    val batchPages by viewModel.batchPages.collectAsStateWithLifecycle()
    val activeBatchIndex by viewModel.activeBatchIndex.collectAsStateWithLifecycle()
    val isBatchCaptureMode by viewModel.isBatchCaptureMode.collectAsStateWithLifecycle()
    val selectedPages by viewModel.selectedDocumentPages.collectAsStateWithLifecycle()
    val pageBitmaps by viewModel.pageBitmaps.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val vaultUnlockedEpoch by viewModel.vaultUnlockedEpoch.collectAsStateWithLifecycle()
    val savedJpgPayload by viewModel.savedJpgPayload.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf(ActiveOverlay.NONE) }
    var openedDocumentId by remember { mutableStateOf<String?>(null) }
    var cameraTargetDocumentId by remember { mutableStateOf<String?>(null) }
    var readyBatchPdfPayload by remember { mutableStateOf<ExportPayload?>(null) }

    var showSuccessPopup by remember { mutableStateOf(false) }
    var lastSavedTitle by remember { mutableStateOf("") }
    var lastSavedPageCount by remember { mutableStateOf(1) }
    var lastSavedGallery by remember { mutableStateOf(false) }

    val saveBatchPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = { destUri ->
            val payload = readyBatchPdfPayload
            if (destUri != null && payload != null) {
                scope.launch {
                    val ok = DocumentExporter.copyFileToUri(context, payload.file, destUri)
                    viewModel.showStatus(
                        if (ok) "PDF berhasil disimpan ke perangkat." else "Gagal menyimpan PDF."
                    )
                    if (ok) readyBatchPdfPayload = null
                }
            }
        }
    )

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    savedJpgPayload?.let { payload ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissSavedJpgPopup() },
            icon = {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            },
            title = {
                Text(
                    text = "JPG Berhasil Disimpan!",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (payload.count > 1) {
                            "Dokumen \"${payload.title}\" (${payload.count} halaman) berhasil disimpan dalam format JPG resolusi tinggi."
                        } else {
                            "Foto dokumen \"${payload.title}\" berhasil disimpan sebagai file JPG berkualitas tinggi."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Lokasi File di Galeri:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Album \"ScanVault\"\n(Pictures/ScanVault)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Text(
                        text = "File siap dilihat langsung di Galeri atau dibagikan ke WhatsApp, Email, dan aplikasi lainnya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/jpeg"
                            putExtra(Intent.EXTRA_STREAM, payload.uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Buka atau Bagikan JPG"))
                    },
                    modifier = Modifier.testTag("saved_jpg_share_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buka / Bagikan JPG")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissSavedJpgPopup() },
                    modifier = Modifier.testTag("saved_jpg_close_button")
                ) {
                    Text("Tutup")
                }
            }
        )
    }

    if (showSuccessPopup && savedJpgPayload == null) {
        AlertDialog(
            onDismissRequest = { showSuccessPopup = false },
            icon = {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            },
            title = { Text("Berhasil Disimpan!") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Dokumen \"$lastSavedTitle\" ($lastSavedPageCount halaman) berhasil disimpan ke penyimpanan lokal ScanVault.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (lastSavedGallery) {
                        Text(
                            text = "JPG resolusi tinggi juga otomatis disimpan ke Galeri perangkat (Pictures/ScanVault).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showSuccessPopup = false },
                    modifier = Modifier.testTag("success_popup_ok_button")
                ) {
                    Text("OK")
                }
            }
        )
    }

    readyBatchPdfPayload?.let { pdfPayload ->
        AlertDialog(
            onDismissRequest = { readyBatchPdfPayload = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.PictureAsPdf,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("PDF Tunggal Siap") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Dokumen \"${pdfPayload.title}\" telah diproses menjadi 1 file PDF (${pdfPayload.file.name}).",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = { saveBatchPdfLauncher.launch(pdfPayload.file.name) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_pdf_save_button")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Simpan PDF ke Perangkat")
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                DocumentExporter.createShareIntent(context, pdfPayload.file, pdfPayload.mimeType)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_pdf_share_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Buka / Bagikan PDF")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { readyBatchPdfPayload = null }) {
                    Text("Lihat Dokumen")
                }
            }
        )
    }

    val activeDraft = editorDraft
    if (overlay == ActiveOverlay.EDITOR && activeDraft != null) {
        DocumentEditorScreen(
            draft = activeDraft,
            batchThumbnails = remember(batchPages) { batchPages.map { it.thumbnailBitmap } },
            activeBatchIndex = activeBatchIndex,
            folders = folders,
            autoSaveGalleryEnabled = preferences.autoSaveGallery,
            passphraseConfigured = viewModel.isVaultPassphraseConfigured(),
            passphraseUnlocked = remember(vaultUnlockedEpoch) { viewModel.isPassphraseUnlocked() },
            onSelectBatchPage = viewModel::selectBatchPage,
            onRemoveBatchPage = { idx ->
                viewModel.removeBatchPageAt(idx) {
                    overlay = if (openedDocumentId != null) ActiveOverlay.DETAIL else ActiveOverlay.NONE
                }
            },
            onApplyFilterToAll = viewModel::applyCurrentFilterToAllBatchPages,
            onRotateSource90 = viewModel::rotateDraftSource90,
            onUpdateCorners = viewModel::updateDraftCorners,
            onApplyFilter = viewModel::applyCropAndFilter,
            onRunOcr = viewModel::runOcrOnCurrentDraft,
            onUpdateOcrText = viewModel::updateDraftOcrText,
            onSaveJpgOnly = viewModel::saveJpgPageToGalleryNow,
            onSave = { title, folderId, protect, generatePdf ->
                val pageCount = batchPages.size.coerceAtLeast(1)
                lastSavedTitle = title
                lastSavedPageCount = pageCount
                lastSavedGallery = preferences.autoSaveGallery
                showSuccessPopup = true

                viewModel.saveEditedPage(
                    context = context,
                    documentTitle = title,
                    folderId = folderId,
                    vaultProtected = protect,
                    generatePdfImmediately = generatePdf
                ) { savedDocId, generatedPdf ->
                    openedDocumentId = savedDocId
                    viewModel.openDocumentPages(savedDocId)
                    overlay = ActiveOverlay.DETAIL
                    if (generatedPdf != null) {
                        readyBatchPdfPayload = generatedPdf
                    }
                }
            },
            onCancel = {
                viewModel.clearEditorDraft(context)
                overlay = if (openedDocumentId != null) ActiveOverlay.DETAIL else ActiveOverlay.NONE
            }
        )
        return
    }

    if (overlay == ActiveOverlay.CAMERA_SCANNER) {
        CameraScannerScreen(
            isBatchMode = isBatchCaptureMode,
            batchThumbnails = remember(batchPages) { batchPages.map { it.thumbnailBitmap } },
            onToggleBatchMode = viewModel::setBatchCaptureMode,
            onBack = {
                viewModel.clearEditorDraft(context)
                overlay = if (openedDocumentId != null) ActiveOverlay.DETAIL else ActiveOverlay.NONE
            },
            onCapturedFile = { filePath, isBatch ->
                if (isBatch) {
                    viewModel.addCameraFileToBatch(filePath)
                } else {
                    viewModel.openCameraFileForEditing(
                        filePath = filePath,
                        targetDocumentId = cameraTargetDocumentId
                    ) {
                        overlay = ActiveOverlay.EDITOR
                    }
                }
            },
            onPickGalleryUris = { uris, isBatch ->
                if (isBatch) {
                    viewModel.addGalleryUrisToBatch(
                        context = context,
                        uris = uris,
                        targetDocumentId = cameraTargetDocumentId,
                        openImmediately = false
                    )
                } else if (uris.isNotEmpty()) {
                    viewModel.openImageUriForEditing(
                        context = context,
                        uri = uris.first(),
                        targetDocumentId = cameraTargetDocumentId
                    ) {
                        overlay = ActiveOverlay.EDITOR
                    }
                }
            },
            onRemoveBatchItem = { idx -> viewModel.removeBatchPageAt(idx) },
            onFinishBatch = {
                viewModel.beginBatchReview(targetDocumentId = cameraTargetDocumentId) {
                    overlay = ActiveOverlay.EDITOR
                }
            }
        )
        return
    }

    val openedDocItem = remember(documentsState, openedDocumentId) {
        (documentsState as? UiState.Success)?.data?.firstOrNull { it.document.id == openedDocumentId }
    }

    if (overlay == ActiveOverlay.DETAIL && openedDocItem != null) {
        DocumentDetailScreen(
            documentItem = openedDocItem,
            pages = selectedPages,
            pageBitmaps = pageBitmaps,
            folders = folders,
            hasDriveFolder = !preferences.googleDriveTreeUri.isNullOrBlank(),
            hasDropboxFolder = !preferences.dropboxTreeUri.isNullOrBlank(),
            onBack = {
                openedDocumentId = null
                overlay = ActiveOverlay.NONE
            },
            onUnlockVault = viewModel::unlockVault,
            onRefreshBitmaps = viewModel::refreshPageBitmapsForCurrentDoc,
            onAddPageCamera = {
                cameraTargetDocumentId = openedDocItem.document.id
                overlay = ActiveOverlay.CAMERA_SCANNER
            },
            onAddPageGalleryUri = { uri ->
                viewModel.openImageUriForEditing(
                    context = context,
                    uri = uri,
                    targetDocumentId = openedDocItem.document.id
                ) {
                    overlay = ActiveOverlay.EDITOR
                }
            },
            onEditPage = { page ->
                viewModel.openExistingPageForEditing(page) {
                    overlay = ActiveOverlay.EDITOR
                }
            },
            onMovePage = { from, to ->
                viewModel.movePage(openedDocItem.document.id, from, to)
            },
            onDeletePage = { pageId ->
                viewModel.deletePage(openedDocItem, pageId)
            },
            onSaveJpgToGallery = viewModel::saveJpgPageToGalleryNow,
            onReExtractOcrAll = { viewModel.extractOcrForAllPages(openedDocItem) },
            onSaveOcrText = { newText -> viewModel.updateDocumentOcrText(openedDocItem, newText) },
            onRenameOrMove = { newTitle, folderId, tags ->
                viewModel.renameOrMoveDocument(openedDocItem.document.id, newTitle, folderId, tags)
            },
            onDeleteDocument = {
                viewModel.deleteDocument(openedDocItem.document.id)
                openedDocumentId = null
                overlay = ActiveOverlay.NONE
            },
            onPrepareExport = { asDocx, onReady ->
                viewModel.exportDocument(context, openedDocItem, asDocx, onReady)
            },
            onSyncToConnectedFolder = { provider, payload ->
                viewModel.syncExportToConnectedFolder(context, provider, payload)
            },
            onMarkCloudTarget = { provider ->
                viewModel.markExportTarget(openedDocItem.document.id, provider)
            },
            onShowMessage = viewModel::showStatus
        )
        return
    }

    // Main Tabbed Shell (Adaptive NavigationBar vs NavigationRail)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "ScanVault",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (selectedTab != 2) {
                    FloatingActionButton(
                        onClick = {
                            cameraTargetDocumentId = null
                            overlay = ActiveOverlay.CAMERA_SCANNER
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_scan_document")
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = "Pindai Dokumen Baru")
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = {
                                Icon(
                                    if (selectedTab == 0) Icons.Rounded.Description else Icons.Outlined.Description,
                                    contentDescription = "Dokumen"
                                )
                            },
                            label = { Text("Dokumen") },
                            modifier = Modifier.testTag("nav_tab_documents")
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = {
                                cameraTargetDocumentId = null
                                overlay = ActiveOverlay.CAMERA_SCANNER
                            },
                            icon = {
                                Icon(Icons.Outlined.DocumentScanner, contentDescription = "Pindai")
                            },
                            label = { Text("Pindai") },
                            modifier = Modifier.testTag("nav_tab_scan")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = {
                                Icon(
                                    if (selectedTab == 1) Icons.Rounded.FileUpload else Icons.Outlined.FileUpload,
                                    contentDescription = "OCR & Ekspor"
                                )
                            },
                            label = { Text("OCR & Ekspor") },
                            modifier = Modifier.testTag("nav_tab_export")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = {
                                Icon(
                                    if (selectedTab == 2) Icons.Rounded.Security else Icons.Outlined.Security,
                                    contentDescription = "Keamanan"
                                )
                            },
                            label = { Text("Keamanan") },
                            modifier = Modifier.testTag("nav_tab_security")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = { Icon(Icons.Rounded.Description, "Dokumen") },
                            label = { Text("Dokumen") }
                        )
                        NavigationRailItem(
                            selected = false,
                            onClick = {
                                cameraTargetDocumentId = null
                                overlay = ActiveOverlay.CAMERA_SCANNER
                            },
                            icon = { Icon(Icons.Rounded.DocumentScanner, "Pindai") },
                            label = { Text("Pindai") }
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = { Icon(Icons.Rounded.FileUpload, "OCR & Ekspor") },
                            label = { Text("OCR & Ekspor") }
                        )
                        NavigationRailItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = { Icon(Icons.Rounded.Security, "Keamanan") },
                            label = { Text("Keamanan") }
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    if (isBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 820.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        when (selectedTab) {
                            0 -> DocumentsHomeScreen(
                                documentsState = documentsState,
                                folders = folders,
                                recentHistory = recentHistory,
                                selectedFolderId = selectedFolderId,
                                searchQuery = searchQuery,
                                passphraseUnlocked = remember(vaultUnlockedEpoch) { viewModel.isPassphraseUnlocked() },
                                onSearchChange = viewModel::setSearchQuery,
                                onSelectFolder = viewModel::selectFolderFilter,
                                onCreateFolder = { name -> viewModel.createFolder(name, "#10B981") },
                                onOpenDocument = { item ->
                                    openedDocumentId = item.document.id
                                    viewModel.openDocumentPages(item.document.id)
                                    overlay = ActiveOverlay.DETAIL
                                },
                                onOpenHistoryDocumentId = { docId ->
                                    val match = (documentsState as? UiState.Success)?.data
                                        ?.firstOrNull { it.document.id == docId }
                                    if (match != null) {
                                        openedDocumentId = docId
                                        viewModel.openDocumentPages(docId)
                                        overlay = ActiveOverlay.DETAIL
                                    } else {
                                        viewModel.showStatus("Dokumen belum selesai dimuat atau sudah dihapus.")
                                    }
                                },
                                onClearHistory = viewModel::clearScanHistory,
                                onLaunchCamera = {
                                    cameraTargetDocumentId = null
                                    overlay = ActiveOverlay.CAMERA_SCANNER
                                },
                                onImportGalleryUris = { uris ->
                                    if (uris.size == 1) {
                                        viewModel.openImageUriForEditing(
                                            context = context,
                                            uri = uris.first(),
                                            targetDocumentId = null
                                        ) {
                                            overlay = ActiveOverlay.EDITOR
                                        }
                                    } else {
                                        viewModel.addGalleryUrisToBatch(
                                            context = context,
                                            uris = uris,
                                            targetDocumentId = null,
                                            openImmediately = true
                                        ) {
                                            overlay = ActiveOverlay.EDITOR
                                        }
                                    }
                                }
                            )
                            1 -> OcrCloudHubScreen(
                                documentsState = documentsState,
                                preferences = preferences,
                                onConnectCloudTree = viewModel::setConnectedExportTree,
                                onPrepareExport = { item, asDocx, onReady ->
                                    viewModel.exportDocument(context, item, asDocx, onReady)
                                },
                                onSyncToConnectedFolder = { provider, payload ->
                                    viewModel.syncExportToConnectedFolder(context, provider, payload)
                                },
                                onOpenDocument = { item ->
                                    openedDocumentId = item.document.id
                                    viewModel.openDocumentPages(item.document.id)
                                    overlay = ActiveOverlay.DETAIL
                                },
                                onShowMessage = viewModel::showStatus
                            )
                            2 -> SecuritySettingsScreen(
                                preferences = preferences,
                                passphraseConfigured = viewModel.isVaultPassphraseConfigured(),
                                passphraseUnlocked = remember(vaultUnlockedEpoch) { viewModel.isPassphraseUnlocked() },
                                keyFingerprint = remember(vaultUnlockedEpoch) { viewModel.keyFingerprint() },
                                encryptedFilesCount = remember(vaultUnlockedEpoch, documentsState) {
                                    viewModel.countEncryptedLocalFiles()
                                },
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetAutoSaveGallery = viewModel::setAutoSaveGallery,
                                onSetupPassphrase = { pass -> viewModel.setupOrUpdateVaultPassphrase(pass) },
                                onUnlockVault = viewModel::unlockVault,
                                onLockVault = viewModel::lockVault
                            )
                        }
                    }
                }
            }
        }
    }
}
