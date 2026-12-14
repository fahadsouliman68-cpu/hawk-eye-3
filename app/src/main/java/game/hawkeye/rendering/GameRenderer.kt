package game.hawkeye.rendering

import android.content.Context
import android.view.Surface
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.UbershaderProvider
import game.hawkeye.data.GameSettings
import game.hawkeye.data.GraphicsPreset
import game.hawkeye.data.Stage
import game.hawkeye.gameplay.GameSession
import game.hawkeye.gameplay.Target
import game.hawkeye.gameplay.TargetKind
import java.nio.ByteBuffer

/**
 * Owns the Filament engine: scene, camera, sun light, analytic-sky IBL, fog,
 * post processing and the glTF asset pools.
 *
 * Rendering happens on the caller thread (the SurfaceView's Choreographer
 * callback in GameSurfaceView).
 */
class GameRenderer(
    private val context: Context,
    private val stage: Stage,
    private val settings: GameSettings
) {

    private data class QualityProfile(
        val shadows: Boolean,
        val shadowMapSize: Int,
        val cascades: Int,
        val bloom: Boolean,
        val ao: Boolean,
        val fog: Boolean,
        val dynamicResolution: Boolean,
        val minRenderScale: Float
    )

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var assetLoader: AssetLoader? = null
    private var skybox: Skybox? = null
    private var indirectLight: IndirectLight? = null
    private var colorGrading: ColorGrading? = null
    private var sunEntity = 0
    private var cameraEntity = 0

    private val targetAssets = mutableListOf<FilamentAsset>()
    private val civilianAssets = mutableListOf<FilamentAsset>()

    // gltfio keeps the compressed source bytes for the lifetime of an asset,
    // so the direct buffers must stay reachable.
    private val assetBuffers = mutableListOf<ByteBuffer>()

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var thermalLevel = 0

    var fps: Int = 0
        private set
    var renderWidth: Int = 0
        private set
    var renderHeight: Int = 0
        private set
    var initialized: Boolean = false
        private set

    private var frameCounter = 0
    private var fpsWindowStart = 0L
    private var fpsValue = 0f

    val isReady: Boolean get() = initialized

    /** Creates the engine and loads the scene. Returns true when rendering can start. */
    fun initialize(surface: Surface, width: Int, height: Int): Boolean {
        if (initialized) return true
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)

        return try {
            val eng = Engine.create()
            engine = eng
            renderer = eng.createRenderer()
            scene = eng.createScene()
            view = eng.createView()
            cameraEntity = EntityManager.get().create()
            camera = eng.createCamera(cameraEntity)
            swapChain = eng.createSwapChain(surface)

            view?.scene = scene
            view?.camera = camera

            setupLighting()
            setupView()
            loadCity()
            loadPools()
            updateViewport()
            initialized = true
            true
        } catch (t: Throwable) {
            destroy()
            initialized = false
            false
        }
    }

    private fun profile(): QualityProfile {
        val base = when (settings.preset) {
            GraphicsPreset.ULTRA -> QualityProfile(true, 2048, 4, true, true, true, true, 0.7f)
            GraphicsPreset.HIGH -> QualityProfile(true, 1024, 3, true, true, true, true, 0.65f)
            GraphicsPreset.BALANCED -> QualityProfile(true, 1024, 2, true, false, true, true, 0.6f)
            GraphicsPreset.LOW -> QualityProfile(false, 512, 1, false, false, false, false, 1f)
        }
        return if (thermalLevel >= 2) {
            base.copy(shadows = false, bloom = false, ao = false, minRenderScale = 0.55f)
        } else if (thermalLevel == 1) {
            base.copy(ao = false, shadowMapSize = minOf(base.shadowMapSize, 1024))
        } else base
    }

    private fun setupLighting() {
        val eng = engine ?: return
        val scn = scene ?: return

        val skyTint = if (stage.sunset) floatArrayOf(0.86f, 0.58f, 0.42f)
        else floatArrayOf(0.62f, 0.76f, 0.9f)

        skybox = Skybox.Builder()
            .color(skyTint[0], skyTint[1], skyTint[2], 1f)
            .intensity(if (stage.sunset) 32000f else 42000f)
            .build(eng)
        scn.skybox = skybox

        // Analytic sky irradiance (single spherical-harmonic band).
        // The project ships no HDR cubemap, so reflections come from the sky
        // colour only. This is documented in the README.
        val sh = floatArrayOf(skyTint[0] * 0.42f, skyTint[1] * 0.42f, skyTint[2] * 0.42f)
        indirectLight = IndirectLight.Builder()
            .irradiance(1, sh)
            .intensity(if (stage.sunset) 26000f else 32000f)
            .build(eng)
        scn.indirectLight = indirectLight

        val prof = profile()
        val shadowOptions = LightManager.ShadowOptions().apply {
            mapSize = prof.shadowMapSize
            shadowCascades = prof.cascades
            constantBias = 0.02f
            normalBias = 1.0f
            shadowFar = 120f
            screenSpaceContactShadows = false
        }
        val sunDirection = if (stage.sunset) floatArrayOf(0.62f, -0.22f, 0.75f)
        else floatArrayOf(0.3f, -0.86f, 0.42f)

        sunEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(
                if (stage.sunset) 1.0f else 1.0f,
                if (stage.sunset) 0.82f else 0.96f,
                if (stage.sunset) 0.62f else 0.9f
            )
            .intensity(if (stage.sunset) 62000f else 105000f)
            .direction(sunDirection[0], sunDirection[1], sunDirection[2])
            .castShadows(prof.shadows && settings.shadows)
            .shadowOptions(shadowOptions)
            .build(eng, sunEntity)
        scn.addEntity(sunEntity)
    }

    private fun setupView() {
        val v = view ?: return
        val eng = engine ?: return
        val prof = profile()

        v.antiAliasing = View.AntiAliasing.FXAA
        v.setShadowType(View.ShadowType.PCF)
        v.setPostProcessingEnabled(true)

        val bloom = v.bloomOptions
        bloom.enabled = settings.bloom && prof.bloom
        bloom.strength = 0.08f
        bloom.haloRadius = 0.35f
        bloom.haloThickness = 0.2f
        v.bloomOptions = bloom

        val ao = v.ambientOcclusionOptions
        ao.enabled = settings.ambientOcclusion && prof.ao
        ao.radius = 0.4f
        ao.power = 1.1f
        ao.quality = View.QualityLevel.LOW
        v.ambientOcclusionOptions = ao

        val fog = v.fogOptions
        fog.enabled = settings.fog && prof.fog
        fog.density = stage.fogDensity * 0.055f
        fog.height = 6f
        fog.heightFalloff = 2.0f
        fog.color = floatArrayOf(0.78f, 0.71f, 0.62f)
        fog.maximumOpacity = 0.62f
        fog.inScatteringStart = 14f
        fog.inScatteringSize = 46f
        fog.distance = 180f
        v.fogOptions = fog

        val vignette = v.vignetteOptions
        vignette.enabled = true
        vignette.midPoint = 0.38f
        vignette.roundness = 0.45f
        vignette.feather = 0.6f
        vignette.color = floatArrayOf(0f, 0f, 0f, 1f)
        v.vignetteOptions = vignette

        val dyn = v.dynamicResolutionOptions
        dyn.enabled = settings.dynamicResolution && prof.dynamicResolution
        dyn.minScale = prof.minRenderScale
        dyn.maxScale = 1f
        dyn.quality = View.QualityLevel.MEDIUM
        v.dynamicResolutionOptions = dyn

        colorGrading = ColorGrading.Builder()
            .toneMapping(ColorGrading.ToneMapping.ACES)
            .exposure(if (stage.sunset) 0.8f else 0.15f)
            .contrast(1.06f)
            .saturation(if (stage.sunset) 1.05f else 0.96f)
            .build(eng)
        v.colorGrading = colorGrading
    }

    private fun loadCity() {
        val eng = engine ?: return
        val scn = scene ?: return
        val loader = AssetLoader(eng, UbershaderProvider(eng), EntityManager.get())
        assetLoader = loader

        val city = readGlb("models/city.glb")?.let { loader.createAsset(it) } ?: return
        val renderables = city.renderableEntities
        val rm = eng.renderableManager
        for (entity in renderables) {
            val instance = rm.getInstance(entity)
            rm.setCastShadows(instance, true)
            rm.setReceiveShadows(instance, true)
            rm.setCulling(instance, true)
        }
        for (entity in city.entities) scn.addEntity(entity)
    }

    private fun loadPools() {
        val loader = assetLoader ?: return
        val scn = scene ?: return

        for (i in 0 until GameSession.SLOTS) {
            val target = readGlb("models/target.glb")?.let { loader.createAsset(it) }
            val civilian = readGlb("models/civilian.glb")?.let { loader.createAsset(it) }
            if (target != null) {
                targetAssets += target
                for (entity in target.entities) scn.addEntity(entity)
                enableShadows(entity = target)
                place(target, 0f, -400f, 0f)
            }
            if (civilian != null) {
                civilianAssets += civilian
                for (entity in civilian.entities) scn.addEntity(entity)
                enableShadows(entity = civilian)
                place(civilian, 0f, -400f, 0f)
            }
        }
    }

    private fun enableShadows(entity: FilamentAsset) {
        val eng = engine ?: return
        val rm = eng.renderableManager
        for (e in entity.renderableEntities) {
            val instance = rm.getInstance(e)
            rm.setCastShadows(instance, true)
            rm.setReceiveShadows(instance, true)
        }
    }

    private fun readGlb(path: String): ByteBuffer? = try {
        context.assets.open(path).use { stream ->
            val bytes = stream.readBytes()
            val buffer = ByteBuffer.allocateDirect(bytes.size)
            buffer.put(bytes)
            buffer.flip()
            assetBuffers += buffer
            buffer
        }
    } catch (t: Throwable) {
        null
    }

    /** Places the visible targets and hides every other pool entry. */
    fun updateTargets(targets: List<Target>) {
        if (!initialized) return
        val visible = targets.associateBy { it.slot }
        for (slot in 0 until GameSession.SLOTS) {
            val target = visible[slot]
            val training = targetAssets.getOrNull(slot)
            val civilian = civilianAssets.getOrNull(slot)

            if (target == null) {
                training?.let { place(it, 0f, -400f, 0f) }
                civilian?.let { place(it, 0f, -400f, 0f) }
                continue
            }
            if (target.kind == TargetKind.TRAINING) {
                training?.let { place(it, target.x, target.y, target.z) }
                civilian?.let { place(it, 0f, -400f, 0f) }
            } else {
                civilian?.let { place(it, target.x, target.y, target.z) }
                training?.let { place(it, 0f, -400f, 0f) }
            }
        }
    }

    private fun place(asset: FilamentAsset, x: Float, y: Float, z: Float) {
        val eng = engine ?: return
        val tm = eng.transformManager
        val root = asset.root
        if (!tm.hasComponent(root)) tm.create(root)
        val instance = tm.getInstance(root)
        tm.setTransform(instance, modelMatrix(x, y, z, 0f, 1f))
    }

    private fun modelMatrix(x: Float, y: Float, z: Float, rotationY: Float, scale: Float): FloatArray {
        val c = kotlin.math.cos(rotationY) * scale
        val s = kotlin.math.sin(rotationY) * scale
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, scale, 0f, 0f,
            s, 0f, c, 0f,
            x, y, z, 1f
        )
    }

    fun updateCamera(yaw: Float, pitch: Float, fovDegrees: Float) {
        val cam = camera ?: return
        val aspect = surfaceWidth.toDouble() / surfaceHeight.toDouble()
        cam.setProjection(fovDegrees.toDouble(), aspect, 0.05, 1500.0, Camera.Fov.VERTICAL)

        val cp = kotlin.math.cos(pitch)
        val dx = kotlin.math.sin(yaw) * cp
        val dy = kotlin.math.sin(pitch)
        val dz = -kotlin.math.cos(yaw) * cp
        val ex = GameSession.PLAYER_X.toDouble()
        val ey = GameSession.PLAYER_Y.toDouble()
        val ez = GameSession.PLAYER_Z.toDouble()
        cam.lookAt(ex, ey, ez, ex + dx, ey + dy, ez + dz, 0.0, 1.0, 0.0)
    }

    fun resize(width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        updateViewport()
    }

    private fun updateViewport() {
        view?.viewport = Viewport(0, 0, surfaceWidth, surfaceHeight)
    }

    fun renderFrame(frameTimeNanos: Long) {
        val r = renderer ?: return
        val v = view ?: return
        val chain = swapChain ?: return
        if (!r.beginFrame(chain, frameTimeNanos)) return
        r.render(v)
        r.endFrame()

        frameCounter++
        if (fpsWindowStart == 0L) fpsWindowStart = frameTimeNanos
        val elapsed = frameTimeNanos - fpsWindowStart
        if (elapsed >= 500_000_000L) {
            fpsValue = frameCounter * 1_000_000_000f / elapsed
            fps = fpsValue.toInt()
            frameCounter = 0
            fpsWindowStart = frameTimeNanos
        }
        val info = r.displayInfo
        if (info != null) {
            renderWidth = surfaceWidth
            renderHeight = surfaceHeight
        }
    }

    /** 0 = nominal, 1 = moderate, 2 = severe thermal pressure. */
    fun applyThermalLevel(level: Int) {
        if (level == thermalLevel) return
        thermalLevel = level
        if (initialized) setupView()
    }

    fun destroy() {
        val loader = assetLoader
        if (loader != null) {
            targetAssets.forEach { runCatching { loader.destroyAsset(it) } }
            civilianAssets.forEach { runCatching { loader.destroyAsset(it) } }
        }
        targetAssets.clear()
        civilianAssets.clear()
        assetBuffers.clear()

        runCatching { loader?.destroy() }
        assetLoader = null

        engine?.let { eng ->
            runCatching { colorGrading?.let { eng.destroyColorGrading(it) } }
            runCatching { indirectLight?.let { eng.destroyIndirectLight(it) } }
            runCatching { skybox?.let { eng.destroySkybox(it) } }
            runCatching { swapChain?.let { eng.destroySwapChain(it) } }
            runCatching { view?.let { eng.destroyView(it) } }
            runCatching { scene?.let { eng.destroyScene(it) } }
            runCatching { renderer?.let { eng.destroyRenderer(it) } }
            runCatching { if (cameraEntity != 0) eng.destroyCameraComponent(cameraEntity) }
            runCatching { if (sunEntity != 0) eng.destroyEntity(sunEntity) }
            runCatching { eng.destroy() }
        }

        engine = null
        renderer = null
        scene = null
        view = null
        camera = null
        swapChain = null
        skybox = null
        indirectLight = null
        colorGrading = null
        sunEntity = 0
        cameraEntity = 0
        initialized = false
    }
}
