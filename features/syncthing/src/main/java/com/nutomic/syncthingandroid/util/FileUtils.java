package com.nutomic.syncthingandroid.util;

import android.os.Environment;

import java.io.File;
import java.io.IOException;

/**
 * Escale: the parts of Syncthing-Fork's FileUtils that the service needs.
 */
public class FileUtils {

    private FileUtils() {
    }

    /**
     * Deletes a directory recursively.
     */
    public static boolean deleteDirectoryRecursively(File dir) throws IOException {
        if (dir == null || !dir.exists()) return false;
        if (dir.isFile()) return dir.delete();

        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                deleteDirectoryRecursively(entry);
            }
        }
        return dir.delete();
    }

    /**
     * Expands the "~" path.
     * Equals SyncthingRunnable env "HOME"
     * Result: e.g. /storage/emulated/0/syncthing
     */
    public static String getSyncthingTildeAbsolutePath() {
        return FileUtils.getInternalStorageRootAbsolutePath() + "/syncthing";
    }

    private static String getInternalStorageRootAbsolutePath() {
        return Environment.getExternalStorageDirectory().getAbsolutePath();
    }
}
