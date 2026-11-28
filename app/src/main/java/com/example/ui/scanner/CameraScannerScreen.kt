package com.example.ui.scanner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.net.Uri
import android.util.Log
import android.view.OrientationEventListener
import android.view.Surface
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

@Composable
fun CameraScannerScreen(
    isBatchMode: Boolean,
    batchThumbnails: List<Bitmap>,
    onToggleBatchMode: (Boolean) -> Unit,
    onBack: () -> Unit,
    onCapturedFile: (filePath: String, isBatch: Boolean) -> Unit,
    onPickGalleryUris: (uris: List<Uri>, isBatch: Boolean) -> Unit,
    onRemoveBatchItem: (Int) -> Unit,
    onFinishBatch: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted }
    )

    val singlePhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) onPickGalleryUris(listOf(uri), false)
        }
    )

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(25),
        onResult = { uris ->
            if (uris.isNotEmpty()) onPickGalleryUris(uris, true)
        }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var flashEnabled by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var isCapturing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    var currentTargetRotation by remember { mutableIntStateOf(Surface.ROTATION_0) }

    val batchListState = rememberLazyListState()
    LaunchedEffect(batchThumbnails.size) {
        if (batchThumbnails.isNotEmpty()) {
            batchListState.animateScrollToItem(batchThumbnails.lastIndex)
        }
    }

    val hudSurfaceColor = Color.Black.copy(alpha = 0.62f)
    val launchGalleryPicker = {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (isBatchMode) {
            multiPhotoPickerLauncher.launch(request)
        } else {
            singlePhotoPickerLauncher.launch(request)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (hasCameraPermission && cameraError == null) {
            val previewView = remember(context) {
                PreviewView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            DisposableEffect(lifecycleOwner, previewView) {
                var disposed = false
                var cameraProviderRef: ProcessCameraProvider? = null

                val orientationListener = object : OrientationEventListener(context) {
                    override fun onOrientationChanged(orientation: Int) {
                        if (orientation == ORIENTATION_UNKNOWN) return
                        val rotation = when (orientation) {
                            in 45 until 135 -> Surface.ROTATION_270
                            in 135 until 225 -> Surface.ROTATION_180
                            in 225 until 315 -> Surface.ROTATION_90
                            else -> Surface.ROTATION_0
                        }
                        currentTargetRotation = rotation
                        imageCapture?.targetRotation = rotation
                    }
                }
                if (orientationListener.canDetectOrientation()) {
                    orientationListener.enable()
                }

                val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val displayListener = object : DisplayManager.DisplayListener {
                    override fun onDisplayAdded(displayId: Int) = Unit
                    override fun onDisplayRemoved(displayId: Int) = Unit
                    override fun onDisplayChanged(displayId: Int) {
                        val disp = previewView.display ?: return
                        if (disp.displayId == displayId) {
                            currentTargetRotation = disp.rotation
                            imageCapture?.targetRotation = disp.rotation
                        }
                    }
                }
                displayManager?.registerDisplayListener(displayListener, null)

                previewView.post {
                    if (disposed) return@post
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    cameraProviderFuture.addListener({
                        if (disposed) return@addListener
                        try {
                            val cameraProvider = cameraProviderFuture.get()
                            cameraProviderRef = cameraProvider
                            val initialRotation = previewView.display?.rotation ?: currentTargetRotation
                            currentTargetRotation = initialRotation

                            val preview = Preview.Builder()
                                .setTargetRotation(initialRotation)
                                .build()
                                .also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                .setTargetRotation(initialRotation)
                                .build()
                            imageCapture = capture

                            val groupBuilder = UseCaseGroup.Builder()
                                .addUseCase(preview)
                                .addUseCase(capture)
                            previewView.viewPort?.let { groupBuilder.setViewPort(it) }

                            cameraProvider.unbindAll()
                            val cam = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                groupBuilder.build()
                            )
                            boundCamera = cam
                            cam.cameraControl.enableTorch(flashEnabled)
                        } catch (e: Exception) {
                            Log.w("CameraScanner", "Camera binding failed: ${e.message}", e)
                            cameraError = "Kamera tidak tersedia pada perangkat ini. Gunakan tombol Galeri di bawah."
                        }
                    }, ContextCompat.getMainExecutor(context))
                }

                onDispose {
                    disposed = true
                    orientationListener.disable()
                    displayManager?.unregisterDisplayListener(displayListener)
                    try {
                        cameraProviderRef?.unbindAll()
                    } catch (_: Exception) {
                    }
                }
            }

            ScannerOverlayCanvas(
                showGrid = showGrid,
                primaryColor = MaterialTheme.colorScheme.primary
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = cameraError ?: "Izin Kamera Diperlukan",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = cameraError ?: "Izinkan akses kamera untuk memindai dokumen, atau impor beberapa foto dokumen sekaligus dari Galeri.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f)
                )
                Spacer(modifier = Modifier.height(24.dp))
                if (cameraError == null) {
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("grant_camera_button")
                    ) {
                        Text("Izinkan Kamera")
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                OutlinedButton(
                    onClick = launchGalleryPicker,
                    modifier = Modifier.testTag("fallback_gallery_button")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isBatchMode) "Impor Batch dari Galeri" else "Impor dari Galeri")
                }
            }
        }

        // Top controls + Single / Batch Mode Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onBack,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = hudSurfaceColor,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("scanner_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
            }

            // Mode switcher pill: Tunggal | Batch
            Surface(
                color = hudSurfaceColor,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(24.dp)
                )
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModePillButton(
                        label = "Tunggal",
                        selected = !isBatchMode,
                        onClick = { onToggleBatchMode(false) },
                        modifier = Modifier.testTag("mode_single_button")
                    )
                    ModePillButton(
                        label = if (batchThumbnails.isNotEmpty()) "Batch (${batchThumbnails.size})" else "Batch",
                        selected = isBatchMode,
                        onClick = { onToggleBatchMode(true) },
                        modifier = Modifier.testTag("mode_batch_button")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledIconButton(
                    onClick = { showGrid = !showGrid },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (showGrid) MaterialTheme.colorScheme.primary else hudSurfaceColor,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.GridOn, contentDescription = "Toggle Grid")
                }
                FilledIconButton(
                    onClick = {
                        flashEnabled = !flashEnabled
                        boundCamera?.cameraControl?.enableTorch(flashEnabled)
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (flashEnabled) MaterialTheme.colorScheme.tertiary else hudSurfaceColor,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (flashEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "Toggle Flash"
                    )
                }
            }
        }

        // Bottom Capture Bar + Live Batch Strip
        Surface(
            color = Color.Black.copy(alpha = 0.82f),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = batchThumbnails.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${batchThumbnails.size} halaman dalam sesi batch • 1 PDF",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }

                        LazyRow(
                            state = batchListState,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(batchThumbnails) { index, thumb ->
                                Box(
                                    modifier = Modifier
                                        .size(width = 58.dp, height = 76.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = 1.5.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Halaman batch ${index + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(4.dp)
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.error,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clickable { onRemoveBatchItem(index) }
                                            .testTag("remove_batch_thumb_$index")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Hapus halaman ${index + 1}",
                                                tint = MaterialTheme.colorScheme.onError,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Gallery multi-pick / single-pick
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(88.dp)
                    ) {
                        IconButton(
                            onClick = launchGalleryPicker,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scanner_gallery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = if (isBatchMode) "Pilih Foto Batch dari Galeri" else "Pilih dari Galeri",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Text(
                            text = if (isBatchMode) "Galeri+" else "Galeri",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }

                    // Center: Shutter button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(76.dp)
                            .border(3.dp, Color.White, CircleShape)
                            .padding(6.dp)
                    ) {
                        FilledIconButton(
                            onClick = {
                                val capture = imageCapture ?: return@FilledIconButton
                                if (isCapturing) return@FilledIconButton
                                isCapturing = true
                                val dir = File(context.cacheDir, "batch_sources").apply { if (!exists()) mkdirs() }
                                val outFile = File(dir, "scan_${System.currentTimeMillis()}.jpg")
                                val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
                                capture.takePicture(
                                    options,
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            isCapturing = false
                                            onCapturedFile(outFile.absolutePath, isBatchMode)
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            isCapturing = false
                                            Log.e("CameraScanner", "Capture error", exception)
                                        }
                                    }
                                )
                            },
                            enabled = !isCapturing && hasCameraPermission && cameraError == null,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("capture_shutter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = if (isBatchMode) "Tambah Halaman ke Batch" else "Ambil Foto Dokumen",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    // Right: Finish Batch CTA or Balanced Placeholder
                    Box(
                        modifier = Modifier.width(88.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        if (batchThumbnails.isNotEmpty()) {
                            Button(
                                onClick = onFinishBatch,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("finish_batch_button")
                            ) {
                                Text(
                                    text = "Proses (${batchThumbnails.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "Proses Batch",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else if (isBatchMode) {
                            Text(
                                text = "Ambil\nMulti-Hal",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerOverlayCanvas(
    showGrid: Boolean,
    primaryColor: Color
) {
    val scanAnim by rememberInfiniteTransition(label = "laser").animateFloat(
        initialValue = 0.15f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laserPos"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val padX = size.width * 0.08f
        val padY = size.height * 0.14f
        val rectW = size.width - padX * 2
        val rectH = size.height - padY * 2.3f

        if (showGrid) {
            val gridColor = Color.White.copy(alpha = 0.28f)
            for (i in 1..2) {
                val x = padX + rectW * (i / 3f)
                drawLine(gridColor, Offset(x, padY), Offset(x, padY + rectH), strokeWidth = 1.5f)
                val y = padY + rectH * (i / 3f)
                drawLine(gridColor, Offset(padX, y), Offset(padX + rectW, y), strokeWidth = 1.5f)
            }
        }

        val bracketLen = 42f
        val stroke = 6f
        drawLine(primaryColor, Offset(padX, padY), Offset(padX + bracketLen, padY), stroke)
        drawLine(primaryColor, Offset(padX, padY), Offset(padX, padY + bracketLen), stroke)
        drawLine(primaryColor, Offset(padX + rectW, padY), Offset(padX + rectW - bracketLen, padY), stroke)
        drawLine(primaryColor, Offset(padX + rectW, padY), Offset(padX + rectW, padY + bracketLen), stroke)
        drawLine(primaryColor, Offset(padX, padY + rectH), Offset(padX + bracketLen, padY + rectH), stroke)
        drawLine(primaryColor, Offset(padX, padY + rectH), Offset(padX, padY + rectH - bracketLen), stroke)
        drawLine(primaryColor, Offset(padX + rectW, padY + rectH), Offset(padX + rectW - bracketLen, padY + rectH), stroke)
        drawLine(primaryColor, Offset(padX + rectW, padY + rectH), Offset(padX + rectW, padY + rectH - bracketLen), stroke)

        val laserY = padY + rectH * scanAnim
        drawLine(
            color = primaryColor.copy(alpha = 0.85f),
            start = Offset(padX + 12f, laserY),
            end = Offset(padX + rectW - 12f, laserY),
            strokeWidth = 3.5f
        )
    }
}

@Composable
private fun ModePillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
