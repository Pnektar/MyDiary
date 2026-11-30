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
import androidx.compose.material3.OutlinedButton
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
                text = "Take Photo",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(64.dp))
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = statusText,
            color = Color(0xFF94A3B8),
            fontSize = 13.sp
        )

        Spacer(modifier = Modifier.height(12.dp))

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
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            controller.bindTextureView(tv) { message ->
                                statusText = message
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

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
    private val mainHandler = Handler(Looper.getMainLooper())

    fun bindTextureView(textureView: TextureView, onStatus: (String) -> Unit) {
        startBackgroundThread()
        if (textureView.isAvailable) {
            openCamera(textureView, onStatus)
        } else {
            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    openCamera(textureView, onStatus)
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

    private fun startBackgroundThread() {
        if (backgroundThread == null) {
            val thread = HandlerThread("Camera2Background").also { it.start() }
            backgroundThread = thread
            backgroundHandler = Handler(thread.looper)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(textureView: TextureView, onStatus: (String) -> Unit) {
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
                        try {
                            val previewRequest = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            }
                            session.setRepeatingRequest(previewRequest.build(), null, backgroundHandler)
                            postStatus(
                                onStatus,
                                "Live ${previewSize.width}x${previewSize.height} | Capture ${captureSize.width}x${captureSize.height}"
                            )
                        } catch (e: Exception) {
                            postStatus(onStatus, "Preview failed: ${e.message}")
                        }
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
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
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
