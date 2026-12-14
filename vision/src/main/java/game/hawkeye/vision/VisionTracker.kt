package game.hawkeye.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors

/**
 * Optional on-device face and hand tracking.
 *
 * Everything runs locally through MediaPipe Tasks: frames never leave the
 * device, and no network permission is used.
 *
 * The module reports a heuristic head pose (yaw/pitch) and a pinch gesture.
 * It is not an eye tracker and does not claim to be one.
 */
class VisionTracker(private val context: Context) {

    interface Listener {
        fun onHeadPose(yawDegrees: Float, pitchDegrees: Float, faceVisible: Boolean)
        fun onPinch(pinching: Boolean)
        fun onError(message: String)
    }

    private var faceLandmarker: FaceLandmarker? = null
    private var handLandmarker: HandLandmarker? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private val executor = Executors.newSingleThreadExecutor()
    private var listener: Listener? = null
    private var lastTimestampMs = 0L
    private var running = false
    private var previewView: PreviewView? = null
    private var lifecycleOwner: LifecycleOwner? = null

    val isRunning: Boolean get() = running

    fun attachPreview(view: PreviewView) {
        previewView = view
        if (running) bindCamera()
    }

    fun detachPreview(view: PreviewView) {
        if (previewView === view) previewView = null
    }

    fun start(owner: LifecycleOwner, listener: Listener) {
        if (running) return
        this.listener = listener
        this.lifecycleOwner = owner
        if (!initModels()) {
            listener.onError("MediaPipe models could not be loaded")
            return
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                cameraProvider = future.get()
                running = true
                bindCamera()
            } catch (t: Throwable) {
                listener.onError(t.message ?: "Camera provider failed")
                running = false
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Rebinds preview + analysis. Safe to call when the preview attaches later. */
    fun bindCamera() {
        val provider = cameraProvider ?: return
        val owner = lifecycleOwner ?: return
        try {
            provider.unbindAll()
            val useCases = mutableListOf<UseCase>()

            previewView?.let { pv ->
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(pv.surfaceProvider)
                useCases += preview
            }

            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analyzer.setAnalyzer(executor) { proxy -> analyze(proxy) }
            useCases += analyzer

            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, *useCases.toTypedArray())
            analysis = analyzer
        } catch (t: Throwable) {
            listener?.onError(t.message ?: "Camera binding failed")
        }
    }

    private fun initModels(): Boolean {
        return try {
            val faceOptions = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder()
                        .setModelAssetPath("face_landmarker.task")
                        .setDelegate(Delegate.CPU)
                        .build()
                )
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _: MPImage -> onFaceResult(result) }
                .setErrorListener { e -> listener?.onError(e.message ?: "face error") }
                .build()
            faceLandmarker = FaceLandmarker.createFromOptions(context, faceOptions)

            val handOptions = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder()
                        .setModelAssetPath("hand_landmarker.task")
                        .setDelegate(Delegate.CPU)
                        .build()
                )
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setResultListener { result, _: MPImage -> onHandResult(result) }
                .setErrorListener { e -> listener?.onError(e.message ?: "hand error") }
                .build()
            handLandmarker = HandLandmarker.createFromOptions(context, handOptions)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "model init failed", t)
            false
        }
    }

    private fun analyze(proxy: androidx.camera.core.ImageProxy) {
        try {
            if (!running) return
            val bitmap: Bitmap = proxy.toBitmap()
            val timestamp = System.currentTimeMillis()
            if (timestamp <= lastTimestampMs) return
            lastTimestampMs = timestamp
            val image = BitmapImageBuilder(bitmap).build()
            faceLandmarker?.detectAsync(image, timestamp)
            handLandmarker?.detectAsync(image, timestamp)
        } catch (t: Throwable) {
            listener?.onError(t.message ?: "frame analysis failed")
        } finally {
            proxy.close()
        }
    }

    private fun onFaceResult(result: FaceLandmarkerResult) {
        val faces = result.faceLandmarks()
        if (faces.isEmpty() || faces[0].size < 455) {
            listener?.onHeadPose(0f, 0f, false)
            return
        }
        val landmarks = faces[0]
        val leftCheek = landmarks[234]
        val rightCheek = landmarks[454]
        val nose = landmarks[1]
        val chin = landmarks[152]
        val forehead = landmarks[10]

        val cheekSpan = rightCheek.x() - leftCheek.x()
        val yaw = if (kotlin.math.abs(cheekSpan) > 0.0001f) {
            ((nose.x() - leftCheek.x()) / cheekSpan - 0.5f) * 120f
        } else 0f

        val faceHeight = chin.y() - forehead.y()
        val pitch = if (kotlin.math.abs(faceHeight) > 0.0001f) {
            ((nose.y() - forehead.y()) / faceHeight - 0.5f) * 90f
        } else 0f

        listener?.onHeadPose(yaw, pitch, true)
    }

    private fun onHandResult(result: HandLandmarkerResult) {
        val hands = result.landmarks()
        if (hands.isEmpty() || hands[0].size < 9) {
            listener?.onPinch(false)
            return
        }
        val hand = hands[0]
        val thumbTip = hand[4]
        val indexTip = hand[8]
        val dx = thumbTip.x() - indexTip.x()
        val dy = thumbTip.y() - indexTip.y()
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        listener?.onPinch(distance < 0.06f)
    }

    fun stop() {
        running = false
        runCatching { cameraProvider?.unbindAll() }
        analysis?.clearAnalyzer()
        analysis = null
        runCatching { faceLandmarker?.close() }
        runCatching { handLandmarker?.close() }
        faceLandmarker = null
        handLandmarker = null
    }

    companion object {
        private const val TAG = "VisionTracker"

        /** True when the face model asset is packaged with the app. */
        fun isSupported(context: Context): Boolean = try {
            context.assets.open("face_landmarker.task").close()
            true
        } catch (t: Throwable) {
            false
        }
    }
}
