package de.mm20.launcher2.widgets

import android.content.Context
import androidx.annotation.StringRes
import de.mm20.launcher2.database.entities.PartialWidgetEntity
import java.util.UUID

/** A widget that shows what one of Escale's companion apps shares, or Escale's own sync and network protection; there is nothing to configure. */
data class CompanionWidget(
    override val id: UUID,
    val kind: Kind,
) : Widget() {

    enum class Kind(val type: String, @StringRes val label: Int) {
        Notes("escale-notes", R.string.widget_name_recent_notes),
        Month("escale-month", R.string.widget_name_month),
        Sync("escale-sync", R.string.widget_name_sync),
        Photos("escale-photos", R.string.widget_name_recent_photos),
        Videos("escale-videos", R.string.widget_name_videos),
        Calls("escale-calls", R.string.widget_name_calls),
        Messages("escale-messages", R.string.widget_name_messages),
        Mail("escale-mail", R.string.widget_name_mail),
        Updates("escale-updates", R.string.widget_name_updates),
        Documents("escale-documents", R.string.widget_name_documents),
        Clock("escale-clock", R.string.widget_name_clock_app),
        Recordings("escale-recordings", R.string.widget_name_recordings),
        Network("escale-network", R.string.widget_name_network);

        companion object {
            fun of(type: String) = entries.firstOrNull { it.type == type }
        }
    }

    override fun getLabel(context: Context): String = context.getString(kind.label)

    override fun toDatabaseEntity() = PartialWidgetEntity(id = id, type = kind.type, config = null)
}
