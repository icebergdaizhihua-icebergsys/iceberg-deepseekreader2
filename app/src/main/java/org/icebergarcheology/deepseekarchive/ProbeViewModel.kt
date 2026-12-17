package org.icebergarcheology.deepseekarchive

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.icebergarcheology.deepseekarchive.data.ArchiveDatabase
import org.icebergarcheology.deepseekarchive.device.DeviceDiagnostics
import org.icebergarcheology.deepseekarchive.importer.ImportCoordinator
import org.icebergarcheology.deepseekarchive.model.AccountInfo
import org.icebergarcheology.deepseekarchive.model.ArchiveStats
import org.icebergarcheology.deepseekarchive.model.ConversationSummary
import org.icebergarcheology.deepseekarchive.model.ImportPhase
import org.icebergarcheology.deepseekarchive.model.ImportState
import org.icebergarcheology.deepseekarchive.model.MessageView
import org.icebergarcheology.deepseekarchive.model.SearchResponse

data class ConversationDetail(
    val conversationId: Long,
    val title: String,
    val messages: List<MessageView>,
)

data class ProbeUiState(
    val stats: ArchiveStats = ArchiveStats(),
    val accounts: List<AccountInfo> = emptyList(),
    val recent: List<ConversationSummary> = emptyList(),
    val importState: ImportState = ImportCoordinator.state.value,
    val query: String = "",
    val search: SearchResponse = SearchResponse(),
    val searching: Boolean = false,
    val detail: ConversationDetail? = null,
)

class ProbeViewModel(application: Application) : AndroidViewModel(application) {
    private val db = ArchiveDatabase(application)
    private val _state = MutableStateFlow(ProbeUiState())
    val state: StateFlow<ProbeUiState> = _state.asStateFlow()
    private var searchJob: Job? = null
    private var lastSearch: SearchResponse? = null

    init {
        viewModelScope.launch {
            var previousPhase = ImportCoordinator.state.value.phase
            ImportCoordinator.state.collect { incoming ->
                _state.update { it.copy(importState = incoming) }
                val terminal = incoming.phase in setOf(ImportPhase.DONE, ImportPhase.CANCELLED, ImportPhase.ERROR)
                if (terminal && previousPhase != incoming.phase) refreshStats()
                if (incoming.phase == ImportPhase.RUNNING && previousPhase != ImportPhase.RUNNING) refreshStats()
                previousPhase = incoming.phase
            }
        }
        refreshStats()
    }

    fun refreshStats() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(db.archiveStats(), db.listAccounts(), db.listRecentConversations(50))
            }
            _state.update {
                it.copy(stats = snapshot.first, accounts = snapshot.second, recent = snapshot.third)
            }
        }
    }

    fun onQueryChanged(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            lastSearch = SearchResponse()
            _state.update { it.copy(search = SearchResponse(), searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(180)
            _state.update { it.copy(searching = true) }
            val result = withContext(Dispatchers.IO) { db.search(query) }
            lastSearch = result
            _state.update {
                if (it.query == query) it.copy(search = result, searching = false) else it
            }
        }
    }

    fun openConversation(conversationId: Long) {
        viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) {
                ConversationDetail(
                    conversationId = conversationId,
                    title = db.conversationTitle(conversationId),
                    messages = db.loadMessages(conversationId),
                )
            }
            _state.update { it.copy(detail = detail) }
            refreshStats()
        }
    }

    fun closeConversation() {
        _state.update { it.copy(detail = null) }
    }

    fun clearArchive() {
        if (_state.value.importState.phase == ImportPhase.RUNNING) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.clearAll() }
            lastSearch = null
            _state.update {
                it.copy(
                    stats = ArchiveStats(),
                    accounts = emptyList(),
                    recent = emptyList(),
                    detail = null,
                    search = SearchResponse(),
                    query = "",
                    searching = false,
                )
            }
            refreshStats()
        }
    }

    fun requestDiagnostics(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val importState = _state.value.importState
            val report = withContext(Dispatchers.IO) {
                DeviceDiagnostics.buildReport(getApplication(), db, importState, lastSearch)
            }
            onReady(report)
        }
    }

    override fun onCleared() {
        searchJob?.cancel()
        db.close()
        super.onCleared()
    }
}

