/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.local

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract.RawContacts
import android.provider.ContactsContract.RawContacts.getContactLookupUri
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.mapping.contacts.Contact
import at.bitfire.synctools.storage.contacts.AddressContract.RawContactColumns
import at.bitfire.synctools.storage.contacts.AndroidContact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

internal class LocalContact(
    val androidContact: AndroidContact
) : LocalAddress {

    override val id: Long?
        get() = androidContact.id

    override val fileName: String?
        get() = androidContact.fileName

    override val eTag: String?
        get() = androidContact.eTag

    override val flags: Int
        get() = androidContact.flags

    override val scheduleTag: String?
        get() = null


    override suspend fun clearDirty(fileName: Optional<String>, eTag: String?, scheduleTag: String?) {
        if (scheduleTag != null)
            throw IllegalArgumentException("Contacts must not have a Schedule-Tag")

        val values = ContentValues(4)
        if (fileName.isPresent)
            values.put(RawContactColumns.FILENAME, fileName.get())
        values.put(RawContactColumns.ETAG, eTag)
        values.put(RawContacts.DIRTY, 0)

        withContext(Dispatchers.IO) {
            androidContact.update(values)
        }

        if (fileName.isPresent)
            androidContact.fileName = fileName.get()
        androidContact.eTag = eTag
    }

    override fun update(data: Contact, fileName: String?, eTag: String?, scheduleTag: String?, flags: Int) {
        androidContact.fileName = fileName
        androidContact.eTag = eTag
        androidContact.flags = flags

        // processes androidContact.{fileName, eTag, flags} and resets DIRTY flag
        androidContact.update(data)
    }

    override suspend fun updateFlags(flags: Int) {
        val values = contentValuesOf(RawContactColumns.FLAGS to flags)
        withContext(Dispatchers.IO) {
            androidContact.update(values)
        }
        androidContact.flags = flags
    }

    override suspend fun updateSequence(sequence: Int) = throw NotImplementedError()

    override suspend fun updateUid(uid: String) {
        val values = contentValuesOf(RawContactColumns.UID to uid)
        withContext(Dispatchers.IO) {
            androidContact.update(values)
        }
    }

    override suspend fun deleteLocal() {
        withContext(Dispatchers.IO) {
            androidContact.delete()
        }
    }

    override suspend fun resetDeleted() {
        withContext(Dispatchers.IO) {
            androidContact.update(contentValuesOf(RawContacts.DELETED to 0))
        }
    }

}
