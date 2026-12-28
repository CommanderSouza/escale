package de.mm20.launcher2.search

import android.util.Log
import de.mm20.launcher2.calculator.CalculatorRepository
import de.mm20.launcher2.data.customattrs.CustomAttributesRepository
import de.mm20.launcher2.data.customattrs.utils.withCustomLabels
import de.mm20.launcher2.profiles.Profile
import de.mm20.launcher2.profiles.ProfileManager
import de.mm20.launcher2.search.data.Calculator
import de.mm20.launcher2.search.data.UnitConverter
import de.mm20.launcher2.searchactions.SearchActionService
import de.mm20.launcher2.searchactions.actions.SearchAction
import de.mm20.launcher2.unitconverter.UnitConverterRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import local.escale.integrations.Calculation
import local.escale.integrations.Conversation
import local.escale.integrations.Mail
import local.escale.integrations.Integrations
import local.escale.integrations.MusicItem
import local.escale.integrations.Note
import local.escale.integrations.Photos
import local.escale.integrations.PrivateContact
import local.escale.integrations.VaultEntry
import local.escale.integrations.Video

interface SearchService {
    fun search(
        query: String,
        filters: SearchFilters,
        initialResults: SearchResults? = null,
    ): Flow<SearchResults>

    fun getAllApps(): Flow<AllAppsResults>
}

internal class SearchServiceImpl(
    private val appRepository: SearchableRepository<Application>,
    private val appShortcutRepository: SearchableRepository<AppShortcut>,
    private val calendarRepository: SearchableRepository<CalendarEvent>,
    private val contactRepository: SearchableRepository<Contact>,
    private val fileRepository: SearchableRepository<File>,
    private val articleRepository: SearchableRepository<Article>,
    private val locationRepository: SearchableRepository<Location>,
    private val unitConverterRepository: UnitConverterRepository,
    private val calculatorRepository: CalculatorRepository,
    private val websiteRepository: SearchableRepository<Website>,
    private val integrations: Integrations,
    private val searchActionService: SearchActionService,
    private val customAttributesRepository: CustomAttributesRepository,
    private val profileManager: ProfileManager,
) : SearchService {

    override fun search(
        query: String,
        filters: SearchFilters,
        initialResults: SearchResults?,
    ): Flow<SearchResults> = flow {
        supervisorScope {
            val results = MutableStateFlow(
                initialResults?.let {
                    it.copy(
                        apps = if (filters.apps) it.apps else null,
                        shortcuts = if (filters.shortcuts) it.shortcuts else null,
                        contacts = if (filters.contacts) it.contacts else null,
                        privateContacts = if (filters.contacts) it.privateContacts else null,
                        messages = if (filters.contacts) it.messages else null,
                        mail = if (filters.contacts) it.mail else null,
                        calendars = if (filters.events) it.calendars else null,
                        files = if (filters.files) it.files else null,
                        notes = if (filters.files) it.notes else null,
                        photos = if (filters.files) it.photos else null,
                        music = if (filters.files) it.music else null,
                        videos = if (filters.files) it.videos else null,
                        vault = if (filters.tools) it.vault else null,
                        calculators = if (filters.tools) it.calculators else null,
                        calculation = if (filters.tools) it.calculation else null,
                        unitConverters = if (filters.tools) it.unitConverters else null,
                        websites = if (filters.websites) it.websites else null,
                        wikipedia = if (filters.articles) it.wikipedia else null,
                        locations = if (filters.places) it.locations else null,
                    )
                }
                    ?: SearchResults())

            val customAttrResults = customAttributesRepository.search(query)
                .map { items ->
                    val apps = mutableListOf<Application>()
                    val shortcuts = mutableListOf<AppShortcut>()
                    val contacts = mutableListOf<Contact>()
                    val events = mutableListOf<CalendarEvent>()
                    val files = mutableListOf<File>()
                    val unitConverters = mutableListOf<UnitConverter>()
                    val websites = mutableListOf<Website>()
                    val wikipedia = mutableListOf<Article>()
                    val locations = mutableListOf<Location>()
                    val searchActions = mutableListOf<SearchAction>()
                    for (it in items) {
                        when (it) {
                            is Application -> if (filters.apps) apps.add(it)
                            is AppShortcut -> if (filters.shortcuts) shortcuts.add(it)
                            is Contact -> if (filters.contacts) contacts.add(it)
                            is CalendarEvent -> if (filters.events) events.add(it)
                            is File -> if (filters.files) files.add(it)
                            is UnitConverter -> if (filters.tools) unitConverters.add(it)
                            is Website -> if (filters.websites) websites.add(it)
                            is Article -> if (filters.articles) wikipedia.add(it)
                            is Location -> if (filters.places) locations.add(it)
                            is SearchAction -> searchActions.add(it)
                        }
                    }
                    SearchResults(
                        apps = apps,
                        shortcuts = shortcuts,
                        contacts = contacts,
                        calendars = events,
                        files = files,
                        unitConverters = unitConverters,
                        websites = websites,
                        wikipedia = wikipedia,
                        locations = locations,
                        searchActions = searchActions,
                    )
                }.shareIn(this, SharingStarted.WhileSubscribed(), 1)

            launch {
                searchActionService.search(query)
                    .collectLatest { r ->
                        results.update {
                            it.copy(searchActions = r)
                        }
                    }
            }
            if (filters.apps) {
                launch {
                    appRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { apps, customAttrs ->
                            if (customAttrs.apps != null) apps + customAttrs.apps
                            else apps
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(apps = r)
                            }
                        }
                }
            }
            if (filters.shortcuts) {
                launch {
                    appShortcutRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { shortcuts, customAttrs ->
                            if (customAttrs.shortcuts != null) shortcuts + customAttrs.shortcuts
                            else shortcuts
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(shortcuts = r)
                            }
                        }
                }
            }
            if (filters.contacts) {
                launch {
                    contactRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { contacts, customAttrs ->
                            if (customAttrs.contacts != null) contacts + customAttrs.contacts
                            else contacts
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(contacts = r)
                            }
                        }
                }
                launch {
                    val contacts = if (query.trim().length < 2) emptyList() else integrations.searchPrivateContacts(query)
                    results.update { it.copy(privateContacts = contacts) }
                }
                launch {
                    val messages = if (query.trim().length < 2) emptyList() else integrations.searchMessages(query)
                    results.update { it.copy(messages = messages) }
                }
                launch {
                    val mail = if (query.trim().length < 2) emptyList() else integrations.searchMail(query)
                    results.update { it.copy(mail = mail) }
                }
            }
            if (filters.events) {
                launch {
                    calendarRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { calendars, customAttrs ->
                            if (customAttrs.calendars != null) calendars + customAttrs.calendars
                            else calendars
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(calendars = r)
                            }
                        }
                }
            }
            if (filters.tools) {
                launch {
                    calculatorRepository.search(query).collectLatest { r ->
                        results.update {
                            it.copy(calculators = r?.let { listOf(it) }
                                ?: listOf())
                        }
                    }
                }
                launch {
                    calculatorRepository.enabled.collectLatest { enabled ->
                        val calculation = if (!enabled || query.trim().length < 2) null else integrations.calculate(query)
                        results.update { it.copy(calculation = calculation) }
                    }
                }
                launch {
                    unitConverterRepository.search(query)
                        .collectLatest { r ->
                            results.update {
                                it.copy(unitConverters = r?.let { listOf(it) }
                                    ?: listOf())
                            }
                        }
                }
            }
            if (filters.websites) {
                launch {
                    websiteRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { websites, customAttrs ->
                            if (customAttrs.websites != null) websites + customAttrs.websites
                            else websites
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(websites = r)
                            }
                        }
                }
            }
            if (filters.articles) {
                launch {
                    delay(750)
                    articleRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { articles, customAttrs ->
                            if (customAttrs.wikipedia != null) articles + customAttrs.wikipedia
                            else articles
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(wikipedia = r)
                            }
                        }
                }
            }
            if (filters.places) {
                launch {
                    delay(250)
                    locationRepository.search(query, filters.allowNetwork)
                        .combine(customAttrResults) { locations, customAttrs ->
                            if (customAttrs.locations != null) locations + customAttrs.locations
                            else locations
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(locations = r)
                            }
                        }
                }
            }
            if (filters.tools) {
                launch {
                    val vault = if (query.trim().length < 2) emptyList() else integrations.searchVault(query)
                    results.update { it.copy(vault = vault) }
                }
            }
            if (filters.files) {
                launch {
                    val notes = if (query.trim().length < 2) emptyList() else integrations.searchNotes(query)
                    results.update { it.copy(notes = notes) }
                }
                launch {
                    val photos = if (query.trim().length < 2) null else integrations.searchPhotos(query)
                    results.update { it.copy(photos = photos) }
                }
                launch {
                    val music = if (query.trim().length < 2) emptyList() else integrations.searchMusic(query)
                    results.update { it.copy(music = music) }
                }
                launch {
                    val videos = if (query.trim().length < 2) emptyList() else integrations.searchVideos(query)
                    results.update { it.copy(videos = videos) }
                }
                launch {
                    fileRepository.search(
                        query,
                        filters.allowNetwork
                    )
                        .combine(customAttrResults) { files, customAttrs ->
                            if (customAttrs.files != null) files + customAttrs.files
                            else files
                        }
                        .withCustomLabels(customAttributesRepository)
                        .collectLatest { r ->
                            results.update {
                                it.copy(files = r)
                            }
                        }
                }
            }
            emitAll(results)
        }
    }

    override fun getAllApps(): Flow<AllAppsResults> {
        return profileManager.profiles.flatMapLatest { profiles ->
            val standardProfile = profiles.find { it.type == Profile.Type.Personal }
            val workProfile = profiles.find { it.type == Profile.Type.Work }
            val privateSpace = profiles.find { it.type == Profile.Type.Private }
            appRepository.search("", false)
                .withCustomLabels(customAttributesRepository)
                .map { apps ->
                    val standardProfileApps = mutableListOf<Application>()
                    val workProfileApps = mutableListOf<Application>()
                    val privateSpaceApps = mutableListOf<Application>()
                    for (app in apps) {
                        when {
                            standardProfile != null && app.user == standardProfile.userHandle -> standardProfileApps.add(
                                app
                            )

                            workProfile != null && app.user == workProfile.userHandle -> workProfileApps.add(
                                app
                            )

                            privateSpace != null && app.user == privateSpace.userHandle -> privateSpaceApps.add(
                                app
                            )

                            else -> {
                                Log.w(
                                    "MM20",
                                    "App ${app.label} does not belong to any known profile. Ignoring."
                                )
                            }
                        }
                    }

                    AllAppsResults(
                        standardProfileApps = standardProfileApps.sorted(),
                        workProfileApps = workProfileApps.sorted(),
                        privateSpaceApps = privateSpaceApps.sorted(),
                    )
                }
        }
    }
}

data class SearchResults(
    val apps: List<Application>? = null,
    val shortcuts: List<AppShortcut>? = null,
    val contacts: List<Contact>? = null,
    /** Contacts that only the app Contacts has; like notes, they cannot be pinned or renamed. */
    val privateContacts: List<PrivateContact>? = null,
    /** Conversations and messages in Messages; they open there, and cannot be pinned or renamed. */
    val messages: List<Conversation>? = null,
    /** Mail in Courrier, on the same terms. */
    val mail: List<Mail>? = null,
    val calendars: List<CalendarEvent>? = null,
    val files: List<File>? = null,
    /** Notes in Carnet; they open there, and cannot be pinned or renamed. */
    val notes: List<Note>? = null,
    /** Photos and folders in Gallery, on the same terms. */
    val photos: Photos? = null,
    /** Artists, albums, playlists and songs in Music, on the same terms. */
    val music: List<MusicItem>? = null,
    /** Videos in Video, on the same terms. */
    val videos: List<Video>? = null,
    /** Names from the vault in Coffret; like notes, they cannot be pinned or renamed. */
    val vault: List<VaultEntry>? = null,
    val calculators: List<Calculator>? = null,
    /** The answer of the app Calculator, shown instead of [calculators]. */
    val calculation: Calculation? = null,
    val unitConverters: List<UnitConverter>? = null,
    val websites: List<Website>? = null,
    val wikipedia: List<Article>? = null,
    val locations: List<Location>? = null,
    val searchActions: List<SearchAction>? = null,
)

data class AllAppsResults(
    val standardProfileApps: List<Application>,
    val workProfileApps: List<Application>,
    val privateSpaceApps: List<Application>,
)

fun SearchResults.toList(): List<Searchable> {
    return listOfNotNull(
        apps,
        shortcuts,
        contacts,
        calendars,
        files,
        calculators,
        unitConverters,
        websites,
        wikipedia,
        searchActions,
    ).flatten()
}