package de.mm20.launcher2.ui.base

import androidx.appcompat.app.AppCompatActivity
import de.mm20.launcher2.permissions.PermissionsManager
import local.escale.automations.Automations
import local.escale.localsend.LocalSend
import local.escale.network.Network
import local.escale.sync.FolderSync
import local.escale.syncthing.Syncthing
import org.koin.android.ext.android.inject

abstract class BaseActivity : AppCompatActivity() {
    private val permissionsManager: PermissionsManager by inject()
    private val localSend: LocalSend by inject()
    private val folderSync: FolderSync by inject()
    private val syncthing: Syncthing by inject()
    private val network: Network by inject()
    private val automations: Automations by inject()

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissionsManager.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onResume() {
        super.onResume()
        permissionsManager.onResume()
        localSend.ensureRunning()
        folderSync.ensureRunning()
        syncthing.ensureRunning()
        network.ensureRunning()
        automations.ensureRunning()
    }
}