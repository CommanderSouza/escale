package de.mm20.launcher2.services.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Build
import androidx.core.content.getSystemService
import de.mm20.launcher2.widgets.CalendarWidget
import de.mm20.launcher2.widgets.AppsWidget
import de.mm20.launcher2.widgets.CompanionWidget
import de.mm20.launcher2.widgets.MusicWidget
import de.mm20.launcher2.widgets.NotesWidget
import de.mm20.launcher2.widgets.WeatherWidget
import de.mm20.launcher2.widgets.Widget
import de.mm20.launcher2.widgets.WidgetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import local.escale.integrations.CompanionApp
import local.escale.integrations.Companions
import java.util.UUID

class WidgetsService(
    private val context: Context,
    private val widgetRepository: WidgetRepository,
    private val companions: Companions,
) {
    suspend fun getAppWidgetProviders(): List<AppWidgetProviderInfo> = withContext(Dispatchers.IO) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val launcherApps =
            context.getSystemService<LauncherApps>() ?: return@withContext emptyList()
        val profiles = launcherApps.profiles
        val widgets = mutableListOf<AppWidgetProviderInfo>()
        for (profile in profiles) {
            widgets.addAll(appWidgetManager.getInstalledProvidersForProfile(profile))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Ignore widgets that the launcher is not supposed to access
            widgets.filter {
                it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0
            }
        } else {
            widgets
        }
    }

    fun getAvailableBuiltInWidgets(): Flow<List<BuiltInWidgetInfo>> {
        return companions.installed.map { getBuiltInWidgets() + getCompanionWidgets(it) }
    }

    fun getBuiltInWidgets(): List<BuiltInWidgetInfo> {
        return listOf(
            BuiltInWidgetInfo(
                type = WeatherWidget.Type,
                label = context.getString(R.string.widget_name_weather),
            ),
            BuiltInWidgetInfo(
                type = MusicWidget.Type,
                label = context.getString(R.string.widget_name_music),
            ),
            BuiltInWidgetInfo(
                type = CalendarWidget.Type,
                label = context.getString(R.string.widget_name_calendar),
            ),
            BuiltInWidgetInfo(
                type = AppsWidget.Type,
                label = context.getString(R.string.widget_name_apps),
            ),
            BuiltInWidgetInfo(
                type = NotesWidget.Type,
                label = context.getString(R.string.widget_name_notes),
            ),
        )
    }

    /** Widgets of the companion apps that are installed; those for Escale's own sync and network protection always. */
    private fun getCompanionWidgets(installed: Set<CompanionApp>) = CompanionWidget.Kind.entries.filter {
        when (it) {
            CompanionWidget.Kind.Notes -> setOf(CompanionApp.Carnet)
            CompanionWidget.Kind.Month -> setOf(CompanionApp.Tirelire)
            CompanionWidget.Kind.Sync, CompanionWidget.Kind.Network -> return@filter true
            CompanionWidget.Kind.Photos -> setOf(CompanionApp.Gallery)
            CompanionWidget.Kind.Videos -> setOf(CompanionApp.Video)
            CompanionWidget.Kind.Calls -> setOf(CompanionApp.Phone)
            CompanionWidget.Kind.Messages -> setOf(CompanionApp.Messages)
            CompanionWidget.Kind.Mail -> setOf(CompanionApp.Courrier)
            CompanionWidget.Kind.Updates -> setOf(CompanionApp.Store)
            CompanionWidget.Kind.Documents -> setOf(CompanionApp.Documents)
            CompanionWidget.Kind.Clock -> setOf(CompanionApp.Clock)
            CompanionWidget.Kind.Recordings -> setOf(CompanionApp.Recorder)
        }.any { app -> app in installed }
    }.map { BuiltInWidgetInfo(type = it.type, label = context.getString(it.label)) }

    fun addWidget(widget: Widget, position: Int, parentId: UUID? = null) {
        widgetRepository.create(widget, position, parentId)
    }

    fun updateWidget(widget: Widget) {
        widgetRepository.update(widget)
    }

    fun getWidgets() = widgetRepository.get()

    fun countWidgets(type: String) = widgetRepository.count(type)

    fun removeWidget(widget: Widget) {
        widgetRepository.delete(widget)
    }

    companion object {
        const val AppWidgetHostId = 44203
    }
}