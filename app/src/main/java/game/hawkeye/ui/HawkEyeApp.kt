package game.hawkeye.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import game.hawkeye.R
import game.hawkeye.audio.AudioEngine
import game.hawkeye.controls.AimController
import game.hawkeye.data.Campaign
import game.hawkeye.data.Difficulty
import game.hawkeye.data.GameSettings
import game.hawkeye.data.GraphicsPreset
import game.hawkeye.data.SettingsRepository
import game.hawkeye.data.Stage
import game.hawkeye.gameplay.FailReason
import game.hawkeye.vision.VisionTracker
import java.util.Locale

sealed interface Screen {
    data object Menu : Screen
    data object Campaign : Screen
    data class Briefing(val stage: Stage) : Screen
    data class Playing(val stage: Stage, val attempt: Int = 0) : Screen
    data class Results(val stage: Stage, val result: MissionResult) : Screen
    data object Settings : Screen
    data object Calibration : Screen
    data object Stats : Screen
}

data class MissionResult(
    val success: Boolean,
    val score: Int,
    val accuracy: Int,
    val targetsHit: Int,
    val civiliansHit: Int,
    val reason: FailReason
)

data class PerfSnapshot(val fps: Int = 0, val width: Int = 0, val height: Int = 0)

private fun isArabic(): Boolean = Locale.getDefault().language == "ar"

@Composable
fun HawkEyeApp(
    repo: SettingsRepository,
    audio: AudioEngine,
    vision: VisionTracker
) {
    var settings by remember { mutableStateOf(repo.load()) }
    var screen by remember { mutableStateOf<Screen>(Screen.Menu) }
    var perf by remember { mutableStateOf(PerfSnapshot()) }
    val arabic = isArabic()

    fun updateSettings(newSettings: GameSettings) {
        settings = newSettings
        repo.save(newSettings)
        audio.applySettings(newSettings)
    }

    LaunchedEffect(Unit) {
        audio.applySettings(settings)
    }

    CinematicBackground {
        when (val current = screen) {
            is Screen.Menu -> MainMenuScreen(
                settings = settings,
                arabic = arabic,
                onStart = {
                    val first = (settings.completedStages + 1).coerceIn(1, Campaign.stages.size)
                    screen = Screen.Briefing(Campaign.stage(first))
                },
                onCampaign = { screen = Screen.Campaign },
                onSettings = { screen = Screen.Settings },
                onCalibration = { screen = Screen.Calibration },
                onStats = { screen = Screen.Stats }
            )

            is Screen.Campaign -> CampaignScreen(
                settings = settings,
                arabic = arabic,
                repo = repo,
                onSelect = { screen = Screen.Briefing(it) },
                onBack = { screen = Screen.Menu }
            )

            is Screen.Briefing -> BriefingScreen(
                stage = current.stage,
                arabic = arabic,
                onStart = { screen = Screen.Playing(current.stage) },
                onBack = { screen = Screen.Campaign }
            )

            is Screen.Playing -> GameScreen(
                stage = current.stage,
                settings = settings,
                audio = audio,
                vision = vision,
                arabic = arabic,
                onPerf = { perf = it },
                onQuit = { screen = Screen.Campaign },
                onRestart = { screen = Screen.Playing(current.stage, current.attempt + 1) },
                onFinished = { result ->
                    repo.recordResult(current.stage.index, result.score, result.success)
                    settings = settings.copy(completedStages = repo.load().completedStages)
                    screen = Screen.Results(current.stage, result)
                }
            )

            is Screen.Results -> ResultsScreen(
                result = current.result,
                stage = current.stage,
                arabic = arabic,
                hasNext = current.stage.index < Campaign.stages.size,
                onNext = {
                    val next = Campaign.stage(current.stage.index + 1)
                    screen = Screen.Briefing(next)
                },
                onRetry = { screen = Screen.Playing(current.stage) },

                onMenu = { screen = Screen.Campaign }
            )

            is Screen.Settings -> SettingsScreen(
                settings = settings,
                onSettingsChange = ::updateSettings,
                arabic = arabic,
                onBack = { screen = Screen.Menu }
            )

            is Screen.Calibration -> CalibrationScreen(
                settings = settings,
                onSettingsChange = ::updateSettings,
                vision = vision,
                arabic = arabic,
                onBack = { screen = Screen.Menu }
            )

            is Screen.Stats -> StatsScreen(
                perf = perf,
                settings = settings,
                arabic = arabic,
                onBack = { screen = Screen.Menu }
            )
        }
    }
}

// ----------------------------------------------------------------- primitives

@Composable
private fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.common_back), color = HawkTurquoise)
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title,
                color = HawkText,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun AccentButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    if (primary) {
        Button(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = HawkTurquoise,
                contentColor = Color(0xFF04120F)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A3A44))
        ) {
            Text(text, color = HawkText, fontSize = 16.sp)
        }
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = HawkPanel)
    ) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = HawkText, fontSize = 15.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = HawkText, fontSize = 15.sp)
            Text("%.2f".format(value), color = HawkMuted, fontSize = 13.sp)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = valueRange
        )
    }
}

// ------------------------------------------------------------------ main menu

@Composable
private fun MainMenuScreen(
    settings: GameSettings,
    arabic: Boolean,
    onStart: () -> Unit,
    onCampaign: () -> Unit,
    onSettings: () -> Unit,
    onCalibration: () -> Unit,
    onStats: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 26.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(modifier = Modifier.size(110.dp)) {
            drawCircle(brush = Brush.radialGradient(listOf(HawkTurquoise, Color.Transparent)), radius = size.minDimension / 2)
            drawCircle(color = HawkGold, radius = size.minDimension / 7)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.app_name),
            color = HawkText,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            stringResource(R.string.app_subtitle),
            color = HawkGold,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.menu_stages_done, settings.completedStages, Campaign.stages.size),
            color = HawkMuted,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(28.dp))
        AccentButton(stringResource(R.string.menu_start), primary = true, onClick = onStart)
        Spacer(Modifier.height(10.dp))
        AccentButton(stringResource(R.string.menu_campaign), onClick = onCampaign)
        Spacer(Modifier.height(10.dp))
        AccentButton(stringResource(R.string.menu_calibration), onClick = onCalibration)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onSettings,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text(stringResource(R.string.menu_settings), color = HawkText) }
            OutlinedButton(
                onClick = onStats,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text(stringResource(R.string.menu_stats), color = HawkText) }
        }
    }
}

// ------------------------------------------------------------------- campaign

@Composable
private fun CampaignScreen(
    settings: GameSettings,
    arabic: Boolean,
    repo: SettingsRepository,
    onSelect: (Stage) -> Unit,
    onBack: () -> Unit
) {
    ScreenScaffold(stringResource(R.string.campaign_title), onBack) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Campaign.stages) { stage ->
                val unlocked = stage.index <= settings.completedStages + 1
                val completed = stage.index <= settings.completedStages
                StageRow(
                    stage = stage,
                    arabic = arabic,
                    unlocked = unlocked,
                    completed = completed,
                    best = repo.bestScore(stage.index),
                    onClick = { if (unlocked) onSelect(stage) }
                )
            }
        }
    }
}

@Composable
private fun StageRow(
    stage: Stage,
    arabic: Boolean,
    unlocked: Boolean,
    completed: Boolean,
    best: Int,
    onClick: () -> Unit
) {
    val border = if (unlocked) Color(0xFF273843) else Color(0xFF161F24)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable(enabled = unlocked, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (unlocked) HawkPanel else Color(0xFF090F13)
        )
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(if (unlocked) HawkTurquoise.copy(alpha = 0.16f) else Color(0xFF11181D), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stage.index.toString(),
                    color = if (unlocked) HawkTurquoise else HawkMuted,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stage.title(arabic), color = if (unlocked) HawkText else HawkMuted, fontSize = 16.sp)
                val detail = when {
                    !unlocked -> stringResource(R.string.stage_locked)
                    completed -> stringResource(R.string.stage_completed) + " • " + best
                    else -> stringResource(R.string.briefing_waves) + ": " + stage.waves
                }
                Text(detail, color = HawkMuted, fontSize = 12.sp)
            }
            Text(
                difficultyLabel(stage.difficulty),
                color = when (stage.difficulty) {
                    Difficulty.EASY -> HawkTurquoise
                    Difficulty.MEDIUM -> HawkGold
                    Difficulty.HARD -> Color(0xFFE08A45)
                    Difficulty.EXPERT -> HawkDanger
                },
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun difficultyLabel(difficulty: Difficulty): String = when (difficulty) {
    Difficulty.EASY -> stringResource(R.string.difficulty_easy)
    Difficulty.MEDIUM -> stringResource(R.string.difficulty_medium)
    Difficulty.HARD -> stringResource(R.string.difficulty_hard)
    Difficulty.EXPERT -> stringResource(R.string.difficulty_expert)
}

// -------------------------------------------------------------------- briefing

@Composable
private fun BriefingScreen(
    stage: Stage,
    arabic: Boolean,
    onStart: () -> Unit,
    onBack: () -> Unit
) {
    ScreenScaffold(stage.title(arabic), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.stage_number, stage.index), color = HawkGold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Text(stage.brief(arabic), color = HawkText, fontSize = 15.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(14.dp))
            SectionCard {
                InfoLine(stringResource(R.string.briefing_waves), stage.waves.toString())
                InfoLine(stringResource(R.string.briefing_targets), stage.targetsPerWave.toString())
                InfoLine(stringResource(R.string.briefing_civilians), stage.civiliansPerWave.toString())
                InfoLine(stringResource(R.string.briefing_time), "${stage.timeLimitSec}s")
                InfoLine(
                    stringResource(R.string.briefing_light),
                    if (stage.sunset) "Sunset" else "Daylight"
                )
                InfoLine("Difficulty", difficultyLabel(stage.difficulty))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.briefing_note),
                color = HawkMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(18.dp))
            AccentButton(stringResource(R.string.briefing_start), primary = true, onClick = onStart)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = HawkMuted, fontSize = 13.sp)
        Text(value, color = HawkText, fontSize = 13.sp)
    }
}

// -------------------------------------------------------------------- settings

@Composable
private fun SettingsScreen(
    settings: GameSettings,
    onSettingsChange: (GameSettings) -> Unit,
    arabic: Boolean,
    onBack: () -> Unit
) {
    var tab by remember { mutableStateOf(0) }
    ScreenScaffold(stringResource(R.string.settings_title), onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabChip(stringResource(R.string.settings_tab_graphics), tab == 0) { tab = 0 }
            TabChip(stringResource(R.string.settings_tab_controls), tab == 1) { tab = 1 }
            TabChip(stringResource(R.string.settings_tab_audio), tab == 2) { tab = 2 }
            TabChip(stringResource(R.string.settings_tab_camera), tab == 3) { tab = 3 }
        }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (tab) {
                0 -> GraphicsTab(settings, onSettingsChange)
                1 -> ControlsTab(settings, onSettingsChange)
                2 -> AudioTab(settings, onSettingsChange)
                else -> CameraTab(settings, onSettingsChange)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                if (selected) HawkTurquoise.copy(alpha = 0.2f) else HawkPanel,
                RoundedCornerShape(12.dp)
            )
            .border(
                1.dp,
                if (selected) HawkTurquoise else Color(0xFF243139),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, color = if (selected) HawkTurquoise else HawkMuted, fontSize = 12.sp)
    }
}

@Composable
private fun GraphicsTab(settings: GameSettings, onChange: (GameSettings) -> Unit) {
    SectionCard {
        Text(stringResource(R.string.settings_quality), color = HawkMuted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PresetChip(stringResource(R.string.graphics_ultra), settings.preset == GraphicsPreset.ULTRA, Modifier.weight(1f)) {
                onChange(settings.copy(preset = GraphicsPreset.ULTRA))
            }
            PresetChip(stringResource(R.string.graphics_high), settings.preset == GraphicsPreset.HIGH, Modifier.weight(1f)) {
                onChange(settings.copy(preset = GraphicsPreset.HIGH))
            }
            PresetChip(stringResource(R.string.graphics_balanced), settings.preset == GraphicsPreset.BALANCED, Modifier.weight(1f)) {
                onChange(settings.copy(preset = GraphicsPreset.BALANCED))
            }
            PresetChip(stringResource(R.string.graphics_low), settings.preset == GraphicsPreset.LOW, Modifier.weight(1f)) {
                onChange(settings.copy(preset = GraphicsPreset.LOW))
            }
        }
    }
    SectionCard {
        ToggleRow(stringResource(R.string.settings_shadows), settings.shadows) {
            onChange(settings.copy(shadows = it))
        }
        ToggleRow(stringResource(R.string.settings_bloom), settings.bloom) {
            onChange(settings.copy(bloom = it))
        }
        ToggleRow(stringResource(R.string.settings_ao), settings.ambientOcclusion) {
            onChange(settings.copy(ambientOcclusion = it))
        }
        ToggleRow(stringResource(R.string.settings_dynamic_res), settings.dynamicResolution) {
            onChange(settings.copy(dynamicResolution = it))
        }
        ToggleRow(stringResource(R.string.settings_fog), settings.fog) {
            onChange(settings.copy(fog = it))
        }
    }
    Text(
        stringResource(R.string.settings_performance_note),
        color = HawkMuted,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun PresetChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .background(
                if (selected) HawkGold.copy(alpha = 0.18f) else Color(0xFF111A20),
                RoundedCornerShape(10.dp)
            )
            .border(1.dp, if (selected) HawkGold else Color(0xFF223038), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) HawkGold else HawkMuted, fontSize = 11.sp)
    }
}

@Composable
private fun ControlsTab(settings: GameSettings, onChange: (GameSettings) -> Unit) {
    SectionCard {
        SliderRow(
            stringResource(R.string.settings_sensitivity),
            settings.sensitivity,
            0.3f..2.5f
        ) { onChange(settings.copy(sensitivity = it)) }
        ToggleRow(stringResource(R.string.settings_gyro), settings.gyroEnabled) {
            onChange(settings.copy(gyroEnabled = it))
        }
        SliderRow(
            stringResource(R.string.settings_gyro_sensitivity),
            settings.gyroSensitivity,
            0.2f..2.5f
        ) { onChange(settings.copy(gyroSensitivity = it)) }
        ToggleRow(stringResource(R.string.settings_assist), settings.assist) {
            onChange(settings.copy(assist = it))
        }
    }
}

@Composable
private fun AudioTab(settings: GameSettings, onChange: (GameSettings) -> Unit) {
    SectionCard {
        SliderRow(stringResource(R.string.settings_master_volume), settings.masterVolume, 0f..1f) {
            onChange(settings.copy(masterVolume = it))
        }
        SliderRow(stringResource(R.string.settings_sfx_volume), settings.sfxVolume, 0f..1f) {
            onChange(settings.copy(sfxVolume = it))
        }
        SliderRow(stringResource(R.string.settings_ambient_volume), settings.ambientVolume, 0f..1f) {
            onChange(settings.copy(ambientVolume = it))
        }
        ToggleRow(stringResource(R.string.settings_mute), settings.muted) {
            onChange(settings.copy(muted = it))
        }
    }
}

@Composable
private fun CameraTab(settings: GameSettings, onChange: (GameSettings) -> Unit) {
    val context = LocalContext.current
    val supported = remember { VisionTracker.isSupported(context) }
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val thermal = power?.currentThermalStatus ?: 0

    SectionCard {
        ToggleRow(
            stringResource(R.string.settings_camera_tracking),
            settings.cameraTracking && supported
        ) { enabled ->
            if (supported) onChange(settings.copy(cameraTracking = enabled))
        }
        if (!supported) {
            Text(
                stringResource(R.string.calibration_camera_unavailable),
                color = HawkDanger,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.settings_camera_note),
            color = HawkMuted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
    SectionCard {
        Text(
            stringResource(R.string.settings_thermal_state, thermalLabel(context, thermal)),
            color = HawkMuted,
            fontSize = 12.sp
        )
    }
}

private fun thermalLabel(context: Context, status: Int): String = when (status) {
    PowerManager.THERMAL_STATUS_NONE -> "nominal"
    PowerManager.THERMAL_STATUS_LIGHT -> "light"
    PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
    PowerManager.THERMAL_STATUS_SEVERE -> "severe"
    PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
    PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
    PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
    else -> "unknown"
}

// ----------------------------------------------------------------- calibration

@Composable
private fun CalibrationScreen(
    settings: GameSettings,
    onSettingsChange: (GameSettings) -> Unit,
    vision: VisionTracker,
    arabic: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val aim = remember { AimController(context) }
    var yawDeg by remember { mutableStateOf(0f) }
    var faceVisible by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> permissionGranted = granted }

    DisposableEffect(Unit) {
        aim.settings = settings
        aim.resumeSensors()
        onDispose { aim.pauseSensors() }
    }

    LaunchedEffect(settings.gyroEnabled) {
        aim.settings = settings
        while (true) {
            kotlinx.coroutines.delay(33)
            aim.update(0.033f, steady = false)
            yawDeg = Math.toDegrees(aim.yaw.toDouble()).toFloat()
        }
    }

    DisposableEffect(settings.cameraTracking, permissionGranted) {
        if (settings.cameraTracking && permissionGranted) {
            vision.start(lifecycleOwner, object : VisionTracker.Listener {
                override fun onHeadPose(yawDegrees: Float, pitchDegrees: Float, visible: Boolean) {
                    yawDeg = yawDegrees
                    faceVisible = visible
                }

                override fun onPinch(pinching: Boolean) = Unit

                override fun onError(message: String) {
                    cameraError = message
                }
            })
        }
        onDispose { vision.stop() }
    }

    ScreenScaffold(stringResource(R.string.calibration_title), onBack) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionCard {
                Text(
                    stringResource(R.string.calibration_hint),
                    color = HawkMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .background(Color(0xFF08131A), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF1E2E38), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val x = (yawDeg.coerceIn(-45f, 45f) / 45f) * 120f
                    Canvas(Modifier.fillMaxSize()) {
                        drawLine(
                            color = Color(0xFF24414F),
                            start = Offset(size.width / 2, 0f),
                            end = Offset(size.width / 2, size.height),
                            strokeWidth = 1f
                        )
                        drawCircle(
                            color = HawkTurquoise,
                            radius = 7f,
                            center = Offset(size.width / 2 + x, size.height / 2)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "yaw ${"%.1f".format(yawDeg)}°  •  ${if (faceVisible) "face" else "no face"}",
                    color = HawkMuted,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(10.dp))
                AccentButton(stringResource(R.string.calibration_center)) { aim.calibrate() }
            }

            SectionCard {
                ToggleRow(stringResource(R.string.calibration_gyro), settings.gyroEnabled) {
                    onSettingsChange(settings.copy(gyroEnabled = it))
                }
                if (!aim.gyroAvailable) {
                    Text("Gyroscope not reported by this device", color = HawkMuted, fontSize = 11.sp)
                }
                SliderRow(
                    stringResource(R.string.settings_sensitivity),
                    settings.sensitivity,
                    0.3f..2.5f
                ) { onSettingsChange(settings.copy(sensitivity = it)) }
            }

            SectionCard {
                Text(
                    stringResource(R.string.calibration_camera),
                    color = HawkText,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                if (permissionGranted) {
                    ToggleRow(
                        stringResource(R.string.calibration_camera_start),
                        settings.cameraTracking
                    ) { enabled ->
                        onSettingsChange(settings.copy(cameraTracking = enabled))
                    }
                    if (settings.cameraTracking) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .background(HawkDanger, CircleShape)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.calibration_camera_active),
                                color = HawkDanger,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).also { preview ->
                                    vision.attachPreview(preview)
                                    vision.bindCamera()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .background(Color.Black, RoundedCornerShape(12.dp))
                        )
                    } else {
                        Text(
                            stringResource(R.string.calibration_camera_off),
                            color = HawkMuted,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    Text(
                        stringResource(R.string.calibration_permission_needed),
                        color = HawkMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    AccentButton(stringResource(R.string.calibration_camera_start)) {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.settings_camera_note),
                    color = HawkMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
                cameraError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = HawkDanger, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ------------------------------------------------------------------- results

@Composable
private fun ResultsScreen(
    result: MissionResult,
    stage: Stage,
    arabic: Boolean,
    hasNext: Boolean,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onMenu: () -> Unit
) {
    ScreenScaffold(stage.title(arabic), null) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (result.success) stringResource(R.string.results_success)
                else stringResource(R.string.results_failed),
                color = if (result.success) HawkTurquoise else HawkDanger,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            if (!result.success) {
                Spacer(Modifier.height(4.dp))
                Text(
                    when (result.reason) {
                        FailReason.CIVILIAN_HIT -> stringResource(R.string.results_failed_civilian)
                        FailReason.TIME_OUT -> stringResource(R.string.results_failed_time)
                        FailReason.READINESS -> stringResource(R.string.results_failed_time)
                        FailReason.NONE -> ""
                    },
                    color = HawkMuted,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            SectionCard {
                InfoLine(stringResource(R.string.results_score), result.score.toString())
                InfoLine(stringResource(R.string.results_accuracy), "${result.accuracy}%")
                InfoLine(stringResource(R.string.results_targets), result.targetsHit.toString())
                InfoLine(stringResource(R.string.results_civilians), result.civiliansHit.toString())
            }
            Spacer(Modifier.height(16.dp))
            if (result.success && hasNext) {
                AccentButton(stringResource(R.string.results_next), primary = true, onClick = onNext)
                Spacer(Modifier.height(8.dp))
            }
            AccentButton(stringResource(R.string.results_retry), onClick = onRetry)
            Spacer(Modifier.height(8.dp))
            AccentButton(stringResource(R.string.results_menu), onClick = onMenu)
            Spacer(Modifier.height(16.dp))
        }
    }
}

// --------------------------------------------------------------------- stats

@Composable
private fun StatsScreen(
    perf: PerfSnapshot,
    settings: GameSettings,
    arabic: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val thermal = power?.currentThermalStatus ?: 0
    ScreenScaffold(stringResource(R.string.stats_title), onBack) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionCard {
                InfoLine(stringResource(R.string.stats_fps, perf.fps), "")
                InfoLine(
                    stringResource(R.string.stats_resolution, perf.width, perf.height),
                    ""
                )
                InfoLine(
                    stringResource(R.string.stats_quality, settings.preset.name.lowercase()),
                    ""
                )
                InfoLine(stringResource(R.string.stats_thermal, thermalLabel(context, thermal)), "")
                InfoLine(
                    stringResource(
                        R.string.stats_camera,
                        if (settings.cameraTracking) stringResource(R.string.stats_on)
                        else stringResource(R.string.stats_off)
                    ),
                    ""
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.settings_performance_note),
                color = HawkMuted,
                fontSize = 12.sp
            )
        }
    }
}
