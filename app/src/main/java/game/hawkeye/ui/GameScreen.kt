package game.hawkeye.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import game.hawkeye.R
import game.hawkeye.audio.AudioEngine
import game.hawkeye.controls.AimController
import game.hawkeye.data.GameSettings
import game.hawkeye.data.Stage
import game.hawkeye.game.GameSurfaceView
import game.hawkeye.gameplay.FailReason
import game.hawkeye.gameplay.GameSession
import game.hawkeye.gameplay.MissionState
import game.hawkeye.gameplay.Target
import game.hawkeye.gameplay.TargetKind
import game.hawkeye.rendering.GameRenderer
import game.hawkeye.vision.VisionTracker
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

@Composable
fun GameScreen(
    stage: Stage,
    settings: GameSettings,
    audio: AudioEngine,
    vision: VisionTracker,
    arabic: Boolean,
    onPerf: (PerfSnapshot) -> Unit,
    onQuit: () -> Unit,
    onRestart: () -> Unit,
    onFinished: (MissionResult) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val session = remember(stage) { GameSession(stage) }
    val aim = remember(stage) { AimController(context) }
    val renderer = remember(stage) { GameRenderer(context, stage, settings) }

    var paused by remember { mutableStateOf(false) }
    var scoped by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageStamp by remember { mutableStateOf(0L) }
    var viewRef by remember { mutableStateOf<GameSurfaceView?>(null) }
    var tick by remember { mutableStateOf(0) }
    var cameraActive by remember { mutableStateOf(false) }

    aim.settings = settings

    val fire: () -> Unit = {
        if (!paused && session.state == MissionState.RUNNING) {
            val dir = aim.direction()
            val result = session.fire(
                GameSession.PLAYER_X, GameSession.PLAYER_Y, GameSession.PLAYER_Z,
                dir[0], dir[1], dir[2]
            )
            aim.addRecoil()
            audio.playShot()
            vibrate(context, 28)
            message = when {
                !result.hit -> context.getString(R.string.hud_miss)
                result.kind == TargetKind.CIVILIAN -> context.getString(R.string.hud_civilian_hit)
                result.headshot -> context.getString(R.string.hud_headshot) + "  +" + result.points
                else -> context.getString(R.string.hud_target_hit) + "  +" + result.points
            }
            if (result.hit && result.kind == TargetKind.CIVILIAN) audio.playCivilian()
            else if (result.hit) audio.playHit()
            messageStamp = System.currentTimeMillis()
        }
    }

    DisposableEffect(Unit) {
        aim.resumeSensors()
        audio.startAmbient()
        onDispose {
            aim.pauseSensors()
            audio.stopAmbient()
            vision.stop()
            viewRef?.releaseRenderer()
        }
    }

    // Optional head tracking derived from the front camera.
    DisposableEffect(settings.cameraTracking) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (settings.cameraTracking && granted) {
            vision.start(lifecycleOwner, object : VisionTracker.Listener {
                override fun onHeadPose(yawDegrees: Float, pitchDegrees: Float, visible: Boolean) {
                    aim.externalYawDeg = yawDegrees
                    aim.externalPitchDeg = pitchDegrees
                    aim.externalTrackingActive = visible
                    cameraActive = true
                }

                override fun onPinch(pinching: Boolean) = Unit

                override fun onError(message: String) {
                    cameraActive = false
                    aim.externalTrackingActive = false
                }
            })
        } else {
            aim.externalTrackingActive = false
        }
        onDispose {
            aim.externalTrackingActive = false
            cameraActive = false
            vision.stop()
        }
    }

    // Pause the simulation when the activity goes to the background.
    DisposableEffect(lifecycleOwner, paused) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewRef?.pause()
                Lifecycle.Event.ON_RESUME -> if (!paused) viewRef?.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Thermal-aware quality reduction.
    LaunchedEffect(Unit) {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@LaunchedEffect
        while (true) {
            val status = power.currentThermalStatus
            val level = if (status >= PowerManager.THERMAL_STATUS_SEVERE) 2
            else if (status >= PowerManager.THERMAL_STATUS_MODERATE) 1 else 0
            renderer.applyThermalLevel(level)
            delay(5000)
        }
    }

    // HUD refresh + perf reporting.
    LaunchedEffect(Unit) {
        while (true) {
            delay(120)
            tick++
            onPerf(PerfSnapshot(renderer.fps, renderer.renderWidth, renderer.renderHeight))
            if (message != null && System.currentTimeMillis() - messageStamp > 1400) message = null
        }
    }

    LaunchedEffect(session.state) {
        if (session.state != MissionState.RUNNING && !finished) {
            finished = true
            viewRef?.pause()
            onFinished(
                MissionResult(
                    success = session.state == MissionState.SUCCESS,
                    score = session.score,
                    accuracy = session.accuracy,
                    targetsHit = session.targetsDown,
                    civiliansHit = session.civilianHits,
                    reason = session.failReason
                )
            )
        }
    }

    val frameListener: (Float) -> Unit = { dt ->
        if (!paused && session.state == MissionState.RUNNING) {
            session.setFocus(focus)
            session.update(dt)
            aim.update(dt, session.focusHeld)
            if (settings.assist) applyAssist(aim, session.visibleTargets())
            viewRef?.currentTargets = session.visibleTargets()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                GameSurfaceView(ctx).also { view ->
                    view.renderer = renderer
                    view.cameraProvider = { floatArrayOf(aim.yaw, aim.pitch, aim.fov) }
                    view.frameListener = frameListener
                    view.currentTargets = session.visibleTargets()
                    viewRef = view
                }
            },
            update = { view ->
                viewRef = view
                if (paused || finished) view.pause() else view.resume()
            },
            modifier = Modifier.fillMaxSize()
        )

        // Aiming surface (under the HUD controls).
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(paused, finished) {
                    detectDragGestures { change, drag ->
                        if (!paused && !finished) {
                            change.consume()
                            aim.onDrag(drag.x, drag.y)
                        }
                    }
                }
        )

        if (scoped) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            0f to Color.Transparent,
                            0.38f to Color.Transparent,
                            0.52f to Color.Black,
                            1f to Color.Black
                        )
                    )
            )
            Reticle(Modifier.fillMaxSize())
        } else {
            SimpleCrosshair(Modifier.align(Alignment.Center))
        }

        key(tick) {
            HudOverlay(
                session = session,
                stage = stage,
                message = message,
                cameraActive = cameraActive,
                scoped = scoped,
                focus = focus,
                paused = paused,
                onPause = {
                    paused = true
                    viewRef?.pause()
                },
                onFire = fire,
                onFocusChange = { focus = it },
                onScopeToggle = {
                    scoped = !scoped
                    aim.setScoped(scoped)
                }
            )
        }

        if (paused) {
            PauseOverlay(
                stage = stage,
                arabic = arabic,
                onResume = {
                    paused = false
                    viewRef?.resume()
                },
                onRestart = {
                    paused = false
                    finished = true
                    viewRef?.releaseRenderer()
                    onRestart()
                },
                onQuit = onQuit
            )
        }
    }
}

private fun applyAssist(aim: AimController, targets: List<Target>) {
    if (targets.isEmpty()) return
    val px = GameSession.PLAYER_X
    val py = GameSession.PLAYER_Y
    val pz = GameSession.PLAYER_Z

    var bestYaw = 0f
    var bestPitch = 0f
    var best = Float.MAX_VALUE

    for (t in targets) {
        val dx = t.x - px
        val dy = (t.y + 1.05f) - py
        val dz = t.z - pz
        val targetYaw = atan2(dx, -dz)
        val targetPitch = atan2(dy, sqrt(dx * dx + dz * dz))
        var dyaw = targetYaw - aim.yaw
        if (abs(dyaw) > Math.PI) dyaw -= if (dyaw > 0) (2 * Math.PI).toFloat() else -(2 * Math.PI).toFloat()
        val dpitch = targetPitch - aim.pitch
        val angle = sqrt(dyaw * dyaw + dpitch * dpitch)
        if (angle < best) {
            best = angle
            bestYaw = dyaw
            bestPitch = dpitch
        }
    }

    if (best < 0.05f) {
        aim.nudge(bestYaw * 0.16f, bestPitch * 0.16f)
    }
}

private fun vibrate(context: Context, millis: Long) {
    try {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        vibrator.vibrate(VibrationEffect.createOneShot(millis, 70))
    } catch (t: Throwable) {
        // Vibration is optional.
    }
}

@Composable
private fun SimpleCrosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(46.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(color = HawkTurquoise.copy(alpha = 0.85f), radius = 2.5f, center = c)
        drawLine(HawkTurquoise.copy(alpha = 0.5f), Offset(c.x - 18f, c.y), Offset(c.x - 6f, c.y), 1.5f)
        drawLine(HawkTurquoise.copy(alpha = 0.5f), Offset(c.x + 6f, c.y), Offset(c.x + 18f, c.y), 1.5f)
        drawLine(HawkTurquoise.copy(alpha = 0.5f), Offset(c.x, c.y - 18f), Offset(c.x, c.y - 6f), 1.5f)
        drawLine(HawkTurquoise.copy(alpha = 0.5f), Offset(c.x, c.y + 6f), Offset(c.x, c.y + 18f), 1.5f)
    }
}

@Composable
private fun Reticle(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        drawLine(HawkTurquoise, Offset(c.x - 40f, c.y), Offset(c.x - 8f, c.y), 2f)
        drawLine(HawkTurquoise, Offset(c.x + 8f, c.y), Offset(c.x + 40f, c.y), 2f)
        drawLine(HawkTurquoise, Offset(c.x, c.y - 40f), Offset(c.x, c.y - 8f), 2f)
        drawLine(HawkTurquoise, Offset(c.x, c.y + 8f), Offset(c.x, c.y + 40f), 2f)
        drawCircle(HawkTurquoise, radius = 3f, center = c)
        for (i in 1..4) {
            drawLine(
                Color(0x66E8B44A),
                Offset(c.x - 20f, c.y + 60f * i),
                Offset(c.x + 20f, c.y + 60f * i),
                1.3f
            )
        }
    }
}

@Composable
private fun HudOverlay(
    session: GameSession,
    stage: Stage,
    message: String?,
    cameraActive: Boolean,
    scoped: Boolean,
    focus: Boolean,
    paused: Boolean,
    onPause: () -> Unit,
    onFire: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onScopeToggle: () -> Unit
) {
    Box(Modifier.fillMaxSize().padding(14.dp)) {
        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.hud_wave, session.wave.coerceAtLeast(1), stage.waves),
                    color = HawkText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(R.string.hud_targets_left, session.visibleTargets().count { it.kind == TargetKind.TRAINING }),
                    color = HawkMuted,
                    fontSize = 11.sp
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    formatTime(session.timeLeft),
                    color = if (session.timeLeft < 20f) HawkDanger else HawkGold,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.hud_accuracy, session.accuracy),
                    color = HawkMuted,
                    fontSize = 10.sp
                )
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (cameraActive) {
                    Box(Modifier.size(8.dp).background(HawkDanger, CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text("CAM", color = HawkDanger, fontSize = 9.sp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    stringResource(R.string.hud_score, session.score),
                    color = HawkText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "II",
                    color = HawkText,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .background(Color(0x66000000), RoundedCornerShape(8.dp))
                        .clickable(onClick = onPause)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Readiness bar (left)
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .width(8.dp)
                .height(160.dp)
                .background(Color(0x33000000), RoundedCornerShape(6.dp))
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(session.readiness)
                    .background(
                        if (session.readiness < 0.35f) HawkDanger else HawkTurquoise,
                        RoundedCornerShape(6.dp)
                    )
            )
        }

        // Message
        message?.let {
            Text(
                it,
                color = if (it.contains("!") ) HawkDanger else HawkGold,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 76.dp)
            )
        }

        // Breath gauge
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .width(180.dp)
                .padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.hud_breath), color = HawkMuted, fontSize = 9.sp)
            Spacer(Modifier.height(3.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(Color(0x44000000), RoundedCornerShape(3.dp))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(session.breath)
                        .height(5.dp)
                        .background(HawkTurquoise, RoundedCornerShape(3.dp))
                )
            }
        }

        // Left controls
        Column(
            Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudButton(
                label = stringResource(R.string.hud_focus),
                active = focus,
                diameter = 72,
                onPress = { onFocusChange(true) },
                onRelease = { onFocusChange(false) }
            )
            HudButton(
                label = stringResource(R.string.hud_scope),
                active = scoped,
                diameter = 64,
                onPress = onScopeToggle,
                onRelease = {}
            )
        }

        // Fire
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(92.dp)
                .background(HawkDanger.copy(alpha = 0.82f), CircleShape)
                .border(2.dp, Color(0xFFFFD3CE), CircleShape)
                .clickable(enabled = !paused, onClick = onFire),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.hud_fire),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun HudButton(
    label: String,
    active: Boolean,
    diameter: Int,
    onPress: () -> Unit,
    onRelease: () -> Unit
) {
    Box(
        Modifier
            .size(diameter.dp)
            .background(
                if (active) HawkTurquoise.copy(alpha = 0.35f) else Color(0x55000000),
                CircleShape
            )
            .border(
                1.5.dp,
                if (active) HawkTurquoise else Color(0x55FFFFFF),
                CircleShape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    onPress()
                    waitForUpOrCancellation()
                    onRelease()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = HawkText, fontSize = 11.sp)
    }
}

@Composable
private fun PauseOverlay(
    stage: Stage,
    arabic: Boolean,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onQuit: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC05090C)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(300.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.pause_title),
                color = HawkText,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text(stage.title(arabic), color = HawkMuted, fontSize = 13.sp)
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onResume,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HawkTurquoise),
                shape = RoundedCornerShape(14.dp)
            ) { Text(stringResource(R.string.pause_resume), color = Color(0xFF03110F)) }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onRestart,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HawkPanelHigh),
                shape = RoundedCornerShape(14.dp)
            ) { Text(stringResource(R.string.pause_restart), color = HawkText) }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onQuit,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HawkPanelHigh),
                shape = RoundedCornerShape(14.dp)
            ) { Text(stringResource(R.string.pause_quit), color = HawkText) }
        }
    }
}

private fun formatTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
