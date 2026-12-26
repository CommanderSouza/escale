package local.escale.dav.tasks

import at.bitfire.synctools.icalendar.AssociatedComponents
import at.bitfire.synctools.icalendar.CalendarUidSplitter
import at.bitfire.synctools.icalendar.DatePropertyTzMapper.normalizedDate
import at.bitfire.synctools.icalendar.ICalendarGenerator
import at.bitfire.synctools.icalendar.ICalendarParser
import at.bitfire.synctools.icalendar.isAllDay
import at.bitfire.synctools.icalendar.plusAssign
import at.bitfire.synctools.util.AndroidTimeUtils.toInstant
import at.bitfire.synctools.util.AndroidTimeUtils.toZonedDateTime
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.ComponentContainer
import net.fortuna.ical4j.model.Parameter
import net.fortuna.ical4j.model.ParameterList
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.PropertyContainer
import net.fortuna.ical4j.model.TextList
import net.fortuna.ical4j.model.component.VAlarm
import net.fortuna.ical4j.model.component.VToDo
import net.fortuna.ical4j.model.parameter.RelType
import net.fortuna.ical4j.model.parameter.Related
import net.fortuna.ical4j.model.property.Action
import net.fortuna.ical4j.model.property.Categories
import net.fortuna.ical4j.model.property.Completed
import net.fortuna.ical4j.model.property.Created
import net.fortuna.ical4j.model.property.DateProperty
import net.fortuna.ical4j.model.property.Description
import net.fortuna.ical4j.model.property.DtStamp
import net.fortuna.ical4j.model.property.DtStart
import net.fortuna.ical4j.model.property.Due
import net.fortuna.ical4j.model.property.Duration
import net.fortuna.ical4j.model.property.LastModified
import net.fortuna.ical4j.model.property.PercentComplete
import net.fortuna.ical4j.model.property.Priority
import net.fortuna.ical4j.model.property.ProdId
import net.fortuna.ical4j.model.property.RRule
import net.fortuna.ical4j.model.property.RelatedTo
import net.fortuna.ical4j.model.property.Repeat
import net.fortuna.ical4j.model.property.Sequence
import net.fortuna.ical4j.model.property.Status
import net.fortuna.ical4j.model.property.Summary
import net.fortuna.ical4j.model.property.Trigger
import net.fortuna.ical4j.model.property.Uid
import java.io.StringReader
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.Temporal
import java.time.Duration as JavaDuration
import kotlin.jvm.optionals.getOrNull

/** A task as a server keeps it. [text] is its whole file, so that what is not synced is not lost either. */
internal class RemoteTask(val text: String, private val parts: AssociatedComponents<VToDo>, private val todo: VToDo) {
    val uid: String? get() = todo.value<Uid>(Property.UID)

    /** The UID of the task that this one is a subtask of. */
    val parentUid: String? get() = todo.getProperties<RelatedTo>(Property.RELATED_TO).firstOrNull { it.isParent() }?.value?.takeIf { it.isNotBlank() }

    val repeats: Boolean get() = todo.getProperty<RRule<*>>(Property.RRULE).isPresent

    /** @param parent the id here of the task with [parentUid], or 0 */
    fun fields(parent: Long): TaskFields {
        val completedAt = todo.getProperty<Completed>(Property.COMPLETED).getOrNull()
        val completed = when {
            completedAt != null -> completedAt.millis() ?: 1
            todo.value<Status>(Property.STATUS).equals(Status.VALUE_COMPLETED, ignoreCase = true) ->
                (todo.getProperty<LastModified>(Property.LAST_MODIFIED).getOrNull()?.millis() ?: todo.getProperty<DtStamp>(Property.DTSTAMP).getOrNull()?.millis() ?: 1)
            else -> 0
        }
        val start = todo.getProperty<DtStart<Temporal>>(Property.DTSTART).getOrNull()?.toTaskDate()
        val due = todo.getProperty<Due<Temporal>>(Property.DUE).getOrNull()?.toTaskDate() ?: endOf(start)
        return TaskFields(
            title = todo.value<Summary>(Property.SUMMARY).orEmpty().trim(),
            notes = todo.value<Description>(Property.DESCRIPTION).orEmpty(),
            priority = when (todo.getProperty<Priority>(Property.PRIORITY).getOrNull()?.level ?: 0) {
                in 1..4 -> TaskPriority.High
                5 -> TaskPriority.Medium
                in 6..9 -> TaskPriority.Low
                else -> TaskPriority.None
            },
            due = due,
            start = start,
            completed = completed,
            // Completing a repeating task moves it to its next date, so one that is over must not repeat here.
            recurrence = if (completed > 0) "" else todo.value<RRule<*>>(Property.RRULE).orEmpty(),
            parent = parent,
            tags = todo.getProperties<Categories>(Property.CATEGORIES).flatMap { it.categories.texts }.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            reminders = todo.alarms.mapNotNull { reminder(it) }.filter {
                when (it.kind) {
                    TaskReminder.Kind.At -> it.value > 0
                    TaskReminder.Kind.FromStart -> start != null
                    TaskReminder.Kind.FromDue -> due != null
                }
            }.toSet(),
        )
    }

    /** The due date of a task that tells its start and how long it takes. */
    private fun endOf(start: TaskDate?): TaskDate? {
        val duration = todo.getProperty<Duration>(Property.DURATION).getOrNull()?.duration ?: return null
        if (start == null) return null
        return runCatching { TaskDate((Instant.ofEpochMilli(start.millis).atZone(ZoneId.systemDefault()) + duration).toInstant().toEpochMilli(), start.allDay) }.getOrNull()
    }

    /** The file with the [changed] fields of [to]. Everything else in it stays as it is. */
    fun changed(changed: Set<TaskFields.Field>, to: TaskFields, parentUid: String?, uid: String? = null): RemoteTask {
        val now = Instant.now()
        if (uid != null) (parts.exceptions + todo).forEach { it.set(Property.UID, Uid(uid)) }
        todo.set(Property.DTSTAMP, DtStamp(now))
        todo.set(Property.LAST_MODIFIED, LastModified(now))
        todo.getProperty<Sequence>(Property.SEQUENCE).getOrNull()?.let { todo.set(Property.SEQUENCE, Sequence(it.sequenceNo + 1)) }
        val before = todo.alarms.associateWith { reminder(it) }
        for (field in changed) when (field) {
            TaskFields.Field.Title -> todo.set(Property.SUMMARY, Summary(to.title))
            TaskFields.Field.Notes -> todo.set(Property.DESCRIPTION, to.notes.takeIf { it.isNotEmpty() }?.let { Description(it) })
            TaskFields.Field.Priority -> todo.set(
                Property.PRIORITY,
                when (to.priority) {
                    TaskPriority.High -> Priority(1)
                    TaskPriority.Medium -> Priority(5)
                    TaskPriority.Low -> Priority(9)
                    TaskPriority.None -> null
                },
            )
            TaskFields.Field.Due -> {
                val like = todo.getProperty<Due<Temporal>>(Property.DUE).getOrNull() ?: todo.getProperty<DtStart<Temporal>>(Property.DTSTART).getOrNull()
                todo.set(Property.DURATION, null)
                todo.set(Property.DUE, to.due?.let { Due(it.toTemporal(like)) })
            }
            TaskFields.Field.Start -> {
                val like = todo.getProperty<DtStart<Temporal>>(Property.DTSTART).getOrNull() ?: todo.getProperty<Due<Temporal>>(Property.DUE).getOrNull()
                // Without a start, a duration says nothing: the due date it gave has to be told.
                if (todo.getProperty<Duration>(Property.DURATION).isPresent) {
                    todo.set(Property.DURATION, null)
                    todo.set(Property.DUE, to.due?.let { Due(it.toTemporal(like)) })
                }
                todo.set(Property.DTSTART, to.start?.let { DtStart(it.toTemporal(like)) })
            }
            TaskFields.Field.Completed -> if (to.completed > 0) {
                todo.set(Property.STATUS, Status(Status.VALUE_COMPLETED))
                todo.set(Property.COMPLETED, Completed(Instant.ofEpochMilli(to.completed)))
                todo.set(Property.PERCENT_COMPLETE, PercentComplete(100))
            } else {
                todo.set(Property.STATUS, Status(Status.VALUE_NEEDS_ACTION))
                todo.set(Property.COMPLETED, null)
                todo.set(Property.PERCENT_COMPLETE, null)
            }
            TaskFields.Field.Recurrence -> todo.set(Property.RRULE, to.recurrence.takeIf { it.isNotBlank() }?.let { RRule<Temporal>(it) })
            TaskFields.Field.Parent -> {
                todo.getProperties<RelatedTo>(Property.RELATED_TO).filter { it.isParent() }.forEach { todo.remove<PropertyContainer>(it) }
                if (parentUid != null) todo += RelatedTo(ParameterList(listOf(RelType.PARENT)), parentUid)
            }
            TaskFields.Field.Tags -> {
                todo.removeAll<PropertyContainer>(Property.CATEGORIES)
                if (to.tags.isNotEmpty()) todo += Categories(TextList(to.tags.toList()))
            }
            TaskFields.Field.Reminders -> {
                // Alarms of kinds that Tasks.org does not know stay.
                before.filter { (_, reminder) -> reminder != null && reminder !in to.reminders }.keys.forEach { todo.remove<ComponentContainer<Component>>(it) }
                (to.reminders - before.values.filterNotNull().toSet()).forEach { todo += alarm(it, to.title) }
            }
        }
        return of(write(parts))
    }

    companion object {
        /** Null when the file does not hold exactly one task. */
        fun parse(text: String): RemoteTask? {
            val calendar = ICalendarParser().parse(StringReader(text))
            // The task, and occurrences of it that were changed. Only the task itself is synced here.
            val parts = CalendarUidSplitter<VToDo>().associateByUid(calendar, Component.VTODO).values.singleOrNull() ?: return null
            return RemoteTask(text, parts, parts.main ?: return null)
        }

        private fun of(text: String) = parse(text) ?: throw IllegalStateException("The task was not written")

        fun create(uid: String, created: Long): RemoteTask {
            val todo = VToDo(false)
            todo += Uid(uid)
            todo += DtStamp(Instant.now())
            todo += Created(Instant.ofEpochMilli(created))
            return of(write(AssociatedComponents(todo, emptyList())))
        }

        private fun write(parts: AssociatedComponents<VToDo>) = StringWriter().also {
            ICalendarGenerator().write(AssociatedComponents(parts.main, parts.exceptions, ProdId(PRODUCT)), it)
        }.toString()

        private const val PRODUCT = "-//local.escale//Escale//EN"

        // ---- iCalendar's values ----

        private inline fun <reified T : Property> VToDo.value(name: String): String? = getProperty<Property>(name).getOrNull()?.value

        /** Replaces every property called [name], or only removes them. */
        private fun VToDo.set(name: String, property: Property?) {
            removeAll<PropertyContainer>(name)
            if (property != null) this += property
        }

        private fun RelatedTo.isParent() = getParameter<RelType>(Parameter.RELTYPE).getOrNull().let { it == null || it.value.equals("PARENT", ignoreCase = true) }

        private fun DateProperty<*>.millis(): Long? = runCatching { normalizedDate().toInstant().toEpochMilli() }.getOrNull()

        private fun DateProperty<*>.toTaskDate(): TaskDate? = runCatching {
            val allDay = isAllDay()
            val date = normalizedDate()
            TaskDate(if (date is LocalDate) date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else date.toZonedDateTime().toInstant().toEpochMilli(), allDay)
        }.getOrNull()

        /** Written as [like] was: in its time zone or in UTC. Otherwise in the device's time zone. */
        private fun TaskDate.toTemporal(like: DateProperty<*>?): Temporal {
            val instant = Instant.ofEpochMilli(millis)
            if (allDay) return instant.atZone(ZoneId.systemDefault()).toLocalDate()
            val date = like?.takeUnless { it.isAllDay() }?.let { runCatching { it.normalizedDate() }.getOrNull() }
            val zone = when (date) {
                is Instant -> return instant
                is ZonedDateTime -> date.zone
                else -> ZoneId.systemDefault()
            }
            // UTC has a form of its own, and must not be named as a time zone.
            return if (zone.normalized() == ZoneOffset.UTC) instant else instant.atZone(zone)
        }

        private fun reminder(alarm: VAlarm): TaskReminder? {
            val action = alarm.getProperty<Action>(Property.ACTION).getOrNull()?.value?.uppercase()
            if (action != Action.VALUE_DISPLAY && action != Action.VALUE_AUDIO) return null
            val trigger = alarm.getProperty<Trigger>(Property.TRIGGER).getOrNull() ?: return null
            val offset = trigger.duration
            val repeat = alarm.getProperty<Repeat>(Property.REPEAT).getOrNull()?.count ?: 0
            val interval = alarm.getProperty<Duration>(Property.DURATION).getOrNull()?.duration?.let { millis(it) } ?: 0
            // Tasks.org wants at least a minute between two of them.
            val (times, gap) = if (repeat > 0 && interval >= 60_000) repeat to interval else 0 to 0L
            return if (offset != null) {
                val end = trigger.getParameter<Related>(Parameter.RELATED).getOrNull()?.value.equals("END", ignoreCase = true)
                TaskReminder(if (end) TaskReminder.Kind.FromDue else TaskReminder.Kind.FromStart, millis(offset) ?: return null, times, gap)
            } else {
                val at = runCatching { trigger.date?.toEpochMilli() }.getOrNull() ?: return null
                // What some apps write for "no alarm".
                if (at == NO_ALARM) null else TaskReminder(TaskReminder.Kind.At, at)
            }
        }

        private fun millis(amount: java.time.temporal.TemporalAmount): Long? = runCatching { with(at.bitfire.synctools.util.TimeApiExtensions) { amount.toDuration(Instant.EPOCH) }.toMillis() }.getOrNull()

        private fun alarm(reminder: TaskReminder, title: String): VAlarm {
            val alarm = VAlarm()
            alarm += Action(Action.VALUE_DISPLAY)
            alarm += when (reminder.kind) {
                TaskReminder.Kind.At -> Trigger(Instant.ofEpochMilli(reminder.value))
                TaskReminder.Kind.FromStart -> Trigger(ParameterList(listOf(Related.START)), JavaDuration.ofMillis(reminder.value))
                TaskReminder.Kind.FromDue -> Trigger(ParameterList(listOf(Related.END)), JavaDuration.ofMillis(reminder.value))
            }
            alarm += Description(title.ifEmpty { "-" })
            if (reminder.repeat > 0) {
                alarm += Repeat(reminder.repeat)
                alarm += Duration(JavaDuration.ofMillis(reminder.interval))
            }
            return alarm
        }

        private val NO_ALARM = Instant.parse("1976-04-01T00:55:45Z").toEpochMilli()
    }
}
