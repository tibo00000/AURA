package com.aura.music.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.repository.SearchRepository
import com.aura.music.data.repository.HybridSearchResult
import com.aura.music.data.repository.BestMatchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI State for the Search screen.
 */
data class SearchUiState(
    val query: String = "",
    val selectedTab: Int = 0,
    val isLoadingFullSearch: Boolean = false,
    val currentFullSearchResult: HybridSearchResult? = null,
    val localSuggestions: HybridSearchResult? = null, // Used during typing (3+ chars)
    val recentQueries: List<String> = emptyList(), // Recent searches shown at startup
    val showLocalSuggestionsDropdown: Boolean = false,
    val errorMessage: String? = null
) {
    /**
     * Determine which result to display:
     * - During typing with 3+ chars: show local suggestions
     * - After submit/validation: show full hybrid results
     */
    val displayResult: HybridSearchResult?
        get() = currentFullSearchResult ?: localSuggestions

    /**
     * Is the search complete and showing results
     */
    val isSearchComplete: Boolean
        get() = currentFullSearchResult != null && !isLoadingFullSearch

    /**
     * Should show the suggestions dropdown
     */
    val shouldShowSuggestions: Boolean
        get() = !isLoadingFullSearch && !isSearchComplete && showLocalSuggestionsDropdown && query.length >= 3
}

/**
 * ViewModel for the Search screen.
 * Manages query state, local suggestions, and hybrid search orchestration.
 */
class SearchViewModel(
    private val searchRepository: SearchRepository,
    private val enrichmentRepository: com.aura.music.data.repository.EnrichmentRepository,
    private val appContext: android.content.Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _togglingTrackIds = MutableStateFlow<Set<String>>(emptySet())

    init {
        // Load recent queries on startup
        loadRecentQueries()
    }

    private var suggestionsJob: kotlinx.coroutines.Job? = null

    /**
     * Load recent queries and display them.
     */
    private fun loadRecentQueries() {
        viewModelScope.launch {
            try {
                val recentList = withContext(Dispatchers.IO) {
                    searchRepository.getRecentQueries(10)
                }
                _uiState.update { state -> state.copy(recentQueries = recentList) }
            } catch (e: Exception) {
                // Silent failure - no recent queries available
            }
        }
    }

    /**
     * Update the search query and refresh suggestions if 3+ characters.
     */
    fun updateQuery(newQuery: String) {
        _uiState.update { state -> state.copy(query = newQuery) }

        if (newQuery.length >= 3) {
            loadLocalSuggestions(newQuery)
            _uiState.update { state -> state.copy(showLocalSuggestionsDropdown = true) }
        } else {
            suggestionsJob?.cancel()
            _uiState.update { state ->
                state.copy(
                    showLocalSuggestionsDropdown = false,
                    localSuggestions = null
                )
            }
        }
    }

    fun selectTab(index: Int) {
        _uiState.update { state -> state.copy(selectedTab = index) }
    }

    /**
     * Clear the search query and reset state.
     */
    fun clearQuery() {
        suggestionsJob?.cancel()
        _uiState.update { state ->
            state.copy(
                query = "",
                showLocalSuggestionsDropdown = false,
                localSuggestions = null,
                currentFullSearchResult = null,
                errorMessage = null
            )
        }
    }

    /**
     * Perform a full hybrid search (local + online).
     * Called on keyboard validation or search button press.
     */
    fun submitSearch() {
        val query = _uiState.value.query.trim()
        if (query.length < 3) {
            _uiState.update { state ->
                state.copy(errorMessage = "Minimum 3 characters required")
            }
            return
        }

        loadHybridSearch(query)
    }

    private var localRefreshJob: kotlinx.coroutines.Job? = null
    private var localRefreshGeneration = 0L

    fun refreshDisplayedLocalResults() {
        localRefreshJob?.cancel()
        val generation = ++localRefreshGeneration
        val state = _uiState.value
        val query = state.query.trim().takeIf { it.length >= 3 } ?: state.currentFullSearchResult?.query ?: return
        if (query.length < 3) return
        localRefreshJob = viewModelScope.launch {
            try {
                val refreshed = withContext(Dispatchers.IO) { searchRepository.getLocalSuggestions(query) }
                _uiState.update { current ->
                    if (generation != localRefreshGeneration) return@update current
                    val full = current.currentFullSearchResult
                    val suggestions = current.localSuggestions
                    current.copy(
                        currentFullSearchResult = if (full?.query == query) full.copy(
                            localTracks = refreshed.localTracks, localArtists = refreshed.localArtists, localAlbums = refreshed.localAlbums,
                        ) else full,
                        localSuggestions = if (suggestions?.query == query) suggestions.copy(
                            localTracks = refreshed.localTracks, localArtists = refreshed.localArtists, localAlbums = refreshed.localAlbums,
                        ) else suggestions,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the current results during a temporary local read failure. */ }
        }
    }

    /**
     * Load suggestions (local + online if allowed) for display during typing.
     */
    private fun loadLocalSuggestions(query: String) {
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            kotlinx.coroutines.delay(150L)
            try {
                val settings = withContext(Dispatchers.IO) { searchRepository.getSettings() }
                val onlineSearchEnabled = settings?.onlineSearchEnabled ?: true
                val networkPolicy = settings?.onlineSearchNetworkPolicy ?: "wifi_only"

                val result = withContext(Dispatchers.IO) {
                    searchRepository.getSuggestions(
                        query = query,
                        onlineSearchEnabled = onlineSearchEnabled,
                        networkPolicy = networkPolicy,
                        context = appContext
                    )
                }
                _uiState.update { state -> state.copy(localSuggestions = result) }
            } catch (e: Exception) {
                // Silent failure for suggestions - show nothing if error
            }
        }
    }

    /**
     * Load hybrid search results (local + online).
     */
    private fun loadHybridSearch(query: String) {
        _uiState.update { state ->
            state.copy(
                isLoadingFullSearch = true,
                showLocalSuggestionsDropdown = false,
                currentFullSearchResult = null,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val settings = withContext(Dispatchers.IO) { searchRepository.getSettings() }
                val onlineSearchEnabled = settings?.onlineSearchEnabled ?: true
                val networkPolicy = settings?.onlineSearchNetworkPolicy ?: "wifi_only"

                val result = withContext(Dispatchers.IO) {
                    searchRepository.hybridSearch(
                        query = query,
                        onlineSearchEnabled = onlineSearchEnabled,
                        networkPolicy = networkPolicy,
                        context = appContext
                    )
                }
                // Persist the query and refresh the recents list
                withContext(Dispatchers.IO) {
                    searchRepository.saveRecentSearch(query)
                }
                loadRecentQueries()

                val currentTab = _uiState.value.selectedTab
                val targetTab = if (currentTab == 0 &&
                    result.localTracks.isEmpty() &&
                    result.localArtists.isEmpty() &&
                    result.localAlbums.isEmpty() &&
                    result.onlineTracks.isNotEmpty()
                ) {
                    1
                } else {
                    currentTab
                }

                _uiState.update { state ->
                    state.copy(
                        currentFullSearchResult = result,
                        selectedTab = targetTab,
                        isLoadingFullSearch = false,
                        errorMessage = result.onlineError // surface online error non-bloquant
                    )
                }

                // If best match is local and lacks an image, enrich it in the background
                val bm = result.bestMatch
                if (bm is BestMatchResult.LocalArtist && bm.artist.pictureUri == null) {
                    val enrichedUri = withContext(Dispatchers.IO) {
                        enrichmentRepository.enrichArtistArtwork(bm.artist.id, bm.artist.name)
                    }
                    if (enrichedUri != null) {
                        val updatedArtist = bm.artist.copy(pictureUri = enrichedUri)
                        val updatedBm = BestMatchResult.LocalArtist(updatedArtist)
                        _uiState.update { state ->
                            state.copy(currentFullSearchResult = state.currentFullSearchResult?.copy(bestMatch = updatedBm))
                        }
                    }
                } else if (bm is BestMatchResult.LocalAlbum && bm.album.coverUri == null && bm.album.title != null) {
                    val enrichedUri = withContext(Dispatchers.IO) {
                        enrichmentRepository.enrichAlbumArtwork(bm.album.id, bm.album.title, bm.album.artistName ?: "")
                    }
                    if (enrichedUri != null) {
                        val updatedAlbum = bm.album.copy(coverUri = enrichedUri)
                        val updatedBm = BestMatchResult.LocalAlbum(updatedAlbum)
                        _uiState.update { state ->
                            state.copy(currentFullSearchResult = state.currentFullSearchResult?.copy(bestMatch = updatedBm))
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isLoadingFullSearch = false,
                        errorMessage = "Erreur de recherche : ${e.message}"
                    )
                }
            }
        }
    }

    /**
     * Handle suggestion selection (fill query, optionally set tab, and search).
     */
    fun selectSuggestion(query: String, targetTab: Int? = null) {
        _uiState.update { state ->
            state.copy(
                query = query,
                selectedTab = targetTab ?: state.selectedTab
            )
        }
        submitSearch()
    }

    /**
     * Handle recent query selection (fill query and search).
     */
    fun selectRecentQuery(query: String) {
        _uiState.update { state -> state.copy(query = query) }
        submitSearch()
    }

    /**
     * Dismiss error message.
     */
    fun dismissError() {
        _uiState.update { state -> state.copy(errorMessage = null) }
    }

    /**
     * Save the current query to recent searches.
     */
    fun saveRecentSearch() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    searchRepository.saveRecentSearch(_uiState.value.query)
                }
            } catch (e: Exception) {
                // Silent failure - recent search not saved
            }
        }
    }

    /**
     * Like or unlike a local track (toggle).
     *
     * @param trackId the track ID to toggle like status
     * @param currentlyLiked the current like status
     */
    fun likeLocalTrack(trackId: String, currentlyLiked: Boolean) {
        if (_togglingTrackIds.value.contains(trackId)) return
        _togglingTrackIds.update { it + trackId }

        // Mise à jour optimiste immédiate dans le StateFlow
        _uiState.update { current ->
            val updateHybridResult: (HybridSearchResult?) -> HybridSearchResult? = { res ->
                res?.let { r ->
                    r.copy(
                        localTracks = r.localTracks.map {
                            if (it.id == trackId) it.copy(isLiked = !currentlyLiked) else it
                        }
                    )
                }
            }
            current.copy(
                currentFullSearchResult = updateHybridResult(current.currentFullSearchResult),
                localSuggestions = updateHybridResult(current.localSuggestions)
            )
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    searchRepository.toggleLike(trackId, currentlyLiked)
                }
            } catch (e: Exception) {
                // Rollback optimiste en cas d'erreur
                _uiState.update { current ->
                    val updateHybridResult: (HybridSearchResult?) -> HybridSearchResult? = { res ->
                        res?.let { r ->
                            r.copy(
                                localTracks = r.localTracks.map {
                                    if (it.id == trackId) it.copy(isLiked = currentlyLiked) else it
                                }
                            )
                        }
                    }
                    current.copy(
                        currentFullSearchResult = updateHybridResult(current.currentFullSearchResult),
                        localSuggestions = updateHybridResult(current.localSuggestions),
                        errorMessage = "Erreur lors de la modification du favori"
                    )
                }
            } finally {
                _togglingTrackIds.update { it - trackId }
            }
        }
    }

    /**
     * Like or unlike an online track (toggle).
     */
    fun likeOnlineTrack(track: TrackSummary) {
        if (_togglingTrackIds.value.contains(track.id)) return
        _togglingTrackIds.update { it + track.id }

        val nextLiked = !track.isLiked
        // Mise à jour optimiste immédiate dans le StateFlow
        _uiState.update { current ->
            val updateHybridResult: (HybridSearchResult?) -> HybridSearchResult? = { res ->
                res?.let { r ->
                    r.copy(
                        onlineTracks = r.onlineTracks.map {
                            if (it.id == track.id) it.copy(isLiked = nextLiked) else it
                        }
                    )
                }
            }
            current.copy(
                currentFullSearchResult = updateHybridResult(current.currentFullSearchResult),
                localSuggestions = updateHybridResult(current.localSuggestions)
            )
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    searchRepository.toggleLike(
                        trackId = track.id,
                        isrc = track.isrc,
                        currentlyLiked = track.isLiked,
                        title = track.title,
                        artistName = track.displayArtistName,
                        albumTitle = track.displayAlbumTitle,
                        durationMs = (track.durationMs?.toLong() ?: 0L),
                        coverUri = track.coverUri,
                    )
                }
            } catch (e: Exception) {
                // Rollback optimiste en cas d'erreur
                _uiState.update { current ->
                    val updateHybridResult: (HybridSearchResult?) -> HybridSearchResult? = { res ->
                        res?.let { r ->
                            r.copy(
                                onlineTracks = r.onlineTracks.map {
                                    if (it.id == track.id) it.copy(isLiked = track.isLiked) else it
                                }
                            )
                        }
                    }
                    current.copy(
                        currentFullSearchResult = updateHybridResult(current.currentFullSearchResult),
                        localSuggestions = updateHybridResult(current.localSuggestions),
                        errorMessage = "Erreur lors de la modification du favori"
                    )
                }
            } finally {
                _togglingTrackIds.update { it - track.id }
            }
        }
    }
}

/**
 * Factory for creating SearchViewModel instances.
 */
class SearchViewModelFactory(
    private val searchRepository: SearchRepository,
    private val enrichmentRepository: com.aura.music.data.repository.EnrichmentRepository,
    private val appContext: android.content.Context
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return SearchViewModel(searchRepository, enrichmentRepository, appContext) as T
    }
}
