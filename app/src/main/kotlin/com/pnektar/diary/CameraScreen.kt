package com.pnektar.diary

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ExifInterface
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private data class ManualCapabilities(
    val supported: Boolean = false,
    val minIso: Int = 100,
    val maxIso: Int = 3200,
    val minExposureNs: Long = 100_000L,
    val maxExposureNs: Long = 500_000_000L
)

@Composable
fun CameraScreen(
    storageDir: File,
    onPhotoConfirmed: (String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember { Camera2Controller(context) }

    var statusText by remember { mutableStateOf("Starting camera sensor...") }
    var isCapturing by remember { mutableStateOf(false) }
    var capturedFile by remember { mutableStateOf<File?>(null) }

    var capabilities by remember { mutableStateOf(ManualCapabilities()) }
    var isManualMode by remember { mutableStateOf(false) }
    var liveIso by remember { mutableStateOf(100) }
    var liveExposureNs by remember { mutableStateOf(16_666_666L) }
    var manualIso by remember { mutableStateOf(100) }
    var manualExposureNs by remember { mutableStateOf(16_666_666L) }

    val previewBitmap = remember(capturedFile) {
        capturedFile?.let { loadUprightBitmap(it) }
    }

    BackHandler {
        capturedFile?.delete()
        onCancel()
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.close()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    capturedFile?.delete()
                    onCancel()
                }
            ) {
                Text("Back", color = Color.White)
            }

            Text(
                text = if (isManualMode) "Manual Camera2" else "Auto Camera2",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            Button(
                onClick = {
                    val nextManual = !isManualMode
                    if (nextManual) {
                        manualIso = liveIso.coerceIn(capabilities.minIso, capabilities.maxIso)
                        manualExposureNs = liveExposureNs.coerceIn(
                            capabilities.minExposureNs,
                            capabilities.maxExposureNs
                        )
                    }
                    isManualMode = nextManual
                    controller.updateExposure(nextManual, manualIso, manualExposureNs)
                },
                enabled = capabilities.supported && capturedFile == null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isManualMode) Color(0xFFF59E0B) else Color(0xFF0088CC),
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = if (isManualMode) "Manual" else "Auto",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "ISO $liveIso | Shutter ${formatShutterSpeed(liveExposureNs)}",
            color = if (isManualMode) Color(0xFFF59E0B) else Color(0xFF38BDF8),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = statusText,
            color = Color(0xFF94A3B8),
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val activeFile = capturedFile
            if (activeFile != null && previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Captured photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.aspectRatio(3f / 4f)
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            controller.bindTextureView(
                                textureView = tv,
                                onStatus = { message -> statusText = message },
                                onCapabilities = { caps -> capabilities = caps },
                                onTelemetry = { iso, exposureNs ->
                                    liveIso = iso
                                    liveExposureNs = exposureNs
                                }
                            )
                        }
                    },
                    modifier = Modifier.aspectRatio(3f / 4f)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val activeFile = capturedFile
        if (activeFile != null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        activeFile.delete()
                        capturedFile = null
                        statusText = "Reopening camera sensor..."
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Retake", color = Color.White)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Button(
                    onClick = { onPhotoConfirmed(activeFile.absolutePath) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Use Photo")
                }
            }
        } else {
            if (isManualMode && capabilities.supported) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "ISO: $manualIso",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${capabilities.minIso} - ${capabilities.maxIso}",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                    Slider(
                        value = valueToLogSlider(
                            value = manualIso.toDouble(),
                            min = capabilities.minIso.toDouble(),
                            max = capabilities.maxIso.toDouble()
                        ),
                        onValueChange = { fraction ->
                            val nextIso = logSliderToValue(
                                fraction = fraction,
                                min = capabilities.minIso.toDouble(),
                                max = capabilities.maxIso.toDouble()
                            ).roundToInt().coerceIn(capabilities.minIso, capabilities.maxIso)
                            manualIso = nextIso
                            controller.updateExposure(true, nextIso, manualExposureNs)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF38BDF8),
                            activeTrackColor = Color(0xFF0088CC),
                            inactiveTrackColor = Color(0xFF334155)
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Shutter: ${formatShutterSpeed(manualExposureNs)}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${formatShutterSpeed(capabilities.minExposureNs)} - ${formatShutterSpeed(capabilities.maxExposureNs)}",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                    Slider(
                        value = valueToLogSlider(
                            value = manualExposureNs.toDouble(),
                            min = capabilities.minExposureNs.toDouble(),
                            max = capabilities.maxExposureNs.toDouble()
                        ),
                        onValueChange = { fraction ->
                            val nextExp = logSliderToValue(
                                fraction = fraction,
                                min = capabilities.minExposureNs.toDouble(),
                                max = capabilities.maxExposureNs.toDouble()
                            ).roundToLong().coerceIn(
                                capabilities.minExposureNs,
                                capabilities.maxExposureNs
                            )
                            manualExposureNs = nextExp
                            controller.updateExposure(true, manualIso, nextExp)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFFF59E0B),
                            activeTrackColor = Color(0xFFF59E0B),
                            inactiveTrackColor = Color(0xFF334155)
                        )
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            Button(
                onClick = {
                    if (!isCapturing) {
                        isCapturing = true
                        statusText = "Capturing frame..."
                        val photosDir = File(storageDir, "photos").apply { mkdirs() }
                        val targetFile = File(photosDir, "photo_${System.currentTimeMillis()}.jpg")
                        controller.capturePhoto(
                            outputFile = targetFile,
                            onCaptured = { savedFile ->
                                isCapturing = false
                                capturedFile = savedFile
                                val sizeKb = savedFile.length() / 1024
                                statusText = "Saved ${savedFile.name} ($sizeKb KB)"
                            },
                            onError = { error ->
                                isCapturing = false
                                statusText = error
                            }
                        )
                    }
                },
                enabled = !isCapturing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isCapturing) "Saving..." else "Capture Photo")
            }
        }
    }
}

private class Camera2Controller(private val context: Context) {
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var sensorOrientation: Int = 90
    private var currentCapabilities = ManualCapabilities()
    private var telemetryCallback: CameraCaptureSession.CaptureCallback? = null

    @Volatile
    private var manualModeEnabled: Boolean = false

    @Volatile
    private var targetIso: Int = 100

    @Volatile
    private var targetExposureNs: Long = 16_666_666L

    @Volatile
    private var lastTelemetryMs: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())

    fun bindTextureView(
        textureView: TextureView,
        onStatus: (String) -> Unit,
        onCapabilities: (ManualCapabilities) -> Unit,
        onTelemetry: (Int, Long) -> Unit
    ) {
        startBackgroundThread()
        telemetryCallback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                val now = System.currentTimeMillis()
                if (now - lastTelemetryMs < 150L) return
                lastTelemetryMs = now
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                val exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                if (iso != null && exposureNs != null) {
                    mainHandler.post { onTelemetry(iso, exposureNs) }
                }
            }
        }

        if (textureView.isAvailable) {
            openCamera(textureView, onStatus, onCapabilities)
        } else {
            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    openCamera(textureView, onStatus, onCapabilities)
                }

                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    close()
                    return true
                }

                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
    }

    fun updateExposure(isManual: Boolean, iso: Int, exposureNs: Long) {
        manualModeEnabled = isManual
        targetIso = iso
        targetExposureNs = exposureNs
        backgroundHandler?.post {
            applyRepeatingPreview()
        }
    }

    private fun startBackgroundThread() {
        if (backgroundThread == null) {
            val thread = HandlerThread("Camera2Background").also { it.start() }
            backgroundThread = thread
            backgroundHandler = Handler(thread.looper)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(
        textureView: TextureView,
        onStatus: (String) -> Unit,
        onCapabilities: (ManualCapabilities) -> Unit
    ) {
        if (cameraDevice != null) return
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull()

            if (cameraId == null) {
                postStatus(onStatus, "No camera sensor found")
                return
            }

            val characteristics = manager.getCameraCharacteristics(cameraId)
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            currentCapabilities = extractCapabilities(characteristics)
            mainHandler.post { onCapabilities(currentCapabilities) }

            val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val previewSizes = streamMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            val previewSize = chooseSize(previewSizes, maxWidth = 1440)
            val captureSize = chooseSize(jpegSizes, maxWidth = 1920)

            textureView.surfaceTexture?.setDefaultBufferSize(previewSize.width, previewSize.height)
            imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2)

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession(camera, textureView, previewSize, captureSize, onStatus)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    postStatus(onStatus, "Camera device error: $error")
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            postStatus(onStatus, "Open failed: ${e.message}")
        }
    }

    private fun extractCapabilities(characteristics: CameraCharacteristics): ManualCapabilities {
        val availableCaps = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val hasManualSensor = availableCaps?.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) == true
        val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)

        if (!hasManualSensor || isoRange == null || expRange == null) {
            return ManualCapabilities(supported = false)
        }

        val minIso = isoRange.lower.coerceAtLeast(1)
        val maxIso = isoRange.upper.coerceAtLeast(minIso + 1)
        val minExp = expRange.lower.coerceAtLeast(10_000L)
        val maxPreviewExp = expRange.upper.coerceAtMost(500_000_000L).coerceAtLeast(minExp + 1L)

        return ManualCapabilities(
            supported = true,
            minIso = minIso,
            maxIso = maxIso,
            minExposureNs = minExp,
            maxExposureNs = maxPreviewExp
        )
    }

    @Suppress("DEPRECATION")
    private fun startPreviewSession(
        camera: CameraDevice,
        textureView: TextureView,
        previewSize: Size,
        captureSize: Size,
        onStatus: (String) -> Unit
    ) {
        try {
            val texture = textureView.surfaceTexture ?: return
            val surface = Surface(texture)
            previewSurface = surface
            val readerSurface = imageReader?.surface ?: return

            camera.createCaptureSession(
                listOf(surface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        applyRepeatingPreview()
                        val manualLabel = if (currentCapabilities.supported) "Manual Ready" else "Auto Only"
                        postStatus(
                            onStatus,
                            "${previewSize.width}x${previewSize.height} | $manualLabel"
                        )
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        postStatus(onStatus, "Camera session configuration failed")
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            postStatus(onStatus, "Session error: ${e.message}")
        }
    }

    private fun applyRepeatingPreview() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        try {
            val previewRequest = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applyExposureControls(this)
            }
            session.setRepeatingRequest(previewRequest.build(), telemetryCallback, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    private fun applyExposureControls(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        if (manualModeEnabled && currentCapabilities.supported) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(
                CaptureRequest.SENSOR_SENSITIVITY,
                targetIso.coerceIn(currentCapabilities.minIso, currentCapabilities.maxIso)
            )
            builder.set(
                CaptureRequest.SENSOR_EXPOSURE_TIME,
                targetExposureNs.coerceIn(
                    currentCapabilities.minExposureNs,
                    currentCapabilities.maxExposureNs
                )
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        }
    }

    fun capturePhoto(
        outputFile: File,
        onCaptured: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val reader = imageReader
        if (camera == null || session == null || reader == null) {
            onError("Camera not ready")
            return
        }

        try {
            reader.setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    outputFile.writeBytes(bytes)
                    mainHandler.post { onCaptured(outputFile) }
                } catch (e: Exception) {
                    mainHandler.post { onError("Write failed: ${e.message}") }
                } finally {
                    image.close()
                }
            }, backgroundHandler)

            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                applyExposureControls(this)
                set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
            }
            session.capture(captureBuilder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            mainHandler.post { onError("Capture failed: ${e.message}") }
        }
    }

    fun close() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null

        try {
            previewSurface?.release()
        } catch (_: Exception) {
        }
        previewSurface = null

        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        backgroundThread?.quitSafely()
        backgroundThread = null
        backgroundHandler = null
    }

    private fun chooseSize(sizes: List<Size>, maxWidth: Int): Size {
        val capped = sizes.filter { it.width <= maxWidth }
        val fourByThree = capped.filter { it.width * 3 == it.height * 4 }
        return fourByThree.maxByOrNull { it.width * it.height }
            ?: capped.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(1280, 960)
    }

    private fun postStatus(onStatus: (String) -> Unit, message: String) {
        mainHandler.post { onStatus(message) }
    }
}

private fun valueToLogSlider(value: Double, min: Double, max: Double): Float {
    val safeMin = min.coerceAtLeast(1.0)
    val safeMax = max.coerceAtLeast(safeMin + 1.0)
    val clamped = value.coerceIn(safeMin, safeMax)
    return ((ln(clamped) - ln(safeMin)) / (ln(safeMax) - ln(safeMin))).toFloat().coerceIn(0f, 1f)
}

private fun logSliderToValue(fraction: Float, min: Double, max: Double): Double {
    val safeMin = min.coerceAtLeast(1.0)
    val safeMax = max.coerceAtLeast(safeMin + 1.0)
    val clampedFraction = fraction.coerceIn(0f, 1f).toDouble()
    return exp(ln(safeMin) + clampedFraction * (ln(safeMax) - ln(safeMin)))
}

private fun formatShutterSpeed(exposureNs: Long): String {
    if (exposureNs <= 0L) return "--"
    val seconds = exposureNs / 1_000_000_000.0
    return if (seconds >= 0.5) {
        String.format(Locale.US, "%.2fs", seconds)
    } else {
        val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(1)
        "1/${denominator}s"
    }
}

fun loadUprightBitmap(file: File, maxDimension: Int = 1080): Bitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
        sampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null

    val orientation = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    val degrees = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    if (degrees == 0f) return rawBitmap
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
}
