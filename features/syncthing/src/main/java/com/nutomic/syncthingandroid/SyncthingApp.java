package com.nutomic.syncthingandroid;

import android.content.Context;
import android.content.SharedPreferences;

import com.nutomic.syncthingandroid.service.NotificationHandler;

import local.escale.syncthing.SyncthingAccent;

/**
 * Escale: what Syncthing-Fork's application class and its Dagger module gave to the service.
 * Nothing is created until Syncthing is used.
 */
public final class SyncthingApp {

    /** Syncthing's own file, apart from Escale's and left out of every backup. */
    public static final String PREFERENCES = "syncthing";

    private static NotificationHandler sNotificationHandler;

    private SyncthingApp() {
    }

    public static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public static synchronized NotificationHandler notifications(Context context) {
        if (sNotificationHandler == null) {
            Context app = context.getApplicationContext();
            sNotificationHandler = new NotificationHandler(app, preferences(app));
        }
        return sNotificationHandler;
    }

    /** Escale's primary colour, for the notifications. */
    public static int accent() {
        return SyncthingAccent.color();
    }
}
