package com.example.ui.components

import android.annotation.SuppressLint
import android.util.Log
import android.util.Size
import android.view.MotionEvent
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.cloud.VeloQrPayload
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusError
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val QR_TAG = "VeloQrScanner"

@SuppressLint("ClickableViewAccessibility")
@Composable
fun QrScannerDialog(
    onPayloadScanned: (VeloQrPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hintMessage by remember { mutableStateOf("Apunta al código QR en la pantalla de Velo") }
    var isErrorHint by remember { mutableStateOf(false) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var hasTorch by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var selectedZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(2f) }

    val handled = remember { AtomicBoolean(false) }
    val isClosed = remember { AtomicBoolean(false) }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            // TextureView avoids black/clipped preview bugs behind Compose Canvas masks in Dialogs
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var cameraProvider: ProcessCameraProvider? = null

        previewView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val cam = activeCamera ?: return@setOnTouchListener false
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                val action = FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                )
                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                    .build()
                cam.cameraControl.startFocusAndMetering(action)
                previewView.performClick()
            }
            true
        }

        cameraProviderFuture.addListener({
            if (isClosed.get()) return@addListener
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider

                val analysisResSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(analysisResSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { imageAnalysis ->
                        imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                            processQrFrame(
                                imageProxy = imageProxy,
                                scanner = scanner,
                                alreadyHandled = handled,
                                isClosed = isClosed,
                                onResult = { raw ->
                                    val parsed = VeloQrPayload.parse(raw)
                                    if (parsed != null) {
                                        if (handled.compareAndSet(false, true)) {
                                            mainExecutor.execute {
                                                onPayloadScanned(parsed)
                                            }
                                        }
                                    } else {
                                        val snippet = raw.replace('\n', ' ').trim().take(48)
                                        mainExecutor.execute {
                                            hintMessage = "QR no reconocido: $snippet"
                                            isErrorHint = true
                                        }
                                    }
                                }
                            )
                        }
                    }

                provider.unbindAll()
                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    analysis
                )
                activeCamera = camera
                hasTorch = camera.cameraInfo.hasFlashUnit()
                maxZoom = camera.cameraInfo.zoomState.value?.maxZoomRatio ?: 2f

                // Kick off initial center autofocus for glossy car stereo screens
                previewView.post {
                    if (!isClosed.get() && previewView.width > 0 && previewView.height > 0) {
                        val center = previewView.meteringPointFactory.createPoint(
                            previewView.width / 2f,
                            previewView.height / 2f
                        )
                        val action = FocusMeteringAction.Builder(
                            center,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                        )
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build()
                        camera.cameraControl.startFocusAndMetering(action)
                    }
                }
            } catch (e: Exception) {
                Log.e(QR_TAG, "Failed to bind camera for QR scanner", e)
                mainExecutor.execute {
                    hintMessage = "No se pudo iniciar la cámara: ${e.localizedMessage ?: "error"}"
                    isErrorHint = true
                }
            }
        }, mainExecutor)

        onDispose {
            isClosed.set(true)
            previewView.setOnTouchListener(null)
            try {
                cameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
            activeCamera = null
            // Shutdown analyzer first, then close ML Kit client cleanly
            analyzerExecutor.execute {
                try {
                    scanner.close()
                } catch (_: Exception) {
                }
            }
            analyzerExecutor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .testTag("qr_scanner_dialog")
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            // Dimmed mask with crisp neon green viewfinder cutout
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            ) {
                drawRect(color = Color.Black.copy(alpha = 0.58f))
                val frameSide = minOf(size.width, size.height) * 0.72f
                val left = (size.width - frameSide) / 2f
                val top = (size.height - frameSide) / 2f
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = ComposeSize(frameSide, frameSide),
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = NeonGreen,
                    topLeft = Offset(left, top),
                    size = ComposeSize(frameSide, frameSide),
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
                    style = Stroke(width = 3.dp.toPx())
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = NeonGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Escanear QR del estéreo",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasTorch) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                activeCamera?.cameraControl?.enableTorch(next)
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (torchEnabled) NeonGreen.copy(alpha = 0.25f)
                                    else Color.Black.copy(alpha = 0.55f)
                                )
                                .testTag("qr_torch_button")
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = if (torchEnabled) "Apagar linterna" else "Encender linterna",
                                tint = if (torchEnabled) NeonGreen else Color.White
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .testTag("qr_scanner_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cerrar escáner",
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom zoom controls + hint pill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        1f to ("1×" to "qr_zoom_1x"),
                        1.5f to ("1.5×" to "qr_zoom_1_5x"),
                        2f to ("2×" to "qr_zoom_2x")
                    ).forEach { (ratio, meta) ->
                        val (label, tag) = meta
                        val enabled = ratio <= maxZoom + 0.01f
                        val isSelected = selectedZoom == ratio
                        OutlinedButton(
                            onClick = {
                                val target = ratio.coerceAtMost(maxZoom)
                                selectedZoom = ratio
                                activeCamera?.cameraControl?.setZoomRatio(target)
                            },
                            enabled = enabled,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) NeonGreen.copy(alpha = 0.22f)
                                else Color.Black.copy(alpha = 0.55f),
                                contentColor = if (isSelected) NeonGreen else TextPrimary
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) NeonGreen else BorderSubtle
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(tag)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = hintMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isErrorHint) StatusError else TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Toca la pantalla para enfocar · Acerca o usa 1.5× / 2×",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("UnsafeOptInUsageError")
private fun processQrFrame(
    imageProxy: ImageProxy,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    alreadyHandled: AtomicBoolean,
    isClosed: AtomicBoolean,
    onResult: (String) -> Unit
) {
    if (alreadyHandled.get() || isClosed.get()) {
        imageProxy.close()
        return
    }
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val image = try {
        InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    } catch (_: Exception) {
        imageProxy.close()
        return
    }
    try {
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                if (alreadyHandled.get() || isClosed.get()) return@addOnSuccessListener
                val raw = barcodes.firstNotNullOfOrNull { barcode ->
                    barcode.rawValue?.takeIf(String::isNotBlank)
                        ?: barcode.rawBytes?.toString(Charsets.UTF_8)?.takeIf(String::isNotBlank)
                }
                if (raw != null) {
                    onResult(raw)
                }
            }
            .addOnFailureListener { e ->
                if (!isClosed.get()) {
                    Log.w(QR_TAG, "QR frame analysis error: ${e.message}")
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    } catch (e: Exception) {
        if (!isClosed.get()) {
            Log.w(QR_TAG, "Scanner closed or rejected frame: ${e.message}")
        }
        imageProxy.close()
    }
}
