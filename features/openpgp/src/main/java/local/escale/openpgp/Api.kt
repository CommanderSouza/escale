// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

/** The names of the OpenPGP API (org.openintents.openpgp, version 12), as far as Escale answers them. */
internal object Api {
    private const val ACTION = "org.openintents.openpgp.action."
    const val CHECK_PERMISSION = ACTION + "CHECK_PERMISSION"
    const val SIGN = ACTION + "SIGN"
    const val CLEARTEXT_SIGN = ACTION + "CLEARTEXT_SIGN"
    const val DETACHED_SIGN = ACTION + "DETACHED_SIGN"
    const val ENCRYPT = ACTION + "ENCRYPT"
    const val SIGN_AND_ENCRYPT = ACTION + "SIGN_AND_ENCRYPT"
    const val QUERY_AUTOCRYPT_STATUS = ACTION + "QUERY_AUTOCRYPT_STATUS"
    const val DECRYPT_VERIFY = ACTION + "DECRYPT_VERIFY"
    const val GET_SIGN_KEY_ID = ACTION + "GET_SIGN_KEY_ID"
    const val GET_KEY_IDS = ACTION + "GET_KEY_IDS"
    const val GET_KEY = ACTION + "GET_KEY"
    const val UPDATE_AUTOCRYPT_PEER = ACTION + "UPDATE_AUTOCRYPT_PEER"

    const val EXTRA_ASCII_ARMOR = "ascii_armor"
    const val EXTRA_USER_ID = "user_id"
    const val EXTRA_USER_IDS = "user_ids"
    const val EXTRA_KEY_ID = "key_id"
    const val EXTRA_KEY_IDS = "key_ids"
    const val EXTRA_SIGN_KEY_ID = "sign_key_id"
    const val EXTRA_FILENAME = "original_filename"
    const val EXTRA_COMPRESSION = "enable_compression"
    const val EXTRA_OPPORTUNISTIC = "opportunistic"
    const val EXTRA_MINIMIZE = "minimize"
    const val EXTRA_MINIMIZE_USER_ID = "minimize_user_id"
    const val EXTRA_SIGNATURE = "detached_signature"
    const val EXTRA_SENDER = "sender_address"
    const val EXTRA_PEER_ID = "autocrypt_peer_id"
    const val EXTRA_PEER_UPDATE = "autocrypt_peer_update"
    const val EXTRA_PEER_GOSSIP = "autocrypt_peer_gossip_updates"

    const val RESULT_CODE = "result_code"
    const val ERROR = 0
    const val SUCCESS = 1
    const val ASK_USER = 2
    const val RESULT_ERROR = "error"
    const val RESULT_INTENT = "intent"
    const val RESULT_SIGNATURE = "detached_signature"
    const val RESULT_MICALG = "signature_micalg"
    const val RESULT_CHECK = "signature"
    const val RESULT_DECRYPTION = "decryption"
    const val RESULT_METADATA = "metadata"
    const val RESULT_KEYS_CONFIRMED = "keys_confirmed"
    const val RESULT_AUTOCRYPT = "autocrypt_status"
}
