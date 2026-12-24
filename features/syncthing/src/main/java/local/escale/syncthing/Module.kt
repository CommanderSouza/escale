// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import local.escale.theme.ThemePublisher
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.dsl.module

// Created when something first asks for it, never at start.
val syncthingModule = module {
    single { Syncthing(androidContext()) }
}

/** Escale's primary colour, for the notifications; 0, Android's own choice, before Koin has started. */
object SyncthingAccent {
    @JvmStatic
    fun color(): Int = GlobalContext.getOrNull()?.getOrNull<ThemePublisher>()?.accent ?: 0
}
