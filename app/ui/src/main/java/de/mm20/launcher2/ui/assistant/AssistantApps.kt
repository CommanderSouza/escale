package de.mm20.launcher2.ui.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.searchactions.actions.SearchActionIcon
import de.mm20.launcher2.searchactions.builders.CustomIntentActionBuilder
import de.mm20.launcher2.searchactions.builders.SearchActionBuilder

/** An installed assistant, such as Claude. [ask] is where it takes a text, null if nowhere; [isAssistant] if Android can use it as one. */
data class AssistantApp(val packageName: String, val label: String, val ask: Intent?, val isAssistant: Boolean)

/** Claude Duet need not offer itself as Android's assistant, but it is one. */
private const val ANTHROPIC = "com.anthropic."

fun assistantApps(context: Context): List<AssistantApp> {
    val packages = context.packageManager
    val assistants = packages.queryIntentActivities(Intent(Intent.ACTION_ASSIST), 0).map { it.activityInfo.packageName } +
        services(packages).map { it.serviceInfo.packageName }
    val names = assistants + packages.getInstalledPackages(0).map { it.packageName }.filter { it.startsWith(ANTHROPIC) }
    return names.distinct()
        .filter { it != context.packageName && packages.getLaunchIntentForPackage(it) != null }
        .map { AssistantApp(it, labelOf(context, it), askIntent(packages, it), it in assistants) }
        .sortedBy { it.label.lowercase() }
}

/** Opens the assistant of [packageName], or the app itself if it has no page for that. */
fun Context.openAssistant(packageName: String): Boolean {
    val assist = packageManager.queryIntentActivities(Intent(Intent.ACTION_ASSIST).setPackage(packageName), 0).usable()
    if (assist != null && tryStartActivity(Intent(Intent.ACTION_ASSIST).setComponent(assist).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true
    return tryStartActivity(packageManager.getLaunchIntentForPackage(packageName) ?: return false)
}

/** The app that Android opens as the assistant: its name, empty for none, null when Android does not tell. */
fun systemAssistant(context: Context): String? {
    val name = try {
        Settings.Secure.getString(context.contentResolver, "assistant")
    } catch (_: SecurityException) {
        return null
    }
    return ComponentName.unflattenFromString(name.orEmpty())?.let { labelOf(context, it.packageName) }.orEmpty()
}

/**
 * Whether Android has lost half of the setting, so that the power button does nothing: an assistant that is a voice service is
 * chosen, but Android no longer knows that service.
 */
fun assistantLost(context: Context): Boolean = try {
    val chosen = ComponentName.unflattenFromString(Settings.Secure.getString(context.contentResolver, "assistant").orEmpty())
    chosen != null && Settings.Secure.getString(context.contentResolver, "voice_interaction_service").isNullOrEmpty() &&
        services(context.packageManager).any { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) == chosen }
} catch (_: SecurityException) {
    false
}

private fun services(packages: PackageManager) = packages.queryIntentServices(Intent(VoiceInteractionService.SERVICE_INTERFACE), 0)

/** The quick action under the search bar that hands what was typed to this app. */
fun AssistantApp.askAction(label: String): SearchActionBuilder? = ask?.let {
    CustomIntentActionBuilder(
        label = label,
        queryKey = if (it.action == Intent.ACTION_SEND) Intent.EXTRA_TEXT else Intent.EXTRA_PROCESS_TEXT,
        baseIntent = it,
        icon = SearchActionIcon.Custom,
        iconColor = 1,
    )
}

fun AssistantApp.isAskedBy(builder: SearchActionBuilder) =
    ask != null && builder is CustomIntentActionBuilder && builder.baseIntent.component == ask.component && builder.baseIntent.action == ask.action

private fun askIntent(packages: PackageManager, packageName: String): Intent? {
    for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)) {
        val intent = Intent(action).setType("text/plain")
        val target = packages.queryIntentActivities(Intent(intent).setPackage(packageName), PackageManager.MATCH_DEFAULT_ONLY).usable() ?: continue
        return intent.setComponent(target)
    }
    return null
}

private fun List<ResolveInfo>.usable() =
    firstOrNull { it.activityInfo.exported && it.activityInfo.permission == null }?.activityInfo?.let { ComponentName(it.packageName, it.name) }

private fun labelOf(context: Context, packageName: String) = try {
    context.packageManager.run { getApplicationLabel(getApplicationInfo(packageName, 0)).toString() }
} catch (_: PackageManager.NameNotFoundException) {
    packageName
}
