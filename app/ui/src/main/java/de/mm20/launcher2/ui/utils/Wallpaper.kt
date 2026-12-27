// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.utils

import android.content.Context
import android.content.Intent
import de.mm20.launcher2.ktx.tryStartActivity

/** The system's own "Wallpaper & style": AOSP's, and the one of Pixels. */
private val wallpaperPickers = listOf("com.android.wallpaper", "com.google.android.apps.wallpaper")

/** Opens the system's wallpaper app, or lets the user pick among the apps that set one where it is missing. */
fun Context.openWallpaperPicker() {
    val intent = Intent(Intent.ACTION_SET_WALLPAPER)
    val opened = wallpaperPickers.any { tryStartActivity(Intent(intent).setPackage(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    if (!opened) startActivity(Intent.createChooser(intent, null))
}
