// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.permissions.PermissionsManager
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.settings.shizuku.ShizukuBanner
import de.mm20.launcher2.ui.settings.syncthing.ContentButton
import de.mm20.launcher2.ui.settings.syncthing.toast
import kotlinx.coroutines.launch
import local.escale.automations.Automations
import local.escale.automations.Need
import local.escale.automations.Needs
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

/** What Escale is still to be allowed, each with a button: straight away with Shizuku, otherwise Android asks or has a page. */
@Composable
internal fun NeedBanners(needed: Set<Need>) {
    if (needed.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val needs: Needs = koinInject()
    val shizuku: ShizukuAccess = koinInject()
    val permissions: PermissionsManager = koinInject()
    val automations: Automations = koinInject()
    val state by shizuku.state.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    val update = {
        tick++
        permissions.onResume()
        automations.ensureRunning()
    }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    val missing = remember(needed, tick, state) { needed.filterNot(needs::has) }
    var asked by remember { mutableStateOf<Need?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // After two times no, Android does not ask any more; its page for Escale is what is left.
        if (answers.values.none { it }) asked?.let { need -> needs.pages(need).any { context.tryStartActivity(it) } }
        update()
    }
    val give = { all: List<Need> ->
        scope.launch {
            val problem = all.mapNotNull { need -> needs.give(need)?.let { shizuku.use(it) } }.firstOrNull()
            if (problem != null) android.widget.Toast.makeText(context, problem, android.widget.Toast.LENGTH_LONG).show()
            update()
        }
        Unit
    }
    val request = { need: Need ->
        val names = needs.permissions(need)
        asked = need
        when {
            state == ShizukuState.Ready && needs.give(need) != null -> give(listOf(need))
            names.isNotEmpty() -> ask.launch(names.toTypedArray())
            needs.pages(need).none { context.tryStartActivity(it) } -> toast(context, R.string.syncthing_no_app)
        }
    }
    NeedList(missing, onAll = give.takeIf { state == ShizukuState.Ready }?.let { { it(missing.filter { need -> needs.give(need) != null }) } }, onNeed = request, shizuku = { ShizukuBanner(state, stringResource(Need.Shizuku.why)) })
}

/** With the space below it, so that nothing is left when nothing is missing. */
@Composable
internal fun NeedList(missing: List<Need>, onAll: (() -> Unit)?, onNeed: (Need) -> Unit, shizuku: @Composable () -> Unit) {
    if (missing.isEmpty()) return
    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (Need.Shizuku in missing) shizuku()
        // The second question about the location makes no sense before the first.
        val asked = missing.filter { it != Need.Shizuku && !(it == Need.LocationAlways && Need.Location in missing) }
        if (onAll != null && asked.size > 1) ContentButton(stringResource(R.string.auto_grant_all), R.drawable.security_24px, Modifier.fillMaxWidth(), onClick = onAll)
        for (need in asked) MissingPermissionBanner(text = stringResource(need.why), onClick = { onNeed(need) })
    }
}
