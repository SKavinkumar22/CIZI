package com.cizi.assistant.ui

import androidx.lifecycle.ViewModel
import android.content.Context
import com.cizi.assistant.ai.*
import com.cizi.assistant.domain.Session
import com.cizi.assistant.data.DemoRepository
import com.cizi.assistant.planner.PlanRepository

class CiziModel : ViewModel() {
    private val memoryExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var memory: com.cizi.assistant.memory.MemoryRepository
    private lateinit var planner: PlanRepository
    val planConfirmation = com.cizi.assistant.domain.DestructiveConfirmation()

    fun <T> withMemory(work: com.cizi.assistant.memory.MemoryRepository.() -> T,
                       result: (Result<T>) -> Unit) {
        memoryExecutor.execute {
            val outcome = runCatching { memory.work() }
            main.post { result(outcome) }
        }
    }
    fun <T> withPlan(work: PlanRepository.() -> T, result: (Result<T>) -> Unit) {
        memoryExecutor.execute {
            val outcome = runCatching { planner.work() }
            main.post { result(outcome) }
        }
    }

    private var client: GeminiClient? = null
    lateinit var credentials: EncryptedCredentialStore
        private set
    lateinit var aiConfig: GeminiConfig
        private set

    fun configure(context: Context) {
        val app = context.applicationContext
        if (client != null) return
        credentials = EncryptedCredentialStore(app)
        aiConfig = GeminiConfig(app)
        client = GeminiClient(app)
        memory = com.cizi.assistant.memory.MemoryRepository(app)
        planner = PlanRepository(app)
    }

    fun request(turns: List<ChatTurn>, name: String,
                onProcessing: () -> Unit = {}, onResult: (AiResult) -> Unit): Boolean {
        val started = state.dispatchOnline(::aiConfig.isInitialized && aiConfig.consented) {
            dispatchGemini(turns, name, onProcessing, onResult)
        }
        return started
    }

    private fun dispatchGemini(turns: List<ChatTurn>, name: String,
                               onProcessing: () -> Unit, onResult: (AiResult) -> Unit): Boolean {
        val service = client ?: return false
        val key = try { credentials.load() } catch (_: Exception) {
            onResult(AiResult.Failure(if (credentials.hasCredential()) AiFailure.CREDENTIAL_STORAGE else AiFailure.MISSING_KEY))
            return true
        }
        return service.request(key, aiConfig.model, turns, name,
            countUsage = aiConfig::requestStarted, countSuccess = aiConfig::requestSucceeded,
            onProcessing = onProcessing, onResult = onResult)
    }

    fun cancelRequest() { client?.cancel() }
    fun isRequestRunning(): Boolean = client?.isBusy() == true
    fun networkAvailable(): Boolean = client?.hasNetwork() == true
    fun hasKey(): Boolean = if (::credentials.isInitialized) credentials.hasCredential() else false
    fun deleteKey() { if (::credentials.isInitialized) credentials.delete() }

    lateinit var state: Session
        private set
    fun start(seed: List<String>) {
        if (!::state.isInitialized) state = Session()
    }
    fun reset() { state = Session() }
    override fun onCleared() {
        if (::memory.isInitialized) memoryExecutor.execute { memory.close() }
        if (::planner.isInitialized) memoryExecutor.execute { planner.close() }
        memoryExecutor.shutdown()
        client?.close()
        client = null
        super.onCleared()
    }
}
