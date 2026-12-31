package com.cizi.assistant.ui

import androidx.lifecycle.ViewModel
import android.content.Context
import com.cizi.assistant.ai.*
import com.cizi.assistant.domain.Session
import com.cizi.assistant.data.DemoRepository
import com.cizi.assistant.planner.PlanRepository

class CiziModel : ViewModel() {
    private val memoryExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val weatherExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val gmailExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val travelExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val travelBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val gmailBusyFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var gmailInbox: com.cizi.assistant.gmail.GmailInboxResult? = null
        private set
    @Volatile var gmailVerified: Boolean = false
        private set
    private val weatherBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var memory: com.cizi.assistant.memory.MemoryRepository
    private lateinit var planner: PlanRepository
    private lateinit var weather: com.cizi.assistant.weather.WeatherRepository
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
        weather = com.cizi.assistant.weather.WeatherRepository(com.cizi.assistant.weather.OpenMeteoClient(), com.cizi.assistant.weather.AndroidWeatherStore(app))
        gmailStore = com.cizi.assistant.gmail.GmailAccountStore(app)
        gmailVerified = gmailStore.isVerified()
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

    fun gmailVerified() = gmailVerified || (::gmailStore.isInitialized && gmailStore.isVerified())
    private lateinit var gmailStore: com.cizi.assistant.gmail.GmailAccountStore
    fun setGmailVerified(value: Boolean) { if (::gmailStore.isInitialized) gmailStore.setVerified(value); gmailVerified = value }
    fun <T> withGmail(work: () -> T, result: (Result<T>) -> Unit): Boolean {
        if (!gmailBusyFlag.compareAndSet(false, true)) return false
        gmailExecutor.execute {
            val outcome = runCatching(work)
            main.post { gmailBusyFlag.set(false); outcome.getOrNull()?.let { value -> if (value is com.cizi.assistant.gmail.GmailInboxResult) gmailInbox = value }; if (outcome.isSuccess) setGmailVerified(true); result(outcome) }
        }
        return true
    }
    fun gmailBusy() = gmailBusyFlag.get()
    fun clearGmailSession() { gmailInbox = null; gmailVerified = false; if (::gmailStore.isInitialized) gmailStore.setVerified(false) }
    fun weatherRequestsAllowed() = ::weather.isInitialized && weather.requestsAllowed()
    fun setWeatherRequestsAllowed(allowed: Boolean) { if (::weather.isInitialized) weather.setRequestsAllowed(allowed) }
    fun weatherLocation() = if (::weather.isInitialized) weather.selectedLocation() else null
    fun weatherSnapshot() = if (::weather.isInitialized) weather.cachedForecast() else null
    fun setWeatherLocation(location: com.cizi.assistant.weather.WeatherLocation) { weather.chooseLocation(location) }
    fun clearWeatherLocation() { if (::weather.isInitialized) weather.clearLocation() }
    fun savedWeatherPlaces() = if (::weather.isInitialized) weather.savedPlaces() else emptyList()
    fun saveWeatherPlace(label: String, location: com.cizi.assistant.weather.WeatherLocation) { weather.savePlace(label, location) }
    fun removeWeatherPlace(label: String) { if (::weather.isInitialized) weather.removePlace(label) }
    fun <T> withWeather(work: com.cizi.assistant.weather.WeatherRepository.() -> T, result: (Result<T>) -> Unit): Boolean {
        if (!::weather.isInitialized || !weatherBusy.compareAndSet(false, true)) return false
        weatherExecutor.execute {
            val outcome = runCatching { weather.work() }
            main.post { weatherBusy.set(false); result(outcome) }
        }
        return true
    }
    fun weatherBusy() = weatherBusy.get()
    fun <T> withTravel(work: () -> T, result: (Result<T>) -> Unit): Boolean {
        if (!travelBusy.compareAndSet(false, true)) return false
        travelExecutor.execute {
            val outcome = runCatching(work)
            main.post { travelBusy.set(false); result(outcome) }
        }
        return true
    }
    fun travelBusy() = travelBusy.get()
    fun writePersonalBackup(context: Context, uri: android.net.Uri, passphrase: CharArray, result: (Result<Unit>) -> Unit) {
        memoryExecutor.execute {
            val outcome = runCatching {
                val bytes = com.cizi.assistant.backup.PersonalBackupManager(context).create(passphrase)
                try {
                    context.contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes); it.flush() }
                        ?: error("Could not open the selected backup destination.")
                } finally { bytes.fill(0) }
                Unit
            }
            passphrase.fill('\u0000')
            main.post { result(outcome) }
        }
    }
    fun restorePersonalBackup(context: Context, uri: android.net.Uri, passphrase: CharArray, result: (Result<com.cizi.assistant.planner.PlanSnapshot>) -> Unit) {
        memoryExecutor.execute {
            val outcome = runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream(); val chunk = ByteArray(8192); var total = 0
                    while (true) { val n = input.read(chunk); if (n < 0) break; total += n; require(total <= 10 * 1024 * 1024 + 128) { "Backup file is too large." }; out.write(chunk, 0, n) }
                    out.toByteArray()
                } ?: error("Could not open the selected backup file.")
                try { com.cizi.assistant.backup.PersonalBackupManager(context).restore(bytes, passphrase) }
                finally { bytes.fill(0) }
            }
            passphrase.fill('\u0000')
            main.post { result(outcome) }
        }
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
        weatherExecutor.shutdownNow()
        gmailExecutor.shutdownNow()
        client?.close()
        client = null
        super.onCleared()
    }
}
