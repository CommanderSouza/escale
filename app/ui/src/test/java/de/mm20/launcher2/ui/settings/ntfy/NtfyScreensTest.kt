// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.ntfy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import local.escale.ntfy.Connection
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Emojis
import local.escale.ntfy.core.Inbox
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Settings
import local.escale.ntfy.core.Topic
import org.junit.Test

class NtfyScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val backups = Topic("https://ntfy.sh", "backups-7k2wq", label = "Backups")
    private val door = Topic("https://ntfy.example.com", "door")
    private val now = System.currentTimeMillis() / 1000
    private val messages = listOf(
        Message(
            "a", now - 120, topic = backups.name, server = backups.server, title = "Backup failed", message = "The disk on the home server is full. Nothing was copied since Tuesday.",
            tags = listOf("warning", "homeserver"), priority = 5, click = "https://example.com",
            actions = listOf(Action("http", "Try again", "https://example.com/retry"), Action("broadcast", "Not shown")),
        ),
        Message("b", now - 7200, topic = backups.name, server = backups.server, message = "**Done** in 12 minutes\n\n- photos\n- notes", contentType = "text/markdown", read = true),
        Message("c", now - 90_000, topic = backups.name, server = backups.server, message = "Backup done", tags = listOf("tada"), priority = 2, read = true),
    )

    private fun page(file: String, content: @Composable () -> Unit) = shoot(file) {
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(NtfySettingsRoute), content = content)
    }

    @Test
    fun topics() = page("ntfy_topics") {
        NtfyPage(Settings(enabled = true, topics = listOf(backups, door)), Inbox(messages), mapOf(backups.server to Connection.Connected, door.server to Connection.Broken(403)), {}, {}, {}, {})
    }

    @Test
    fun messages() = page("ntfy_messages") {
        TopicPage(backups, messages, Emojis("⚠️ warning\n🎉 tada"), { _, _ -> }, {}, {}, {})
    }

    @Test
    fun empty() = page("ntfy_empty") { TopicPage(backups, emptyList(), Emojis(""), { _, _ -> }, {}, {}, {}) }

    @Test
    fun icon() = page("ntfy_icon") {
        val picture = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC092F.toInt()) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val named = backups.copy(label = "My bank", icon = local.escale.ntfy.topicIcon(picture)!!)
        androidx.compose.material3.Surface { androidx.compose.foundation.layout.Column {
            IconPreference(backups, {}, {})
            IconPreference(named, {}, {})
        } }
    }
}
