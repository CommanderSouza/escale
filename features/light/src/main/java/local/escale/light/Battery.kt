package local.escale.light

const val BATTERY_W = 16f
const val BATTERY_H = 30f
const val BATTERY_CAP_W = 6f
const val BATTERY_CAP_H = 2f
const val BATTERY_BOTTOM = 56f
const val BATTERY_STROKE = 1.5f
const val BATTERY_INSET = 2.5f
const val BATTERY_CORNER = 2f
const val BATTERY_BOLT_W = 7f
const val BATTERY_BOLT_H = 12f

// 60% brightness against burn-in, pre-multiplied on black so overlaps don't add up
const val BATTERY_RED = 0xFF922820.toInt()
const val BATTERY_YELLOW = 0xFF997404.toInt()
const val BATTERY_GREEN = 0xFF2E6930.toInt()

const val BATTERY_GREY = 0xFF8A8A8A.toInt()

const val BATTERY_RISE_MS = 1500L
const val BATTERY_HOLD_MS = 3000L
const val BATTERY_TOP_MS = 1000L
const val BATTERY_LIMIT = 80
// EXTRA_CHARGING_STATUS while the 80% charge limit is on
const val BATTERY_LONG_LIFE = 4

/** [full]: 100%, or held at the charge limit. */
data class Charge(val percent: Int, val full: Boolean)

fun levelPercent(level: Int, scale: Int): Int? =
    if (level < 0 || scale <= 0) null else (level * 100 / scale).coerceIn(0, 100)

/** Null when unplugged or unreadable; [chargingStatus] is -1 when unknown. */
fun chargeState(plugged: Int, level: Int, scale: Int, chargingStatus: Int): Charge? {
    if (plugged == 0) return null
    val percent = levelPercent(level, scale) ?: return null
    val full = percent >= 100 || (chargingStatus == BATTERY_LONG_LIFE && percent >= BATTERY_LIMIT)
    return Charge(percent, full)
}

/** By the real level, not the animated fill. */
fun batteryColour(percent: Int): Int = when {
    percent < 20 -> BATTERY_RED
    percent < 50 -> BATTERY_YELLOW
    else -> BATTERY_GREEN
}

/** Fill height 0..1: rises to [percent], holds, tops up to 100%, repeats. */
fun batteryFillFraction(tMs: Long, percent: Int): Float {
    val t = tMs % (BATTERY_RISE_MS + BATTERY_HOLD_MS + BATTERY_TOP_MS)
    val level = percent / 100f
    return when {
        t < BATTERY_RISE_MS -> level * t / BATTERY_RISE_MS
        t < BATTERY_RISE_MS + BATTERY_HOLD_MS -> level
        else -> level + (1f - level) * (t - BATTERY_RISE_MS - BATTERY_HOLD_MS) / BATTERY_TOP_MS
    }
}

/** All in px; [inner] is the fill at 100%; [bolt] holds the charging bolt. */
data class BatteryIcon(val body: Box, val cap: Box, val inner: Box, val bolt: Box, val stroke: Float, val corner: Float)

fun BatteryIcon.fillAt(fraction: Float): Box? =
    if (fraction <= 0f) null else inner.copy(top = inner.bottom - (inner.bottom - inner.top) * fraction.coerceAtMost(1f))

fun batteryIcon(screenWidth: Int, screenHeight: Int, density: Float, offset: Offset): BatteryIcon {
    val left = screenWidth / 2f - BATTERY_W / 2 * density + offset.dx
    val bottom = screenHeight - BATTERY_BOTTOM * density + offset.dy
    val body = Box(left, bottom - BATTERY_H * density, left + BATTERY_W * density, bottom)
    val midX = (body.left + body.right) / 2
    val cap = Box(midX - BATTERY_CAP_W * density / 2, body.top - BATTERY_CAP_H * density, midX + BATTERY_CAP_W * density / 2, body.top)
    val inset = BATTERY_INSET * density
    val inner = Box(body.left + inset, body.top + inset, body.right - inset, body.bottom - inset)
    val midY = (body.top + body.bottom) / 2
    val bolt = Box(midX - BATTERY_BOLT_W * density / 2, midY - BATTERY_BOLT_H * density / 2, midX + BATTERY_BOLT_W * density / 2, midY + BATTERY_BOLT_H * density / 2)
    return BatteryIcon(body, cap, inner, bolt, BATTERY_STROKE * density, BATTERY_CORNER * density)
}
