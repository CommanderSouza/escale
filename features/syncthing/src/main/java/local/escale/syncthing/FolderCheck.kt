// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.util.Log
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.util.FileUtils
import java.io.File
import java.io.IOException

object FolderCheck {
    /** Whether the directory of [folder] or its marker is not there: an unplugged card, or a deleted folder. */
    @JvmStatic
    fun isMissing(folder: Folder): Boolean {
        val path = folder.path?.takeIf { it.isNotEmpty() } ?: return true
        val directory = File(if (path.startsWith("~/")) FileUtils.getSyncthingTildeAbsolutePath() + path.drop(1) else path)
        val marker = folder.markerName?.takeIf { it.isNotEmpty() } ?: Constants.FILENAME_STFOLDER
        return !directory.isDirectory || !File(directory, marker).exists()
    }

    /** Whether files can be written into [path], or into the directory it will be created in. */
    fun canWrite(path: String): Boolean {
        val place = generateSequence(File(path)) { it.parentFile }.firstOrNull { it.exists() } ?: return false
        return try {
            File.createTempFile(".syncthing", null, place).delete()
        } catch (_: IOException) {
            false
        }
    }

    /**
     * Makes the directory of a new folder with its marker, and a versions directory the gallery
     * skips. The file in the marker keeps cleaners from deleting it as an empty directory.
     */
    fun create(folder: Folder) {
        val directory = File(folder.path)
        val marker = File(directory, Constants.FILENAME_STFOLDER)
        val versions = File(directory, Constants.FOLDER_NAME_STVERSIONS)
        try {
            if (marker.isDirectory || marker.mkdirs()) File(marker, "DO_NOT_DELETE").createNewFile()
            if (versions.isDirectory || versions.mkdirs()) File(versions, ".nomedia").createNewFile()
        } catch (e: IOException) {
            Log.w("FolderCheck", "Could not prepare $directory", e)
        }
    }
}
