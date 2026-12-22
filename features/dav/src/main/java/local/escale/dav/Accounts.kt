package local.escale.dav

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import at.bitfire.synctools.util.setAndVerifyUserData

/**
 * The Android accounts behind ours: one for each [DavAccount], which owns the calendars and keeps the
 * password, one for each address book, and one for all subscriptions.
 */
internal class Accounts(private val context: Context) {
    private val manager = AccountManager.get(context)
    private val davType = context.getString(R.string.dav_account_type)
    private val bookType = context.getString(R.string.dav_book_account_type)
    private val icsType = context.getString(R.string.ics_account_type)

    fun of(account: DavAccount) = Account(account.name, davType)

    fun exists(account: DavAccount) = of(account) in manager.getAccountsByType(davType)

    /** False when Android refuses, as when another app has our account type. */
    fun create(account: DavAccount, password: String): Boolean {
        if (!manager.addAccountExplicitly(of(account), password, null)) return false
        syncOnChange(of(account), CalendarContract.AUTHORITY)
        return true
    }

    fun password(account: DavAccount): String? = manager.getPassword(of(account))

    fun setPassword(account: DavAccount, password: String) = manager.setPassword(of(account), password)

    fun remove(account: DavAccount) {
        books(account).values.forEach { manager.removeAccountExplicitly(it) }
        manager.removeAccountExplicitly(of(account))
    }

    // ---- Address books ----

    /** The account's address books by the address of their collection. */
    fun books(account: DavAccount): Map<String, Account> = manager.getAccountsByType(bookType)
        .filter { manager.getUserData(it, OWNER) == account.id }
        .mapNotNull { book -> manager.getUserData(book, URL)?.let { it to book } }.toMap()

    fun createBook(account: DavAccount, collection: DavCollection): Account? {
        // Some characters break the contacts storage's queries.
        val name = "${collection.name} (${account.name})".filterNot { it.isISOControl() || it in "`'\"" }
        val taken = manager.getAccountsByType(bookType).map { it.name }
        val book = Account(generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { it !in taken }, bookType)
        if (!manager.addAccountExplicitly(book, null, Bundle().apply { putString(OWNER, account.id); putString(URL, collection.url) })) return null
        // Android sometimes loses what an account is created with.
        manager.setAndVerifyUserData(book, OWNER, account.id)
        manager.setAndVerifyUserData(book, URL, collection.url)
        syncOnChange(book, ContactsContract.AUTHORITY)
        return book
    }

    /** Also deletes its contacts: Android does that with an account. */
    fun removeBook(book: Account) = manager.removeAccountExplicitly(book)

    /** Removes address books whose account is gone, as when it was removed in Android's settings. */
    fun removeStrayBooks(accounts: List<DavAccount>) = manager.getAccountsByType(bookType)
        .filter { book -> accounts.none { it.id == manager.getUserData(book, OWNER) } }
        .forEach { manager.removeAccountExplicitly(it) }

    /** Whose changes these are, for the sync adapter. */
    fun ownerOf(account: Account, accounts: List<DavAccount>): DavAccount? = when (account.type) {
        davType -> accounts.find { it.name == account.name }
        bookType -> manager.getUserData(account, OWNER).let { id -> accounts.find { it.id == id } }
        else -> null
    }

    // ---- Subscriptions ----

    fun isSubscriptions(account: Account) = account.type == icsType

    fun subscriptions(create: Boolean): Account? {
        manager.getAccountsByType(icsType).firstOrNull()?.let { return it }
        if (!create) return null
        val account = Account(context.getString(R.string.dav_subscriptions), icsType)
        return account.takeIf { manager.addAccountExplicitly(it, null, null) }
    }

    fun removeSubscriptions() {
        subscriptions(false)?.let { manager.removeAccountExplicitly(it) }
    }

    /** Lets Android call the sync adapter when a calendar or contact is edited. The regular syncs are WorkManager's. */
    private fun syncOnChange(account: Account, authority: String) {
        ContentResolver.setIsSyncable(account, authority, 1)
        ContentResolver.setSyncAutomatically(account, authority, true)
        ContentResolver.getPeriodicSyncs(account, authority).forEach { ContentResolver.removePeriodicSync(account, authority, it.extras) }
    }

    private companion object {
        const val OWNER = "account"
        const val URL = "url"
    }
}
