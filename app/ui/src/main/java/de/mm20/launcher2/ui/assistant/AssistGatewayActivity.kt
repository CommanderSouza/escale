package de.mm20.launcher2.ui.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import de.mm20.launcher2.preferences.ui.AssistantSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.inject

/** What Android opens when Escale is the digital assistant: the chosen app, or else the search. */
class AssistGatewayActivity : Activity() {
    private val settings: AssistantSettings by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = runBlocking { settings.app.first() }
        if (app == null || !openAssistant(app)) {
            startActivity(Intent(this, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
