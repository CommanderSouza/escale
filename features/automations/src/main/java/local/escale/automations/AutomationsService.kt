// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import local.escale.automations.core.Automation
import local.escale.automations.core.Condition
import local.escale.automations.core.Event
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Keeps Escale awake while an automation watches the phone, or while its steps take a while. It ends itself. */
class AutomationsService : Service() {
    private val automations: Automations by inject()
    private val notices: Notices by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        running = true
        ServiceCompat.startForeground(
            this, Notices.SERVICE_ID, notices.service(automations.service.value ?: getString(R.string.auto_working)),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        scope.launch {
            automations.service.collect { if (it == null) stopSelf() else notices.showService(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        // It may have been needed again just as it ended.
        if (automations.service.value != null) automations.ensureRunning()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        @Volatile var running = false
            private set
    }
}

/** The one alarm. */
class AlarmReceiver : BroadcastReceiver(), KoinComponent {
    private val automations: Automations by inject()

    override fun onReceive(context: Context, intent: Intent) = after { automations.ring() }
}

/** Android has started, was set to another time, or has a new Escale. Off while no automation is on. */
class ClockReceiver : BroadcastReceiver(), KoinComponent {
    private val automations: Automations by inject()

    override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
        Intent.ACTION_BOOT_COMPLETED -> after {
            automations.ring()
            automations.happen(Event(Condition.BOOT))
        }
        Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> after { automations.ring() }
        else -> Unit
    }
}

/** Android keeps the phone awake until this is done; the steps then do so themselves. */
private fun BroadcastReceiver.after(action: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            action()
        } finally {
            pending.finish()
        }
    }
}

/**
 * An NFC tag was held to the phone. Android can only hand it to a screen that every app may open, but nothing starts
 * without the tag's own number. Off while no automation waits for a tag.
 */
class TagActivity : Activity() {
    private val automations: Automations by inject()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag != null) CoroutineScope(Dispatchers.Default).launch { automations.happen(Event(Condition.TAG, mapOf("tag" to tag.number))) }
        finish()
    }
}

/** What tells one tag from another. Not a secret: whoever holds the tag can copy it. */
val Tag.number: String get() = id.joinToString("") { "%02X".format(it) }

/** What an automation's icon on the home screen opens. Only Escale and that icon can. */
class RunActivity : Activity() {
    private val automations: Automations by inject()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        intent.getStringExtra(ID)?.let(automations::run)
        finish()
    }

    companion object {
        private const val ID = "id"

        /** Asks the home screen to take an icon that runs [automation]. */
        fun pin(context: Context, automation: Automation) {
            val name = automation.name.ifBlank { context.getString(R.string.auto_unnamed) }
            val shortcut = ShortcutInfoCompat.Builder(context, "automation-${automation.id}").setShortLabel(name)
                .setIcon(IconCompat.createWithResource(context, R.drawable.bolt_24px_filled))
                .setIntent(Intent(Intent.ACTION_VIEW).setClass(context, RunActivity::class.java).putExtra(ID, automation.id)).build()
            if (!ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)) Toast.makeText(context, R.string.auto_fail_refused, Toast.LENGTH_SHORT).show()
        }
    }
}
