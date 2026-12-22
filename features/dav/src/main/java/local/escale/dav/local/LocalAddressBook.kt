/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.local

import android.accounts.Account
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.mapping.contacts.Contact
import at.bitfire.synctools.storage.LocalStorageClient
import at.bitfire.synctools.storage.LocalStorageException
import at.bitfire.synctools.storage.contacts.AddressContract.GroupColumns
import at.bitfire.synctools.storage.contacts.AddressContract.RawContactColumns
import at.bitfire.synctools.storage.contacts.AddressContract.asSyncAdapter
import at.bitfire.synctools.storage.contacts.AndroidAddressBook
import at.bitfire.synctools.storage.contacts.AndroidContact
import at.bitfire.synctools.storage.contacts.AndroidGroup
import at.bitfire.synctools.storage.contacts.ContactsBatchOperation
import at.bitfire.synctools.vcard.GroupMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.util.logging.Logger

/**
 * An address book of ours in Android's contacts storage. Each needs an Android account of its own:
 * contacts belong to accounts, and Android knows no address books.
 */
internal class LocalAddressBook(
    context: Context,
    val account: Account,
    client: LocalStorageClient,
    val groupMethod: GroupMethod,
) : LocalCollection<LocalAddress> {

    private val logger get() = Logger.getLogger(javaClass.name)

    val ab = AndroidAddressBook(context, account, client, groupMethod)


    val includeGroups
        get() = groupMethod == GroupMethod.GROUP_VCARDS

    override var readOnly: Boolean by ab::readOnly

    var settings: ContentValues by ab::settings

    var syncState: ByteArray? by ab::syncState

    override var lastSyncState: SyncState?
        get() = syncState?.let { SyncState.fromString(String(it)) }
        set(state) {
            syncState = state?.toString()?.toByteArray()
        }


    /* operations on the collection (address book) itself */

    override suspend fun markNotDirty(flags: Int): Int =
        withContext(Dispatchers.IO) {
            val batch = ContactsBatchOperation(ab.client)
            ab.updateRawContactRows(
                contentValuesOf(RawContactColumns.FLAGS to flags),
                "${RawContacts.DIRTY}=0", null,
                batch
            )
            if (includeGroups)
                ab.updateGroups(contentValuesOf(GroupColumns.FLAGS to flags), "NOT ${Groups.DIRTY}", null, batch)

            batch.commit()
        }

    override suspend fun removeNotDirtyMarked(flags: Int): Int =
        withContext(Dispatchers.IO) {
            val batch = ContactsBatchOperation(ab.client)
            ab.deleteRawContacts(
                "NOT ${RawContacts.DIRTY} AND ${RawContactColumns.FLAGS}=?", arrayOf(flags.toString()),
                batch
            )
            if (includeGroups)
                ab.deleteGroups("NOT ${Groups.DIRTY} AND ${GroupColumns.FLAGS}=?", arrayOf(flags.toString()), batch)

            batch.commit()
        }

    /* operations on members (contacts/groups) */

    override suspend fun findByName(name: String): LocalAddress? {
        val result = findContact("${RawContactColumns.FILENAME}=?", arrayOf(name))
        return if (includeGroups)
            result ?: queryGroups("${GroupColumns.FILENAME}=?", arrayOf(name)).firstOrNull()
        else
            result
    }


    /**
     * Finds local contacts which have been deleted locally. (DELETED != 0).
     * @throws LocalStorageException on content provider errors
     */
    fun findDeletedContacts(): Flow<LocalContact> =
        ab.queryRawContactRows(RawContacts.DELETED, null).map { LocalContact(AndroidContact(ab, it)) }

    /**
     * Finds local groups which have been deleted locally. (DELETED != 0).
     * @throws LocalStorageException on content provider errors
     */
    fun findDeletedGroups(): Flow<LocalGroup> =
        ab.queryGroupRows(null, Groups.DELETED, null).map { LocalGroup(AndroidGroup(ab, it)) }

    /**
     * Finds local contacts/groups which have been deleted locally. (DELETED != 0).
     * @throws LocalStorageException on content provider errors
     */
    override fun findDeleted(): Flow<LocalAddress> =
        if (includeGroups)
            merge(findDeletedContacts(), findDeletedGroups())
        else
            findDeletedContacts()

    /**
     * Finds local contacts which have been changed locally (DIRTY != 0).
     * @throws LocalStorageException on content provider errors
     */
    fun findDirtyContacts(): Flow<LocalContact> =
        ab.queryRawContactRows(RawContacts.DIRTY, null).map { LocalContact(AndroidContact(ab, it)) }

    /**
     * Finds local groups which have been changed locally (DIRTY != 0).
     * @throws LocalStorageException on content provider errors
     */
    fun findDirtyGroups(): Flow<LocalGroup> =
        ab.queryGroupRows(null, Groups.DIRTY, null).map { LocalGroup(AndroidGroup(ab, it)) }

    /**
     * Finds local contacts/groups which have been changed locally (DIRTY != 0).
     * @throws LocalStorageException on content provider errors
     */
    override fun findDirty(): Flow<LocalAddress> =
        if (includeGroups)
            merge(findDirtyContacts(), findDirtyGroups())
        else
            findDirtyContacts()



    fun addContact(data: Contact, fileName: String?, eTag: String?, flags: Int): LocalContact {
        val androidContact = AndroidContact(ab, data, fileName, eTag, flags)
        androidContact.add()
        return LocalContact(androidContact)
    }

    fun addGroup(data: Contact, fileName: String?, eTag: String?, flags: Int): LocalGroup {
        val androidGroup = AndroidGroup(ab, data, fileName, eTag, flags)
        androidGroup.add()
        return LocalGroup(androidGroup)
    }

    private suspend fun findContact(where: String?, whereArgs: Array<String>?): LocalContact? =
        ab.queryRawContactRows(where, whereArgs).firstOrNull()?.let {
            LocalContact(AndroidContact(ab, it))
        }

    fun queryGroups(where: String?, whereArgs: Array<String>?): Flow<LocalGroup> =
        ab.queryGroupRows(null, where, whereArgs).map { LocalGroup(AndroidGroup(ab, it)) }

    @Throws(FileNotFoundException::class)
    fun findContactById(id: Long): LocalContact =
        ab.getRawContactRowOrNull("${RawContacts._ID}=?", arrayOf(id.toString()))
            ?.let { LocalContact(AndroidContact(ab, it)) }
            ?: throw FileNotFoundException()

    fun findContactByUid(uid: String): LocalContact? =
        ab.getRawContactRowOrNull("${RawContactColumns.UID}=?", arrayOf(uid))
            ?.let { LocalContact(AndroidContact(ab, it)) }

    @Throws(FileNotFoundException::class)
    fun findGroupById(id: Long): LocalGroup =
        ab.getGroupOrNull("${Groups._ID}=?", arrayOf(id.toString()))
            ?.let { LocalGroup(AndroidGroup(ab, it)) }
            ?: throw FileNotFoundException()


    fun getContactIdsByGroupMembership(groupId: Long): List<Long> = buildList {
        ab.client.query(
            ContactsContract.Data.CONTENT_URI.asSyncAdapter(), arrayOf(GroupMembership.RAW_CONTACT_ID),
            "(${GroupMembership.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID}=?)",
            arrayOf(GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()), null
        )?.use { cursor ->
            while (cursor.moveToNext())
                add(cursor.getLong(0))
        }
    }

    fun getContactUidFromId(contactId: Long): String? =
        ab.getRawContactRowOrNull("${RawContacts._ID}=?", arrayOf(contactId.toString()))
            ?.getAsString(RawContactColumns.UID)


    /* special group operations */

    /**
     * Processes all groups with pending memberships: applies them (if possible) to keep cached
     * memberships in sync.
     */
    suspend fun applyPendingMemberships() {
        logger.info("Assigning memberships of contact groups")

        queryGroups(
            "${Groups.ACCOUNT_TYPE}=? AND ${Groups.ACCOUNT_NAME}=?",
            arrayOf(account.type, account.name)
        ).collect { group ->
            val groupId = group.id!!
            val pendingMemberUids = group.androidGroup.pendingMemberships.toMutableSet()
            val batch = ContactsBatchOperation(ab.client)


            for (currentMemberId in getContactIdsByGroupMembership(groupId)) {
                val uid = getContactUidFromId(currentMemberId) ?: continue

                if (!pendingMemberUids.contains(uid)) {
                    logger.fine("$currentMemberId removed from group $groupId; removing group membership")
                    val currentMember = findContactById(currentMemberId)
                    currentMember.androidContact.removeGroupMemberships(batch)
                }

                pendingMemberUids -= uid
            }

            for (missingMemberUid in pendingMemberUids) {
                val missingMember = findContactByUid(missingMemberUid)
                if (missingMember == null) {
                    logger.warning("Group $groupId has member $missingMemberUid which is not found in the address book; ignoring")
                    continue
                }

                logger.fine("Assigning member $missingMember to group $groupId")
                missingMember.androidContact.addToGroup(batch, groupId)
            }

            batch.commit()
        }
    }

}
