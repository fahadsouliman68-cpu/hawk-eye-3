package game.hawkeye.data

import android.content.Context

enum class GraphicsPreset { ULTRA, HIGH, BALANCED, LOW }

data class GameSettings(
    val preset: GraphicsPreset = GraphicsPreset.HIGH,
    val shadows: Boolean = true,
    val bloom: Boolean = true,
    val ambientOcclusion: Boolean = true,
    val dynamicResolution: Boolean = true,
    val fog: Boolean = true,
    val sensitivity: Float = 1.0f,
    val gyroEnabled: Boolean = false,
    val gyroSensitivity: Float = 1.0f,
    val assist: Boolean = true,
    val masterVolume: Float = 0.85f,
    val sfxVolume: Float = 0.9f,
    val ambientVolume: Float = 0.55f,
    val muted: Boolean = false,
    val cameraTracking: Boolean = false,
    val completedStages: Int = 0
)

/** Small persistence layer for settings and campaign progress. */
class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("hawk_eye", Context.MODE_PRIVATE)

    fun load(): GameSettings {
        val d = GameSettings()
        return GameSettings(
            preset = GraphicsPreset.valueOf(prefs.getString("preset", d.preset.name) ?: d.preset.name),
            shadows = prefs.getBoolean("shadows", d.shadows),
            bloom = prefs.getBoolean("bloom", d.bloom),
            ambientOcclusion = prefs.getBoolean("ao", d.ambientOcclusion),
            dynamicResolution = prefs.getBoolean("dyn_res", d.dynamicResolution),
            fog = prefs.getBoolean("fog", d.fog),
            sensitivity = prefs.getFloat("sensitivity", d.sensitivity),
            gyroEnabled = prefs.getBoolean("gyro", d.gyroEnabled),
            gyroSensitivity = prefs.getFloat("gyro_sens", d.gyroSensitivity),
            assist = prefs.getBoolean("assist", d.assist),
            masterVolume = prefs.getFloat("vol_master", d.masterVolume),
            sfxVolume = prefs.getFloat("vol_sfx", d.sfxVolume),
            ambientVolume = prefs.getFloat("vol_ambient", d.ambientVolume),
            muted = prefs.getBoolean("muted", d.muted),
            cameraTracking = prefs.getBoolean("camera_tracking", d.cameraTracking),
            completedStages = prefs.getInt("completed_stages", d.completedStages)
        )
    }

    fun save(settings: GameSettings) {
        prefs.edit()
            .putString("preset", settings.preset.name)
            .putBoolean("shadows", settings.shadows)
            .putBoolean("bloom", settings.bloom)
            .putBoolean("ao", settings.ambientOcclusion)
            .putBoolean("dyn_res", settings.dynamicResolution)
            .putBoolean("fog", settings.fog)
            .putFloat("sensitivity", settings.sensitivity)
            .putBoolean("gyro", settings.gyroEnabled)
            .putFloat("gyro_sens", settings.gyroSensitivity)
            .putBoolean("assist", settings.assist)
            .putFloat("vol_master", settings.masterVolume)
            .putFloat("vol_sfx", settings.sfxVolume)
            .putFloat("vol_ambient", settings.ambientVolume)
            .putBoolean("muted", settings.muted)
            .putBoolean("camera_tracking", settings.cameraTracking)
            .putInt("completed_stages", settings.completedStages)
            .apply()
    }

    fun bestScore(stageIndex: Int): Int = prefs.getInt("best_$stageIndex", 0)

    /** Records finished mission and unlocks the next stage. */
    fun recordResult(stageIndex: Int, score: Int, success: Boolean) {
        if (score > bestScore(stageIndex)) {
            prefs.edit().putInt("best_$stageIndex", score).apply()
        }
        if (success) {
            val current = load().completedStages
            if (stageIndex > current) {
                prefs.edit().putInt("completed_stages", stageIndex).apply()
            }
        }
    }

    fun resetProgress() {
        prefs.edit().putInt("completed_stages", 0).apply()
    }
}
