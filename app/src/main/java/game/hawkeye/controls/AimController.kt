package game.hawkeye.controls

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import game.hawkeye.data.GameSettings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Turns touch drags, gyroscope motion and (optionally) a head-pose signal
 * into camera yaw/pitch. Angles are radians. Yaw 0 faces -Z.
 */
class AimController(context: Context) : SensorEventListener {

    var settings: GameSettings = GameSettings()

    var yaw = 0f
        private set
    var pitch = 0f
        private set

    /** Field of view in degrees, interpolated by aim/scope state. */
    var fov = 55f
        private set

    var gyroAvailable = false
        private set

    /** Head pose from the optional camera module, in degrees. */
    @Volatile
    var externalYawDeg: Float = 0f
    @Volatile
    var externalPitchDeg: Float = 0f
    @Volatile
    var externalTrackingActive: Boolean = false

    private var targetFov = 55f
    private var swayTime = 0f
    private var recoil = 0f
    private var lastAzimuth = Float.NaN
    private var lastPitch = Float.NaN
    private var gyroYaw = 0f
    private var gyroPitch = 0f
    private var externalPrevYaw = 0f
    private var externalPrevPitch = 0f

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    init {
        gyroAvailable = rotationSensor != null
    }

    fun resumeSensors() {
        val sensor = rotationSensor
        if (sensor != null) {
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun pauseSensors() {
        sensorManager?.unregisterListener(this)
        lastAzimuth = Float.NaN
        lastPitch = Float.NaN
    }

    fun onDrag(dx: Float, dy: Float) {
        val scale = 0.0032f * settings.sensitivity
        yaw += dx * scale
        pitch = (pitch + dy * scale).coerceIn(-1.15f, 1.15f)
    }

    fun setAiming(aiming: Boolean) {
        targetFov = if (aiming) 34f else 55f
    }

    fun setScoped(scoped: Boolean) {
        targetFov = if (scoped) 16f else if (targetFov < 30f) 34f else 55f
    }

    fun addRecoil() {
        recoil += 0.012f
    }

    /** Small correction used by the optional aim-assist stabiliser. */
    fun nudge(deltaYaw: Float, deltaPitch: Float) {
        yaw += deltaYaw
        pitch = (pitch + deltaPitch).coerceIn(-1.15f, 1.15f)
    }

    /** Resets the neutral direction without moving the sensors. */
    fun calibrate() {
        yaw = 0f
        pitch = 0f
        gyroYaw = 0f
        gyroPitch = 0f
        externalPrevYaw = externalYawDeg
        externalPrevPitch = externalPitchDeg
    }

    fun update(dt: Float, steady: Boolean) {
        // Breathing sway; steadier while focus is held.
        swayTime += dt
        val swayAmp = if (steady) 0.0009f else 0.0032f
        val swayYaw = sin(swayTime * 0.9f) * swayAmp
        val swayPitch = cos(swayTime * 1.35f) * swayAmp
        yaw += swayYaw
        pitch = (pitch + swayPitch).coerceIn(-1.15f, 1.15f)

        if (recoil > 0.0001f) {
            pitch = (pitch + recoil).coerceIn(-1.15f, 1.15f)
            recoil *= (1f - dt * 9f).coerceIn(0f, 1f)
        }

        // Gyroscope aiming: apply the delta since the last sensor sample.
        if (settings.gyroEnabled) {
            yaw += gyroYaw * settings.gyroSensitivity
            pitch = (pitch + gyroPitch * settings.gyroSensitivity).coerceIn(-1.15f, 1.15f)
        }
        gyroYaw = 0f
        gyroPitch = 0f

        // Optional head tracking: apply the delta of the reported head pose.
        if (externalTrackingActive) {
            var dYaw = externalYawDeg - externalPrevYaw
            if (abs(dYaw) > 180f) dYaw -= if (dYaw > 0) 360f else -360f
            val dPitch = externalPitchDeg - externalPrevPitch
            yaw += Math.toRadians((dYaw * 0.35f).toDouble()).toFloat()
            pitch = (pitch + Math.toRadians((dPitch * 0.35f).toDouble()).toFloat())
                .coerceIn(-1.15f, 1.15f)
        }
        externalPrevYaw = externalYawDeg
        externalPrevPitch = externalPitchDeg

        fov += (targetFov - fov) * (dt * 9f).coerceIn(0f, 1f)
    }

    /** Unit vector of the aim direction. */
    fun direction(): FloatArray {
        val cp = cos(pitch)
        return floatArrayOf(sin(yaw) * cp, sin(pitch), -cos(yaw) * cp)
    }

    /** Subtle random drift used when the aim assist is disabled. */
    fun jitter(): FloatArray {
        val amount = if (settings.assist) 0.0004f else 0.0011f
        return floatArrayOf(
            (Random.nextFloat() - 0.5f) * amount,
            (Random.nextFloat() - 0.5f) * amount
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR &&
            event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR
        ) return

        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val azimuth = orientation[0]
        val pitchValue = orientation[1]

        if (!lastAzimuth.isNaN()) {
            var dAz = azimuth - lastAzimuth
            if (dAz > Math.PI) dAz -= (2 * Math.PI).toFloat()
            if (dAz < -Math.PI) dAz += (2 * Math.PI).toFloat()
            gyroYaw += dAz
            gyroPitch += pitchValue - lastPitch
        }
        lastAzimuth = azimuth
        lastPitch = pitchValue
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
