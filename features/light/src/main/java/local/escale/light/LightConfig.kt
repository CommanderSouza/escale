package local.escale.light

import kotlinx.serialization.Serializable

enum class Style { RING, RIPPLE, RADAR, DOT, EDGES, CUTOUT }
enum class Animation { OFF, PULSE, MOTION }
/** Colours of the launcher's palette, by their name in Material 3's colour scheme. */
enum class LightColour(val role: String) { PRIMARY("primary"), SECONDARY("secondary"), TERTIARY("tertiary") }
enum class LightOff { ON_DISMISS, ON_UNLOCK }

/** ONLY and EXCEPT share the list of chosen apps. */
enum class FilterMode { ALL, ONLY, EXCEPT }

@Serializable
data class RingPlacement(val cx: Float, val cy: Float, val radius: Float)

@Serializable
data class DotPlacement(val x: Float, val y: Float, val size: Float)

/** The cutout outline scaled by [scale] around its bounds' centre, with that centre moved to ([cx], [cy]). */
@Serializable
data class CutoutPlacement(val cx: Float, val cy: Float, val scale: Float)

// The steps of the pulse sliders; 4 s is the original pulse
val PULSE_PERIODS = listOf(500L, 1000L, 2000L, 3000L, 4000L, 5000L, 6000L, 8000L)
val PULSE_PAUSES = listOf(0L, 3_000L, 5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 900_000L)

/** One blink lasts [periodMs]; with a pause, [blinks] of them make a burst and the light stays dark for [pauseMs]. */
@Serializable
data class Pulse(val periodMs: Long = 4000L, val blinks: Int = 3, val pauseMs: Long = 0L)

/** A null placement means "use the default derived from the camera cutout". */
@Serializable
data class LightConfig(
    val enabled: Boolean = false,
    val style: Style = Style.RING,
    val animation: Animation = Animation.MOTION,
    val pulse: Pulse = Pulse(),
    val colour: LightColour = LightColour.PRIMARY,
    val lightOff: LightOff = LightOff.ON_DISMISS,
    val ring: RingPlacement? = null,
    // Ripple and Radar keep their own circle, so placing one never moves the others
    val ripple: RingPlacement? = null,
    val radar: RingPlacement? = null,
    val dot: DotPlacement? = null,
    val cutout: CutoutPlacement? = null,
    val edgeThickness: Float = EDGE_DEFAULT,
    val ringLineScale: Float = 1f,
    val rippleLineScale: Float = 1f,
    val radarLineScale: Float = 1f,
    val cutoutLineScale: Float = 1f,
    val respectDnd: Boolean = true,
    val batteryIcon: Boolean = true,
    val keepSystemAod: Boolean = false,
    val filterMode: FilterMode = FilterMode.ALL,
    /** Package names. */
    val apps: Set<String> = emptySet(),
)

/** What decides whether a notification lights up; the rest is only about how it looks. */
internal fun LightConfig.sameChoice(other: LightConfig) =
    enabled == other.enabled && respectDnd == other.respectDnd && filterMode == other.filterMode && apps == other.apps
