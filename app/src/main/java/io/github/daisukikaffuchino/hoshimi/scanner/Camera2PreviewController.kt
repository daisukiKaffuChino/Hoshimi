package io.github.daisukikaffuchino.hoshimi.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure Android Camera2 + `ImageReader(YUV_420_888)` controller (ZERO CameraX / ZERO `.so`).
 * Caps analysis resolution at `<= 1280x720`, enables continuous autofocus, and supports torch mode.
 */
class Camera2PreviewController(
    private val context: Context,
    private val textureView: TextureView,
    private val analyzer: QrFrameAnalyzer = QrFrameAnalyzer(),
    private val onQrDecoded: (String) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    private val cameraManager = context.getSystemService(CameraManager::class.java)
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var imageReader: ImageReader? = null
    @Volatile
    private var isStopped: Boolean = false
    private val lifecycleLock = Any()

    private var sensorOrientation: Int = 90
    private var torchEnabled: Boolean = false
    private val decodingBusy = AtomicBoolean(false)
    private val resultEmitted = AtomicBoolean(false)

    fun start() {
        isStopped = false
        resultEmitted.set(false)
        startBackgroundThread()
        if (textureView.isAvailable) {
            openCamera(textureView.surfaceTexture ?: return)
        } else {
            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    if (!isStopped) openCamera(surface)
                }

                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
        }
    }

    fun resumeScanning() {
        resultEmitted.set(false)
    }

    fun toggleTorch(): Boolean {
        torchEnabled = !torchEnabled
        val builder = previewRequestBuilder ?: return torchEnabled
        val session = captureSession ?: return torchEnabled
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
        )
        runCatching {
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        }
        return torchEnabled
    }

    fun stop() {
        synchronized(lifecycleLock) {
            isStopped = true
            textureView.surfaceTextureListener = null
            runCatching { captureSession?.close() }
            captureSession = null
            runCatching { cameraDevice?.close() }
            cameraDevice = null
            runCatching { previewSurface?.release() }
            previewSurface = null
            runCatching { imageReader?.close() }
            imageReader = null
            previewRequestBuilder = null
        }
        stopBackgroundThread()
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(surfaceTexture: SurfaceTexture) {
        val manager = cameraManager ?: run {
            onCameraError("CameraManager unavailable")
            return
        }
        val cameraId = selectBackCameraId(manager) ?: run {
            onCameraError("No suitable camera found")
            return
        }
        val characteristics = manager.getCameraCharacteristics(cameraId)
        sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewSize = chooseOptimalSize(
            map?.getOutputSizes(SurfaceTexture::class.java),
            maxWidth = 1280,
            maxHeight = 720
        )
        val analysisSize = chooseOptimalSize(
            map?.getOutputSizes(ImageFormat.YUV_420_888),
            maxWidth = 1280,
            maxHeight = 720
        )

        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
        imageReader = ImageReader.newInstance(
            analysisSize.width,
            analysisSize.height,
            ImageFormat.YUV_420_888,
            2
        ).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                processFrameSafely(image)
            }, backgroundHandler)
        }

        runCatching {
            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        synchronized(lifecycleLock) {
                            if (isStopped) {
                                runCatching { camera.close() }
                                return
                            }
                            cameraDevice = camera
                            createCaptureSession(camera, surfaceTexture)
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        synchronized(lifecycleLock) {
                            runCatching { camera.close() }
                            cameraDevice = null
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        synchronized(lifecycleLock) {
                            runCatching { camera.close() }
                            cameraDevice = null
                        }
                        onCameraError("Camera2 error ($error)")
                    }
                },
                backgroundHandler
            )
        }.onFailure { err ->
            onCameraError(err.message ?: "Unable to open camera")
        }
    }

    private fun createCaptureSession(camera: CameraDevice, surfaceTexture: SurfaceTexture) {
        if (isStopped) return
        val readerSurface = imageReader?.surface ?: return
        runCatching { previewSurface?.release() }
        val surface = Surface(surfaceTexture)
        previewSurface = surface
        val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            addTarget(readerSurface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(
                CaptureRequest.FLASH_MODE,
                if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
            )
        }
        previewRequestBuilder = builder

        @Suppress("DEPRECATION")
        camera.createCaptureSession(
            listOf(surface, readerSurface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    synchronized(lifecycleLock) {
                        if (isStopped || cameraDevice == null) {
                            runCatching { session.close() }
                            return
                        }
                        captureSession = session
                        runCatching {
                            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
                        }
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onCameraError("Failed to configure Camera2 session")
                }
            },
            backgroundHandler
        )
    }

    private fun processFrameSafely(image: Image) {
        try {
            if (resultEmitted.get() || !decodingBusy.compareAndSet(false, true)) {
                return
            }
            val yPlane = image.planes[0]
            val width = image.width
            val height = image.height
            val rowStride = yPlane.rowStride
            val buffer = yPlane.buffer
            val yBytes = ByteArray(width * height)
            if (rowStride == width) {
                buffer.get(yBytes)
            } else {
                val rowBuf = ByteArray(rowStride)
                for (row in 0 until height) {
                    val remaining = buffer.remaining()
                    if (remaining <= 0) break
                    val toRead = minOf(rowStride, remaining)
                    buffer.get(rowBuf, 0, toRead)
                    System.arraycopy(rowBuf, 0, yBytes, row * width, minOf(width, toRead))
                }
            }
            val decoded = analyzer.decodeYPlane(yBytes, width, height, sensorOrientation)
            if (!decoded.isNullOrBlank() && resultEmitted.compareAndSet(false, true)) {
                onQrDecoded(decoded)
            }
        } catch (_: Throwable) {
            // Drop corrupted frame safely
        } finally {
            decodingBusy.set(false)
            runCatching { image.close() }
        }
    }

    private fun selectBackCameraId(manager: CameraManager): String? {
        val ids = manager.cameraIdList
        return ids.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.firstOrNull()
    }

    private fun chooseOptimalSize(sizes: Array<Size>?, maxWidth: Int, maxHeight: Int): Size {
        if (sizes.isNullOrEmpty()) return Size(640, 480)
        val withinCap = sizes.filter { it.width <= maxWidth && it.height <= maxHeight }
        return withinCap.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(640, 480)
    }

    private fun startBackgroundThread() {
        val thread = HandlerThread("HoshimiCamera2").apply { start() }
        backgroundThread = thread
        backgroundHandler = Handler(thread.looper)
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        runCatching { backgroundThread?.join(500L) }
        backgroundThread = null
        backgroundHandler = null
    }
}
