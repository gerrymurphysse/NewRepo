package com.apitester

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val MAX_HISTORY = 100

/** Outlives the activity, so folding or unfolding keeps the request, and any call in flight. */
class MainViewModel(private val store: RequestStore) : ViewModel() {
    private val engine = HttpEngine()

    /** Not viewModelScope: that is cancelled as the app closes, which would drop the last write. */
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var sendJob: Job? = null

    var request by mutableStateOf(ApiRequest())
        private set
    var saved by mutableStateOf(emptyList<SavedRequest>())
        private set
    var history by mutableStateOf(emptyList<HistoryEntry>())
        private set
    var variables by mutableStateOf(emptyList<KeyValue>())
    var responseState by mutableStateOf<ResponseState>(ResponseState.Idle)
        private set

    // Kept here, because folding swaps the layout that shows these.
    var requestTab by mutableIntStateOf(0)
    var responseTab by mutableIntStateOf(0)
    var showRaw by mutableStateOf(false)

    init {
        val data = store.load()
        request = data.draft
        saved = data.saved
        history = data.history
        variables = data.variables
    }

    fun edit(change: (ApiRequest) -> ApiRequest) {
        request = change(request)
    }

    fun open(other: ApiRequest) {
        cancel()
        request = other
        responseState = ResponseState.Idle
    }

    fun send() {
        sendJob?.cancel()
        val sent = request
        responseState = ResponseState.Loading
        sendJob = viewModelScope.launch {
            var status: Int? = null
            responseState = try {
                val response = engine.send(sent.resolve(variables))
                status = response.status
                ResponseState.Success(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ResponseState.Failure(describeError(e, sent.timeoutSeconds), isUntrustedCertificate(e))
            }
            if (sent.url.isNotBlank()) {
                history = (listOf(HistoryEntry(sent, status, System.currentTimeMillis())) + history)
                    .take(MAX_HISTORY)
                persist()
            }
        }
    }

    fun allowCertificateAndSend() {
        edit { it.copy(allowUntrustedCertificates = true) }
        send()
    }

    fun cancel() {
        sendJob?.cancel()
        if (responseState == ResponseState.Loading) responseState = ResponseState.Idle
    }

    fun save(name: String) {
        saved = saved + SavedRequest(name.trim(), request)
        persist()
    }

    fun deleteSaved(id: String) {
        saved = saved.filter { it.id != id }
        persist()
    }

    fun clearHistory() {
        history = emptyList()
        persist()
    }

    fun persist() {
        val data = StoredData(request, saved, history, variables)
        writeScope.launch { store.save(data) }
    }
}
