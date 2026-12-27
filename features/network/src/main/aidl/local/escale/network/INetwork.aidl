// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network;

/** What the launcher asks the network's process. The texts are JSON. */
interface INetwork {
    /** A NetworkState. */
    String state();

    /** A list of Event, newest first. */
    String events();

    void clearEvents();
}
