package com.example.ui.scanner

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CropCorners
import com.example.data.model.DocumentFolder
import com.example.data.model.FilterMode
import com.example.data.processing.ImageProcessor
import com.example.ui.EditorDraft
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentEditorScreen(
    draft: EditorDraft,
    batchThumbnails: List<Bitmap>,
    activeBatchIndex: Int,
    folders: List<DocumentFolder>,
    autoSaveGalleryEnabled: Boolean,
    passphraseConfigured: Boolean,
    passphraseUnlocked: Boolean,
    onSelectBatchPage: (Int) -> Unit,
    onRemoveBatchPage: (Int) -> Unit,
    onApplyFilterToAll: () -> Unit,
    onRotateSource90: () -> Unit,
    onUpdateCorners: (CropCorners) -> Unit,
    onApplyFilter: (FilterMode?, Float?, Float?, Int) -> Unit,
    onRunOcr: () -> Unit,
    onUpdateOcrText: (String) -> Unit,
    onSaveJpgOnly: ((Bitmap, String) -> Unit)? = null,
    onSave: (title: String, folderId: String?, vaultProtected: Boolean, generatePdfImmediately: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)

    val isMultiBatch = batchThumbnails.size > 1
    var isCropMode by remember { mutableStateOf(true) }
    var titleInput by remember {
        val ts = java.text.SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(java.util.Date())
        mutableStateOf(if (isMultiBatch) "Batch ${batchThumbnails.size} Hal • $ts" else "Scan $ts")
    }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var protectWithVault by remember { mutableStateOf(passphraseConfigured && passphraseUnlocked) }
    var generatePdfImmediately by remember { mutableStateOf(isMultiBatch) }
    var showSaveDialogSheet by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    val modeTitle = if (isCropMode) "Crop & Luruskan" else "Filter & OCR"
                    Text(
                        text = if (isMultiBatch) {
                            "Hal ${activeBatchIndex + 1}/${batchThumbnails.size} • $modeTitle"
                        } else {
                            modeTitle
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onCancel, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Batal")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            if (isCropMode) {
                                onApplyFilter(draft.filterMode, draft.brightness, draft.contrast, 0)
                                isCropMode = false
                            } else {
                                if (draft.targetDocumentId != null) {
                                    onSave(titleInput, selectedFolderId, protectWithVault, isMultiBatch)
                                } else {
                                    showSaveDialogSheet = true
                                }
                            }
                        },
                        enabled = !draft.isProcessing,
                        modifier = Modifier.testTag("editor_next_or_save_button")
                    ) {
                        Text(
                            text = when {
                                isCropMode -> "Lanjut"
                                isMultiBatch -> "Proses PDF"
                                else -> "Simpan"
                            },
                            fontWeight = FontWeight.Bold
                        )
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
            // Mode Switcher Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = isCropMode,
                    onClick = { isCropMode = true },
                    label = { Text("1. Crop 4-Sudut") },
                    leadingIcon = { Icon(Icons.Rounded.Crop, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = !isCropMode,
                    onClick = {
                        onApplyFilter(draft.filterMode, draft.brightness, draft.contrast, 0)
                        isCropMode = false
                    },
                    label = { Text("2. Filter & OCR") },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Multi-Page Batch Switcher Strip
            if (isMultiBatch && !showSaveDialogSheet) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(batchThumbnails) { idx, thumb ->
                        val isActive = idx == activeBatchIndex
                        Box(
                            modifier = Modifier
                                .size(width = 56.dp, height = 74.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = if (isActive) 2.5.dp else 1.dp,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectBatchPage(idx) }
                                .testTag("editor_batch_page_$idx")
                        ) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = "Halaman batch ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                },
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                            if (batchThumbnails.size > 1) {
                                Surface(
                                    color = MaterialTheme.colorScheme.error,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(18.dp)
                                        .clickable { onRemoveBatchPage(idx) }
                                        .testTag("editor_remove_batch_page_$idx")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Hapus halaman ${idx + 1}",
                                            tint = MaterialTheme.colorScheme.onError,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isCropMode) {
                // Interactive 4-Corner + Edge Perspective Crop Canvas with Magnifier
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    PerspectiveCropCanvas(
                        bitmap = draft.sourceBitmap,
                        corners = draft.corners,
                        onCornersChanged = onUpdateCorners
                    )
                }

                // Crop action bar: Putar 90° | Penuh | Crop & Lurus
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onRotateSource90,
                        enabled = !draft.isProcessing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("crop_rotate_90_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = "Putar 90 derajat",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onUpdateCorners(CropCorners(0.01f, 0.01f, 0.99f, 0.01f, 0.99f, 0.99f, 0.01f, 0.99f)) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("crop_full_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Penuh", style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        onClick = {
                            onApplyFilter(draft.filterMode, draft.brightness, draft.contrast, 0)
                            isCropMode = false
                        },
                        enabled = !draft.isProcessing,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1.5f)
                            .height(48.dp)
                            .testTag("apply_crop_button")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Crop & Lurus", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (!showSaveDialogSheet) {
                // Filter, Adjustment & OCR Studio
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = draft.workingBitmap.asImageBitmap(),
                            contentDescription = "Pratinjau dokumen hasil edit",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (abs(draft.autoStraightenedDegrees) >= 0.4f && !draft.isProcessing) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Straighten,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Auto Repair: lurus tegak ${String.format(Locale.getDefault(), "%.1f", abs(draft.autoStraightenedDegrees))}°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        if (draft.isProcessing) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text("Memproses & Meluruskan...", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Filter Dokumen",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isMultiBatch) {
                            FilledTonalButton(
                                onClick = onApplyFilterToAll,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("apply_filter_all_batch_button")
                            ) {
                                Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Terapkan ke Semua", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(FilterMode.entries) { mode ->
                            val selected = draft.filterMode == mode
                            Surface(
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .border(
                                        width = if (selected) 1.5.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onApplyFilter(mode, null, null, 0) }
                                    .testTag("filter_${mode.name.lowercase()}")
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    // Brightness, Contrast & Rotate
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Kecerahan & Kontras", style = MaterialTheme.typography.titleSmall)
                                OutlinedButton(
                                    onClick = { onApplyFilter(null, null, null, 90) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateRight, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Putar 90°")
                                }
                            }
                            Text("Kecerahan", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = draft.brightness,
                                onValueChange = { onApplyFilter(null, it, null, 0) },
                                valueRange = -50f..50f
                            )
                            Text("Kontras", style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = draft.contrast,
                                onValueChange = { onApplyFilter(null, null, it, 0) },
                                valueRange = 0.6f..1.8f
                            )
                        }
                    }

                    // Offline OCR & Save Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRunOcr,
                            enabled = !draft.isProcessing,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("run_ocr_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.TextSnippet, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("OCR")
                        }
                        if (onSaveJpgOnly != null) {
                            OutlinedButton(
                                onClick = {
                                    val bmp = draft.workingBitmap
                                    onSaveJpgOnly(bmp, titleInput)
                                },
                                enabled = !draft.isProcessing,
                                modifier = Modifier
                                    .weight(1.1f)
                                    .testTag("editor_save_jpg_button")
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Simpan JPG")
                            }
                        }
                        Button(
                            onClick = {
                                if (draft.targetDocumentId != null) {
                                    onSave(titleInput, selectedFolderId, protectWithVault, isMultiBatch)
                                } else {
                                    showSaveDialogSheet = true
                                }
                            },
                            enabled = !draft.isProcessing,
                            modifier = Modifier
                                .weight(1.2f)
                                .testTag("save_edited_page_button")
                        ) {
                            Icon(
                                imageVector = if (isMultiBatch) Icons.Rounded.PictureAsPdf else Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isMultiBatch) "Gabung Hal" else "Simpan")
                        }
                    }

                    if (draft.ocrText.isNotBlank()) {
                        OutlinedTextField(
                            value = draft.ocrText,
                            onValueChange = onUpdateOcrText,
                            label = { Text("Teks Hasil OCR Offline (Bisa Diedit)") },
                            minLines = 3,
                            maxLines = 7,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (autoSaveGalleryEnabled) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "JPG otomatis tersimpan ke Galeri (Pictures/ScanVault) setelah disimpan",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            } else {
                // Save Metadata Form (Title, Folder, E2EE Vault Lock, Single PDF toggle)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = if (isMultiBatch) {
                            "Proses Batch (${batchThumbnails.size} Halaman)"
                        } else {
                            "Detail Dokumen Lokal"
                        },
                        style = MaterialTheme.typography.headlineSmall
                    )

                    if (isMultiBatch) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${batchThumbnails.size} halaman akan diluruskan, diekstrak OCR offline, dienkripsi E2EE, dan digabung menjadi 1 dokumen PDF.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Judul Dokumen") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("document_title_input")
                    )

                    if (folders.isNotEmpty()) {
                        Text("Pilih Folder", style = MaterialTheme.typography.titleSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedFolderId == null,
                                    onClick = { selectedFolderId = null },
                                    label = { Text("Umum") }
                                )
                            }
                            items(folders) { folder ->
                                FilterChip(
                                    selected = selectedFolderId == folder.id,
                                    onClick = { selectedFolderId = folder.id },
                                    label = { Text(folder.name) }
                                )
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text("Buat & Ekspor 1 PDF Sekaligus", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Langsung siapkan satu file PDF gabungan beserta lampiran OCR setelah disimpan",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = generatePdfImmediately,
                                onCheckedChange = { generatePdfImmediately = it },
                                modifier = Modifier.testTag("auto_export_pdf_switch")
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text("Kunci Enkripsi Sandi E2EE", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (passphraseConfigured && passphraseUnlocked) {
                                            "Terenkripsi lokal dengan kunci kata sandi pribadi"
                                        } else {
                                            "Terenkripsi otomatis secara lokal dengan Android Keystore"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = protectWithVault,
                                onCheckedChange = { protectWithVault = it },
                                enabled = passphraseConfigured && passphraseUnlocked
                            )
                        }
                    }

                    if (onSaveJpgOnly != null) {
                        OutlinedButton(
                            onClick = {
                                val bmp = draft.workingBitmap
                                showSaveDialogSheet = false
                                onSaveJpgOnly(bmp, titleInput)
                            },
                            enabled = !draft.isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialog_save_jpg_button")
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Simpan Foto JPG ke Galeri")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showSaveDialogSheet = false },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Kembali Edit")
                        }
                        Button(
                            onClick = { onSave(titleInput, selectedFolderId, protectWithVault, generatePdfImmediately) },
                            enabled = !draft.isProcessing,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("confirm_save_document_button")
                        ) {
                            if (draft.isProcessing) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(
                                    if (generatePdfImmediately) "Simpan & Buat PDF" else "Simpan Offline"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Responsive 4-corner + 4-edge perspective crop canvas:
 * - Uses rememberUpdatedState so pointerInput NEVER resets mid-drag
 * - Supports dragging corners (56dp radius) OR edge midpoints (slides whole edge)
 * - Displays a live circular corner magnifier loupe while dragging a corner
 */
@Composable
private fun PerspectiveCropCanvas(
    bitmap: Bitmap,
    corners: CropCorners,
    onCornersChanged: (CropCorners) -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { 56.dp.toPx() }
    val edgeRadiusPx = with(density) { 44.dp.toPx() }

    val latestCorners by rememberUpdatedState(corners)
    val latestOnCornersChanged by rememberUpdatedState(onCornersChanged)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = minOf(boxW / bitmap.width.toFloat(), boxH / bitmap.height.toFloat())
        val imgW = (bitmap.width * scale).coerceAtLeast(1f)
        val imgH = (bitmap.height * scale).coerceAtLeast(1f)
        val offsetX = (boxW - imgW) / 2f
        val offsetY = (boxH - imgH) / 2f

        // 0..3 = corners (TL, TR, BR, BL), 4..7 = edge midpoints (Top, Right, Bottom, Left)
        var activeHandle by remember { mutableStateOf<Int?>(null) }

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Dokumen untuk crop perspektif",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(imgW, imgH, offsetX, offsetY) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val c = latestCorners
                            val tl = Offset(offsetX + c.topLeftX * imgW, offsetY + c.topLeftY * imgH)
                            val tr = Offset(offsetX + c.topRightX * imgW, offsetY + c.topRightY * imgH)
                            val br = Offset(offsetX + c.bottomRightX * imgW, offsetY + c.bottomRightY * imgH)
                            val bl = Offset(offsetX + c.bottomLeftX * imgW, offsetY + c.bottomLeftY * imgH)

                            val cornerPts = listOf(tl, tr, br, bl)
                            val nearestCorner = cornerPts
                                .mapIndexed { idx, pt -> idx to hypot(pt.x - start.x, pt.y - start.y) }
                                .filter { it.second <= cornerRadiusPx }
                                .minByOrNull { it.second }

                            if (nearestCorner != null) {
                                activeHandle = nearestCorner.first
                            } else {
                                val edgeMidpoints = listOf(
                                    Offset((tl.x + tr.x) / 2f, (tl.y + tr.y) / 2f),
                                    Offset((tr.x + br.x) / 2f, (tr.y + br.y) / 2f),
                                    Offset((br.x + bl.x) / 2f, (br.y + bl.y) / 2f),
                                    Offset((bl.x + tl.x) / 2f, (bl.y + tl.y) / 2f)
                                )
                                val nearestEdge = edgeMidpoints
                                    .mapIndexed { idx, pt -> (idx + 4) to hypot(pt.x - start.x, pt.y - start.y) }
                                    .filter { it.second <= edgeRadiusPx }
                                    .minByOrNull { it.second }
                                activeHandle = nearestEdge?.first
                            }
                        },
                        onDragEnd = { activeHandle = null },
                        onDragCancel = { activeHandle = null },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val handle = activeHandle ?: return@detectDragGestures
                            val c = latestCorners
                            val dx = dragAmount.x / imgW
                            val dy = dragAmount.y / imgH
                            val raw = when (handle) {
                                0 -> c.copy(topLeftX = c.topLeftX + dx, topLeftY = c.topLeftY + dy)
                                1 -> c.copy(topRightX = c.topRightX + dx, topRightY = c.topRightY + dy)
                                2 -> c.copy(bottomRightX = c.bottomRightX + dx, bottomRightY = c.bottomRightY + dy)
                                3 -> c.copy(bottomLeftX = c.bottomLeftX + dx, bottomLeftY = c.bottomLeftY + dy)
                                4 -> c.copy(topLeftY = c.topLeftY + dy, topRightY = c.topRightY + dy)
                                5 -> c.copy(topRightX = c.topRightX + dx, bottomRightX = c.bottomRightX + dx)
                                6 -> c.copy(bottomLeftY = c.bottomLeftY + dy, bottomRightY = c.bottomRightY + dy)
                                7 -> c.copy(topLeftX = c.topLeftX + dx, bottomLeftX = c.bottomLeftX + dx)
                                else -> c
                            }
                            latestOnCornersChanged(ImageProcessor.sanitizeCorners(raw))
                        }
                    )
                }
        ) {
            val tl = Offset(offsetX + corners.topLeftX * imgW, offsetY + corners.topLeftY * imgH)
            val tr = Offset(offsetX + corners.topRightX * imgW, offsetY + corners.topRightY * imgH)
            val br = Offset(offsetX + corners.bottomRightX * imgW, offsetY + corners.bottomRightY * imgH)
            val bl = Offset(offsetX + corners.bottomLeftX * imgW, offsetY + corners.bottomLeftY * imgH)

            val poly = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }

            drawPath(poly, color = primaryColor.copy(alpha = 0.14f))
            drawPath(poly, color = primaryColor, style = Stroke(width = 6f))

            // Draw edge midpoint drag pills
            val edges = listOf(
                Offset((tl.x + tr.x) / 2f, (tl.y + tr.y) / 2f),
                Offset((tr.x + br.x) / 2f, (tr.y + br.y) / 2f),
                Offset((br.x + bl.x) / 2f, (br.y + bl.y) / 2f),
                Offset((bl.x + tl.x) / 2f, (bl.y + tl.y) / 2f)
            )
            edges.forEachIndexed { eIdx, mid ->
                val isSelectedEdge = activeHandle == (eIdx + 4)
                drawCircle(
                    color = Color.White,
                    radius = if (isSelectedEdge) 16f else 12f,
                    center = mid
                )
                drawCircle(
                    color = primaryColor,
                    radius = if (isSelectedEdge) 11f else 8f,
                    center = mid
                )
            }

            // Draw large 4 corner handles
            listOf(tl, tr, br, bl).forEachIndexed { idx, pt ->
                val isSelected = activeHandle == idx
                if (isSelected) {
                    drawCircle(color = primaryColor.copy(alpha = 0.3f), radius = 44f, center = pt)
                }
                drawCircle(color = Color.White, radius = if (isSelected) 28f else 24f, center = pt)
                drawCircle(
                    color = if (isSelected) primaryColor else secondaryColor,
                    radius = if (isSelected) 20f else 17f,
                    center = pt
                )
            }
        }

        // Magnifier Loupe when dragging a corner
        val handle = activeHandle
        if (handle != null && handle in 0..3) {
            val (normX, normY) = when (handle) {
                0 -> corners.topLeftX to corners.topLeftY
                1 -> corners.topRightX to corners.topRightY
                2 -> corners.bottomRightX to corners.bottomRightY
                else -> corners.bottomLeftX to corners.bottomLeftY
            }
            val loupeAlign = if (normX < 0.5f && normY < 0.35f) Alignment.TopEnd else Alignment.TopStart
            CornerMagnifierLoupe(
                sourceBitmap = bitmap,
                normX = normX,
                normY = normY,
                modifier = Modifier
                    .align(loupeAlign)
                    .padding(12.dp)
            )
        }
    }
}

@Composable
private fun CornerMagnifierLoupe(
    sourceBitmap: Bitmap,
    normX: Float,
    normY: Float,
    modifier: Modifier = Modifier
) {
    val loupeBmp = remember(sourceBitmap, normX, normY) {
        val outSize = 180
        val patchRadius = (minOf(sourceBitmap.width, sourceBitmap.height) * 0.08f).toInt().coerceAtLeast(36)
        val cx = (normX * sourceBitmap.width).toInt().coerceIn(0, sourceBitmap.width - 1)
        val cy = (normY * sourceBitmap.height).toInt().coerceIn(0, sourceBitmap.height - 1)

        val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)

        val scale = outSize.toFloat() / (patchRadius * 2f)
        val matrix = Matrix().apply {
            postTranslate(-cx.toFloat(), -cy.toFloat())
            postScale(scale, scale)
            postTranslate(outSize * 0.5f, outSize * 0.5f)
        }
        canvas.drawBitmap(sourceBitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        out
    }

    val borderColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(96.dp)
            .clip(CircleShape)
            .border(3.dp, borderColor, CircleShape)
    ) {
        Image(
            bitmap = loupeBmp.asImageBitmap(),
            contentDescription = "Kaca pembesar sudut crop",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val midX = size.width / 2f
            val midY = size.height / 2f
            drawLine(borderColor, Offset(midX - 18f, midY), Offset(midX + 18f, midY), strokeWidth = 3f)
            drawLine(borderColor, Offset(midX, midY - 18f), Offset(midX, midY + 18f), strokeWidth = 3f)
        }
    }
}
