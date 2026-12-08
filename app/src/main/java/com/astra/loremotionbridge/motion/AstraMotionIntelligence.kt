package com.astra.loremotionbridge.motion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * ASTRA Motion Intelligence — first independent motion-planning core.
 *
 * This module deliberately does not call Google Flow or any other image/video service.
 * It converts a natural-language scene brief into a reproducible shot plan and a sampled
 * camera/object motion timeline. A visual backend can consume the timeline later.
 */
enum class CameraMove { PUSH_IN, PULL_OUT, ORBIT_LEFT, ORBIT_RIGHT, PAN_LEFT, PAN_RIGHT, TILT_UP, TILT_DOWN, STATIC }
enum class SubjectAction { WALK, RUN, TURN, RISE, FALL, APPROACH, REACH, LOOK_AROUND, FLOAT, HOLD }
enum class MotionMood { CALM, DRAMATIC, ENERGETIC, MYSTERIOUS }

data class MotionShot(
    val index: Int,
    val durationSeconds: Float,
    val action: SubjectAction,
    val camera: CameraMove,
    val mood: MotionMood,
    val description: String
)

data class MotionPlan(
    val sourcePrompt: String,
    val subject: String,
    val environment: String,
    val shots: List<MotionShot>,
    val fps: Int = 24
) {
    val durationSeconds: Float get() = shots.sumOf { it.durationSeconds.toDouble() }.toFloat()
    val frameCount: Int get() = (durationSeconds * fps).toInt().coerceAtLeast(1)
}

data class MotionSample(
    val timeSeconds: Float,
    val shotIndex: Int,
    val progress: Float,
    val cameraX: Float,
    val cameraY: Float,
    val cameraZoom: Float,
    val cameraRotationDegrees: Float,
    val subjectX: Float,
    val subjectY: Float,
    val subjectScale: Float,
    val motionEnergy: Float
)

object AstraMotionPlanner {
    private val actionWords = mapOf(
        SubjectAction.RUN to listOf("run", "running", "беж", "мч", "несётся"),
        SubjectAction.WALK to listOf("walk", "walking", "идёт", "шага", "прогул"),
        SubjectAction.TURN to listOf("turn", "turning", "поворач", "разворач"),
        SubjectAction.RISE to listOf("rise", "rising", "взлет", "поднима", "восходит"),
        SubjectAction.FALL to listOf("fall", "falling", "падает", "паден"),
        SubjectAction.APPROACH to listOf("approach", "approaching", "приближа", "подход"),
        SubjectAction.REACH to listOf("reach", "reaching", "тянет руку", "дотяг"),
        SubjectAction.LOOK_AROUND to listOf("look around", "looking around", "осматрива", "смотрит по сторонам"),
        SubjectAction.FLOAT to listOf("float", "floating", "парит", "плывёт", "невесом"),
        SubjectAction.HOLD to listOf("still", "static", "стоит", "неподвиж", "замира")
    )

    fun plan(prompt: String, requestedDurationSeconds: Float = 4.0f, fps: Int = 24): MotionPlan {
        require(prompt.isNotBlank()) { "Prompt must not be blank" }
        val normalized = prompt.lowercase()
        val action = actionWords.entries.firstOrNull { (_, words) -> words.any(normalized::contains) }?.key
            ?: SubjectAction.WALK
        val mood = when {
            listOf("fast", "intense", "chase", "быстр", "энерг", "погон").any(normalized::contains) -> MotionMood.ENERGETIC
            listOf("horror", "dark", "scary", "ужас", "страш", "мрач").any(normalized::contains) -> MotionMood.MYSTERIOUS
            listOf("epic", "dramatic", "storm", "эпич", "драмат", "буря").any(normalized::contains) -> MotionMood.DRAMATIC
            else -> MotionMood.CALM
        }
        val camera = when {
            listOf("orbit", "circle", "облет", "обходит", "круг").any(normalized::contains) -> CameraMove.ORBIT_LEFT
            listOf("zoom out", "pull back", "отдал", "отъезж").any(normalized::contains) -> CameraMove.PULL_OUT
            listOf("pan left", "влево").any(normalized::contains) -> CameraMove.PAN_LEFT
            listOf("pan right", "вправо").any(normalized::contains) -> CameraMove.PAN_RIGHT
            listOf("tilt up", "вверх").any(normalized::contains) -> CameraMove.TILT_UP
            listOf("tilt down", "вниз").any(normalized::contains) -> CameraMove.TILT_DOWN
            else -> CameraMove.PUSH_IN
        }

        val duration = requestedDurationSeconds.coerceIn(1.5f, 12f)
        val weights = listOf(0.28f, 0.44f, 0.28f)
        val actions = when (action) {
            SubjectAction.RUN -> listOf(SubjectAction.WALK, SubjectAction.RUN, SubjectAction.RUN)
            SubjectAction.TURN -> listOf(SubjectAction.HOLD, SubjectAction.TURN, SubjectAction.HOLD)
            SubjectAction.RISE -> listOf(SubjectAction.HOLD, SubjectAction.RISE, SubjectAction.FLOAT)
            SubjectAction.FALL -> listOf(SubjectAction.HOLD, SubjectAction.FALL, SubjectAction.HOLD)
            SubjectAction.APPROACH -> listOf(SubjectAction.WALK, SubjectAction.APPROACH, SubjectAction.HOLD)
            SubjectAction.REACH -> listOf(SubjectAction.HOLD, SubjectAction.REACH, SubjectAction.HOLD)
            SubjectAction.LOOK_AROUND -> listOf(SubjectAction.HOLD, SubjectAction.LOOK_AROUND, SubjectAction.HOLD)
            SubjectAction.FLOAT -> listOf(SubjectAction.RISE, SubjectAction.FLOAT, SubjectAction.FLOAT)
            SubjectAction.HOLD -> listOf(SubjectAction.HOLD, SubjectAction.HOLD, SubjectAction.HOLD)
            else -> listOf(SubjectAction.WALK, action, SubjectAction.HOLD)
        }
        val descriptions = listOf(
            "Establish the scene; introduce the subject and begin the motion.",
            "Main action reaches its strongest readable moment; preserve subject identity and screen direction.",
            "Resolve the action naturally; settle into a clear final composition."
        )
        val shots = weights.indices.map { i ->
            MotionShot(i, duration * weights[i], actions[i], camera, mood, descriptions[i])
        }
        return MotionPlan(
            sourcePrompt = prompt.trim(),
            subject = extractSubject(normalized),
            environment = extractEnvironment(normalized),
            shots = shots,
            fps = fps.coerceIn(12, 60)
        )
    }

    private fun extractSubject(text: String): String = when {
        listOf("woman", "girl", "женщ", "девуш").any(text::contains) -> "female human subject"
        listOf("man", "boy", "мужчин", "парень").any(text::contains) -> "male human subject"
        listOf("cat", "кошка", "кот").any(text::contains) -> "cat"
        listOf("dog", "собак", "пёс").any(text::contains) -> "dog"
        listOf("car", "машин", "автомоб").any(text::contains) -> "vehicle"
        listOf("robot", "робот").any(text::contains) -> "robot"
        else -> "primary scene subject"
    }

    private fun extractEnvironment(text: String): String = when {
        listOf("forest", "лес").any(text::contains) -> "forest"
        listOf("city", "город", "улиц").any(text::contains) -> "urban environment"
        listOf("beach", "ocean", "море", "пляж").any(text::contains) -> "coastal environment"
        listOf("room", "комнат", "интерьер").any(text::contains) -> "interior"
        listOf("space", "космос").any(text::contains) -> "outer space"
        else -> "prompt-defined environment"
    }
}

object AstraMotionTimeline {
    fun sample(plan: MotionPlan, frameIndex: Int): MotionSample {
        val safeFrame = frameIndex.coerceIn(0, plan.frameCount - 1)
        val time = safeFrame.toFloat() / plan.fps
        var cursor = 0f
        var shot = plan.shots.lastIndex
        var local = 1f
        for (candidate in plan.shots.indices) {
            val end = cursor + plan.shots[candidate].durationSeconds
            if (time <= end || candidate == plan.shots.lastIndex) {
                shot = candidate
                local = ((time - cursor) / plan.shots[candidate].durationSeconds).coerceIn(0f, 1f)
                break
            }
            cursor = end
        }
        val eased = smoothstep(local)
        val phase = (shot + eased) / plan.shots.size
        val shotPlan = plan.shots[shot]
        val energy = when (shotPlan.action) {
            SubjectAction.RUN -> 1.0f
            SubjectAction.FALL, SubjectAction.RISE, SubjectAction.TURN -> 0.78f
            SubjectAction.WALK, SubjectAction.APPROACH -> 0.48f
            SubjectAction.REACH, SubjectAction.LOOK_AROUND -> 0.3f
            SubjectAction.FLOAT -> 0.22f
            SubjectAction.HOLD -> 0.08f
        }
        val wave = sin(phase * 2f * PI.toFloat())
        val cameraX = when (shotPlan.camera) {
            CameraMove.ORBIT_LEFT, CameraMove.PAN_LEFT -> -0.12f * eased
            CameraMove.PAN_RIGHT -> 0.12f * eased
            else -> 0f
        }
        val cameraY = when (shotPlan.camera) {
            CameraMove.TILT_UP -> -0.08f * eased
            CameraMove.TILT_DOWN -> 0.08f * eased
            else -> 0.015f * wave * energy
        }
        val zoom = when (shotPlan.camera) {
            CameraMove.PUSH_IN -> 1f + 0.16f * phase
            CameraMove.PULL_OUT -> 1.16f - 0.16f * phase
            else -> 1f + 0.035f * sin(phase * PI.toFloat())
        }
        val rotation = when (shotPlan.camera) {
            CameraMove.ORBIT_LEFT -> -5f * eased
            CameraMove.ORBIT_RIGHT -> 5f * eased
            else -> 0f
        }
        val subjectTravel = when (shotPlan.action) {
            SubjectAction.WALK, SubjectAction.RUN, SubjectAction.APPROACH -> 0.18f * eased
            SubjectAction.RISE, SubjectAction.FLOAT -> -0.12f * eased
            SubjectAction.FALL -> 0.12f * eased
            SubjectAction.TURN -> 0.025f * sin(eased * PI.toFloat())
            SubjectAction.REACH -> 0.04f * eased
            SubjectAction.LOOK_AROUND -> 0.015f * wave
            SubjectAction.HOLD -> 0f
        }
        return MotionSample(
            timeSeconds = time,
            shotIndex = shot,
            progress = local,
            cameraX = cameraX,
            cameraY = cameraY,
            cameraZoom = zoom,
            cameraRotationDegrees = rotation,
            subjectX = subjectTravel,
            subjectY = if (shotPlan.action == SubjectAction.WALK || shotPlan.action == SubjectAction.RUN) absWave(wave) * 0.012f else subjectTravel,
            subjectScale = 1f + if (shotPlan.action == SubjectAction.RUN) 0.025f * absWave(wave) else 0f,
            motionEnergy = energy
        )
    }

    private fun smoothstep(x: Float): Float = x * x * (3f - 2f * x)
    private fun absWave(x: Float): Float = if (x < 0f) -x else x
}
