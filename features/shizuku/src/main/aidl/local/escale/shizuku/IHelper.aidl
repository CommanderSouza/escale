// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku;

/** What Escale does with Shizuku's rights, and nothing else. An answer is null or what went wrong, unless it says otherwise. */
interface IHelper {
    /** Shizuku calls this when the helper has to go. */
    void destroy() = 16777114;
    String lockScreen() = 1;
    String grant(String permission) = 2;
    /** An app operation, for what Android grants on a page of its own. */
    String allow(String operation) = 3;
    String listenToNotifications(String service) = 4;
    String setAssistant(String packageName) = 6;
    String freeze(String packageName, boolean frozen) = 7;
    String recents() = 8;
    /** Uninstalls an app; one that came with the phone is only taken away from this user. */
    String remove(String packageName) = 9;
    /** Brings back an app that came with the phone. */
    String restore(String packageName) = 10;
    /** Whether an app may work in the background, and whether battery saving leaves it alone. */
    String background(String packageName, boolean allowed, boolean unrestricted) = 11;
    /** Ends an app and all it is doing, until something opens it again. */
    String stop(String packageName) = 13;
    /** Like grant, for another app. Android says nothing when it keeps a permission as it is. */
    String permit(String packageName, String permission, boolean granted) = 14;
    /** Deletes what an app keeps: accounts, settings, files of its own. */
    String clear(String packageName) = 15;
    /** Empties the caches of all apps. */
    String clearCaches() = 16;
    /** Turns a part of the phone on or off: wifi, mobile, bluetooth, airplane, nfc, location, saver or night. */
    String turn(String part, boolean on) = 17;
    /** Turns the screen on. */
    String wake() = 18;
    /** Saves a picture of the screen, as a new file in a folder that everyone can see. */
    String screenshot(String file) = 19;
    /** Restarts the phone, or turns it off. */
    String restart(boolean off) = 20;
    /** Lets Escale change Do Not Disturb. */
    String allowQuiet() = 21;
    /** Answers with the apps that Android itself keeps out of battery saving, one a line. */
    String exempted() = 12;
}
