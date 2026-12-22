package local.escale.light

import android.content.Context
import android.graphics.Path
import androidx.annotation.RequiresApi
import local.escale.light.render.LightState
import local.escale.light.render.box
import local.escale.light.render.contourHalfSize
import local.escale.light.render.cornerRadius
import local.escale.light.render.cutoutPath
import local.escale.light.render.pulseFor
import local.escale.light.render.screenGeometry

/** The screen the light is placed on: its size, corners and camera cutout. */
@RequiresApi(31)
class LightScreen(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val cornerRadius = context.cornerRadius()
    private val cutoutPath: Path? = context.cutoutPath()
    private val hole = cutoutPath?.box()
    private val holeHalf = cutoutPath?.contourHalfSize() ?: 0f
    private val width: Int
    private val height: Int
    private val cutout: Box?

    init {
        val (w, h, c) = context.screenGeometry()
        width = w
        height = h
        cutout = c
    }

    val hasCutout get() = cutoutPath != null

    /** [config] with every position filled in. */
    fun placed(config: LightConfig) = config.copy(
        ring = config.ring ?: defaultCircle(Style.RING, hole, width),
        ripple = config.ripple ?: defaultCircle(Style.RIPPLE, hole, width),
        radar = config.radar ?: defaultCircle(Style.RADAR, hole, width),
        dot = config.dot ?: defaultDot(cutout, width),
        cutout = config.cutout ?: hole?.let { defaultCutout(it, holeHalf) },
    )

    /** A null [colour] draws no light. */
    fun state(config: LightConfig, colour: Int?, offset: Offset = Offset(0, 0), charge: Charge? = null): LightState {
        val placed = placed(config)
        return LightState(
            cfg = placed,
            ring = placed.circle()!!,
            dot = placed.dot!!,
            colour = colour,
            offset = offset,
            cornerRadius = cornerRadius,
            cutout = placed.cutout,
            cutoutPath = cutoutPath,
            pulse = pulseFor(placed),
            battery = charge?.takeIf { placed.batteryIcon }?.let { batteryIcon(width, height, density, offset) },
            charge = charge,
        )
    }

    // What the editor does with the style in use. [config] has its positions filled in.

    fun moved(config: LightConfig, dx: Float, dy: Float) = when (config.style) {
        Style.RING, Style.RIPPLE, Style.RADAR -> config.withCircle(config.circle()?.moved(dx, dy, width, height))
        Style.DOT -> config.copy(dot = config.dot?.moved(dx, dy, width, height))
        Style.EDGES -> config
        Style.CUTOUT -> config.copy(cutout = config.cutout?.moved(dx, dy, width, height))
    }

    fun pinched(config: LightConfig, factor: Float) = when (config.style) {
        Style.RING, Style.RIPPLE, Style.RADAR -> config.withCircle(config.circle()?.pinched(factor))
        Style.DOT -> config.copy(dot = config.dot?.pinched(factor))
        Style.EDGES -> config.copy(edgeThickness = pinchedEdge(config.edgeThickness, factor))
        Style.CUTOUT -> config.copy(cutout = config.cutout?.pinched(factor, holeHalf))
    }

    fun resized(config: LightConfig, by: Float) = when (config.style) {
        Style.RING, Style.RIPPLE, Style.RADAR -> config.withCircle(config.circle()?.resized(by))
        Style.DOT -> config.copy(dot = config.dot?.resized(by))
        Style.EDGES -> config.copy(edgeThickness = resizedEdge(config.edgeThickness, by))
        Style.CUTOUT -> config.copy(cutout = config.cutout?.resized(by, holeHalf))
    }
}
