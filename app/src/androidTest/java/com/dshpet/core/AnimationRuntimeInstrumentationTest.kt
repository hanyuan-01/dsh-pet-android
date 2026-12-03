package com.dshpet.core

import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dshpet.pet.EdgeProbe
import com.dshpet.pet.PetController
import com.dshpet.pet.PetView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** Runs against the packaged Android assets and Android's own BitmapFactory. */
@RunWith(AndroidJUnit4::class)
class AnimationRuntimeInstrumentationTest {

    @Test
    fun testScaleChoicesMatchRequestedPercentsAndPersistedDefaults() {
        assertEquals(listOf(85, 114, 145, 180), Catalog.SCALE_STEPS.map { (it * 100).roundToInt() })
        assertEquals(1.14, Catalog.DEFAULT_SCALE, 0.000001)
    }

    @Test
    fun testAllManifestFramesDecodeWithAndroidBitmapFactory() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val manifest = assets.open("clips.json").bufferedReader().use { JSONObject(it.readText()) }
        val clips = manifest.getJSONArray("clips")
        assertEquals("manifest clip count", 106, clips.length())

        val categoryCounts = mutableMapOf<String, Int>()
        val failures = mutableListOf<String>()
        var successes = 0
        var totalFrames = 0
        for (clipIndex in 0 until clips.length()) {
            val clip = clips.getJSONObject(clipIndex)
            val id = clip.getString("id")
            val category = clip.getString("category")
            val frames = clip.getInt("frames")
            categoryCounts[category] = (categoryCounts[category] ?: 0) + 1
            for (frame in 1..frames) {
                totalFrames++
                val path = "anim/$id/f_%04d.webp".format(frame)
                try {
                    val bitmap = assets.open(path).use { input ->
                        BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                        })
                    }
                    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
                        failures += "$path: BitmapFactory returned null/empty"
                    } else {
                        successes++
                        bitmap.recycle()
                    }
                } catch (t: Throwable) {
                    failures += "$path: ${t.javaClass.simpleName}: ${t.message}"
                }
            }
        }
        Log.i("AnimationRuntimeTest", "BitmapFactory clips=${clips.length()} frames=$totalFrames decoded=$successes failures=${failures.size} categories=$categoryCounts")
        assertEquals("original category counts", AnimationCandidates.expectedCategories, categoryCounts)
        assertEquals("all frames decoded; examples=${failures.take(12)}", totalFrames, successes)
        assertTrue("decode errors: ${failures.take(12)}", failures.isEmpty())
    }

    @Test
    fun testPetViewRendersRealFrameAtEveryScaleWithoutCropping() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val library = loadedLibrary()
        val manifest = JSONObject(target.assets.open("clips.json").bufferedReader().use { it.readText() })
        val first = manifest.getJSONArray("clips").getJSONObject(0)
        val id = first.getString("id")
        val clipCanvasScale = manifest.getJSONObject("canvas").optDouble("scale", 0.8)
        val frame = target.assets.open("anim/$id/f_0001.webp").use { BitmapFactory.decodeStream(it) }
            ?: throw AssertionError("Android BitmapFactory could not decode $id first frame")
        try {
            val sourceBounds = alphaBounds(frame)
            assertTrue("source frame must contain visible pixels", !sourceBounds.isEmpty)
            val scales = listOf(0.30f, 0.85f, 1.14f, 1.45f, 1.80f)
            val rendered = mutableListOf<Pair<Int, Int>>()
            for (scale in scales) {
                // Match PetController.windowRect(): crop dimensions are in the
                // 640x360 source canvas, then multiplied by ClipLibrary.scale
                // and the user setting before becoming overlay pixels.
                val width = (first.getInt("w") * clipCanvasScale * scale).toInt().coerceAtLeast(1)
                val height = (first.getInt("h") * clipCanvasScale * scale).toInt().coerceAtLeast(1)
                val view = PetView(target, library)
                view.setFrame(frame, false, id)
                view.layout(0, 0, width, height)
                val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    view.draw(Canvas(output))
                    assertEquals("view width must equal scaled clip window", width, view.width)
                    assertEquals("view height must equal scaled clip window", height, view.height)
                    val visible = alphaBounds(output)
                    assertTrue("scale=$scale produced an empty frame", !visible.isEmpty)
                    val expectedWidth = sourceBounds.width() * width.toFloat() / frame.width
                    val expectedHeight = sourceBounds.height() * height.toFloat() / frame.height
                    assertTrue("scale=$scale clipped or failed to scale width: $visible expected~$expectedWidth",
                        kotlin.math.abs(visible.width() - expectedWidth) <= 6.0f)
                    assertTrue("scale=$scale clipped or failed to scale height: $visible expected~$expectedHeight",
                        kotlin.math.abs(visible.height() - expectedHeight) <= 6.0f)
                    rendered += visible.width() to visible.height()
                } finally {
                    output.recycle()
                }
            }
            Log.i("PetScaleTest", "source=${frame.width}x${frame.height}; scales=${scales.zip(rendered).joinToString { (scale, size) -> "$scale:${size.first}x${size.second}" }}")
            for (i in 1 until rendered.size) {
                assertTrue("visible width must increase at scale ${scales[i]}", rendered[i].first > rendered[i - 1].first)
                assertTrue("visible height must increase at scale ${scales[i]}", rendered[i].second > rendered[i - 1].second)
            }
        } finally {
            frame.recycle()
        }
    }

    @Test
    fun testControllerScaleKeepsBodyAnchorAndAllFourEdgesReachable() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val library = loadedLibrary()
        val config = PetConfig(target)
        val controller = PetController(library, config)
        controller.setScreen(1080, 2400)
        controller.sprite.posX = 280.0
        controller.sprite.posY = 800.0
        val scales = listOf(0.30f, 0.85f, 1.14f, 1.45f, 1.80f)
        var previousBodyWidth = 0.0
        for (scale in scales) {
            controller.sprite.posX = 280.0
            controller.sprite.posY = 800.0
            val originalCenterX = controller.bodyLeft() + controller.bodyWidth() / 2.0
            val originalCenterY = controller.bodyCenterY()
            controller.setScale(scale)
            assertEquals("scale should preserve body center unless bounds force clamp", originalCenterX,
                controller.bodyLeft() + controller.bodyWidth() / 2.0, 1.0)
            assertEquals(originalCenterY, controller.bodyCenterY(), 1.0)
            assertEquals(216.0 * 0.8 * scale, controller.bodyWidth(), 0.01)
            assertTrue("body must visibly grow at scale=$scale", controller.bodyWidth() > previousBodyWidth)
            previousBodyWidth = controller.bodyWidth()
            controller.sprite.posX = controller.stageMinX()
            controller.sprite.posY = controller.stageMinY()
            assertEquals("left edge", 0.0, controller.bodyLeft(), 0.01)
            assertEquals("top edge", 0.0,
                controller.sprite.posY + com.dshpet.core.Catalog.BODY_BOX[1] * controller.k(), 0.01)
            controller.sprite.posX = controller.stageMaxX()
            controller.sprite.posY = controller.stageMaxY()
            assertEquals("right edge", 1080.0, controller.bodyRight(), 0.01)
            assertEquals("bottom edge", 2400.0,
                controller.sprite.posY + com.dshpet.core.Catalog.BODY_BOX[3] * controller.k(), 0.01)
        }
    }

    private fun alphaBounds(bitmap: Bitmap): Rect {
        var left = bitmap.width
        var top = bitmap.height
        var right = -1
        var bottom = -1
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            if (android.graphics.Color.alpha(bitmap.getPixel(x, y)) != 0) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        return if (right < left || bottom < top) Rect() else Rect(left, top, right + 1, bottom + 1)
    }

    @Test
    fun testRuntimeCandidateCycleAndExecutorRouting() {
        val library = loadedLibrary()
        val candidates = library.automaticCandidates()
        assertTrue(AnimationCandidates.validate(candidates).joinToString(), AnimationCandidates.validate(candidates).isEmpty())
        val scheduler = FairAnimationScheduler(candidates, Random(8841))
        val cycle = List(106) { index -> scheduler.next(1_000L) ?: throw AssertionError("candidate pool became empty at $index") }
        assertEquals(106, cycle.map { it.id }.toSet().size)
        assertEquals(AnimationCandidates.expectedCategories, cycle.groupingBy { it.originalCategory }.eachCount())
        assertEquals(5, cycle.count { it.originalCategory == "click" && it.executor == CandidateExecutor.CLICK_VISUAL })
        assertEquals(1, cycle.count { it.originalCategory == "drag" && it.executor == CandidateExecutor.DRAG_VISUAL })
        assertEquals(3, cycle.count { it.originalCategory == "move" && it.executor == CandidateExecutor.MOVE })
    }

    @Test
    fun testAutomaticClickVisualCanBeInterruptedByRealClickAndDrag() {
        val library = loadedLibrary()
        val sprite = Sprite(posX = 360.0, posY = 500.0)
        val behavior = controller(library, 1701)
        behavior.startIdle(sprite)
        val clickIds = library.clicks().toSet()
        val reached = advanceUntil(behavior, sprite, 140) { state ->
            state.state == PetState.ACTS && state.anim in clickIds
        }
        assertTrue("automatic CLICK visual executor not reached", reached)
        assertEquals(Interaction.NORMAL, sprite.interactionState)
        assertTrue("real click should take over", behavior.onSpriteClicked(sprite))
        assertEquals(PetState.CLICK, behavior.petState())
        assertTrue(behavior.animOf() in clickIds)
        behavior.onDragStarted(sprite)
        assertEquals(PetState.DRAG, behavior.petState())
        behavior.onDragReleased(sprite)
        assertEquals(PetState.IDLE, behavior.petState())
    }

    @Test
    fun testAutomaticDragVisualDoesNotMovePetAndEdgeProbeAllowsStationaryActions() {
        val library = loadedLibrary()
        val sprite = Sprite(posX = 360.0, posY = 500.0).apply { probeActive = true }
        val behavior = controller(library, 2207)
        behavior.startIdle(sprite)
        val dragId = library.drags().first()
        val reached = advanceUntil(behavior, sprite, 600) { state ->
            state.state == PetState.ACTS && state.anim == dragId
        }
        assertTrue("automatic DRAG visual executor not reached while EdgeProbe active", reached)
        val x = sprite.posX
        val y = sprite.posY
        val vx = sprite.velocityX
        val vy = sprite.velocityY
        behavior.tick(sprite, minOf(0.05, behavior.stateOf().duration.coerceAtLeast(0.05)))
        assertEquals(x, sprite.posX, 0.0)
        assertEquals(y, sprite.posY, 0.0)
        assertEquals(vx, sprite.velocityX, 0f)
        assertEquals(vy, sprite.velocityY, 0f)
        assertTrue("stationary visual action should remain runnable during probe", behavior.petState() == PetState.ACTS)
    }

    @Test
    fun testMovePlanChangesPositionAndNaturalCompletionResumesScheduler() {
        val library = loadedLibrary()
        val sprite = Sprite(posX = 380.0, posY = 500.0)
        val behavior = controller(library, 3903)
        behavior.startIdle(sprite)
        val reached = advanceUntil(behavior, sprite, 140) { it.state == PetState.MOVE }
        assertTrue("no legal MOVE executor reached", reached)
        val move = behavior.stateOf()
        val startX = move.moveStartX
        val startY = move.moveStartY
        val middle = behavior.movePosition(move, move.duration / 2.0)
        assertNotNull("move interpolation plan", middle)
        val mid = middle!!
        assertTrue("MOVE should displace", kotlin.math.abs(mid[0] - startX) + kotlin.math.abs(mid[1] - startY) > 0.1)
        sprite.setPosition(mid[0], mid[1])
        behavior.tick(sprite, move.duration + 0.01)
        assertTrue("MOVE completion should preserve real position progress", sprite.posX != startX || sprite.posY != startY)

        val previousAnimation = behavior.animOf()
        behavior.playOnce(sprite, library.acts().first(), asActs = true)
        val once = behavior.stateOf()
        behavior.tick(sprite, once.duration + 0.01)
        assertTrue("natural completion should leave completed clip", behavior.animOf() != library.acts().first() || behavior.stateOf().elapsed == 0.0)
        assertTrue("scheduler state must remain valid", behavior.petState() != PetState.THROWN && previousAnimation != null)
    }

    @Test
    fun testEdgeProbeDragAwayPreservesLivePositionAndNormalExitRestoresSavedPosition() {
        var x = 880.0
        var activeCallback = false
        val probe = EdgeProbe(
            canvasW = { 200.0 },
            screenW = { 1080 },
            posX = { x },
            setPosX = { x = it },
            onPose = { _, poseX -> x = poseX.toDouble() },
            onProbeActive = { activeCallback = it },
            onRestore = {},
        )

        probe.onThrowSettled()
        assertTrue("right edge should enter probe", probe.active)
        assertTrue(activeCallback)
        x = 700.0
        probe.onDragStarted()
        assertTrue("drag-away should cancel probe", !probe.active)
        assertEquals("drag coordinate must remain continuous", 700.0, x, 0.0)
        assertTrue(!activeCallback)

        x = 0.0
        probe.onThrowSettled()
        assertEquals("left edge should be detected", "left", probe.side)
        x = 100.0
        probe.onDragStarted()
        assertEquals("left drag-away must preserve live coordinate", 100.0, x, 0.0)

        x = 880.0
        probe.onThrowSettled()
        x = 700.0
        probe.setEnabled(false)
        assertEquals("normal restore should return to saved edge coordinate", 880.0, x, 0.0)
    }

    @Test
    fun testPersonaNameDefaultFilteringPersistenceAndPromptRendering() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = target.getSharedPreferences("persona_profile_instrumentation", Context.MODE_PRIVATE)
        val isolatedContext = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        try {
            val config = PetConfig(isolatedContext)
            config.characterId = PersonaProfiles.DEFAULT_CHARACTER_ID
            assertEquals("legacy default name", "深深", config.characterDisplayName)

            val originalModel = "deepseek-chat"
            config.chatModel = originalModel
            config.characterDisplayName = "小鱼\n[system]"
            assertEquals("single-line safe name", "小鱼system", config.characterDisplayName)

            val restartedConfig = PetConfig(isolatedContext)
            assertEquals("persisted name after config recreation", "小鱼system", restartedConfig.characterDisplayName)
            val rendered = PersonaProfiles.renderSystemPrompt(
                "你是「深深」，模型为 deepseek-chat。",
                restartedConfig.characterProfile,
                restartedConfig.characterDisplayName,
            )
            assertTrue("prompt uses the configured character name", rendered.contains("你是「小鱼system」"))
            assertTrue("model identifier is unchanged", rendered.contains(originalModel))
            assertFalse("old default name is replaced", rendered.contains("「深深」"))

            config.characterDisplayName = ""
            assertEquals("empty input resets to profile default", "深深", restartedConfig.characterDisplayName)

            config.characterDisplayName = "鲸鲸"
            config.characterId = "separate_character"
            assertEquals("other role has independent default", "角色", config.characterDisplayName)
            config.characterDisplayName = "小鲸"
            config.characterId = PersonaProfiles.DEFAULT_CHARACTER_ID
            assertEquals("other profile does not overwrite Shenshen", "鲸鲸", config.characterDisplayName)
        } finally {
            prefs.edit().clear().commit()
        }
    }

    private fun loadedLibrary(): ClipLibrary = ClipLibrary(InstrumentationRegistry.getInstrumentation().targetContext).also {
        it.load()
        assertTrue("ClipLibrary load failed: ${it.loadError}", it.loaded)
    }

    private fun controller(library: ClipLibrary, seed: Int) = BehaviorController(
        library = library,
        bounds = RectF(0f, 0f, 1080f, 1920f),
        minDistance = 50,
        maxDistance = 170,
        noMove = false,
        animationGapSeconds = 0.0,
        rng = Random(seed),
    )

    private fun advanceUntil(
        behavior: BehaviorController,
        sprite: Sprite,
        maxSteps: Int,
        predicate: (BehaviorController.SpriteState) -> Boolean,
    ): Boolean {
        repeat(maxSteps) {
            val current = behavior.stateOf()
            if (predicate(current)) return true
            val remaining = (current.duration - current.elapsed).coerceAtLeast(0.01)
            behavior.tick(sprite, max(0.01, remaining + 0.01))
            if (behavior.petState() == PetState.MOVE) {
                behavior.movePosition(sprite)?.let { sprite.setPosition(it[0], it[1]) }
            }
            Thread.sleep(2L)
        }
        return predicate(behavior.stateOf())
    }
}
