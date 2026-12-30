// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import local.escale.integrations.CameraShot
import local.escale.integrations.CameraUse
import local.escale.integrations.CompanionApp
import local.escale.integrations.Integrations
import org.koin.compose.koinInject

@Composable
internal fun CameraContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val answer by remember { integrations.cameraShots(SHOTS) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_camera)) { CameraActions { context.tryStartActivity(integrations.openCamera(it)) } }
    WhenReady(answer, CompanionApp.Camera) { shots -> CameraTiles(shots) { context.tryStartActivity(integrations.openShot(it)) } }
}

/** Opens the camera ready for each of its uses. */
@Composable
internal fun CameraActions(onOpen: (CameraUse) -> Unit) {
    for (use in CameraUse.entries) {
        val (icon, label) = when (use) {
            CameraUse.Photo -> R.drawable.photo_camera_24px to R.string.camera_photo
            CameraUse.Selfie -> R.drawable.person_24px to R.string.camera_selfie
            CameraUse.Video -> R.drawable.videocam_24px to R.string.camera_video
            CameraUse.Night -> R.drawable.dark_mode_24px to R.string.camera_night
        }
        IconButton({ onOpen(use) }) { Icon(painterResource(icon), stringResource(label)) }
    }
}

/** What Camera made last; a tap shows one in Gallery. */
@Composable
internal fun CameraTiles(shots: List<CameraShot>, onOpen: (CameraShot) -> Unit) {
    if (shots.isEmpty()) {
        Tile { Hint(stringResource(R.string.camera_none)) }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
        for (shot in shots) Shot(shot, Modifier.weight(1f).aspectRatio(1f).clip(MaterialTheme.shapes.small).clickable { onOpen(shot) })
        repeat(SHOTS - shots.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun Shot(shot: CameraShot, modifier: Modifier) {
    val picture = remember(shot) { BitmapFactory.decodeByteArray(shot.picture, 0, shot.picture.size) }
    val about = stringResource(if (shot.video) R.string.camera_shot_video else R.string.camera_shot_photo) + ", " +
        DateUtils.getRelativeTimeSpanString(shot.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (picture != null) Image(picture.asImageBitmap(), about, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (shot.video) Icon(
            painterResource(R.drawable.play_arrow_24px), null,
            Modifier.align(Alignment.BottomEnd).padding(4.dp).background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.extraSmall).size(20.dp), MaterialTheme.colorScheme.onSurface,
        )
    }
}

private const val SHOTS = 4
