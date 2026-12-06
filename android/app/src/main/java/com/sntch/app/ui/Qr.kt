package com.sntch.app.ui

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.view.MotionEvent
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.FocusMeteringAction
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Alignment
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sntch.app.design.LocalReduceMotion
import com.sntch.app.design.Sn
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Renders a QR code with the prototype's deep-forest modules on white. */
@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val pixels = with(density) { size.roundToPx() }
    val bitmap = remember(text, pixels) {
        runCatching { qrBitmap(text, pixels) }.getOrNull()
    }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .padding(8.dp),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "QR code",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            pixels[y * size + x] = if (matrix[x, y]) 0xFF10281D.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** Emerald scanner corners and moving scan line used by both role scanners. */
@Composable
fun QrScannerFrame(active: Boolean, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val scan = if (active && !reduceMotion) {
        val animation by rememberInfiniteTransition(label = "Scanner line").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(2600, easing = CubicBezierEasing(.2f, 0f, 0f, 1f)),
            ),
            label = "Scanner line position",
        )
        animation
    } else {
        .5f
    }
    Canvas(modifier) {
        val inset = 14.dp.toPx()
        val arm = 36.dp.toPx()
        val curve = 10.dp.toPx()
        for (right in listOf(false, true)) {
            for (bottom in listOf(false, true)) {
                val x = if (right) size.width - inset else inset
                val y = if (bottom) size.height - inset else inset
                val sx = if (right) -1 else 1
                val sy = if (bottom) -1 else 1
                val corner = Path().apply {
                    moveTo(x, y + sy * arm)
                    lineTo(x, y + sy * curve)
                    quadraticTo(x, y, x + sx * curve, y)
                    lineTo(x + sx * arm, y)
                }
                drawPath(corner, Sn.Emerald, style = Stroke(4.dp.toPx()))
            }
        }
        if (active) {
            val pad = 22.dp.toPx()
            val lineY = pad + (size.height - 2 * pad) * scan
            drawLine(Sn.Emerald, Offset(pad, lineY), Offset(size.width - pad, lineY), 2.dp.toPx())
        }
    }
}

/** Live camera preview that reports the first QR code it decodes. */
@Composable
fun CameraQrPreview(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val currentOnCode by rememberUpdatedState(onCode)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusSucceeded by remember { mutableStateOf<Boolean?>(null) }
    var focusChangedAt by remember { mutableIntStateOf(0) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var exposureRecoveryGeneration by remember { mutableIntStateOf(0) }
    var torchEnabled by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "qr-image-analysis").apply { isDaemon = true }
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
                    configureContinuousCameraDefaults(cameraProvider, previewBuilder)
                    val preview = previewBuilder.build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                        .also { useCase ->
                            useCase.setAnalyzer(executor, QrAnalyzer(mainExecutor) {
                                if (active) currentOnCode(it)
                            })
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
                    exposureIndex = boundCamera?.cameraInfo?.exposureState?.exposureCompensationIndex ?: 0
                    torchEnabled = false
                }.onFailure {
                    // Camera may be unavailable, permission may have been revoked, or binding may fail.
                    camera = null
                }
            },
            mainExecutor,
        )
        onDispose {
            active = false
            previewView.setOnTouchListener(null)
            // Reset the device's compensation before releasing our use cases.
            runCatching { boundCamera?.cameraControl?.setExposureCompensationIndex(0) }
            camera = null
            analysisUseCase?.clearAnalyzer()
            // Unbind only this preview's use cases; other ProcessCameraProvider owners stay bound.
            runCatching {
                val owned = listOfNotNull(previewUseCase, analysisUseCase).toTypedArray()
                if (owned.isNotEmpty()) provider?.unbind(*owned)
            }
            executor.shutdown()
        }
    }

    LaunchedEffect(camera, exposureRecoveryGeneration) {
        val cameraToRecover = camera ?: return@LaunchedEffect
        if (exposureRecoveryGeneration == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(10_000)
        if (camera === cameraToRecover) {
            restoreAutoExposure(cameraToRecover, mainExecutor) { exposureIndex = it }
        }
    }

    DisposableEffect(lifecycleOwner, camera) {
        val activeCamera = camera
        if (activeCamera == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && camera === activeCamera) {
                exposureRecoveryGeneration = (exposureRecoveryGeneration + 1).coerceAtLeast(1)
                restoreAutoExposure(activeCamera, mainExecutor) {
                    if (camera === activeCamera) exposureIndex = it
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(focusChangedAt) {
        if (focusChangedAt != 0) {
            kotlinx.coroutines.delay(1_300)
            if (focusChangedAt != 0) focusPoint = null
        }
    }

    Box(modifier) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val boundCamera = camera
                        if (boundCamera != null && view.width > 0 && view.height > 0) {
                            val point = view.meteringPointFactory.createPoint(event.x, event.y, .18f)
                            val supported = FocusMeteringAction.FLAG_AF or
                                FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
                            val action = FocusMeteringAction.Builder(point, supported)
                                .setAutoCancelDuration(5, TimeUnit.SECONDS)
                                .build()
                            // Re-arm bounded compensation recovery from the latest tap.
                            exposureRecoveryGeneration =
                                (exposureRecoveryGeneration + 1).coerceAtLeast(1)
                            focusPoint = Offset(event.x, event.y)
                            focusSucceeded = null
                            focusChangedAt = (focusChangedAt + 1).coerceAtLeast(1)
                            runCatching { boundCamera.cameraControl.startFocusAndMetering(action) }
                                .onSuccess { result ->
                                    result.addListener({
                                        if (camera === boundCamera) {
                                            focusSucceeded = runCatching { result.get().isFocusSuccessful }.getOrDefault(false)
                                        }
                                    }, mainExecutor)
                                }
                                .onFailure { focusSucceeded = false }
                        }
                    }
                    false
                }
            },
        )

        // Draw the focus target above the camera view without intercepting preview touches.
        Canvas(Modifier.fillMaxSize()) {
            focusPoint?.let { point ->
                val color = when (focusSucceeded) {
                    true -> Color(0xFF69D391)
                    false -> Color(0xFFFFB74D)
                    null -> Color.White
                }
                drawCircle(color, 25.dp.toPx(), point, style = Stroke(2.dp.toPx()))
                drawLine(color, Offset(point.x - 9.dp.toPx(), point.y), Offset(point.x + 9.dp.toPx(), point.y), 1.dp.toPx())
                drawLine(color, Offset(point.x, point.y - 9.dp.toPx()), Offset(point.x, point.y + 9.dp.toPx()), 1.dp.toPx())
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val activeCamera = camera
            if (activeCamera?.cameraInfo?.hasFlashUnit() == true) {
                ScannerControl(if (torchEnabled) "Flash on" else "Flash off") {
                    val requested = !torchEnabled
                    runCatching { activeCamera.cameraControl.enableTorch(requested) }
                        .onSuccess { future ->
                            future.addListener({
                                torchEnabled = runCatching { future.get(); requested }.getOrDefault(false)
                            }, mainExecutor)
                        }
                        .onFailure { torchEnabled = false }
                }
            }
            if (activeCamera != null) {
                val range = activeCamera.cameraInfo.exposureState.exposureCompensationRange
                if (range.lower <= range.upper) {
                    ScannerControl("−") {
                        exposureRecoveryGeneration = (exposureRecoveryGeneration + 1).coerceAtLeast(1)
                        adjustExposure(activeCamera.cameraControl, range.lower, range.upper, exposureIndex - 1, mainExecutor) {
                            if (camera === activeCamera) exposureIndex = it
                        }
                    }
                    ScannerControl("0 / AE") {
                        exposureRecoveryGeneration = (exposureRecoveryGeneration + 1).coerceAtLeast(1)
                        adjustExposure(activeCamera.cameraControl, range.lower, range.upper, 0, mainExecutor) {
                            if (camera === activeCamera) exposureIndex = it
                        }
                    }
                    ScannerControl("+") {
                        exposureRecoveryGeneration = (exposureRecoveryGeneration + 1).coerceAtLeast(1)
                        adjustExposure(activeCamera.cameraControl, range.lower, range.upper, exposureIndex + 1, mainExecutor) {
                            if (camera === activeCamera) exposureIndex = it
                        }
                    }
                }
            }
        }
    }
}

private fun configureContinuousCameraDefaults(
    provider: ProcessCameraProvider,
    previewBuilder: Preview.Builder,
) {
    val backCameraInfo = provider.availableCameraInfos.firstOrNull { info ->
        runCatching {
            Camera2CameraInfo.from(info)
                .getCameraCharacteristic(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        }.getOrDefault(false)
    } ?: return
    runCatching {
        val characteristics = Camera2CameraInfo.from(backCameraInfo)
        val afModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val aeModes = characteristics.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES,
        ) ?: intArrayOf()
        val continuousAfMode = when {
            afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) ->
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            else -> null
        }
        val extender = Camera2Interop.Extender(previewBuilder)
        continuousAfMode?.let {
            extender.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, it)
        }
        // CameraX already defaults AE to automatic; explicitly retain AE-on when supported.
        if (aeModes.contains(CaptureRequest.CONTROL_AE_MODE_ON)) {
            extender.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_ON,
            )
        }
    }
}

@Composable
private fun ScannerControl(label: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .62f)),
    ) {
        Text(label, color = Color.White)
    }
}

private fun restoreAutoExposure(
    camera: Camera,
    mainExecutor: java.util.concurrent.Executor,
    onApplied: (Int) -> Unit,
) {
    val range = runCatching {
        camera.cameraInfo.exposureState.exposureCompensationRange
    }.getOrNull()
    if (range == null || range.lower > range.upper || !range.contains(0)) {
        onApplied(0)
        return
    }
    runCatching { camera.cameraControl.setExposureCompensationIndex(0) }
        .onSuccess { future ->
            future.addListener({
                onApplied(runCatching { future.get() }.getOrDefault(0))
            }, mainExecutor)
        }
        .onFailure { onApplied(0) }
}

private fun adjustExposure(
    control: CameraControl,
    lower: Int,
    upper: Int,
    requested: Int,
    mainExecutor: java.util.concurrent.Executor,
    onApplied: (Int) -> Unit,
) {
    runCatching {
        control.setExposureCompensationIndex(requested.coerceIn(lower, upper))
    }.onSuccess { future ->
        future.addListener({
            val applied = runCatching { future.get() }.getOrNull()
            onApplied(applied ?: 0)
        }, mainExecutor)
    }.onFailure { onApplied(0) }
}

private class QrAnalyzer(
    private val mainExecutor: java.util.concurrent.Executor,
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
    private var last: String? = null
    private var lastAtMs = 0L
    private var lastDelivered: String? = null

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val lastPixelOffset = rowStride * (image.height - 1) +
                pixelStride * (image.width - 1)
            if (bytes.size <= lastPixelOffset) return
            val luminance = if (pixelStride == 1) {
                bytes
            } else {
                ByteArray(image.width * image.height).also { packed ->
                    for (y in 0 until image.height) {
                        val sourceRow = y * rowStride
                        val targetRow = y * image.width
                        for (x in 0 until image.width) {
                            packed[targetRow + x] = bytes[sourceRow + x * pixelStride]
                        }
                    }
                }
            }
            val dataWidth = if (pixelStride == 1) rowStride else image.width
            val source = PlanarYUVLuminanceSource(
                luminance,
                dataWidth,
                image.height,
                0,
                0,
                image.width,
                image.height,
                false,
            )
            val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            val text = result.text
            val now = System.currentTimeMillis()
            if (text != last || now - lastAtMs >= 800L) {
                last = text
                lastAtMs = now
                // Remember only the last delivered value: repeats are one-shot suppressed,
                // while a different QR is immediately eligible without unbounded history.
                if (text != lastDelivered) {
                    lastDelivered = text
                    mainExecutor.execute { onCode(text) }
                }
            }
        } catch (error: Exception) {
            // No code in this frame.
        } finally {
            reader.reset()
            image.close()
        }
    }
}
