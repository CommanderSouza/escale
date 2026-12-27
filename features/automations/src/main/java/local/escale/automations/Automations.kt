// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.os.PowerManager
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.ContextCompat
import de.mm20.launcher2.backup.Backupable
import de.mm20.launcher2.notifications.Notification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.escale.automations.core.Again
import local.escale.automations.core.Automation
import local.escale.automations.core.Condition
import local.escale.automations.core.Decision
import local.escale.automations.core.Event
import local.escale.automations.core.Facts
import local.escale.automations.core.Fit
import local.escale.automations.core.Judge
import local.escale.automations.core.Memory
import local.escale.automations.core.Outcome
import local.escale.automations.core.Run
import local.escale.automations.core.Saved
import local.escale.automations.core.Step
import local.escale.automations.core.StoreJson
import local.escale.automations.core.Template
import local.escale.automations.core.millis
import local.escale.ntfy.core.Message
import java.io.File
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** The user's automations: keeps them, watches for what they wait for, and runs them. */
class Automations internal constructor(
    private val context: Context, phone: Phone, private val doer: Doer, notifications: Flow<Notification>, messages: Flow<Message>,
) : Backupable {
    /** Everything below that is not a flow is only touched by one thread at a time. */
    private val one = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + one + CoroutineExceptionHandler { _, e ->
        // Whatever goes wrong here, the home screen stays.
        Log.e(TAG, "Something went wrong with the automations", e)
    })
    private val folder = File(context.filesDir, "automations")

    /** Null until read from the disk. */
    private val _saved = MutableStateFlow<Saved?>(null)
    val saved: StateFlow<Saved?> = _saved.asStateFlow()

    /** What happened, the newest first. */
    private val _runs = MutableStateFlow<List<Run>>(emptyList())
    val runs: StateFlow<List<Run>> = _runs.asStateFlow()

    /** Those whose steps run right now. */
    private val _running = MutableStateFlow<Set<String>>(emptySet())
    val running: StateFlow<Set<String>> = _running.asStateFlow()

    /** Those whose conditions hold right now. */
    private val _active = MutableStateFlow<Set<String>>(emptySet())
    val active: StateFlow<Set<String>> = _active.asStateFlow()

    /** What the notification says while Escale has to stay awake; null when it does not. */
    private val _service = MutableStateFlow<String?>(null)
    internal val service: StateFlow<String?> = _service.asStateFlow()

    private var facts = Facts()
    private var memory = Memory()
    private val watcher = Watcher(scope, phone) { change ->
        facts = change(facts)
        look()
    }

    init {
        scope.launch {
            withContext(Dispatchers.IO) {
                folder.mkdirs()
                memory = read(MEMORY) ?: Memory()
                _runs.value = read(LOG) ?: emptyList()
            }
            var before = withContext(Dispatchers.IO) { read(AUTOMATIONS) } ?: Saved()
            _saved.value = before
            facts = facts.copy(variables = before.variables)
            tick(before.automations)
            arrange()
            look()
            saved.filterNotNull().collect { now ->
                if (now === before) return@collect
                // What the clock brought until here is for those that were there; a new one waits for the next time.
                tick(before.automations.filter { it.id !in pages })
                before = now
                write(AUTOMATIONS, StoreJson.encodeToString(now))
                facts = facts.copy(variables = now.variables)
                arrange()
                look()
            }
        }
        scope.launch { notifications.collect(::arrived) }
        scope.launch {
            messages.collect {
                // After a time without a connection, those that were missed come all at once: too late to act on.
                if (System.currentTimeMillis() - it.time * 1000 > OLDEST) return@collect
                happen(Event(Condition.NTFY, mapOf("id" to it.topicId, "topic" to it.topic, "title" to it.title, "text" to it.message)))
            }
        }
    }

    // ---- What the screens do ----

    fun save(automation: Automation) = change { it.with(automation) }

    fun delete(id: String) {
        change { it.without(id) }
        stop(id)
    }

    fun setEnabled(id: String, on: Boolean) = change { all -> all[id]?.let { all.with(it.copy(enabled = on)) } ?: all }

    /** An empty [value] is a variable without one; it is still there to be chosen. */
    fun setVariable(name: String, value: String) = change { it.copy(variables = it.variables + (name to value.take(Template.LONGEST))) }

    fun removeVariable(name: String) = change { it.copy(variables = it.variables - name) }

    fun clearLog() {
        scope.launch {
            _runs.value = emptyList()
            write(LOG, "[]")
        }
    }

    /** Runs the steps now, whatever the conditions say. */
    fun run(id: String) {
        scope.launch { awaitSaved()[id]?.let { start(it, null, byHand = true) } }
    }

    /** Runs a single step, to see what it does. Answers with what went wrong. */
    suspend fun attempt(automation: Automation, step: Step): String? = withContext(one) {
        val lines = mutableListOf<Run.Line>()
        withContext(Dispatchers.IO) { act(step.copy(only = null), Scene(automation, null, lines)) }
        lines.lastOrNull { !it.ok }?.text
    }

    fun stop(id: String) {
        scope.launch { jobs[id]?.job?.cancel() }
    }

    /** Escale came to the front: from there it may always start its service, and permissions may have changed. */
    fun ensureRunning() {
        scope.launch {
            awaitSaved()
            arrange(again = true)
        }
    }

    // While its page is open, an automation is not finished yet: nothing starts or ends because of what is half entered.
    private val pages = mutableMapOf<String, Int>()

    /** Leaves an automation as it is until the answer is called. */
    fun hold(id: String): () -> Unit {
        scope.launch { pages[id] = (pages[id] ?: 0) + 1 }
        return {
            scope.launch {
                delay(500) // the next page of the same automation takes over
                tick(waiting)
                val left = (pages[id] ?: 1) - 1
                if (left > 0) pages[id] = left else pages -= id
                arrange()
                look()
            }
        }
    }

    private fun change(change: (Saved) -> Saved) = _saved.update { it?.let(change) }

    private suspend fun awaitSaved() = saved.filterNotNull().first()

    private val all get() = _saved.value?.automations.orEmpty()
    private val waiting get() = all.filter { it.enabled && it.id !in pages }

    // ---- What happens ----

    private fun look() {
        settle(Judge.look(all, facts, memory, now(), pages.keys))
        schedule()
    }

    private fun tick(automations: List<Automation>) = settle(Judge.tick(automations, facts, memory, now()))

    /** The clock went on, or was changed. */
    private suspend fun wake() {
        withContext(one) {
            awaitSaved()
            tick(waiting)
            val now = System.currentTimeMillis()
            for (wait in waits.filter { it.until <= now }) wait.over.complete(Unit)
            look()
        }
    }

    internal suspend fun happen(event: Event) {
        withContext(one) {
            awaitSaved()
            if (waiting.none { automation -> automation.conditions.any { it.kind == event.kind } }) return@withContext
            settle(Judge.happen(waiting, facts, memory, event, now()))
        }
    }

    /** By key, what each notification said last: apps show the same one again and again. */
    private val said = object : LinkedHashMap<String, Int>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, Int>) = size > 100
    }

    private suspend fun arrived(notification: Notification) {
        if (waiting.none { automation -> automation.conditions.any { it.kind == Condition.NOTIFICATION } }) return
        if (notification.packageName == context.packageName || notification.isGroupSummary || notification.progressMax != null) return
        fun read(key: String) = notification.extras.getCharSequence(key)?.toString().orEmpty()
        val title = read(android.app.Notification.EXTRA_TITLE)
        val text = read(android.app.Notification.EXTRA_BIG_TEXT).ifEmpty { read(android.app.Notification.EXTRA_TEXT) }
        val words = (title to text).hashCode()
        if (title.isEmpty() && text.isEmpty() || said.put(notification.key, words) == words) return
        happen(Event(Condition.NOTIFICATION, mapOf("app" to notification.packageName, "name" to label(notification.packageName), "title" to title, "text" to text)))
    }

    private fun label(app: String) = try {
        context.packageManager.run { getApplicationInfo(app, 0).loadLabel(this).toString() }
    } catch (_: PackageManager.NameNotFoundException) {
        app
    }

    private fun remember(now: Memory) {
        if (now == memory) return
        memory = now
        _active.value = memory.active.keys
        write(MEMORY, StoreJson.encodeToString(memory))
    }

    private fun settle(verdict: Judge.Verdict) {
        remember(verdict.memory)
        for (decision in verdict.decisions) when (decision) {
            is Decision.Start -> start(decision.automation, decision.event)
            is Decision.End -> end(decision.automation)
            is Decision.TooSoon -> skipped(decision.automation, R.string.auto_skip_pause)
        }
    }

    // ---- What has to be awake for it ----

    private fun arrange(again: Boolean = false) {
        val enabled = all.filter { it.enabled }
        _active.value = memory.active.keys
        watcher.follow(enabled.flatMap { it.conditions }.mapNotNull(Watch::of).toSet(), again)
        val watching = enabled.count { it.needsWatching() }
        _service.value = when {
            watching > 0 -> context.resources.getQuantityString(R.plurals.auto_watching, watching, watching)
            busy.isNotEmpty() -> context.getString(R.string.auto_working)
            else -> null
        }
        if (_service.value != null && !AutomationsService.running) try {
            ContextCompat.startForegroundService(context, Intent(context, AutomationsService::class.java))
        } catch (e: IllegalStateException) { // from the background; again as soon as Escale is in front
            Log.i(TAG, "Not allowed to start the automations' service now", e)
        }
        turn(ClockReceiver::class.java, enabled.isNotEmpty())
        remember(memory.copy(boots = if (enabled.isEmpty()) null else memory.boots ?: boots()))
        turn(TagActivity::class.java, enabled.any { automation -> automation.conditions.any { it.kind == Condition.TAG } })
        schedule()
    }

    /** What Android would start Escale for stays off while nobody needs it. */
    private fun turn(part: Class<*>, on: Boolean) {
        val name = ComponentName(context, part)
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (context.packageManager.getComponentEnabledSetting(name) != state) context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP)
    }

    /** The one alarm, for whatever the clock brings next. */
    private var alarm: Long? = null

    private fun schedule() {
        val next = listOfNotNull(Judge.next(waiting, facts, now())?.millis, waits.minOfOrNull { it.until }).minOrNull()
        if (next == alarm) return
        alarm = next
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, AlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        when {
            next == null -> alarms.cancel(intent)
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        }
    }

    /** The alarm rang, or Android forgot it. */
    internal suspend fun ring() {
        withContext(one) { alarm = null }
        wake()
    }

    private fun boots() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Android says that it has started. Newer ones also say so after Escale was stopped in the settings; their count tells which it is. */
    internal suspend fun booted() {
        ring()
        val really = withContext(one) {
            val count = boots()
            (count == 0 || count != memory.boots).also { remember(memory.copy(boots = count)) }
        }
        if (really) happen(Event(Condition.BOOT))
    }

    // ---- Running ----

    private class Going(val job: Job, val isEnd: Boolean, var before: Going?) {
        /** How many wait for their turn, this one included. */
        val length: Int get() = (before?.takeIf { it.job.isActive }?.length ?: 0) + 1
    }

    /** By automation, the last one that was started; it waits for those before it. */
    private val jobs = mutableMapOf<String, Going>()

    /** When each was started lately, to notice one that starts itself. */
    private val starts = mutableMapOf<String, List<Long>>()

    /** Runs that take a while, so that Android must not end Escale. */
    private val busy = mutableSetOf<Job>()

    private class Wait(val until: Long) {
        val over = CompletableDeferred<Unit>()
    }

    private val waits = mutableSetOf<Wait>()

    private fun start(automation: Automation, event: Event?, byHand: Boolean = false) {
        val now = System.currentTimeMillis()
        val lately = starts[automation.id].orEmpty().filter { now - it in 0 until 60_000 } + now
        // Many messages at once are not its fault: the rest is left out, and it stays on.
        if (lately.size > MOST_STARTS && event?.kind in FROM_OUTSIDE) return skipped(automation, R.string.auto_skip_many)
        starts[automation.id] = lately
        if (lately.size > MOST_STARTS) {
            if (!byHand) setEnabled(automation.id, false)
            jobs[automation.id]?.job?.cancel()
            return log(automation, Outcome.Failed, context.getString(R.string.auto_fail_loop))
        }
        val before = jobs[automation.id]?.takeIf { it.job.isActive }
        // The steps for the end are never cut short, nor do they keep it from starting.
        if (before != null && !before.isEnd && automation.again == Again.Skip || (before?.length ?: 0) >= LONGEST_QUEUE) return skipped(automation, R.string.auto_skip_running)
        launch(automation, automation.steps, event, false, before, replace = before?.isEnd == false && automation.again == Again.Restart)
    }

    private fun end(automation: Automation) {
        val before = jobs[automation.id]?.takeIf { it.job.isActive }
        if (automation.endSteps.isEmpty()) before?.job?.cancel() else launch(automation, automation.endSteps, null, true, before, replace = true)
    }

    private fun launch(automation: Automation, steps: List<Step>, event: Event?, isEnd: Boolean, before: Going?, replace: Boolean) {
        val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "escale:automation").apply { setReferenceCounted(false) }
        lock.acquire(LONGEST_STEP)
        _running.update { it + automation.id }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val slow = launch {
                delay(2_000)
                busy += coroutineContext[Job]!!
                arrange()
            }
            try {
                if (replace) before?.job?.cancelAndJoin() else before?.job?.join()
                go(automation, steps, Scene(automation, event, mutableListOf(), lock), isEnd)
            } finally {
                slow.cancel()
                busy -= slow
            }
        }
        val going = Going(job, isEnd, before)
        jobs[automation.id] = going
        job.invokeOnCompletion {
            lock.release()
            scope.launch {
                going.before = null
                if (jobs[automation.id] === going) {
                    jobs -= automation.id
                    _running.update { it - automation.id }
                }
                arrange()
            }
        }
        job.start()
    }

    private suspend fun go(automation: Automation, steps: List<Step>, scene: Scene, isEnd: Boolean) {
        val start = System.currentTimeMillis()
        var outcome = Outcome.Stopped
        try {
            outcome = withContext(Dispatchers.IO) {
                for (step in steps) {
                    val result = act(step, scene)
                    if (result == Result.Failed && !step.goOn) return@withContext Outcome.Failed
                    if (result == Result.Stop) break
                }
                if (scene.lines.all { it.ok }) Outcome.Done else Outcome.Failed
            }
        } finally {
            withContext(NonCancellable) {
                log(Run(automation.id, title(automation), start, outcome, System.currentTimeMillis() - start, isEnd, scene.lines.takeLast(100)))
            }
        }
    }

    private enum class Result { Done, Failed, Stop }

    private suspend fun act(step: Step, scene: Scene): Result {
        val label = StepKind.of(step)?.let { context.getString(it.label) } ?: step.kind
        if (step.only?.holds(scene::fill) == false) {
            scene.note(context.getString(R.string.auto_left_out, label))
            return Result.Done
        }
        scene.lock?.acquire(LONGEST_STEP)
        val problem = try {
            doer.run(step, scene)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Failed) {
            e.message
        } catch (e: Exception) { // phones differ; whatever one of them throws must not end Escale
            Log.w(TAG, "A step did not work", e)
            context.getString(R.string.auto_fail_error, e.message ?: e.javaClass.simpleName)
        }
        if (problem == null && step.kind != StepKind.Log.id) scene.note(label)
        if (problem != null) scene.lines += Run.Line("$label: $problem", ok = false)
        return if (problem != null) Result.Failed else if (step.kind == StepKind.Stop.id) Result.Stop else Result.Done
    }

    private fun title(automation: Automation) = automation.name.ifBlank { context.getString(R.string.auto_unnamed) }

    /** One run, as its steps see it. */
    private inner class Scene(val automation: Automation, val event: Event?, val lines: MutableList<Run.Line>, val lock: PowerManager.WakeLock? = null) : Here {
        override val id get() = automation.id
        override val name get() = title(automation)

        override fun fill(text: String, fit: Fit) = Template(::value).fill(text, fit)

        private fun value(name: String): String? = when {
            name.startsWith("event.") -> event?.values?.get(name.removePrefix("event."))
            else -> _saved.value?.variables?.get(name) ?: about(name)
        }

        override fun set(variable: String, value: String) = setVariable(variable, value)

        override fun note(text: String) {
            lines += Run.Line(text)
        }

        override suspend fun wait(millis: Long) {
            if (millis < 60_000) return delay(millis)
            // The phone may sleep meanwhile; an alarm wakes it.
            val wait = Wait(System.currentTimeMillis() + millis)
            try {
                withContext(one) {
                    waits += wait
                    schedule()
                }
                lock?.release()
                withTimeoutOrNull(millis) { wait.over.await() }
            } finally {
                lock?.acquire(LONGEST_STEP)
                withContext(NonCancellable + one) {
                    waits -= wait
                    schedule()
                }
            }
        }

        override fun other(id: String, what: String) {
            if (_saved.value?.get(id) == null) throw Failed(context.getString(R.string.auto_fail_no_automation))
            when (what) {
                "on" -> setEnabled(id, true)
                "off" -> setEnabled(id, false)
                "stop" -> this@Automations.stop(id)
                else -> this@Automations.run(id)
            }
        }
    }

    /** What can be used in a text without being a variable. A variable of the same name wins. */
    private fun about(name: String): String? = when (name) {
        "time" -> now().format(DateTimeFormatter.ofPattern("HH:mm"))
        "date" -> now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        "day" -> now().dayOfWeek.value.toString()
        "battery" -> context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toString()
        "wifi" -> facts.wifi?.name
        "app" -> facts.app
        else -> null
    }

    // ---- The log and the files ----

    private fun skipped(automation: Automation, why: Int) = log(automation, Outcome.Skipped, context.getString(why))

    private fun log(automation: Automation, outcome: Outcome, why: String) = log(Run(automation.id, title(automation), System.currentTimeMillis(), outcome, lines = listOf(Run.Line(why, ok = false))))

    private fun log(run: Run) {
        _runs.update { all ->
            // One that is left out all the time must not push out the rest.
            val last = all.firstOrNull()
            val rest = if (run.outcome == Outcome.Skipped && last?.outcome == Outcome.Skipped && last.automation == run.automation && last.reason == run.reason) all.drop(1) else all
            (listOf(run) + rest).take(MOST_RUNS)
        }
        scope.launch { write(LOG, StoreJson.encodeToString(_runs.value)) }
    }

    private fun now() = ZonedDateTime.now()

    /** Small files, written rarely enough. */
    private fun write(name: String, text: String) {
        val file = AtomicFile(File(folder, name))
        try {
            val stream = file.startWrite()
            try {
                stream.write(text.toByteArray())
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            Log.e(TAG, "Could not write $name", e)
        }
    }

    private inline fun <reified T> read(name: String): T? =
        runCatching { StoreJson.decodeFromString<T>(AtomicFile(File(folder, name)).readFully().decodeToString()) }.getOrNull()

    /** The automations with their switches as they are, and the variables. An access token only opens on this phone. */
    override suspend fun backup(toDir: File) {
        val saved = awaitSaved()
        withContext(Dispatchers.IO) { File(toDir, BACKUP).writeText(StoreJson.encodeToString(saved)) }
    }

    override suspend fun restore(fromDir: File) {
        awaitSaved()
        val file = File(fromDir, BACKUP)
        if (!file.exists()) return // from before there were automations, or from Kvaesitso
        val restored = withContext(Dispatchers.IO) { runCatching { StoreJson.decodeFromString<Saved>(file.readText()) } }.getOrNull() ?: return
        withContext(one) {
            for (going in jobs.values) going.job.cancel()
            // Written too: what was active before must not come to its end when Escale starts the next time.
            remember(Memory(checked = System.currentTimeMillis()))
            _saved.value = restored
        }
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        private const val TAG = "Escale"
        private const val AUTOMATIONS = "automations.json"
        private const val MEMORY = "memory.json"
        private const val LOG = "log.json"
        private const val BACKUP = "automations.0000"

        /** What others send, as often as they like. */
        private val FROM_OUTSIDE = setOf(Condition.NOTIFICATION, Condition.NTFY, Condition.TAG)

        /** How old a message may be to start something, in milliseconds. */
        private const val OLDEST = 10 * 60_000L

        /** In a minute; more than that is one that starts itself. */
        private const val MOST_STARTS = 20
        private const val LONGEST_QUEUE = 10
        private const val MOST_RUNS = 200

        /** How long a step may keep the phone awake, in milliseconds. */
        private const val LONGEST_STEP = 10 * 60_000L
    }
}
