package local.escale.light.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import local.escale.light.Box
import local.escale.light.halfSize

class LightView(context: Context) : View(context) {
    private val renderer = LightRenderer()

    init {
        // The overlay removes it to show the system AOD underneath
        setBackgroundColor(Color.BLACK)
    }

    var state: LightState? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        state?.let { renderer.draw(canvas, it, SystemClock.uptimeMillis()) }
    }
}

/** Full screen size in physical pixels and the camera cutout, if any. */
@RequiresApi(31)
fun Context.screenGeometry(): Triple<Int, Int, Box?> {
    val metrics = getSystemService(WindowManager::class.java).maximumWindowMetrics
    val cutout = metrics.windowInsets.displayCutout?.boundingRects?.firstOrNull()
    return Triple(
        metrics.bounds.width(),
        metrics.bounds.height(),
        cutout?.let { Box(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) },
    )
}

@RequiresApi(31)
fun Context.cornerRadius(): Float {
    // Via DisplayManager: Context.getDisplay() throws for non-visual contexts such as services
    val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    return (display?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0).toFloat()
}

/** The camera cutout's real outline in screen pixels, or null without one. */
@RequiresApi(31)
fun Context.cutoutPath(): Path? =
    getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets.displayCutout?.cutoutPath
        ?.takeUnless { it.isEmpty }

fun Path.box(): Box = RectF().also { computeBounds(it, true) }.let { Box(it.left, it.top, it.right, it.bottom) }

/** Each closed contour (one per hole) as its own path. */
fun Path.contours(): List<Path> {
    val m = PathMeasure(this, true)
    val out = mutableListOf<Path>()
    do {
        val c = Path()
        if (m.getSegment(0f, m.length, c, true)) out += c.apply { close() }
    } while (m.nextContour())
    return out
}

/** Half size of the largest single hole: what outline size and thickness are based on. */
fun Path.contourHalfSize(): Float = contours().maxOf { it.box().halfSize }
