package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.commondata.ARKitBlendShapes
import com.example.commondata.HeadPoseData
import com.facecapture.sdk.PipelineFaceTracker
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adapter from Voine/VirtualFaceCapture-MNN to this app's existing Cubism
 * parameter contract. The upstream tracker owns Camera2 + MNN inference;
 * this class only converts its ARKit blendshapes/head pose to FaceTrackingData.
 */
class FaceTrackingController(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER") lifecycleOwner: LifecycleOwner,
    private val onTracking: (FaceTrackingData?) -> Unit,
    private val onDiagnostics: (faceDetected: Boolean, fps: Float) -> Unit = { _, _ -> },
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val tracker = PipelineFaceTracker(context.applicationContext)
    private val settings = Settings(context)
    private val stopped = AtomicBoolean(false)
    private val started = AtomicBoolean(false)

    @Volatile private var smoothed: FaceTrackingData? = null
    @Volatile private var calibrationRevision = settings.calibrationRevision

    fun start() {
        if (stopped.get() || !started.compareAndSet(false, true)) return

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onDiagnostics(false, 0f)
            onTracking(null)
            return
        }

        onDiagnostics(false, 0f)
        executor.execute {
            try {
                if (stopped.get()) return@execute
                if (!tracker.hasPermission() || !tracker.initialize()) {
                    Log.e(TAG, "MNN face tracker could not initialize or camera permission is missing")
                    onDiagnostics(false, 0f)
                    onTracking(null)
                    return@execute
                }

                // The upstream direct-YUV path queues Image plane buffers after the
                // ImageReader callback returns. Use its RGB staging path here so each
                // frame is copied before Camera2 closes the source Image.
                tracker.useDirectYuvMode = false

                tracker.onFaceCaptureFrame = { blendShapes, headPose ->
                    if (!stopped.get()) {
                        val revision = settings.calibrationRevision
                        if (revision != calibrationRevision) {
                            calibrationRevision = revision
                            smoothed = null
                            tracker.resetAdaptiveBaseline()
                        }

                        val mapped = mapFrame(blendShapes, headPose)
                        val filtered = smooth(mapped)
                        onTracking(filtered)
                        onDiagnostics(true, tracker.getCurrentFps())
                    }
                }
                tracker.onFpsUpdate = { fps ->
                    if (!stopped.get()) onDiagnostics(true, fps)
                }

                if (!stopped.get()) {
                    tracker.start()
                    Log.i(TAG, "VirtualFaceCapture-MNN pipeline started")
                }
            } catch (error: Exception) {
                Log.e(TAG, "MNN face tracking startup failed", error)
                onDiagnostics(false, 0f)
                onTracking(null)
            }
        }
    }

    private fun mapFrame(shapes: ARKitBlendShapes, pose: HeadPoseData): FaceTrackingData {
        val sensitivity = settings.trackingSensitivity
        val gazeX = (
            (shapes.eyeLookOutLeft - shapes.eyeLookInLeft) +
                (shapes.eyeLookInRight - shapes.eyeLookOutRight)
            ) * 0.5f
        val gazeY = (
            (shapes.eyeLookUpLeft - shapes.eyeLookDownLeft) +
                (shapes.eyeLookUpRight - shapes.eyeLookDownRight)
            ) * 0.5f
        val mouthForm = (
            shapes.mouthSmileLeft + shapes.mouthSmileRight -
                shapes.mouthFrownLeft - shapes.mouthFrownRight
            ) * 0.5f

        return FaceTrackingData(
            // Preserve the axis/sign convention already used by the Cubism bridge.
            angleX = (pose.yaw * sensitivity).coerceIn(-30f, 30f),
            angleY = (-pose.pitch * sensitivity).coerceIn(-25f, 25f),
            angleZ = (-pose.roll * sensitivity).coerceIn(-30f, 30f),
            eyeLOpen = (1f - shapes.eyeBlinkLeft).coerceIn(0f, 1f),
            eyeROpen = (1f - shapes.eyeBlinkRight).coerceIn(0f, 1f),
            mouthForm = mouthForm.coerceIn(-1f, 1f),
            mouthOpen = shapes.jawOpen.coerceIn(0f, 1f),
            gazeX = gazeX.coerceIn(-1f, 1f),
            gazeY = gazeY.coerceIn(-1f, 1f),
        )
    }

    @Synchronized
    private fun smooth(target: FaceTrackingData): FaceTrackingData {
        val previous = smoothed
        if (previous == null) {
            smoothed = target
            return target
        }

        val amount = settings.trackingSmoothing
        val filtered = FaceTrackingData(
            angleX = mix(previous.angleX, target.angleX, amount),
            angleY = mix(previous.angleY, target.angleY, amount),
            angleZ = mix(previous.angleZ, target.angleZ, amount),
            eyeLOpen = smoothEye(previous.eyeLOpen, target.eyeLOpen, amount),
            eyeROpen = smoothEye(previous.eyeROpen, target.eyeROpen, amount),
            mouthForm = mix(previous.mouthForm, target.mouthForm, amount),
            mouthOpen = mix(previous.mouthOpen, target.mouthOpen, amount),
            gazeX = mix(previous.gazeX, target.gazeX, amount),
            gazeY = mix(previous.gazeY, target.gazeY, amount),
        )
        smoothed = filtered
        return filtered
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        onDiagnostics(false, 0f)
        onTracking(null)
        // Queue native teardown after any in-progress initialization.
        executor.execute {
            runCatching { tracker.release() }
                .onFailure { Log.w(TAG, "Error releasing MNN face tracker", it) }
        }
        executor.shutdown()
        smoothed = null
    }

    private fun smoothEye(previous: Float, target: Float, amount: Float): Float {
        val closeAmount = if (target < previous) 0.78f else amount
        return mix(previous, target.coerceIn(0f, 1f), closeAmount)
    }

    private fun mix(from: Float, to: Float, amount: Float): Float = from + (to - from) * amount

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
        private const val TAG = "VTuberMNNFaceTracking"
    }
}

typealias FaceTrackingData = FaceTrackingController.FaceTrackingData
