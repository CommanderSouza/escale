package com.nutomic.syncthingandroid.util;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

/**
 * Escale: only the checks, the settings screens ask for permissions.
 */
public class PermissionUtil {

    private PermissionUtil() {
    }

    public static boolean haveStoragePermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            int permissionState = ContextCompat.checkSelfPermission(context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return permissionState == PackageManager.PERMISSION_GRANTED;
        }
        return Environment.isExternalStorageManager();
    }
}
