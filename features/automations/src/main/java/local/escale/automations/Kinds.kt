// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import local.escale.automations.Field.Choice
import local.escale.automations.Field.Circle
import local.escale.automations.Field.Days
import local.escale.automations.Field.Number
import local.escale.automations.Field.Pick
import local.escale.automations.Field.Secret
import local.escale.automations.Field.Source
import local.escale.automations.Field.Switch
import local.escale.automations.Field.Text
import local.escale.automations.Field.Time
import local.escale.automations.Field.Type
import local.escale.automations.core.Automation
import local.escale.automations.core.Compare
import local.escale.automations.core.Condition
import local.escale.automations.core.Rules
import local.escale.automations.core.Step

private val ON_OFF = listOf("on" to R.string.auto_on, "off" to R.string.auto_off)
private val ON_OFF_TOGGLE = ON_OFF + ("toggle" to R.string.auto_toggle)
private val onOff = Choice("state", R.string.auto_state, ON_OFF)
private val switch = Choice("state", R.string.auto_state, ON_OFF_TOGGLE)
private fun app(@StringRes label: Int = R.string.auto_app) = Pick("app", label, Source.App, needed = true)

val COMPARE_LABELS = mapOf(
    Compare.Is to R.string.auto_is, Compare.IsNot to R.string.auto_is_not, Compare.Contains to R.string.auto_contains, Compare.Less to R.string.auto_less,
    Compare.More to R.string.auto_more, Compare.Empty to R.string.auto_empty, Compare.NotEmpty to R.string.auto_not_empty,
)

/** How conditions and steps are put together where one is chosen. */
enum class Group(@StringRes val label: Int) {
    Moments(R.string.auto_group_moments),
    Time(R.string.auto_group_time),
    Phone(R.string.auto_group_phone),
    Around(R.string.auto_group_around),
    Tell(R.string.auto_group_tell),
    Sound(R.string.auto_group_sound),
    Screen(R.string.auto_group_screen),
    Radio(R.string.auto_group_radio),
    Apps(R.string.auto_group_apps),
    Escale(R.string.auto_group_escale),
    Data(R.string.auto_group_data),
    Flow(R.string.auto_group_flow),
}

enum class ConditionKind(
    val id: String, val group: Group, @StringRes val label: Int, @DrawableRes val icon: Int, val fields: List<Field> = emptyList(),
    /** What is always needed; [needs] knows better for a given condition. */
    val needs: Set<Need> = emptySet(),
    @StringRes val help: Int? = null,
) {
    At(Condition.AT, Group.Moments, R.string.auto_at, R.drawable.alarm_24px, listOf(Time("time", R.string.auto_time, "07:00"), Days)),
    Sun(
        Condition.SUN, Group.Moments, R.string.auto_sun, R.drawable.light_mode_24px,
        listOf(
            Choice("which", R.string.auto_sun_which, listOf("set" to R.string.auto_sunset, "rise" to R.string.auto_sunrise)),
            Number("offset", R.string.auto_offset, -180..180, "0", 5, R.string.auto_offset_minutes), Days, Circle(withRadius = false),
        ),
    ),
    Every(Condition.EVERY, Group.Moments, R.string.auto_every, R.drawable.autorenew_24px, listOf(Number("minutes", R.string.auto_every_how, Rules.LEAST.toInt()..720, "60", 5, R.string.auto_minutes))),
    Notification(
        Condition.NOTIFICATION, Group.Moments, R.string.auto_notification, R.drawable.notifications_24px,
        listOf(Pick("apps", R.string.auto_from_apps, Source.App, many = true, none = R.string.auto_any_app), Text("text", R.string.auto_with_text, R.string.auto_with_text_hint, 3, filled = false)),
        setOf(Need.Listen), R.string.auto_notification_help,
    ),
    Ntfy(
        Condition.NTFY, Group.Moments, R.string.auto_ntfy, R.drawable.tag_24px,
        listOf(Pick("topic", R.string.ntfy_topic, Source.Topic, none = R.string.auto_any_topic), Text("text", R.string.auto_with_text, R.string.auto_with_text_hint, 3, filled = false)),
        help = R.string.auto_ntfy_help,
    ),
    Tag(Condition.TAG, Group.Moments, R.string.auto_tag, R.drawable.adjust_24px, listOf(Pick("tag", R.string.auto_tag_which, Source.Tag, needed = true)), setOf(Need.Nfc), R.string.auto_tag_help),
    Boot(Condition.BOOT, Group.Moments, R.string.auto_boot, R.drawable.power_settings_new_24px),

    Between(Condition.TIME, Group.Time, R.string.auto_between, R.drawable.schedule_24px, listOf(Time("from", R.string.auto_from, "22:00"), Time("to", R.string.auto_to, "07:00"), Days), help = R.string.auto_between_help),
    Dark(Condition.DARK, Group.Time, R.string.auto_dark, R.drawable.dark_mode_24px, listOf(Circle(withRadius = false))),
    Calendar(
        Condition.CALENDAR, Group.Time, R.string.auto_calendar, R.drawable.event_24px,
        listOf(
            Pick("calendars", R.string.auto_calendars, Source.Calendar, many = true, none = R.string.auto_any_calendar),
            Text("text", R.string.auto_with_title, R.string.auto_with_text_hint, 3, filled = false),
            Number("before", R.string.auto_before, 0..120, "0", 5, R.string.auto_minutes),
            Switch("allDay", R.string.auto_all_day), Switch("free", R.string.auto_free, R.string.auto_free_hint),
        ),
        setOf(Need.Calendar),
    ),

    Power(
        Condition.POWER, Group.Phone, R.string.auto_power, R.drawable.battery_charging_full_24px,
        listOf(Choice("how", R.string.auto_power_how, listOf(Rules.ANY to R.string.auto_power_any, "cable" to R.string.auto_power_cable, "usb" to R.string.auto_power_usb, "wireless" to R.string.auto_power_wireless))),
    ),
    Battery(
        Condition.BATTERY, Group.Phone, R.string.auto_battery, R.drawable.battery_full_24px,
        listOf(Choice("side", R.string.auto_battery_side, listOf("below" to R.string.auto_below, Rules.ABOVE to R.string.auto_above)), Number("level", R.string.auto_level, 1..100, "20", 1, R.string.auto_percent)),
    ),
    Screen(
        Condition.SCREEN, Group.Phone, R.string.auto_screen, R.drawable.smartphone_24px,
        listOf(Choice("state", R.string.auto_state, listOf("on" to R.string.auto_screen_on, "unlocked" to R.string.auto_screen_unlocked, "off" to R.string.auto_screen_off))),
    ),
    App(Condition.APP, Group.Phone, R.string.auto_app_open, R.drawable.apps_24px, listOf(Pick("apps", R.string.auto_apps, Source.App, many = true, needed = true)), setOf(Need.Usage), R.string.auto_app_help),
    Mode(
        Condition.MODE, Group.Phone, R.string.auto_mode, R.drawable.tune_24px,
        listOf(Choice("mode", R.string.auto_mode_which, listOf(
            "saver" to R.string.auto_saver, "airplane" to R.string.auto_airplane, "dnd" to R.string.auto_dnd, "silent" to R.string.auto_silent, "vibrate" to R.string.auto_vibrating,
        ))),
    ),
    Variable(
        Condition.VARIABLE, Group.Phone, R.string.auto_variable, R.drawable.data_object_24px,
        listOf(Pick("name", R.string.auto_variable, Source.Variable, needed = true), Choice("how", R.string.auto_compare, COMPARE_LABELS.map { (how, label) -> how.name to label }), Text("value", R.string.auto_value, filled = false)),
    ),

    Wifi(Condition.WIFI, Group.Around, R.string.auto_wifi_in, R.drawable.wifi_24px, listOf(Pick("names", R.string.auto_wifi_names, Source.Wifi, many = true, none = R.string.auto_any_wifi)), help = R.string.auto_wifi_help),
    Place(Condition.PLACE, Group.Around, R.string.auto_at_place, R.drawable.location_on_24px, listOf(Circle(withRadius = true)), setOf(Need.Location, Need.LocationAlways, Need.LocationOn), R.string.auto_place_help),
    Bluetooth(Condition.BLUETOOTH, Group.Around, R.string.auto_bluetooth_with, R.drawable.devices_24px, listOf(Pick("devices", R.string.auto_devices, Source.Bluetooth, many = true, none = R.string.auto_any_device)), setOf(Need.Bluetooth)),
    Headphones(Condition.HEADPHONES, Group.Around, R.string.auto_headphones, R.drawable.music_note_24px),
    Online(Condition.ONLINE, Group.Around, R.string.auto_online, R.drawable.public_24px);

    fun needs(condition: Condition): Set<Need> = when (this) {
        // Android counts the name of a network as a location.
        Wifi -> if (condition["names"].isBlank()) needs else setOf(Need.Location, Need.LocationAlways, Need.LocationOn)
        else -> needs
    }

    fun make() = Condition(id, fields.starts())

    companion object {
        fun of(condition: Condition) = entries.find { it.id == condition.kind }
    }
}

private val shizuku = setOf(Need.Shizuku)

enum class StepKind(
    val id: String, val group: Group, @StringRes val label: Int, @DrawableRes val icon: Int, val fields: List<Field> = emptyList(),
    val needs: Set<Need> = emptySet(), @StringRes val help: Int? = null,
) {
    Notify("notify", Group.Tell, R.string.auto_notify, R.drawable.notifications_24px, listOf(Text("title", R.string.auto_title), Text("text", R.string.auto_text, lines = 4)), setOf(Need.Notify)),
    Toast("toast", Group.Tell, R.string.auto_toast, R.drawable.sms_24px, listOf(Text("text", R.string.auto_text, needed = true))),
    Speak("speak", Group.Tell, R.string.auto_speak, R.drawable.assistant_24px, listOf(Text("text", R.string.auto_text, lines = 3, needed = true))),
    Ring("sound", Group.Tell, R.string.auto_ring, R.drawable.music_note_24px, listOf(Pick("sound", R.string.auto_ring_which, Source.Sound, none = R.string.auto_ring_usual))),
    Vibrate("vibrate", Group.Tell, R.string.auto_vibrate, R.drawable.mobile_24px, listOf(Number("times", R.string.auto_times, 1..10, "1", 1, R.string.auto_times_count))),
    Send(
        "send", Group.Tell, R.string.auto_send, R.drawable.send_24px,
        listOf(Pick("topic", R.string.ntfy_topic, Source.Topic, needed = true), Text("text", R.string.auto_text, lines = 4, needed = true)),
    ),
    Message("message", Group.Tell, R.string.auto_message, R.drawable.sms_24px, listOf(Text("number", R.string.auto_number, needed = true, type = Type.Name), Text("text", R.string.auto_text, lines = 4)), help = R.string.auto_message_help),

    Volume(
        "volume", Group.Sound, R.string.auto_volume, R.drawable.speed_24px,
        listOf(
            Choice("of", R.string.auto_volume_of, listOf(
                "music" to R.string.auto_volume_music, "ring" to R.string.auto_volume_ring, "notification" to R.string.auto_volume_notification, "alarm" to R.string.auto_volume_alarm, "call" to R.string.auto_volume_call,
            )),
            Number("level", R.string.auto_level, 0..100, "50", 5, R.string.auto_percent),
        ),
    ),
    Ringer("ringer", Group.Sound, R.string.auto_ringer, R.drawable.notifications_24px, listOf(Choice("mode", R.string.auto_state, listOf("normal" to R.string.auto_ringer_normal, "vibrate" to R.string.auto_ringer_vibrate, "silent" to R.string.auto_ringer_silent))), setOf(Need.DoNotDisturb)),
    Quiet("dnd", Group.Sound, R.string.auto_dnd, R.drawable.do_not_disturb_on_24px, listOf(Choice("state", R.string.auto_state, listOf("on" to R.string.auto_dnd_priority, "alarms" to R.string.auto_dnd_alarms, "all" to R.string.auto_dnd_all, "off" to R.string.auto_off))), setOf(Need.DoNotDisturb)),
    Media("media", Group.Sound, R.string.auto_media, R.drawable.play_circle_24px, listOf(Choice("key", R.string.auto_media_key, listOf("pause" to R.string.auto_media_pause, "play" to R.string.auto_media_play, "toggle" to R.string.auto_media_toggle, "next" to R.string.auto_media_next, "previous" to R.string.auto_media_previous)))),

    Brightness("brightness", Group.Screen, R.string.auto_brightness, R.drawable.light_mode_24px, listOf(Switch("auto", R.string.auto_brightness_auto), Number("level", R.string.auto_level, 0..100, "50", 5, R.string.auto_percent)), setOf(Need.Settings)),
    Timeout("timeout", Group.Screen, R.string.auto_timeout, R.drawable.timer_24px, listOf(Choice("seconds", R.string.auto_timeout_after, listOf("15" to R.string.auto_15s, "30" to R.string.auto_30s, "60" to R.string.auto_1m, "120" to R.string.auto_2m, "300" to R.string.auto_5m, "600" to R.string.auto_10m, "1800" to R.string.auto_30m), "60")), setOf(Need.Settings)),
    Rotate("rotate", Group.Screen, R.string.auto_rotate, R.drawable.mobile_24px, listOf(switch), setOf(Need.Settings)),
    Night("night", Group.Screen, R.string.auto_night, R.drawable.dark_mode_24px, listOf(onOff), shizuku),
    Light("flashlight", Group.Screen, R.string.auto_flashlight, R.drawable.flashlight_on_24px, listOf(switch)),
    Lock("lock", Group.Screen, R.string.auto_lock, R.drawable.lock_24px, needs = shizuku),
    Wake("wake", Group.Screen, R.string.auto_wake, R.drawable.smartphone_24px, needs = shizuku),
    Shot("screenshot", Group.Screen, R.string.auto_screenshot, R.drawable.photo_24px, needs = shizuku),

    Wifi("wifi", Group.Radio, R.string.auto_wifi, R.drawable.wifi_24px, listOf(switch), shizuku),
    Mobile("mobile", Group.Radio, R.string.auto_mobile, R.drawable.swap_vert_24px, listOf(switch), shizuku),
    Bluetooth("bluetooth", Group.Radio, R.string.auto_bluetooth, R.drawable.devices_24px, listOf(switch), shizuku),
    Airplane("airplane", Group.Radio, R.string.auto_airplane, R.drawable.flight_24px, listOf(switch), shizuku),
    Nfc("nfc", Group.Radio, R.string.auto_nfc, R.drawable.adjust_24px, listOf(switch), shizuku),
    Location("location", Group.Radio, R.string.auto_location, R.drawable.location_on_24px, listOf(switch), shizuku),
    Saver("saver", Group.Radio, R.string.auto_saver, R.drawable.battery_full_24px, listOf(switch), shizuku, R.string.auto_saver_help),
    Restart("restart", Group.Radio, R.string.auto_restart, R.drawable.restart_alt_24px, listOf(Choice("how", R.string.auto_state, listOf("restart" to R.string.auto_restart_again, "off" to R.string.auto_restart_off))), shizuku, R.string.auto_restart_help),

    Open("open", Group.Apps, R.string.auto_open, R.drawable.open_in_new_24px, listOf(app()), help = R.string.auto_open_help),
    Close("close", Group.Apps, R.string.auto_close, R.drawable.close_24px, listOf(app()), shizuku),
    Freeze("freeze", Group.Apps, R.string.auto_freeze, R.drawable.ac_unit_24px, listOf(app(), Choice("state", R.string.auto_state, listOf("on" to R.string.auto_freeze_on, "off" to R.string.auto_freeze_off))), shizuku),
    Link("link", Group.Apps, R.string.auto_link, R.drawable.link_24px, listOf(Text("link", R.string.auto_link_which, needed = true, type = Type.Link))),
    Home("home", Group.Apps, R.string.auto_home, R.drawable.home_24px),
    Intent(
        "intent", Group.Apps, R.string.auto_intent, R.drawable.code_24px,
        listOf(
            Choice("to", R.string.auto_intent_to, listOf("broadcast" to R.string.auto_intent_broadcast, "activity" to R.string.auto_intent_activity)),
            Text("action", R.string.auto_intent_action, type = Type.Name, filled = false), Pick("app", R.string.auto_app, Source.App, needed = true),
            Text("class", R.string.auto_intent_class, type = Type.Name, filled = false), Text("data", R.string.auto_intent_data, type = Type.Link),
            Text("extras", R.string.auto_intent_extras, R.string.auto_intent_extras_hint, 4),
        ),
        help = R.string.auto_intent_help,
    ),

    Protection("protection", Group.Escale, R.string.auto_protection, R.drawable.security_24px, listOf(switch), setOf(Need.Vpn)),
    Tunnel("tunnel", Group.Escale, R.string.auto_tunnel, R.drawable.key_24px, listOf(Pick("tunnel", R.string.auto_tunnel_which, Source.Tunnel, needed = true), switch), setOf(Need.Vpn), R.string.auto_tunnel_help),
    Sync("sync", Group.Escale, R.string.auto_sync, R.drawable.sync_24px, listOf(Pick("folder", R.string.auto_sync_which, Source.Folder, none = R.string.auto_sync_all))),
    Other(
        "automation", Group.Escale, R.string.auto_other, R.drawable.bolt_24px,
        listOf(Pick("automation", R.string.auto_other_which, Source.Automation, needed = true), Choice("do", R.string.auto_state, listOf("run" to R.string.auto_other_run, "on" to R.string.auto_on, "off" to R.string.auto_off, "stop" to R.string.auto_other_stop))),
    ),

    Web(
        "http", Group.Data, R.string.auto_web, R.drawable.public_24px,
        listOf(
            Choice("method", R.string.auto_web_method, listOf("GET" to R.string.auto_web_get, "POST" to R.string.auto_web_post, "PUT" to R.string.auto_web_put)),
            Text("link", R.string.auto_link_which, needed = true, type = Type.Link), Text("body", R.string.auto_web_body, R.string.auto_web_body_hint, 6),
            Secret("token", R.string.auto_web_token, R.string.auto_web_token_hint), Pick("into", R.string.auto_web_into, Source.Variable, none = R.string.auto_nowhere),
        ),
        help = R.string.auto_web_help,
    ),
    Read("read", Group.Data, R.string.auto_read, R.drawable.description_24px, listOf(Text("file", R.string.auto_file, R.string.auto_file_hint, needed = true, type = Type.Name), Pick("into", R.string.auto_web_into, Source.Variable, needed = true)), setOf(Need.Files)),
    Write(
        "write", Group.Data, R.string.auto_write, R.drawable.edit_24px,
        listOf(Text("file", R.string.auto_file, R.string.auto_file_hint, needed = true, type = Type.Name), Text("text", R.string.auto_text, lines = 6), Choice("how", R.string.auto_write_how, listOf("add" to R.string.auto_write_add, "replace" to R.string.auto_write_replace))),
        setOf(Need.Files),
    ),
    Copy("copy", Group.Data, R.string.auto_copy, R.drawable.content_copy_24px, listOf(Text("text", R.string.auto_text, lines = 4, needed = true))),

    Wait("wait", Group.Flow, R.string.auto_wait, R.drawable.hourglass_top_24px, listOf(Number("minutes", R.string.auto_wait_minutes, 0..240, "0", 1, R.string.auto_minutes), Number("seconds", R.string.auto_wait_seconds, 0..59, "10", 1, R.string.auto_seconds))),
    Set("set", Group.Flow, R.string.auto_set, R.drawable.data_object_24px, listOf(Pick("name", R.string.auto_variable, Source.Variable, needed = true), Text("value", R.string.auto_value, R.string.auto_value_hint, 4))),
    Stop("stop", Group.Flow, R.string.auto_stop, R.drawable.close_24px, help = R.string.auto_stop_help),
    Log("log", Group.Flow, R.string.auto_log_step, R.drawable.notes_24px, listOf(Text("text", R.string.auto_text, lines = 3, needed = true)));

    fun needs(step: Step): kotlin.collections.Set<Need> = when (this) {
        // Only silence needs it.
        Ringer -> if (step["mode"] == "silent") needs else emptySet()
        // Off is always possible.
        Protection, Tunnel -> if (step["state"] == "off") emptySet() else needs
        Web -> if (isLocal(step["link"])) setOf(Need.LocalNetwork) else emptySet()
        else -> needs
    }

    fun make() = Step(id, fields.starts())

    companion object {
        fun of(step: Step) = entries.find { it.id == step.kind }
    }
}

private fun List<Field>.starts() = filter { it.start.isNotEmpty() }.associate { it.key to it.start }

/** Whether an address is one that only a home network knows. */
internal fun isLocal(link: String): Boolean {
    val name = link.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()
    return name.isNotEmpty() && ("." !in name || Regex("(10|127|192\\.168|172\\.(1[6-9]|2\\d|3[01]))\\..*").matches(name) || listOf(".local", ".lan", ".home", ".internal", ".home.arpa").any(name::endsWith))
}

/** Whether something that has to be filled in is not. */
fun Condition.isIncomplete() = ConditionKind.of(this)?.fields.orEmpty().any { it.needed && this[it.key].isBlank() }
fun Step.isIncomplete() = StepKind.of(this)?.fields.orEmpty().any { it.needed && this[it.key].isBlank() }

/** All that this automation needs to work. */
fun Automation.needs(): Set<Need> =
    (conditions.flatMap { ConditionKind.of(it)?.needs(it).orEmpty() } + (steps + if (lasts) endSteps else emptyList()).flatMap { StepKind.of(it)?.needs(it).orEmpty() }).toSortedSet()

/**
 * Whether Escale has to stay awake for it. The rest wakes Escale by itself: an alarm for the clock, Android for a tag or a
 * start, and those that bring notifications and ntfy messages.
 */
fun Automation.needsWatching() = enabled && conditions.any { it.kind !in WAKES }

private val WAKES = Condition.MOMENTS + setOf(Condition.TIME, Condition.DARK, Condition.VARIABLE)
