package com.sntch.diagnostics.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.sntch.app.ui.parseActivityAccessQr
import com.sntch.app.ui.parseHardwarePairingInvitation
import com.sntch.app.ui.parseLegacySessionQr
import com.sntch.app.ui.parseSessionAdmissionQr
import com.sntch.app.ui.parseActivityRunLocator
import com.sntch.app.ui.parseControllerTrustQr
import com.sntch.diagnostics.core.QrScanKind
import com.sntch.diagnostics.core.ScannedQr
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Hardware support reported for the active back camera. */
data class CameraCapability(
    val available: Boolean = false,
    val hasFlash: Boolean = false,
    val supportsTapFocus: Boolean = false,
    val supportsExposureCompensation: Boolean = false,
    val continuousAutoFocus: Boolean = false,
    val automaticExposure: Boolean = false,
    val exposureCompensationMin: Int = 0,
    val exposureCompensationMax: Int = 0,
)

/**
 * Embedded SNTCH QR scanner. QR text is delivered only after the matching
 * SNTCH parser accepts its type; raw values are never logged here.
 */
@Composable
fun DiagnosticCameraPreview(
    kind: QrScanKind,
    onQr: (ScannedQr) -> Unit,
    modifier: Modifier = Modifier,
    onCapability: (CameraCapability) -> Unit = {},
    requestPermissionAutomatically: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val currentOnQr by rememberUpdatedState(onQr)
    val currentOnCapability by rememberUpdatedState(onCapability)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<PointF?>(null) }
    var focusSucceeded by remember { mutableStateOf<Boolean?>(null) }
    var cameraError by remember { mutableStateOf(false) }
    var capability by remember { mutableStateOf(CameraCapability()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted
        permissionRequested = true
    }

    DisposableEffect(Unit) {
        if (!permissionGranted && !permissionRequested && requestPermissionAutomatically) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
        onDispose {}
    }

    DisposableEffect(lifecycleOwner, previewView, permissionGranted, kind) {
        if (!permissionGranted) {
            camera = null
            currentOnCapability(CameraCapability())
            onDispose {}
        } else {
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "diagnostic-qr-analysis").apply { isDaemon = true }
            }
            var active = true
            var provider: ProcessCameraProvider? = null
            var previewUseCase: Preview? = null
            var analysisUseCase: ImageAnalysis? = null
            var boundCamera: Camera? = null
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    if (!active) return@addListener
                    runCatching {
                        val cameraProvider = future.get()
                        provider = cameraProvider
                        val previewBuilder = Preview.Builder()
                        val backCameraInfo = cameraProvider.availableCameraInfos.firstOrNull { info ->
                            runCatching {
                                Camera2CameraInfo.from(info).getCameraCharacteristic(
                                    CameraCharacteristics.LENS_FACING,
                                ) == CameraCharacteristics.LENS_FACING_BACK
                            }.getOrDefault(false)
                        }
                        val caps = backCameraInfo?.let(::readCapabilities) ?: CameraCapability()
                        configureCameraDefaults(backCameraInfo, previewBuilder)
                        val preview = previewBuilder.build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()
                            .also { useCase ->
                                useCase.setAnalyzer(
                                    executor,
                                    DiagnosticQrAnalyzer { raw ->
                                        if (isValidForKind(kind, raw)) {
                                            mainExecutor.execute {
                                                if (active) currentOnQr(ScannedQr(kind, raw))
                                            }
                                        }
                                    },
                                )
                            }
                        previewUseCase = preview
                        analysisUseCase = analysis
                        boundCamera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                        camera = boundCamera
                        capability = caps.copy(
                            available = true,
                            hasFlash = boundCamera?.cameraInfo?.hasFlashUnit() == true,
                        )
                        currentOnCapability(capability)
                        cameraError = false
                        torchEnabled = false
                    }.onFailure {
                        camera = null
                        cameraError = true
                        capability = CameraCapability()
                        currentOnCapability(capability)
                    }
                },
                mainExecutor,
            )
            onDispose {
                active = false
                previewView.setOnTouchListener(null)
                runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                camera = null
                analysisUseCase?.clearAnalyzer()
                runCatching {
                    val owned = listOfNotNull(previewUseCase, analysisUseCase).toTypedArray()
                    if (owned.isNotEmpty()) provider?.unbind(*owned)
                }
                executor.shutdown()
                currentOnCapability(CameraCapability())
            }
        }
    }

    Box(modifier) {
        if (permissionGranted) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.setOnTouchListener { _, event ->
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            val activeCamera = camera
                            if (activeCamera != null && view.width > 0 && view.height > 0) {
                                val point = view.meteringPointFactory.createPoint(event.x, event.y, .18f)
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or
                                        FocusMeteringAction.FLAG_AE or
                                        FocusMeteringAction.FLAG_AWB,
                                ).setAutoCancelDuration(5, TimeUnit.SECONDS).build()
                                focusPoint = PointF(event.x, event.y)
                                focusSucceeded = null
                                runCatching { activeCamera.cameraControl.startFocusAndMetering(action) }
                                    .onSuccess { result ->
                                        result.addListener({
                                            focusSucceeded = runCatching {
                                                result.get().isFocusSuccessful
                                            }.getOrDefault(false)
                                        }, mainExecutor)
                                    }.onFailure { focusSucceeded = false }
                            }
                        }
                        false
                    }
                },
            )
            Canvas(Modifier.fillMaxSize()) {
                focusPoint?.let { point ->
                    val color = when (focusSucceeded) {
                        true -> Color(0xFF69D391)
                        false -> Color(0xFFFFB74D)
                        null -> Color.White
                    }
                    val p = Offset(point.x, point.y)
                    drawCircle(color, 25.dp.toPx(), p, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    drawLine(color, Offset(p.x - 9.dp.toPx(), p.y), Offset(p.x + 9.dp.toPx(), p.y), 1.dp.toPx())
                    drawLine(color, Offset(p.x, p.y - 9.dp.toPx()), Offset(p.x, p.y + 9.dp.toPx()), 1.dp.toPx())
                }
            }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activeCamera = camera
                if (activeCamera?.cameraInfo?.hasFlashUnit() == true) {
                    CameraControlButton(if (torchEnabled) "Torch on" else "Torch off") {
                        val requested = !torchEnabled
                        runCatching { activeCamera.cameraControl.enableTorch(requested) }
                            .onSuccess { result ->
                                result.addListener({
                                    torchEnabled = runCatching { result.get(); requested }
                                        .getOrDefault(false)
                                }, mainExecutor)
                            }.onFailure { torchEnabled = false }
                    }
                }
            }
            if (cameraError) {
                CameraMessage("Camera unavailable")
            }
        } else {
            Column(
                Modifier.fillMaxSize().background(Color(0xDD101814)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Camera permission is needed to scan this QR code.", color = Color.White)
                TextButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow camera")
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val inset = size.minDimension * .13f
            drawRect(
                color = Color(0xFF39D98A),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun BoxScope.CameraMessage(message: String) {
    Text(
        message,
        color = Color.White,
        modifier = Modifier.align(Alignment.Center).clip(CircleShape)
            .background(Color(0xCC101814)).padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun CameraControlButton(label: String, onClick: () -> Unit) {
    TextButton(onClick, modifier = Modifier.clip(CircleShape).background(Color(0xA8000000))) {
        Text(label, color = Color.White)
    }
}

private fun isValidForKind(kind: QrScanKind, raw: String): Boolean = when (kind) {
    QrScanKind.CONTROL -> parseHardwarePairingInvitation(raw) != null
    QrScanKind.TRUST -> parseControllerTrustQr(raw) != null
    QrScanKind.SESSION ->
        parseSessionAdmissionQr(raw) != null || parseLegacySessionQr(raw) != null
    QrScanKind.ACTIVITY ->
        parseActivityAccessQr(raw) != null || parseActivityRunLocator(raw) != null
}

private fun readCapabilities(info: androidx.camera.core.CameraInfo): CameraCapability =
    runCatching {
        val characteristics = Camera2CameraInfo.from(info)
        val afModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val aeModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val range = info.exposureState.exposureCompensationRange
        CameraCapability(
            supportsTapFocus = afModes.isNotEmpty(),
            supportsExposureCompensation = range.lower < range.upper,
            continuousAutoFocus =
                afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ||
                    afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO),
            automaticExposure = aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON),
            exposureCompensationMin = range.lower,
            exposureCompensationMax = range.upper,
        )
    }.getOrDefault(CameraCapability())

private fun configureCameraDefaults(
    info: androidx.camera.core.CameraInfo?,
    builder: Preview.Builder,
) {
    if (info == null) return
    runCatching {
        val characteristics = Camera2CameraInfo.from(info)
        val afModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val aeModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val continuousAf = when {
            afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            else -> null
        }
        val extender = Camera2Interop.Extender(builder)
        continuousAf?.let {
            extender.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, it)
        }
        if (aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON)) {
            extender.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_ON,
            )
        }
    }
}

private class DiagnosticQrAnalyzer(
    private val onCode: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }
    private var lastDelivered: String? = null

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val lastPixelOffset = rowStride * (height - 1) + pixelStride * (width - 1)
            if (bytes.size <= lastPixelOffset) return
            val luminance = if (pixelStride == 1) bytes else ByteArray(width * height).also { packed ->
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        packed[y * width + x] = bytes[y * rowStride + x * pixelStride]
                    }
                }
            }
            val source = PlanarYUVLuminanceSource(
                luminance,
                if (pixelStride == 1) rowStride else width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val text = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
            if (text != lastDelivered) {
                lastDelivered = text
                onCode(text)
            }
        } catch (_: Exception) {
            // QR decode misses are expected; never include scan contents in diagnostics.
        } finally {
            reader.reset()
            image.close()
        }
    }
}
