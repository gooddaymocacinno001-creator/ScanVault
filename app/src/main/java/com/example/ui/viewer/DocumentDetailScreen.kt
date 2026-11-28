package com.example.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CloudProvider
import com.example.data.model.DecryptedDocumentItem
import com.example.data.model.DocumentFolder
import com.example.data.model.ScannedPage
import com.example.data.processing.DocumentExporter
import com.example.ui.ExportPayload
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    documentItem: DecryptedDocumentItem,
    pages: List<ScannedPage>,
    pageBitmaps: Map<String, Bitmap>,
    folders: List<DocumentFolder>,
    hasDriveFolder: Boolean,
    hasDropboxFolder: Boolean,
    onBack: () -> Unit,
    onUnlockVault: (String) -> Boolean,
    onRefreshBitmaps: () -> Unit,
    onAddPageCamera: () -> Unit,
    onAddPageGalleryUri: (Uri) -> Unit,
    onEditPage: (ScannedPage) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onDeletePage: (String) -> Unit,
    onSaveJpgToGallery: (Bitmap, String) -> Unit,
    onReExtractOcrAll: () -> Unit,
    onSaveOcrText: (String) -> Unit,
    onRenameOrMove: (String, String?, List<String>) -> Unit,
    onDeleteDocument: () -> Unit,
    onPrepareExport: (asDocx: Boolean, onReady: (ExportPayload) -> Unit) -> Unit,
    onSyncToConnectedFolder: (CloudProvider, ExportPayload) -> Unit,
    onMarkCloudTarget: (CloudProvider) -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedPageIndex by remember { mutableIntStateOf(0) }
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }

    var editableOcr by remember(documentItem.ocrText) { mutableStateOf(documentItem.ocrText) }
    var pendingSafPayload by remember { mutableStateOf<ExportPayload?>(null) }

    val activePage = pages.getOrNull(selectedPageIndex)
    val activeBitmap = activePage?.let { pageBitmaps[it.id] }

    LaunchedEffect(pages.size) {
        if (selectedPageIndex >= pages.size && pages.isNotEmpty()) {
            selectedPageIndex = pages.lastIndex
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onAddPageGalleryUri(uri) }
    )

    val savePdfSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = { destUri ->
            val payload = pendingSafPayload
            if (destUri != null && payload != null) {
                scope.launch {
                    val ok = DocumentExporter.copyFileToUri(context, payload.file, destUri)
                    onShowMessage(if (ok) "PDF berhasil disimpan ke penyimpanan pilihan Anda." else "Gagal menyimpan PDF.")
                }
            }
        }
    )

    val saveDocxSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        onResult = { destUri ->
            val payload = pendingSafPayload
            if (destUri != null && payload != null) {
                scope.launch {
                    val ok = DocumentExporter.copyFileToUri(context, payload.file, destUri)
                    onShowMessage(if (ok) "DOCX berhasil disimpan ke penyimpanan pilihan Anda." else "Gagal menyimpan DOCX.")
                }
            }
        }
    )

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = documentItem.displayTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "${pages.size} halaman • ${documentItem.document.ocrWordCount} kata OCR",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showExportSheet = true },
                        modifier = Modifier.testTag("detail_export_button")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Ekspor PDF/DOCX")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Menu Dokumen")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Ubah Nama / Folder") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                onClick = {
                                    showMenu = false
                                    showRenameDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Hapus Dokumen") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = {
                                    showMenu = false
                                    showDeleteConfirm = true
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            if (documentItem.lockedByPassphrase) {
                // E2EE Lock Gate
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Dokumen Terenkripsi E2EE", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Masukkan kata sandi brankas untuk mendekripsi halaman dan teks OCR secara lokal.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("Kata Sandi Brankas") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            if (onUnlockVault(passphraseInput)) {
                                passphraseInput = ""
                                onRefreshBitmaps()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Buka Kunci Dokumen")
                    }
                }
            } else {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Halaman (${pages.size})") },
                        icon = { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Teks OCR") },
                        icon = { Icon(Icons.Rounded.TextSnippet, null, Modifier.size(18.dp)) }
                    )
                }

                if (selectedTab == 0) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Main Page Preview
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (activeBitmap != null) {
                                Image(
                                    bitmap = activeBitmap.asImageBitmap(),
                                    contentDescription = "Halaman ${selectedPageIndex + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = if (pages.isEmpty()) "Belum ada halaman" else "Memuat gambar terenkripsi...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Page Strip
                        if (pages.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                                    val thumb = pageBitmaps[page.id]
                                    val isSelected = index == selectedPageIndex
                                    Box(
                                        modifier = Modifier
                                            .size(width = 64.dp, height = 84.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(
                                                width = if (isSelected) 2.5.dp else 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { selectedPageIndex = index },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumb != null) {
                                            Image(
                                                bitmap = thumb.asImageBitmap(),
                                                contentDescription = "Thumbnail ${index + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Surface(
                                            color = Color(0xAA0B111E),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Page Manipulation Controls
                        if (activePage != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onEditPage(activePage) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Crop & Filter")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (activeBitmap != null) {
                                            onSaveJpgToGallery(activeBitmap, "${documentItem.displayTitle}_p${selectedPageIndex + 1}")
                                        }
                                    },
                                    enabled = activeBitmap != null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Simpan JPG")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IconButton(
                                        onClick = {
                                            if (selectedPageIndex > 0) {
                                                onMovePage(selectedPageIndex, selectedPageIndex - 1)
                                                selectedPageIndex -= 1
                                            }
                                        },
                                        enabled = selectedPageIndex > 0
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geser halaman ke kiri")
                                    }
                                    IconButton(
                                        onClick = {
                                            if (selectedPageIndex < pages.lastIndex) {
                                                onMovePage(selectedPageIndex, selectedPageIndex + 1)
                                                selectedPageIndex += 1
                                            }
                                        },
                                        enabled = selectedPageIndex < pages.lastIndex
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Geser halaman ke kanan")
                                    }
                                    if (pages.size > 1) {
                                        IconButton(onClick = { onDeletePage(activePage.id) }) {
                                            Icon(Icons.Rounded.Delete, "Hapus halaman", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = {
                                        galleryLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }) {
                                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+ Galeri")
                                    }
                                    Button(onClick = onAddPageCamera) {
                                        Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+ Scan")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // OCR Text Tab
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onReExtractOcrAll,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.TextSnippet, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan OCR Ulang")
                            }
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("OCR ScanVault", editableOcr))
                                    onShowMessage("Teks OCR disalin ke clipboard.")
                                },
                                enabled = editableOcr.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Salin Teks")
                            }
                        }

                        OutlinedTextField(
                            value = editableOcr,
                            onValueChange = { editableOcr = it },
                            label = { Text("Teks Hasil OCR (Terenkripsi E2EE)") },
                            minLines = 10,
                            maxLines = 20,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = { onSaveOcrText(editableOcr) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Simpan Perubahan Teks OCR")
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ModalBottomSheet(onDismissRequest = { showExportSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Ekspor & Simpan", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "Ekspor ke PDF resolusi tinggi, gambar JPG ke galeri, atau DOCX (beserta teks OCR), lalu simpan ke perangkat atau kirim ke aplikasi lain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FilledTonalButton(
                    onClick = {
                        if (activeBitmap != null) {
                            onSaveJpgToGallery(activeBitmap, "${documentItem.displayTitle}_p${selectedPageIndex + 1}")
                            showExportSheet = false
                        }
                    },
                    enabled = activeBitmap != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_jpg_gallery_button")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Simpan Halaman Ini sebagai JPG ke Galeri")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            onPrepareExport(false) { payload ->
                                pendingSafPayload = payload
                                savePdfSafLauncher.launch(payload.file.name)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_pdf_saf_button")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Simpan PDF")
                    }
                    Button(
                        onClick = {
                            onPrepareExport(true) { payload ->
                                pendingSafPayload = payload
                                saveDocxSafLauncher.launch(payload.file.name)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_docx_saf_button")
                    ) {
                        Icon(Icons.Rounded.Description, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Simpan DOCX")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            onPrepareExport(false) { payload ->
                                onMarkCloudTarget(CloudProvider.GOOGLE_DRIVE)
                                if (hasDriveFolder) {
                                    onSyncToConnectedFolder(CloudProvider.GOOGLE_DRIVE, payload)
                                } else {
                                    context.startActivity(
                                        DocumentExporter.createShareIntent(
                                            context,
                                            payload.file,
                                            payload.mimeType,
                                            "com.google.android.apps.docs"
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Google Drive")
                    }
                    OutlinedButton(
                        onClick = {
                            onPrepareExport(false) { payload ->
                                onMarkCloudTarget(CloudProvider.DROPBOX)
                                if (hasDropboxFolder) {
                                    onSyncToConnectedFolder(CloudProvider.DROPBOX, payload)
                                } else {
                                    context.startActivity(
                                        DocumentExporter.createShareIntent(
                                            context,
                                            payload.file,
                                            payload.mimeType,
                                            "com.dropbox.android"
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dropbox")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            onPrepareExport(false) { payload ->
                                context.startActivity(
                                    DocumentExporter.createShareIntent(context, payload.file, payload.mimeType)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bagikan PDF")
                    }
                    FilledTonalButton(
                        onClick = {
                            onPrepareExport(true) { payload ->
                                context.startActivity(
                                    DocumentExporter.createShareIntent(context, payload.file, payload.mimeType)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bagikan DOCX")
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showRenameDialog) {
        var newTitle by remember { mutableStateOf(documentItem.displayTitle) }
        var pickedFolder by remember { mutableStateOf(documentItem.document.folderId) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Ubah Info Dokumen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Judul") },
                        singleLine = true
                    )
                    if (folders.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                TextButton(onClick = { pickedFolder = null }) {
                                    Text(if (pickedFolder == null) "• Umum" else "Umum")
                                }
                            }
                            itemsIndexed(folders) { _, f ->
                                TextButton(onClick = { pickedFolder = f.id }) {
                                    Text(if (pickedFolder == f.id) "• ${f.name}" else f.name)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameOrMove(newTitle, pickedFolder, documentItem.document.tags)
                    showRenameDialog = false
                }) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Hapus Dokumen?") },
            text = { Text("Dokumen dan seluruh halaman terenkripsi akan dihapus permanen dari perangkat.") },
            confirmButton = {
                Button(onClick = {
                    showDeleteConfirm = false
                    onDeleteDocument()
                }) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Batal") }
            }
        )
    }
}
