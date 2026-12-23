// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku;

/** What Escale does with Shizuku's rights, and nothing else. Every answer is null, or what went wrong. */
interface IHelper {
    /** Shizuku calls this when the helper has to go. */
    void destroy() = 16777114;
    String lockScreen() = 1;
    String grant(String permission) = 2;
    /** An app operation, for what Android grants on a page of its own. */
    String allow(String operation) = 3;
    String listenToNotifications(String service) = 4;
    String turnOnAccessibility(String service) = 5;
    String setAssistant(String packageName) = 6;
    String freeze(String packageName, boolean frozen) = 7;
}
