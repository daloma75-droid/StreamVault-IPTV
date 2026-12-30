package com.streamvault.app.startup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.streamvault.data.preferences.PreferencesRepository
import com.streamvault.domain.model.Category
import com.streamvault.domain.model.ContentType
import com.streamvault.domain.repository.ChannelRepository
import com.streamvault.domain.repository.MovieRepository
import com.streamvault.domain.repository.ProviderRepository
import com.streamvault.domain.repository.SeriesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LanguageSection(
    val type: ContentType,
    val options: List<CategoryLanguage>,
    /** Null shows every language. */
    val selected: CategoryLanguage?,
)

data class LanguageStartupState(
    val sections: List<LanguageSection> = emptyList(),
    val dismissed: Boolean = false,
)

@HiltViewModel
class LanguageStartupViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val providerRepository: ProviderRepository,
    private val channelRepository: ChannelRepository,
    private val movieRepository: MovieRepository,
    private val seriesRepository: SeriesRepository,
    private val preferences: PreferencesRepository,
) : ViewModel() {
    private val store = context.getSharedPreferences("language_filter", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(LanguageStartupState())
    val state = _state.asStateFlow()

    private var providerId = 0L
    private var categories: Map<ContentType, List<Category>> = emptyMap()

    init {
        viewModelScope.launch {
            providerRepository.getActiveProvider()
                .filterNotNull()
                .map { it.id }
                .distinctUntilChanged()
                .collectLatest { id ->
                    combine(
                        channelRepository.getCategories(id),
                        movieRepository.getCategories(id),
                        seriesRepository.getCategories(id),
                    ) { live, movies, series ->
                        mapOf(
                            ContentType.LIVE to live.filter { !it.isVirtual && it.id != ChannelRepository.ALL_CHANNELS_ID },
                            ContentType.MOVIE to movies.filter { !it.isVirtual },
                            ContentType.SERIES to series.filter { !it.isVirtual },
                        )
                    }
                        .distinctUntilChanged { old, new ->
                            old.mapValues { (_, list) -> list.map { it.id to it.name } } ==
                                new.mapValues { (_, list) -> list.map { it.id to it.name } }
                        }
                        .collect { loaded ->
                            mutex.withLock {
                                providerId = id
                                categories = loaded
                                val sections = loaded.map { (type, list) ->
                                    val options = list.mapNotNull { CategoryLanguage.detect(it.name) }
                                        .distinct().sortedBy { it.ordinal }
                                    LanguageSection(type, options, saved(type)?.takeIf { it in options })
                                }
                                _state.update { it.copy(sections = sections) }
                                // New categories from a sync follow the saved choice too.
                                sections.forEach { apply(it.type, it.selected) }
                            }
                        }
                }
        }
    }

    fun select(type: ContentType, language: CategoryLanguage?) {
        _state.update { current ->
            current.copy(sections = current.sections.map { if (it.type == type) it.copy(selected = language) else it })
        }
    }

    fun confirm() {
        val chosen = _state.value.sections
        _state.update { it.copy(dismissed = true) }
        viewModelScope.launch {
            mutex.withLock {
                chosen.forEach { section ->
                    store.edit().putString(choiceKey(section.type), section.selected?.name).apply()
                    apply(section.type, section.selected)
                }
            }
        }
    }

    private fun saved(type: ContentType): CategoryLanguage? =
        store.getString(choiceKey(type), null)?.let { name -> CategoryLanguage.entries.firstOrNull { it.name == name } }

    private fun choiceKey(type: ContentType) = "choice_${providerId}_${type.name}"

    /** Hides the categories of other languages and keeps the ones the user hid by hand. */
    private suspend fun apply(type: ContentType, language: CategoryLanguage?) {
        val autoKey = "auto_${providerId}_${type.name}"
        val previous = store.getStringSet(autoKey, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        val auto = if (language == null) {
            emptySet()
        } else {
            categories[type].orEmpty()
                .filter { CategoryLanguage.detect(it.name) != language }
                .map { it.id }.toSet()
        }
        if (auto.isNotEmpty() || previous.isNotEmpty()) {
            val current = preferences.getHiddenCategoryIds(providerId, type).first()
            preferences.setHiddenCategoryIds(providerId, type, current - previous + auto)
            store.edit().putStringSet(autoKey, auto.map { it.toString() }.toSet()).apply()
        }
        if (type == ContentType.LIVE) applyAllChannels(language != null)
    }

    // "All channels" ignores hidden categories, so it is turned off while a live language is chosen.
    private suspend fun applyAllChannels(filtering: Boolean) {
        if (filtering && preferences.showAllChannelsCategory.first()) {
            store.edit().putBoolean("restore_all_channels", true).apply()
            preferences.setShowAllChannelsCategory(false)
        } else if (!filtering && store.getBoolean("restore_all_channels", false)) {
            store.edit().remove("restore_all_channels").apply()
            preferences.setShowAllChannelsCategory(true)
        }
    }
}
