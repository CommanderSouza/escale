// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val webDavModule = module {
    // At start, so that the old Nextcloud and ownCloud logins are deleted.
    single(createdAtStart = true) { WebDav(androidContext()) }
}
