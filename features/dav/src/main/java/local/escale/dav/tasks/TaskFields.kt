package local.escale.dav.tasks

import kotlinx.serialization.Serializable

/** What a task says, in the terms of Calendar's tasks. Only what is synced is here. */
@Serializable
internal data class TaskFields(
    val title: String = "",
    val notes: String = "",
    val priority: TaskPriority = TaskPriority.None,
    val due: TaskDate? = null,
    val start: TaskDate? = null,
    /** When it was completed; 0 when it was not. */
    val completed: Long = 0,
    /** An RRULE. */
    val recurrence: String = "",
    /** The id of the task it is a subtask of, or 0. */
    val parent: Long = 0,
    val tags: Set<String> = emptySet(),
    val reminders: Set<TaskReminder> = emptySet(),
) {
    /** The fields in which two tasks are not the same. */
    fun changes(other: TaskFields): Set<Field> = Field.entries.filterNot { it.same(this, other) }.toSet()

    /** This task with some [fields] of [from]. */
    fun with(fields: Set<Field>, from: TaskFields) = fields.fold(this) { task, field -> field.copy(task, from) }

    enum class Field(val same: (TaskFields, TaskFields) -> Boolean, val copy: (to: TaskFields, from: TaskFields) -> TaskFields) {
        Title({ a, b -> a.title == b.title }, { to, from -> to.copy(title = from.title) }),
        Notes({ a, b -> a.notes == b.notes }, { to, from -> to.copy(notes = from.notes) }),
        Priority({ a, b -> a.priority == b.priority }, { to, from -> to.copy(priority = from.priority) }),
        Due({ a, b -> a.due == b.due }, { to, from -> to.copy(due = from.due) }),
        Start({ a, b -> a.start == b.start }, { to, from -> to.copy(start = from.start) }),
        // The time is not compared: not every app tells it, and some round it.
        Completed({ a, b -> (a.completed > 0) == (b.completed > 0) }, { to, from -> to.copy(completed = from.completed) }),
        Recurrence({ a, b -> a.recurrence == b.recurrence }, { to, from -> to.copy(recurrence = from.recurrence) }),
        Parent({ a, b -> a.parent == b.parent }, { to, from -> to.copy(parent = from.parent) }),
        // A tag is the same in any case.
        Tags({ a, b -> a.tags.map { it.lowercase() }.toSet() == b.tags.map { it.lowercase() }.toSet() }, { to, from -> to.copy(tags = from.tags) }),
        Reminders({ a, b -> a.reminders == b.reminders }, { to, from -> to.copy(reminders = from.reminders) }),
    }
}

@Serializable
internal enum class TaskPriority { None, Low, Medium, High }

/** @param allDay only the day counts, which starts at [millis] in UTC, so that it is the same day in every time zone */
@Serializable
internal data class TaskDate(val millis: Long, val allDay: Boolean)

/** @param value a time for [Kind.At], otherwise milliseconds from the start or due date, negative when before */
@Serializable
internal data class TaskReminder(val kind: Kind, val value: Long, val repeat: Int = 0, val interval: Long = 0) {
    enum class Kind { At, FromStart, FromDue }
}
