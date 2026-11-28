package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences
import com.example.data.model.ThemeMode

@Composable
fun SecuritySettingsScreen(
    preferences: UserPreferences,
    passphraseConfigured: Boolean,
    passphraseUnlocked: Boolean,
    keyFingerprint: String,
    encryptedFilesCount: Int,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAutoSaveGallery: (Boolean) -> Unit,
    onSetupPassphrase: (String) -> Unit,
    onUnlockVault: (String) -> Boolean,
    onLockVault: () -> Unit
) {
    var showPassphraseDialog by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    var isUnlockMode by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Keamanan E2EE & Pengaturan", style = MaterialTheme.typography.headlineSmall)
        }

        // End-to-End Encryption Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                Icons.Rounded.EnhancedEncryption,
                                null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enkripsi End-to-End (AES-256-GCM)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = when {
                                    !passphraseConfigured -> "Aktif dengan Android Keystore. Atur kata sandi untuk kunci zero-knowledge."
                                    passphraseUnlocked -> "Brankas terbuka • Kunci PBKDF2-HMAC-SHA256 aktif"
                                    else -> "Brankas terkunci • Masukkan kata sandi untuk mendekripsi"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Sidik Jari Kunci: $keyFingerprint",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "$encryptedFilesCount berkas halaman terenkripsi lokal (.svenc)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (passphraseConfigured && !passphraseUnlocked) {
                            Button(
                                onClick = {
                                    isUnlockMode = true
                                    passphraseInput = ""
                                    showPassphraseDialog = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("unlock_vault_button")
                            ) {
                                Icon(Icons.Rounded.LockOpen, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Buka Kunci")
                            }
                        } else if (passphraseConfigured && passphraseUnlocked) {
                            OutlinedButton(
                                onClick = onLockVault,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lock_vault_button")
                            ) {
                                Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Kunci Brankas")
                            }
                        }

                        Button(
                            onClick = {
                                isUnlockMode = false
                                passphraseInput = ""
                                showPassphraseDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("setup_passphrase_button")
                        ) {
                            Text(if (passphraseConfigured) "Ubah Sandi E2EE" else "Atur Sandi E2EE")
                        }
                    }
                }
            }
        }

        // Auto-save JPG to Gallery Setting
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Auto-Save JPG ke Galeri", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Otomatis simpan JPG resolusi tinggi ke Pictures/ScanVault setelah diedit",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = preferences.autoSaveGallery,
                        onCheckedChange = onSetAutoSaveGallery,
                        modifier = Modifier.testTag("auto_save_gallery_switch")
                    )
                }
            }
        }

        // Theme Mode (Dark Mode Support)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.DarkMode, null, tint = MaterialTheme.colorScheme.secondary)
                        Column {
                            Text("Tampilan & Mode Gelap", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Mode gelap dirancang untuk kenyamanan mata saat memindai",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Offline Privacy Architecture Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Penyimpanan 100% Offline", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Seluruh pindaian, database SQLite, dan proses OCR berjalan sepenuhnya di perangkat tanpa koneksi internet maupun akun cloud.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    if (showPassphraseDialog) {
        AlertDialog(
            onDismissRequest = { showPassphraseDialog = false },
            title = { Text(if (isUnlockMode) "Buka Kunci Brankas E2EE" else "Atur Kata Sandi E2EE") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isUnlockMode) {
                            "Masukkan kata sandi brankas untuk mendekripsi dokumen terlindungi."
                        } else {
                            "Kata sandi menurunkan kunci AES-256-GCM (PBKDF2 120.000 iterasi) secara lokal. Sandi tidak pernah dikirim ke server."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("Kata Sandi (min. 4 karakter)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isUnlockMode) {
                            if (onUnlockVault(passphraseInput)) {
                                showPassphraseDialog = false
                            }
                        } else if (passphraseInput.length >= 4) {
                            onSetupPassphrase(passphraseInput)
                            showPassphraseDialog = false
                        }
                    }
                ) {
                    Text(if (isUnlockMode) "Buka" else "Simpan Kunci")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPassphraseDialog = false }) { Text("Batal") }
            }
        )
    }
}
