/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav

import at.bitfire.dav4jvm.Property
import at.bitfire.dav4jvm.ktor.DavResource
import at.bitfire.dav4jvm.ktor.Response
import at.bitfire.dav4jvm.ktor.exception.DavException
import at.bitfire.dav4jvm.ktor.exception.GoneException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.NotFoundException
import at.bitfire.dav4jvm.ktor.exception.UnauthorizedException
import at.bitfire.dav4jvm.ktor.resolve
import at.bitfire.dav4jvm.ktor.responses
import at.bitfire.dav4jvm.ktor.toUrlOrNull
import at.bitfire.dav4jvm.ktor.withTrailingSlash
import at.bitfire.dav4jvm.property.caldav.CalDAV
import at.bitfire.dav4jvm.property.caldav.CalendarColor
import at.bitfire.dav4jvm.property.caldav.CalendarHomeSet
import at.bitfire.dav4jvm.property.caldav.CalendarTimezone
import at.bitfire.dav4jvm.property.caldav.CalendarTimezoneId
import at.bitfire.dav4jvm.property.caldav.CalendarUserAddressSet
import at.bitfire.dav4jvm.property.caldav.SupportedCalendarComponentSet
import at.bitfire.dav4jvm.property.carddav.AddressbookHomeSet
import at.bitfire.dav4jvm.property.carddav.CardDAV
import at.bitfire.dav4jvm.property.webdav.CurrentUserPrincipal
import at.bitfire.dav4jvm.property.webdav.CurrentUserPrivilegeSet
import at.bitfire.dav4jvm.property.webdav.DisplayName
import at.bitfire.dav4jvm.property.webdav.ResourceType
import at.bitfire.dav4jvm.property.webdav.WebDAV
import at.bitfire.synctools.icalendar.timezoneDefToTzId
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.flow.toList
import java.io.IOException

/** Finds the calendars, task lists and address books of an account, from any address of its server. */
internal class Discovery(private val client: HttpClient) {

    class Found(val homes: List<Url>, val collections: List<DavCollection>, val email: String?)

    /** Null when there is nothing at [base]. Fails when the login is wrong or the server cannot be reached. */
    suspend fun find(base: Url): Found? {
        val homes = linkedSetOf<Url>()
        val collections = linkedMapOf<String, DavCollection>()
        val principals = linkedSetOf<Url>()
        var failure: Exception? = null

        // The address itself may be anything: a collection, a home, a user's page or just the server.
        for (start in listOf(base, base.resolve("/.well-known/caldav"), base.resolve("/.well-known/carddav"), base.resolve("/"))) {
            if (start == null || (principals.isNotEmpty() && start != base)) continue
            try {
                for (response in ask(start, 0, *HOMES, *COLLECTION, WebDAV.CurrentUserPrincipal)) {
                    collections(response).forEach { collections[it.key] = it }
                    homes += homes(response)
                    response[CurrentUserPrincipal::class.java]?.href?.let { response.requestedUrl.resolve(it) }?.let { principals += it }
                }
            } catch (e: Exception) {
                failure = worst(failure, e)
            }
            if (homes.isNotEmpty()) break
        }
        var email: String? = null
        for (principal in principals) try {
            for (response in ask(principal, 0, *HOMES, CalDAV.CalendarUserAddressSet)) {
                homes += homes(response)
                email = email ?: response[CalendarUserAddressSet::class.java]?.hrefs
                    ?.firstOrNull { it.startsWith("mailto:", ignoreCase = true) }?.substring(7)?.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            failure = worst(failure, e)
        }
        for (home in homes) try {
            list(home).forEach { collections[it.key] = it }
        } catch (e: Exception) {
            failure = worst(failure, e)
        }
        if (collections.isEmpty()) failure?.let { throw it }
        return Found(homes.toList(), collections.values.toList(), email).takeIf { collections.isNotEmpty() || homes.isNotEmpty() }
    }

    /** The calendars, task lists and address books in a folder of them. */
    suspend fun list(home: Url): List<DavCollection> = ask(home, 1, *COLLECTION).filter { it.isSuccess() }.flatMap { collections(it) }

    /** Whether a collection that was not listed is really gone. */
    suspend fun isGone(url: Url): Boolean = try {
        ask(url, 0, WebDAV.ResourceType).all { collections(it).isEmpty() }
    } catch (e: HttpException) {
        e is NotFoundException || e is GoneException
    }

    private suspend fun ask(url: Url, depth: Int, vararg properties: Property.Name) =
        DavResource(client, url).propfind(depth, *properties).responses().toList()

    private fun homes(response: Response): List<Url> =
        (response[CalendarHomeSet::class.java]?.hrefs.orEmpty() + response[AddressbookHomeSet::class.java]?.hrefs.orEmpty())
            .mapNotNull { response.requestedUrl.resolve(it)?.withTrailingSlash() }

    /** A login that was refused says more than an address that was not there. */
    private fun worst(before: Exception?, now: Exception): Exception = when {
        now !is IOException && now !is HttpException && now !is DavException -> throw now
        now is UnauthorizedException || before == null || (now is IOException && before !is UnauthorizedException) -> now
        else -> before
    }

    private fun collections(response: Response): List<DavCollection> {
        val types = response[ResourceType::class.java]?.types ?: return emptyList()
        val holds = response[SupportedCalendarComponentSet::class.java]
        val kinds = when {
            CardDAV.Addressbook in types -> listOf(CollectionKind.AddressBook)
            // To the server a task list is a calendar for tasks. Without a word about it, a calendar takes both.
            CalDAV.Calendar in types -> listOfNotNull(
                CollectionKind.Calendar.takeIf { holds?.supportsEvents != false },
                CollectionKind.TaskList.takeIf { holds?.supportsTasks != false },
            )
            else -> return emptyList()
        }
        return kinds.map { collection(response, it) }
    }

    private fun collection(response: Response, kind: CollectionKind): DavCollection {
        val url = response.href.withTrailingSlash()
        return DavCollection(
            url = url.toString(),
            kind = kind,
            name = response[DisplayName::class.java]?.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: DavUtils.collectionName(url),
            color = response[CalendarColor::class.java]?.color,
            timeZone = response[CalendarTimezoneId::class.java]?.identifier
                ?: response[CalendarTimezone::class.java]?.vTimeZone?.let { timezoneDefToTzId(it) },
            readOnly = response[CurrentUserPrivilegeSet::class.java]?.mayWriteContent == false,
        )
    }

    companion object {
        private val HOMES = arrayOf(CalDAV.CalendarHomeSet, CardDAV.AddressbookHomeSet)
        private val COLLECTION = arrayOf(
            WebDAV.ResourceType, WebDAV.DisplayName, WebDAV.CurrentUserPrivilegeSet,
            CalDAV.CalendarColor, CalDAV.CalendarTimezone, CalDAV.CalendarTimezoneId, CalDAV.SupportedCalendarComponentSet,
        )

        /** The address of what someone typed: a server's name, an address, or an e-mail address. */
        fun address(typed: String): Url? {
            val text = typed.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val url = when {
                "://" in text -> text
                '@' in text -> "https://" + text.substringAfterLast('@')
                else -> "https://$text"
            }
            return url.toUrlOrNull()?.takeIf { it.host.isNotEmpty() && it.protocol.name in listOf("http", "https") }
        }
    }
}
