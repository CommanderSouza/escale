/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav.sync

import at.bitfire.dav4jvm.ktor.DavAddressBook
import at.bitfire.synctools.exception.InvalidResourceException
import at.bitfire.synctools.mapping.contacts.Contact
import at.bitfire.synctools.mapping.contacts.ContactReader
import at.bitfire.synctools.mapping.contacts.ContactWriter
import at.bitfire.synctools.vcard.GroupMethod
import at.bitfire.synctools.vcard.VCardParser
import ezvcard.VCardVersion
import ezvcard.util.DataUri
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import local.escale.dav.DavUtils
import local.escale.dav.DavUtils.extractFileName
import local.escale.dav.local.LocalAddress
import local.escale.dav.local.LocalAddressBook
import local.escale.dav.local.LocalContact
import local.escale.dav.local.LocalGroup
import local.escale.dav.local.LocalResource
import local.escale.dav.remote.CardDavCollection
import local.escale.dav.remote.WebDavCollection
import java.io.StringReader
import java.io.StringWriter
import java.util.UUID
import java.util.logging.Level

/** @param client fetches the pictures of contacts that are only linked */
internal class ContactsSync(
    override val local: LocalAddressBook,
    override val remote: CardDavCollection,
    private val client: HttpClient,
    full: Boolean,
) : CollectionSync<LocalAddress>(full) {

    private val groups = when (local.groupMethod) {
        GroupMethod.GROUP_VCARDS -> VCard4Strategy(local)
        GroupMethod.CATEGORIES -> CategoriesStrategy(local)
    }

    override suspend fun uploadDirty(capabilities: WebDavCollection.Capabilities): Boolean {
        groups.resolveLocalGroupChanges()
        if (!local.readOnly) groups.beforeUploadDirty()
        return super.uploadDirty(capabilities)
    }

    override suspend fun upload(resource: LocalAddress, capabilities: WebDavCollection.Capabilities): Upload {
        val contact = when (resource) {
            is LocalContact -> resource.androidContact.getContact()
            is LocalGroup -> resource.androidGroup.getContact()
            else -> throw IllegalArgumentException()
        }
        val uid = contact.uid ?: UUID.randomUUID().toString().also {
            contact.uid = it
            resource.updateUid(it)
        }
        val (type, version) = if (capabilities.supportsVCard4) DavAddressBook.MIME_VCARD4 to VCardVersion.V4_0
        else DavAddressBook.MIME_VCARD3_UTF8 to VCardVersion.V3_0
        val text = StringWriter().also { ContactWriter(contact, version, CalendarSync.PRODUCT).writeVCard(it) }.toString()
        return Upload(DavUtils.fileNameFromUid(uid, "vcf"), TextContent(text, type))
    }

    override suspend fun store(item: WebDavCollection.MultiGetItem) {
        val fileName = extractFileName(item.url)
        val contact = try {
            val card = VCardParser().parse(StringReader(item.content)) ?: return
            ContactReader.fromVCard(card, pictures)
        } catch (e: InvalidResourceException) {
            logger.log(Level.WARNING, "$fileName is not valid, leaving it out", e)
            return
        }
        groups.verifyContactBeforeSaving(contact)

        val copy = local.findByName(fileName)
        if (copy != null) {
            if (contact.group == copy is LocalGroup) {
                copy.update(contact, fileName, item.eTag, null, LocalResource.FLAG_REMOTELY_PRESENT)
                return
            }
            // A contact that became a group, or the other way around.
            copy.deleteLocal()
        }
        if (contact.group) local.addGroup(contact, fileName, item.eTag, LocalResource.FLAG_REMOTELY_PRESENT)
        else local.addContact(contact, fileName, item.eTag, LocalResource.FLAG_REMOTELY_PRESENT)
    }

    override suspend fun finish() = groups.postProcess()

    private val pictures = object : Contact.Downloader {
        override suspend fun download(url: String, accepts: String): ByteArray? = try {
            when {
                url.startsWith("data:", ignoreCase = true) -> DataUri.parse(url).data
                url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) ->
                    client.get(url).takeIf { it.status.isSuccess() }?.bodyAsBytes()
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Could not fetch a contact's picture", e)
            null
        }
    }
}
