package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences
import com.example.data.model.CloudProvider
import com.example.data.model.DecryptedDocumentItem
import com.example.data.model.UiState
import com.example.data.processing.DocumentExporter
import com.example.ui.ExportPayload
import kotlinx.coroutines.launch

@Composable
fun OcrCloudHubScreen(
    documentsState: UiState<List<DecryptedDocumentItem>>,
    preferences: UserPreferences,
    onConnectCloudTree: (CloudProvider, Uri?) -> Unit,
    onPrepareExport: (DecryptedDocumentItem, asDocx: Boolean, onReady: (ExportPayload) -> Unit) -> Unit,
    onSyncToConnectedFolder: (CloudProvider, ExportPayload) -> Unit,
    onOpenDocument: (DecryptedDocumentItem) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingSafPayload by remember { mutableStateOf<ExportPayload?>(null) }

    val driveTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            if (uri != null) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                onConnectCloudTree(CloudProvider.GOOGLE_DRIVE, uri)
            }
        }
    )

    val dropboxTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            if (uri != null) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                onConnectCloudTree(CloudProvider.DROPBOX, uri)
            }
        }
    )

    val savePdfSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = { dest ->
            val payload = pendingSafPayload
            if (dest != null && payload != null) {
                scope.launch {
                    val ok = DocumentExporter.copyFileToUri(context, payload.file, dest)
                    onShowMessage(if (ok) "PDF tersimpan ke Cloud/Penyimpanan." else "Gagal menyimpan PDF.")
                }
            }
        }
    )

    val saveDocxSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        onResult = { dest ->
            val payload = pendingSafPayload
            if (dest != null && payload != null) {
                scope.launch {
                    val ok = DocumentExporter.copyFileToUri(context, payload.file, dest)
                    onShowMessage(if (ok) "DOCX tersimpan ke Cloud/Penyimpanan." else "Gagal menyimpan DOCX.")
                }
            }
        }
    )

    val docs = (documentsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Ekspor Cepat PDF / DOCX & Folder SAF", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Aplikasi berjalan 100% offline. Hubungkan folder penyimpanan lokal atau folder Google Drive / Dropbox di perangkat Anda untuk ekspor instan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Google Drive Connector Card
        item {
            CloudConnectorCard(
                providerName = "Google Drive (Folder Perangkat)",
                isConnected = !preferences.googleDriveTreeUri.isNullOrBlank(),
                connectedSubtitle = "Folder Google Drive terhubung untuk ekspor file PDF/DOCX",
                disconnectedSubtitle = "Opsional: pilih folder Google Drive via pemilih berkas sistem",
                onConnect = { driveTreeLauncher.launch(null) },
                onDisconnect = { onConnectCloudTree(CloudProvider.GOOGLE_DRIVE, null) },
                testTagPrefix = "drive"
            )
        }

        // Dropbox Connector Card
        item {
            CloudConnectorCard(
                providerName = "Dropbox (Folder Perangkat)",
                isConnected = !preferences.dropboxTreeUri.isNullOrBlank(),
                connectedSubtitle = "Folder Dropbox terhubung untuk ekspor file PDF/DOCX",
                disconnectedSubtitle = "Opsional: pilih folder Dropbox via pemilih berkas sistem",
                onConnect = { dropboxTreeLauncher.launch(null) },
                onDisconnect = { onConnectCloudTree(CloudProvider.DROPBOX, null) },
                testTagPrefix = "dropbox"
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text("Daftar Dokumen, Teks OCR & Ekspor", style = MaterialTheme.typography.headlineSmall)
        }

        if (docs.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Belum ada dokumen. Pindai dokumen untuk mengekstrak teks OCR dan mengekspor PDF/DOCX.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(docs, key = { it.document.id }) { item ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.document.pageCount} hal • ${item.document.ocrWordCount} kata OCR",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onOpenDocument(item) }) {
                                Text("Buka")
                            }
                        }

                        if (item.ocrText.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.TextSnippet,
                                        null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = item.ocrText,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("OCR", item.ocrText))
                                            onShowMessage("Teks OCR disalin.")
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, "Salin OCR", Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onPrepareExport(item, false) { payload ->
                                        pendingSafPayload = payload
                                        savePdfSafLauncher.launch(payload.file.name)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF")
                            }
                            FilledTonalButton(
                                onClick = {
                                    onPrepareExport(item, true) { payload ->
                                        pendingSafPayload = payload
                                        saveDocxSafLauncher.launch(payload.file.name)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Description, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("DOCX")
                            }
                            if (!preferences.googleDriveTreeUri.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        onPrepareExport(item, false) { payload ->
                                            onSyncToConnectedFolder(CloudProvider.GOOGLE_DRIVE, payload)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Drive")
                                }
                            }
                            if (!preferences.dropboxTreeUri.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        onPrepareExport(item, false) { payload ->
                                            onSyncToConnectedFolder(CloudProvider.DROPBOX, payload)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Dropbox")
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun CloudConnectorCard(
    providerName: String,
    isConnected: Boolean,
    connectedSubtitle: String,
    disconnectedSubtitle: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    testTagPrefix: String
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = if (isConnected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isConnected) Icons.Rounded.CloudDone else Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = if (isConnected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(providerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (isConnected) connectedSubtitle else disconnectedSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isConnected) {
                TextButton(
                    onClick = onDisconnect,
                    modifier = Modifier.testTag("${testTagPrefix}_disconnect_button")
                ) {
                    Text("Putuskan")
                }
            } else {
                OutlinedButton(
                    onClick = onConnect,
                    modifier = Modifier.testTag("${testTagPrefix}_connect_button")
                ) {
                    Text("Hubungkan")
                }
            }
        }
    }
}
