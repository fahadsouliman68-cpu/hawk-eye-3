package game.hawkeye.gameplay

import game.hawkeye.data.Difficulty
import game.hawkeye.data.Stage
import kotlin.math.sqrt
import kotlin.random.Random

enum class TargetKind { TRAINING, CIVILIAN }
enum class MissionState { RUNNING, SUCCESS, FAILED }
enum class FailReason { NONE, CIVILIAN_HIT, TIME_OUT, READINESS }

data class Target(
    val slot: Int,
    val kind: TargetKind,
    val x: Float,
    val y: Float,
    val z: Float,
    var alive: Boolean = true,
    var spawnDelay: Float = 0f,
    var ttl: Float = 0f
)

data class ShotResult(
    val hit: Boolean,
    val kind: TargetKind? = null,
    val headshot: Boolean = false,
    val points: Int = 0,
    val distance: Float = 0f
)

/**
 * Pure Kotlin mission logic: waves, targets, civilians, scoring and failure
 * rules. It has no Android or rendering dependency, so it can be unit tested
 * and driven by any renderer.
 */
class GameSession(val stage: Stage) {

    companion object {
        const val SLOTS = 10
        const val PLAYER_X = 0f
        const val PLAYER_Y = 1.75f
        const val PLAYER_Z = 62f
        private const val BODY_RADIUS = 0.55f
        private const val HEAD_RADIUS = 0.2f
    }

    var state: MissionState = MissionState.RUNNING
        private set
    var failReason: FailReason = FailReason.NONE
        private set

    var wave: Int = 0
        private set
    var score: Int = 0
        private set
    var shots: Int = 0
        private set
    var hits: Int = 0
        private set
    var civilianHits: Int = 0
        private set
    var targetsDown: Int = 0
        private set
    var elapsed: Float = 0f
        private set

    /** Remaining seconds of the mission. */
    val timeLeft: Float get() = (stage.timeLimitSec - elapsed).coerceAtLeast(0f)

    var breath: Float = 1f
        private set
    var readiness: Float = 1f
        private set
    var focusHeld: Boolean = false
        private set

    val targets: List<Target> get() = slots.filterNotNull()

    private val slots = arrayOfNulls<Target>(SLOTS)
    private var waveTimer = 0f
    private var betweenWaves = 1.5f
    private var waveSpawned = false
    private var returnFireTimer = 0f
    private var pendingSpawns = 0

    /** Fictional training positions aligned with the generated city block. */
    private val hotspots: List<FloatArray> = buildList {
        val heights = listOf(12f, 14f, 16f, 18f, 21f, 24f, 27f, 30f)
        var z = -66f
        var i = 0
        while (z < 44f) {
            val h = heights[i % heights.size]
            add(floatArrayOf(-38.5f, h + 0.95f, z))
            add(floatArrayOf(38.5f, h + 0.95f, z + 9f))
            z += 18f
            i++
        }
        for (zz in listOf(-22f, -8f, 6f, 20f, 34f)) {
            add(floatArrayOf(-12f, 0.95f, zz))
            add(floatArrayOf(12f, 0.95f, zz + 4f))
        }
    }

    val accuracy: Int
        get() = if (shots == 0) 0 else (hits * 100f / shots).toInt()

    fun setFocus(on: Boolean) {
        focusHeld = on && breath > 0.05f
    }

    fun update(dt: Float) {
        if (state != MissionState.RUNNING) return

        elapsed += dt

        if (focusHeld) {
            breath = (breath - dt * 0.28f).coerceAtLeast(0f)
            if (breath <= 0f) focusHeld = false
        } else {
            breath = (breath + dt * 0.18f).coerceAtMost(1f)
        }

        if (elapsed >= stage.timeLimitSec) {
            fail(FailReason.TIME_OUT)
            return
        }

        // Spawn the next wave.
        if (!waveSpawned) {
            betweenWaves -= dt
            if (betweenWaves <= 0f) startWave()
        } else {
            spawnPending(dt)
            tickTargets(dt)
            if (pendingSpawns == 0 && slots.all { it == null || !it.alive }) {
                waveSpawned = false
                betweenWaves = 1.4f
                if (wave >= stage.waves) {
                    finishSuccess()
                }
            }
        }

        // Pressure: training targets periodically reduce readiness on higher tiers.
        if (stage.difficulty != Difficulty.EASY) {
            returnFireTimer += dt
            val interval = if (stage.difficulty == Difficulty.EXPERT) 6.5f else 8f
            if (returnFireTimer >= interval) {
                returnFireTimer = 0f
                val active = slots.filterNotNull().filter { it.alive && it.kind == TargetKind.TRAINING && it.spawnDelay <= 0f }
                if (active.isNotEmpty()) {
                    readiness = (readiness - 0.05f).coerceAtLeast(0f)
                    if (readiness <= 0f) fail(FailReason.READINESS)
                }
            }
        }
    }

    private fun startWave() {
        wave++
        waveSpawned = true
        returnFireTimer = 0f

        val pool = hotspots.shuffled(Random(elapsed.toLong() + wave * 31L))
        val targetCount = stage.targetsPerWave
        val civilianCount = stage.civiliansPerWave
        val total = (targetCount + civilianCount).coerceAtMost(SLOTS)

        slots.fill(null)
        var slot = 0
        var delay = 0f
        repeat(total) { index ->
            val spot = pool[index % pool.size]
            val isTarget = index < targetCount
            slots[slot] = Target(
                slot = slot,
                kind = if (isTarget) TargetKind.TRAINING else TargetKind.CIVILIAN,
                x = spot[0],
                y = spot[1],
                z = spot[2],
                alive = true,
                spawnDelay = delay,
                ttl = stage.targetLifetimeSec
            )
            slot++
            delay += 0.35f
        }
        pendingSpawns = total
    }

    private fun spawnPending(dt: Float) {
        for (t in slots.filterNotNull()) {
            if (t.spawnDelay > 0f) {
                val before = t.spawnDelay
                t.spawnDelay -= dt
                if (before > 0f && t.spawnDelay <= 0f) pendingSpawns--
            }
        }
    }

    private fun tickTargets(dt: Float) {
        for (t in slots.filterNotNull()) {
            if (t.alive && t.spawnDelay <= 0f) {
                t.ttl -= dt
                if (t.ttl <= 0f) {
                    t.alive = false
                }
            }
        }
    }

    /** Resolves a shot along the aim ray. Returns what was hit, if anything. */
    fun fire(originX: Float, originY: Float, originZ: Float, dirX: Float, dirY: Float, dirZ: Float): ShotResult {
        if (state != MissionState.RUNNING) return ShotResult(false)
        shots++

        var best: Target? = null
        var bestT = Float.MAX_VALUE
        var headshot = false

        for (t in slots.filterNotNull()) {
            if (!t.alive || t.spawnDelay > 0f) continue
            val bodyY = t.y + 1.05f
            val headY = t.y + 1.47f
            val bodyHit = raySphere(originX, originY, originZ, dirX, dirY, dirZ, t.x, bodyY, t.z, BODY_RADIUS)
            val headHit = raySphere(originX, originY, originZ, dirX, dirY, dirZ, t.x, headY, t.z, HEAD_RADIUS)
            val tHit = minOf(bodyHit ?: Float.MAX_VALUE, headHit ?: Float.MAX_VALUE)
            if (tHit < bestT) {
                bestT = tHit
                best = t
                headshot = headHit != null && (bodyHit == null || headHit <= bodyHit)
            }
        }

        if (best == null) return ShotResult(false)

        val dist = sqrt(
            (best.x - originX) * (best.x - originX) +
                (best.z - originZ) * (best.z - originZ)
        )

        return if (best.kind == TargetKind.TRAINING) {
            hits++
            targetsDown++
            best.alive = false
            val base = 100 + (dist * 1.4f).toInt()
            val points = if (headshot) base * 3 / 2 else base
            score += points
            ShotResult(true, TargetKind.TRAINING, headshot, points, dist)
        } else {
            civilianHits++
            score -= 250
            best.alive = false
            fail(FailReason.CIVILIAN_HIT)
            ShotResult(true, TargetKind.CIVILIAN, false, -250, dist)
        }
    }

    private fun raySphere(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        cx: Float, cy: Float, cz: Float,
        radius: Float
    ): Float? {
        val lx = cx - ox
        val ly = cy - oy
        val lz = cz - oz
        val tca = lx * dx + ly * dy + lz * dz
        if (tca < 0f) return null
        val d2 = lx * lx + ly * ly + lz * lz - tca * tca
        val r2 = radius * radius
        if (d2 > r2) return null
        val thc = sqrt(r2 - d2)
        return tca - thc
    }

    private fun finishSuccess() {
        val timeBonus = (timeLeft * 4f).toInt()
        score += timeBonus + (accuracy * 2)
        state = MissionState.SUCCESS
    }

    private fun fail(reason: FailReason) {
        if (state != MissionState.RUNNING) return
        state = MissionState.FAILED
        failReason = reason
    }

    /** Targets that should be drawn this frame. */
    fun visibleTargets(): List<Target> = slots.filterNotNull().filter { it.alive && it.spawnDelay <= 0f }
}
