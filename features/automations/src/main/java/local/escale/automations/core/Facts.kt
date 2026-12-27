// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations.core

/**
 * What is known about the phone right now. Null is "not known (yet)", which is neither yes nor no: an automation then
 * stays as it is. Only what an automation needs is ever looked at.
 */
data class Facts(
    val battery: Int? = null,
    val power: Power? = null,
    val headphones: Boolean? = null,
    val screen: Screen? = null,
    val wifi: Wifi? = null,
    val online: Boolean? = null,
    /** Addresses of the devices that are connected. */
    val bluetooth: Set<String>? = null,
    /** The package of the app on the screen. */
    val app: String? = null,
    /** By [Place.key]: whether the phone is there. */
    val places: Map<String, Boolean> = emptyMap(),
    val modes: Map<String, Boolean> = emptyMap(),
    val calendar: List<Appointment>? = null,
    val variables: Map<String, String> = emptyMap(),
)

enum class Power { None, Cable, Usb, Wireless }

enum class Screen { Off, Locked, Unlocked }

/** [name] is null when Android does not tell it, and [connected] false without any. */
data class Wifi(val connected: Boolean, val name: String? = null)

/** An event of the calendar; times in milliseconds. */
data class Appointment(val title: String, val calendar: String, val start: Long, val end: Long, val allDay: Boolean = false, val busy: Boolean = true)

/** A circle on the map. */
data class Place(val latitude: Double, val longitude: Double, val radius: Double) {
    val key get() = "$latitude,$longitude,$radius"

    companion object {
        const val LATITUDE = "latitude"
        const val LONGITUDE = "longitude"
        const val RADIUS = "radius"

        fun of(values: Map<String, String>): Place? {
            val latitude = values[LATITUDE]?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
            val longitude = values[LONGITUDE]?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
            return Place(latitude, longitude, values[RADIUS]?.toDoubleOrNull()?.takeIf { it > 0 } ?: 200.0)
        }

        /** Reads "-22.25, -45.70" and what a map app shares, such as "geo:-22.25,-45.70?z=15". */
        fun parse(text: String): Pair<Double, Double>? {
            val (latitude, longitude) = Regex("""(-?\d{1,3}(?:\.\d+)?)\s*[,;]\s*(-?\d{1,3}(?:\.\d+)?)""").find(text)?.destructured ?: return null
            return (latitude.toDouble() to longitude.toDouble()).takeIf { (a, b) -> a in -90.0..90.0 && b in -180.0..180.0 }
        }

        /**
         * Whether a phone found [distance] metres away, give or take [accuracy], is there. [before] is the answer until
         * now: at the edge, or with a vague position, it stays.
         */
        fun isInside(distance: Double, accuracy: Double, radius: Double, before: Boolean?): Boolean? = when {
            distance + accuracy <= radius -> true
            distance - accuracy > radius * LEAVE -> false
            // As good as it gets indoors: the middle is well inside, and the doubt is not much larger than the place.
            accuracy <= radius && distance <= radius -> true
            else -> before
        }

        /** One leaves a bit later than one arrives, so that a position that jumps about does not ring twice. */
        private const val LEAVE = 1.15
    }
}
