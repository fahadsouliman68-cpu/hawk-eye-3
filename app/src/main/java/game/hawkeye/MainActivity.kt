package game.hawkeye

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import game.hawkeye.audio.AudioEngine
import game.hawkeye.data.SettingsRepository
import game.hawkeye.ui.HawkEyeApp
import game.hawkeye.ui.HawkEyeTheme
import game.hawkeye.vision.VisionTracker

/**
 * Single-activity host. Compose owns every screen; the gameplay screen hosts a
 * SurfaceView that drives Filament.
 */
class MainActivity : ComponentActivity() {

    private lateinit var audio: AudioEngine
    private lateinit var vision: VisionTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val repo = SettingsRepository(this)
        audio = AudioEngine(this)
        vision = VisionTracker(this)

        setContent {
            HawkEyeTheme {
                HawkEyeApp(repo = repo, audio = audio, vision = vision)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        audio.release()
        vision.stop()
    }
}
