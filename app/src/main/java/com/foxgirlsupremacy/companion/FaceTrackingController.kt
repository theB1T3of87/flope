package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Camera/MediaPipe adapter. All pose and expression conversion is performed here;
 * the Cubism renderer only receives normalized, already-smoothed parameter values.
 */
class FaceTrackingController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onTracking: (FaceTrackingData?) -> Unit,
    private val onDiagnostics: (faceDetected: Boolean, fps: Float) -> Unit = { _, _ -> },
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val inferenceInFlight = AtomicBoolean(false)
    private val settings = Settings(context)

    @Volatile private var stopped = false
    @Volatile private var landmarker: FaceLandmarker? = null
    @Volatile private var cameraProvider: ProcessCameraProvider? = null
    @Volatile private var smoothed: FaceTrackingData? = null
    @Volatile private var lastFaceAtMs = 0L

    private var neutralRotation: FloatArray? = null
    private var calibrationRevision = settings.calibrationRevision
    private var lastTimestampMs = 0L
    private var fpsWindowStartMs = 0L
    private var fpsFrames = 0
    private var fps = 0f

    fun start() {
        if (stopped) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            publish(null)
            return
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        executor.execute {
            try {
                val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumFaces(1)
                    .setMinFaceDetectionConfidence(0.55f)
                    .setMinFacePresenceConfidence(0.55f)
                    .setMinTrackingConfidence(0.55f)
                    .setOutputFaceBlendshapes(true)
                    .setOutputFacialTransformationMatrixes(true)
                    .setResultListener { result, input ->
                        try {
                            if (!stopped) publish(mapResult(result))
                        } catch (error: Exception) {
                            Log.e(TAG, "MediaPipe result mapping failed", error)
                            publish(null)
                        } finally {
                            input.close()
                            inferenceInFlight.set(false)
                        }
                    }
                    .setErrorListener { error ->
                        Log.e(TAG, "MediaPipe inference failed", error)
                        inferenceInFlight.set(false)
                        if (!stopped) publish(null)
                    }
                    .build()

                val created = FaceLandmarker.createFromOptions(context, options)
                if (stopped) {
                    created.close()
                    return@execute
                }
                landmarker = created
                providerFuture.addListener({
                    if (stopped) return@addListener
                    try {
                        val provider = providerFuture.get()
                        cameraProvider = provider
                        @Suppress("DEPRECATION")
                        val rotation = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                            .defaultDisplay.rotation
                        val analysis = ImageAnalysis.Builder()
                            .setTargetRotation(rotation)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .setTargetResolution(android.util.Size(640, 480))
                            .build()
                        analysis.setAnalyzer(executor, ::analyze)
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                        Log.i(TAG, "Front camera bound; rotation=$rotation")
                    } catch (error: Exception) {
                        Log.e(TAG, "CameraX binding failed", error)
                        publish(null)
                    }
                }, mainExecutor)
            } catch (error: Exception) {
                Log.e(TAG, "Face Landmarker initialization failed", error)
                mainExecutor.execute { if (!stopped) publish(null) }
            }
        }
    }

    private fun analyze(proxy: ImageProxy) {
        if (stopped || !inferenceInFlight.compareAndSet(false, true)) {
            proxy.close()
            return
        }
        var image: MPImage? = null
        try {
            image = BitmapImageBuilder(proxy.toUprightBitmap()).build()
            val timestamp = maxOf(SystemClock.uptimeMillis(), lastTimestampMs + 1L)
            lastTimestampMs = timestamp
            val active = landmarker
            if (active == null) {
                image.close()
                image = null
                inferenceInFlight.set(false)
            } else {
                active.detectAsync(image, timestamp)
                image = null // result callback owns the MPImage from here
            }
        } catch (error: Exception) {
            Log.e(TAG, "Camera frame submission failed", error)
            image?.close()
            inferenceInFlight.set(false)
            publish(null)
        } finally {
            proxy.close()
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        cameraProvider?.unbindAll()
        cameraProvider = null
        landmarker?.close()
        landmarker = null
        executor.shutdown()
        smoothed = null
        lastFaceAtMs = 0L
        neutralRotation = null
        onDiagnostics(false, 0f)
        onTracking(null)
    }

    @Synchronized
    private fun publish(data: FaceTrackingData?) {
        val now = SystemClock.uptimeMillis()
        fpsFrames++
        if (fpsWindowStartMs == 0L) fpsWindowStartMs = now
        if (now - fpsWindowStartMs >= 1_000L) {
            fps = fpsFrames * 1_000f / (now - fpsWindowStartMs).coerceAtLeast(1L)
            fpsFrames = 0
            fpsWindowStartMs = now
        }
        onDiagnostics(data != null, fps)

        val target = if (data == null) {
            val previous = smoothed
            if (previous != null && now - lastFaceAtMs < LOST_FACE_HOLD_MS) {
                onTracking(previous)
                return
            }
            FaceTrackingData.NEUTRAL
        } else {
            lastFaceAtMs = now
            data
        }

        val previous = smoothed
        val amount = settings.trackingSmoothing
        val filtered = if (previous == null) target else FaceTrackingData(
            angleX = mix(previous.angleX, target.angleX, amount),
            angleY = mix(previous.angleY, target.angleY, amount),
            angleZ = mix(previous.angleZ, target.angleZ, amount),
            eyeLOpen = smoothEye(previous.eyeLOpen, target.eyeLOpen),
            eyeROpen = smoothEye(previous.eyeROpen, target.eyeROpen),
            mouthForm = mix(previous.mouthForm, target.mouthForm, amount),
            mouthOpen = mix(previous.mouthOpen, target.mouthOpen, amount),
            gazeX = mix(previous.gazeX, target.gazeX, amount),
            gazeY = mix(previous.gazeY, target.gazeY, amount),
        )
        smoothed = filtered
        onTracking(filtered)
    }

    private fun mapResult(result: FaceLandmarkerResult): FaceTrackingData? {
        val revision = settings.calibrationRevision
        if (revision != calibrationRevision) {
            neutralRotation = null
            smoothed = null
            calibrationRevision = revision
            Log.i(TAG, "Neutral pose calibration reset")
        }
        if (result.faceLandmarks().isEmpty()) return null

        val scores = result.faceBlendshapes().orElse(emptyList())
            .firstOrNull().orEmpty().associate { it.categoryName() to it.score() }
        fun score(name: String) = (scores[name] ?: 0f).coerceIn(0f, 1f)

        val matrix = result.facialTransformationMatrixes().orElse(emptyList()).firstOrNull()
        val angles = matrix?.let(::relativeHeadAngles) ?: Triple(0f, 0f, 0f)
        val sensitivity = settings.trackingSensitivity

        val blinkL = score("eyeBlinkLeft")
        val blinkR = score("eyeBlinkRight")
        val eyeL = (1f - (blinkL - 0.10f) / 0.62f).coerceIn(0f, 1f)
        val eyeR = (1f - (blinkR - 0.10f) / 0.62f).coerceIn(0f, 1f)
        val mouthOpen = ((score("jawOpen") - 0.035f) / 0.45f).coerceIn(0f, 1f)
        val smile = score("mouthSmileLeft") + score("mouthSmileRight")
        val frown = score("mouthFrownLeft") + score("mouthFrownRight")
        val mouthForm = (smile - frown).coerceIn(-1f, 1f)

        // Blendshape names are subject-relative; this remaps them to the Cubism screen axis.
        val gazeRight = (score("eyeLookInLeft") + score("eyeLookOutRight")) * 0.5f
        val gazeLeft = (score("eyeLookOutLeft") + score("eyeLookInRight")) * 0.5f
        val gazeX = ((gazeLeft - gazeRight) * 1.8f).coerceIn(-1f, 1f)
        val gazeY = ((score("eyeLookUpLeft") + score("eyeLookUpRight")) -
            (score("eyeLookDownLeft") + score("eyeLookDownRight"))) * 0.9f

        return FaceTrackingData(
            angleX = (angles.first * sensitivity).coerceIn(-30f, 30f),
            angleY = (angles.second * sensitivity).coerceIn(-25f, 25f),
            angleZ = (angles.third * sensitivity).coerceIn(-30f, 30f),
            eyeLOpen = eyeL,
            eyeROpen = eyeR,
            mouthForm = mouthForm,
            mouthOpen = mouthOpen,
            gazeX = gazeX,
            gazeY = gazeY.coerceIn(-1f, 1f),
        )
    }

    /** Convert MediaPipe's column-major 4x4 face transform to neutral-relative Euler angles. */
    @Synchronized
    private fun relativeHeadAngles(matrix: FloatArray): Triple<Float, Float, Float>? {
        if (matrix.size < 16 || (0..10).any { !matrix[it].isFinite() }) return null
        val sx = sqrt(matrix[0] * matrix[0] + matrix[1] * matrix[1] + matrix[2] * matrix[2])
        val sy = sqrt(matrix[4] * matrix[4] + matrix[5] * matrix[5] + matrix[6] * matrix[6])
        val sz = sqrt(matrix[8] * matrix[8] + matrix[9] * matrix[9] + matrix[10] * matrix[10])
        if (minOf(sx, sy, sz) < 1e-6f) return null

        val current = floatArrayOf(
            matrix[0] / sx, matrix[4] / sy, matrix[8] / sz,
            matrix[1] / sx, matrix[5] / sy, matrix[9] / sz,
            matrix[2] / sx, matrix[6] / sy, matrix[10] / sz,
        )
        val neutral = neutralRotation
        if (neutral == null) {
            neutralRotation = current
            return Triple(0f, 0f, 0f)
        }

        // Rrelative = Rcurrent * transpose(Rneutral).
        val relative = FloatArray(9)
        for (row in 0..2) for (column in 0..2) {
            var sum = 0f
            for (k in 0..2) sum += current[row * 3 + k] * neutral[column * 3 + k]
            relative[row * 3 + column] = sum
        }
        // Decompose the relative rotation as yaw (horizontal), pitch (vertical), roll (tilt).
        // The previous mapping rotated these axes cyclically, sending horizontal turns to ParamAngleZ.
        val yaw = atan2(relative[3], relative[0])
        val pitch = atan2(-relative[6], sqrt(relative[0] * relative[0] + relative[3] * relative[3]))
        val roll = atan2(relative[7], relative[8])
        val degrees = 180f / Math.PI.toFloat()
        return Triple(
            (yaw * degrees * 1.35f).coerceIn(-30f, 30f),
            (-pitch * degrees * 1.30f).coerceIn(-25f, 25f),
            (-roll * degrees * 1.15f).coerceIn(-30f, 30f),
        )
    }

    private fun smoothEye(previous: Float, target: Float): Float {
        val value = target.coerceIn(0f, 1f)
        return mix(previous, value, if (value < previous) 0.78f else settings.trackingSmoothing)
    }

    private fun mix(from: Float, to: Float, amount: Float) = from + (to - from) * amount

    private fun ImageProxy.toUprightBitmap(): Bitmap {
        val plane = planes.first()
        val buffer = plane.buffer
        val w = width
        val h = height
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val offset = y * plane.rowStride + x * plane.pixelStride
            val r = buffer.get(offset).toInt() and 0xFF
            val g = buffer.get(offset + 1).toInt() and 0xFF
            val b = buffer.get(offset + 2).toInt() and 0xFF
            val a = buffer.get(offset + 3).toInt() and 0xFF
            pixels[y * w + x] = Color.argb(a, r, g, b)
        }
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        source.setPixels(pixels, 0, w, 0, 0, w, h)
        val degrees = imageInfo.rotationDegrees
        if (degrees == 0) return source
        val transform = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, w, h, transform, true).also {
            if (it !== source) source.recycle()
        }
    }

    data class FaceTrackingData(
        val angleX: Float,
        val angleY: Float,
        val angleZ: Float,
        val eyeLOpen: Float,
        val eyeROpen: Float,
        val mouthForm: Float,
        val mouthOpen: Float,
        val gazeX: Float,
        val gazeY: Float,
    ) {
        companion object {
            val NEUTRAL = FaceTrackingData(0f, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f)
        }
    }

    companion object {
        private const val TAG = "VTuberFaceTracking"
        private const val LOST_FACE_HOLD_MS = 400L
    }
}

typealias FaceTrackingData = FaceTrackingController.FaceTrackingData
