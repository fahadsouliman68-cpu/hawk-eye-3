package game.hawkeye.game

import android.content.Context
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import game.hawkeye.rendering.GameRenderer

/**
 * SurfaceView that owns the render loop.
 *
 * The Filament engine is created when the surface exists and released when it
 * is destroyed, so rotation, backgrounding and display changes are safe.
 */
class GameSurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    /** Called once per frame with the delta time in seconds. */
    var frameListener: ((Float) -> Unit)? = null

    /** Returns yaw, pitch (radians) and field of view (degrees). */
    var cameraProvider: (() -> FloatArray)? = null

    var renderer: GameRenderer? = null
        set(value) {
            field = value
            if (holder.surface.isValid && value != null && !value.initialized) {
                startEngine()
            }
        }

    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }
    private var running = false
    private var lastFrameNanos = 0L
    private var pendingFrame = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            pendingFrame = false
            if (!running) return
            val r = renderer ?: return

            val dt = if (lastFrameNanos == 0L) 0.016f
            else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
            lastFrameNanos = frameTimeNanos

            frameListener?.invoke(dt)
            cameraProvider?.invoke()?.let { c ->
                r.updateCamera(c[0], c[1], c[2])
            }
            r.updateTargets(currentTargets)
            r.renderFrame(frameTimeNanos)

            scheduleNext()
        }
    }

    /** The gameplay screen pushes the visible target list here each session update. */
    var currentTargets: List<game.hawkeye.gameplay.Target> = emptyList()

    init {
        holder.addCallback(this)
        keepScreenOn = true
    }

    private fun startEngine() {
        val r = renderer ?: return
        if (r.initialized) return
        val surface = holder.surface
        if (surface == null || !surface.isValid) return
        val ok = r.initialize(surface, width.coerceAtLeast(1), height.coerceAtLeast(1))
        if (ok) {
            running = true
            lastFrameNanos = 0L
            scheduleNext()
        }
    }

    fun pause() {
        running = false
        if (pendingFrame) {
            choreographer.removeFrameCallback(frameCallback)
            pendingFrame = false
        }
    }

    fun resume() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        scheduleNext()
    }

    private fun scheduleNext() {
        if (running && !pendingFrame) {
            pendingFrame = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        startEngine()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderer?.resize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pause()
        renderer?.destroy()
    }

    fun releaseRenderer() {
        pause()
        renderer?.destroy()
        renderer = null
    }
}
