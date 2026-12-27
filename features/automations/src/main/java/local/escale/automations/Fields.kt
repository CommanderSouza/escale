// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import androidx.annotation.StringRes

/** Something to fill in on the page of a condition or a step. [key] names its value; [start] is there at first. */
sealed interface Field {
    val key: String
    val label: Int
    val start: String get() = ""

    /** Whether nothing works without it. */
    val needed: Boolean get() = false

    /** With [filled], `{{names}}` in it are replaced when the step runs. */
    class Text(
        override val key: String, @StringRes override val label: Int, @StringRes val hint: Int? = null, val lines: Int = 1,
        override val needed: Boolean = false, val filled: Boolean = true, val type: Type = Type.Text,
    ) : Field

    enum class Type { Text, Link, Name }

    /** Stored encrypted, and only good on this phone. */
    class Secret(override val key: String, @StringRes override val label: Int, @StringRes val hint: Int? = null) : Field

    class Number(
        override val key: String, @StringRes override val label: Int, val range: IntRange, override val start: String, val step: Int = 1,
        /** With %d for the number. */
        @StringRes val unit: Int,
    ) : Field

    class Choice(override val key: String, @StringRes override val label: Int, val options: List<Pair<String, Int>>, override val start: String = options.first().first) : Field

    class Switch(override val key: String, @StringRes override val label: Int, @StringRes val hint: Int? = null) : Field

    class Time(override val key: String, @StringRes override val label: Int, override val start: String) : Field

    /** Numbers of the weekdays, Monday is 1; none is all of them. */
    data object Days : Field {
        override val key = "days"
        override val label = R.string.auto_days
    }

    /** Fills [local.escale.automations.core.Place]'s three values. */
    class Circle(val withRadius: Boolean) : Field {
        override val key = local.escale.automations.core.Place.LATITUDE
        override val label = R.string.auto_place
        override val needed = true
    }

    /** Something that is chosen from what there is, one or [many]. */
    class Pick(override val key: String, @StringRes override val label: Int, val from: Source, val many: Boolean = false, override val needed: Boolean = false, @StringRes val none: Int? = null) : Field

    enum class Source { App, Wifi, Bluetooth, Calendar, Topic, Tunnel, Folder, Automation, Sound, Tag, Variable }
}

/** Something that Escale has to be allowed, or that has to be there. */
enum class Need(@StringRes val label: Int, @StringRes val why: Int) {
    Notify(R.string.auto_need_notify, R.string.auto_need_notify_why),
    Listen(R.string.auto_need_listen, R.string.auto_need_listen_why),
    Location(R.string.auto_need_location, R.string.auto_need_location_why),

    /** Also while Escale is not on the screen. */
    LocationAlways(R.string.auto_need_always, R.string.auto_need_always_why),
    LocationOn(R.string.auto_need_location_on, R.string.auto_need_location_on_why),
    Bluetooth(R.string.auto_need_bluetooth, R.string.auto_need_bluetooth_why),
    Calendar(R.string.auto_need_calendar, R.string.auto_need_calendar_why),

    /** To see which app is on the screen. */
    Usage(R.string.auto_need_usage, R.string.auto_need_usage_why),
    DoNotDisturb(R.string.auto_need_dnd, R.string.auto_need_dnd_why),

    /** Brightness and the like. */
    Settings(R.string.auto_need_settings, R.string.auto_need_settings_why),
    Files(R.string.auto_need_files, R.string.auto_need_files_why),
    LocalNetwork(R.string.auto_need_network, R.string.auto_need_network_why),
    Nfc(R.string.auto_need_nfc, R.string.auto_need_nfc_why),

    /** Android's yes to a VPN. */
    Vpn(R.string.auto_need_vpn, R.string.auto_need_vpn_why),
    /** Not for one automation, but for all that have to be watched for. */
    Battery(R.string.auto_need_battery, R.string.auto_need_battery_why),
    Shizuku(R.string.auto_need_shizuku, R.string.auto_need_shizuku_why),
}
