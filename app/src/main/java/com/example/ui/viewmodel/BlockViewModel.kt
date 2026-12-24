package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.database.AppDatabase
import com.example.data.local.entity.BlockProject
import com.example.data.repository.BlockRepository
import com.example.utils.CurrencyCatalog
import com.example.utils.DesignCodeCatalog
import com.example.utils.EngineeringCalculator
import com.example.utils.EngineeringOptions
import com.example.utils.EngineeringOptionsStore
import com.example.utils.FxRatesState
import com.example.utils.LayingMortarMetrics
import com.example.utils.LintelMetrics
import com.example.utils.LiveFxService
import com.example.utils.PlasteringMetrics
import com.example.utils.RuleCheckSummary
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

class BlockViewModel(application: Application) : AndroidViewModel(application) {
    data class ProjectHistoryEntry(
        val project: BlockProject,
        val label: String
    )

    enum class SyncBannerState {
        HIDDEN,
        OFFLINE,
        SYNCING,
        SYNCED
    }

    private val database = AppDatabase.getDatabase(application)
    private val repository = BlockRepository(database.blockProjectDao())
    private val syncPrefs = application.getSharedPreferences("bm_sync_prefs", Context.MODE_PRIVATE)
    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    // UI state for navigation tab: 0=Dashboard, 1=Calculator, 2=Estimation, 3=Share
    private val _currentTab = MutableStateFlow(0)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    // Settings panel state
    private val _isDarkMode = MutableStateFlow(true) // Dark mode as default premium vibe
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _currencyCode = MutableStateFlow(LiveFxService.loadSelectedCurrencyCode(application))
    val currencyCode: StateFlow<String> = _currencyCode.asStateFlow()

    private val _currencySymbol = MutableStateFlow(CurrencyCatalog.byCode(_currencyCode.value).symbol)
    val currencySymbol: StateFlow<String> = _currencySymbol.asStateFlow()

    private val _convertOnCurrencySwitch = MutableStateFlow(LiveFxService.loadConvertOnSwitch(application))
    val convertOnCurrencySwitch: StateFlow<Boolean> = _convertOnCurrencySwitch.asStateFlow()

    private val _fxRates = MutableStateFlow(LiveFxService.loadCachedRates(application))
    val fxRates: StateFlow<FxRatesState> = _fxRates.asStateFlow()

    fun setConvertOnCurrencySwitch(enabled: Boolean) {
        _convertOnCurrencySwitch.value = enabled
        LiveFxService.saveConvertOnSwitch(getApplication(), enabled)
    }

    fun selectCurrency(newCode: String, convertPrices: Boolean = _convertOnCurrencySwitch.value) {
        val targetInfo = CurrencyCatalog.byCode(newCode)
        val oldCode = _currencyCode.value
        if (targetInfo.code == oldCode) return
        _currencyCode.value = targetInfo.code
        _currencySymbol.value = targetInfo.symbol
        LiveFxService.saveSelectedCurrencyCode(getApplication(), targetInfo.code)
        if (convertPrices) {
            val rates = _fxRates.value.ratesFromNgn
            updateActiveProject { p ->
                p.copy(
                    pricePerBlockNaira = CurrencyCatalog.convertAmount(p.pricePerBlockNaira, oldCode, targetInfo.code, rates),
                    transportationCostNaira = CurrencyCatalog.convertAmount(p.transportationCostNaira, oldCode, targetInfo.code, rates)
                )
            }
        }
    }

    fun refreshFxRates(onDone: ((Boolean) -> Unit)? = null) {
        if (_fxRates.value.isLoading) return
        _fxRates.value = _fxRates.value.copy(isLoading = true)
        viewModelScope.launch {
            val beforeTs = _fxRates.value.updatedAtMs
            val updated = LiveFxService.fetchLiveRates(getApplication())
            _fxRates.value = updated.copy(isLoading = false)
            onDone?.invoke(updated.updatedAtMs > 0L && updated.updatedAtMs != beforeTs || updated.source.startsWith("live"))
        }
    }

    // Active project editor state - starts with Nigerian 9-inch blocks template
    private val _activeProject = MutableStateFlow(BlockProject(name = "New Estimation"))
    val activeProject: StateFlow<BlockProject> = _activeProject.asStateFlow()

    // Non-destructive per-project engineering standards & optional add-ons (stored in SharedPreferences)
    private val _engineeringOptions = MutableStateFlow(EngineeringOptionsStore.load(application, 0))
    val engineeringOptions: StateFlow<EngineeringOptions> = _engineeringOptions.asStateFlow()

    private fun updateEngineeringOptions(updater: (EngineeringOptions) -> EngineeringOptions) {
        val next = updater(_engineeringOptions.value)
        _engineeringOptions.value = next
        EngineeringOptionsStore.save(getApplication(), _activeProject.value.id, next)
    }

    fun setDesignCode(codeId: String) {
        val valid = DesignCodeCatalog.byId(codeId).id
        updateEngineeringOptions { it.copy(designCodeId = valid) }
    }

    fun toggleLayingMortar(enabled: Boolean) {
        updateEngineeringOptions { it.copy(includeLayingMortar = enabled) }
    }

    fun togglePlastering(enabled: Boolean) {
        updateEngineeringOptions { it.copy(includePlastering = enabled) }
    }

    fun toggleLintels(enabled: Boolean) {
        updateEngineeringOptions { it.copy(includeLintels = enabled) }
    }

    // Labeled Undo/Redo history stack (max 30, 600ms coalescing for same-label rapid edits)
    private val undoStack = ArrayDeque<ProjectHistoryEntry>()
    private val redoStack = ArrayDeque<ProjectHistoryEntry>()
    private var lastHistoryPushMs = 0L
    private var lastHistoryLabel = ""

    private val _undoLabel = MutableStateFlow<String?>(null)
    val undoLabel: StateFlow<String?> = _undoLabel.asStateFlow()

    private val _redoLabel = MutableStateFlow<String?>(null)
    val redoLabel: StateFlow<String?> = _redoLabel.asStateFlow()

    // Connectivity & Cloud Auto-Sync status
    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _syncBannerState = MutableStateFlow(
        if (checkCurrentlyOnline()) SyncBannerState.HIDDEN else SyncBannerState.OFFLINE
    )
    val syncBannerState: StateFlow<SyncBannerState> = _syncBannerState.asStateFlow()

    private val _syncBannerMessage = MutableStateFlow(
        if (checkCurrentlyOnline()) "" else "Working offline · Changes saved on device"
    )
    val syncBannerMessage: StateFlow<String> = _syncBannerMessage.asStateFlow()

    private var syncedHideJob: Job? = null
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOffline = !_isOnline.value
            _isOnline.value = true
            if (wasOffline) {
                viewModelScope.launch {
                    flushPendingCloudSync(showSyncedEvenIfEmpty = true)
                }
            }
        }

        override fun onLost(network: Network) {
            viewModelScope.launch {
                delay(250)
                val onlineNow = checkCurrentlyOnline()
                _isOnline.value = onlineNow
                if (!onlineNow) {
                    syncedHideJob?.cancel()
                    val pendingCount = getPendingTotalCount(_currentUserId.value)
                    _syncBannerState.value = SyncBannerState.OFFLINE
                    _syncBannerMessage.value = if (pendingCount > 0) {
                        "Offline · $pendingCount pending change(s) queued"
                    } else {
                        "Working offline · Changes saved on device"
                    }
                }
            }
        }
    }

    init {
        registerNetworkCallback()
        if (_isOnline.value) {
            val ageMs = System.currentTimeMillis() - _fxRates.value.updatedAtMs
            if (_fxRates.value.updatedAtMs <= 0L || ageMs > 6L * 60L * 60L * 1000L) {
                refreshFxRates()
            }
        }
    }

    private fun registerNetworkCallback() {
        val cm = connectivityManager ?: return
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
            networkCallbackRegistered = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (networkCallbackRegistered) {
            try {
                connectivityManager?.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        val cm = connectivityManager ?: return true
        return try {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun refreshHistoryLabels() {
        _undoLabel.value = undoStack.lastOrNull()?.label
        _redoLabel.value = redoStack.lastOrNull()?.label
    }

    fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        lastHistoryPushMs = 0L
        lastHistoryLabel = ""
        refreshHistoryLabels()
    }

    private fun inferEditLabel(prev: BlockProject, next: BlockProject): String = when {
        prev.blockWidthMm != next.blockWidthMm ||
            prev.blockWidthInches != next.blockWidthInches ||
            prev.blockLengthMm != next.blockLengthMm ||
            prev.blockHeightMm != next.blockHeightMm -> {
            if (prev.blockWidthMm != next.blockWidthMm &&
                prev.blockLengthMm == next.blockLengthMm &&
                prev.blockHeightMm == next.blockHeightMm
            ) "Block width" else "Block size"
        }
        prev.mixCementParts != next.mixCementParts || prev.mixSandParts != next.mixSandParts -> "Mix ratio"
        prev.wastageFactorPercent != next.wastageFactorPercent -> "Wastage %"
        prev.storeyCount != next.storeyCount -> "Storey count"
        prev.wallCount != next.wallCount -> "Wall count"
        prev.transportationCostNaira != next.transportationCostNaira -> "Transport cost"
        prev.pricePerBlockNaira != next.pricePerBlockNaira ||
            prev.pricePerCementBagNaira != next.pricePerCementBagNaira ||
            prev.pricePerSandTonneNaira != next.pricePerSandTonneNaira ||
            prev.pricePerLaborLayNaira != next.pricePerLaborLayNaira -> "Unit price"
        prev.name != next.name -> "Project name"
        prev.doorCount != next.doorCount ||
            prev.windowCount != next.windowCount ||
            prev.doorWidthM != next.doorWidthM ||
            prev.doorHeightM != next.doorHeightM ||
            prev.windowWidthM != next.windowWidthM ||
            prev.windowHeightM != next.windowHeightM -> "Door/window"
        prev.wallLengthM != next.wallLengthM -> "Wall length"
        prev.wallHeightM != next.wallHeightM -> "Wall height"
        prev.wallDimensionsText != next.wallDimensionsText -> {
            val prevWalls = prev.getAllWalls()
            val nextWalls = next.getAllWalls()
            if (prevWalls.size != nextWalls.size) {
                "Wall count"
            } else {
                var detected = "Wall edit"
                for (i in prevWalls.indices) {
                    val a = prevWalls[i]
                    val b = nextWalls[i]
                    if (a != b) {
                        detected = when {
                            a.doorCount != b.doorCount || a.windowCount != b.windowCount ||
                                abs(a.doorWidthM - b.doorWidthM) > 1e-6 ||
                                abs(a.doorHeightM - b.doorHeightM) > 1e-6 ||
                                abs(a.windowWidthM - b.windowWidthM) > 1e-6 ||
                                abs(a.windowHeightM - b.windowHeightM) > 1e-6 -> "Door/window"
                            abs(a.length - b.length) > 1e-6 -> "Wall length"
                            abs(a.height - b.height) > 1e-6 -> "Wall height"
                            else -> "Wall edit"
                        }
                        break
                    }
                }
                detected
            }
        }
        else -> "Wall edit"
    }

    fun undo(): String? {
        val entry = undoStack.removeLastOrNull() ?: return null
        val current = _activeProject.value
        redoStack.addLast(ProjectHistoryEntry(project = current, label = entry.label))
        while (redoStack.size > 30) redoStack.removeFirstOrNull()
        _activeProject.value = entry.project
        lastHistoryPushMs = 0L
        lastHistoryLabel = ""
        refreshHistoryLabels()
        return entry.label
    }

    fun redo(): String? {
        val entry = redoStack.removeLastOrNull() ?: return null
        val current = _activeProject.value
        undoStack.addLast(ProjectHistoryEntry(project = current, label = entry.label))
        while (undoStack.size > 30) undoStack.removeFirstOrNull()
        _activeProject.value = entry.project
        lastHistoryPushMs = 0L
        lastHistoryLabel = ""
        refreshHistoryLabels()
        return entry.label
    }

    private fun pendingSavesKey(uid: String) = "pending_saves_$uid"
    private fun pendingDeletesKey(uid: String) = "pending_deletes_$uid"

    private fun getPendingSet(key: String): MutableSet<String> {
        return syncPrefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    private fun putPendingSet(key: String, values: Set<String>) {
        syncPrefs.edit().putStringSet(key, values.toSet()).apply()
    }

    private fun getPendingTotalCount(uid: String?): Int {
        if (uid.isNullOrBlank()) return 0
        return getPendingSet(pendingSavesKey(uid)).size + getPendingSet(pendingDeletesKey(uid)).size
    }

    private fun enqueuePendingSave(uid: String, projectId: Int) {
        if (uid.isBlank() || projectId <= 0) return
        val saves = getPendingSet(pendingSavesKey(uid))
        saves.add(projectId.toString())
        putPendingSet(pendingSavesKey(uid), saves)
        val deletes = getPendingSet(pendingDeletesKey(uid))
        if (deletes.remove(projectId.toString())) {
            putPendingSet(pendingDeletesKey(uid), deletes)
        }
    }

    private fun clearPendingSave(uid: String, projectId: Int) {
        if (uid.isBlank() || projectId <= 0) return
        val saves = getPendingSet(pendingSavesKey(uid))
        if (saves.remove(projectId.toString())) {
            putPendingSet(pendingSavesKey(uid), saves)
        }
    }

    private fun enqueuePendingDelete(uid: String, projectId: Int) {
        if (uid.isBlank() || projectId <= 0) return
        val deletes = getPendingSet(pendingDeletesKey(uid))
        deletes.add(projectId.toString())
        putPendingSet(pendingDeletesKey(uid), deletes)
        val saves = getPendingSet(pendingSavesKey(uid))
        if (saves.remove(projectId.toString())) {
            putPendingSet(pendingSavesKey(uid), saves)
        }
    }

    private fun clearPendingDelete(uid: String, projectId: Int) {
        if (uid.isBlank() || projectId <= 0) return
        val deletes = getPendingSet(pendingDeletesKey(uid))
        if (deletes.remove(projectId.toString())) {
            putPendingSet(pendingDeletesKey(uid), deletes)
        }
    }

    private fun showOfflineBanner(uid: String?) {
        syncedHideJob?.cancel()
        val pendingCount = getPendingTotalCount(uid)
        _syncBannerState.value = SyncBannerState.OFFLINE
        _syncBannerMessage.value = if (pendingCount > 0) {
            "Offline · $pendingCount pending change(s) queued"
        } else {
            "Working offline · Changes saved on device"
        }
    }

    private fun showSyncedBanner(message: String = "All changes synced to cloud") {
        syncedHideJob?.cancel()
        _syncBannerState.value = SyncBannerState.SYNCED
        _syncBannerMessage.value = message
        syncedHideJob = viewModelScope.launch {
            delay(2600)
            if (_syncBannerState.value == SyncBannerState.SYNCED) {
                _syncBannerState.value = SyncBannerState.HIDDEN
            }
        }
    }

    fun flushPendingCloudSync(showSyncedEvenIfEmpty: Boolean = false) {
        val user = FirebaseAuth.getInstance().currentUser ?: run {
            if (_isOnline.value && showSyncedEvenIfEmpty) {
                showSyncedBanner("Back online")
            }
            return
        }
        val uid = user.uid
        if (!_isOnline.value && !checkCurrentlyOnline()) {
            showOfflineBanner(uid)
            return
        }
        _isOnline.value = true
        val saves = getPendingSet(pendingSavesKey(uid))
        val deletes = getPendingSet(pendingDeletesKey(uid))
        if (saves.isEmpty() && deletes.isEmpty()) {
            if (showSyncedEvenIfEmpty) {
                showSyncedBanner("Back online · All changes synced")
            } else if (_syncBannerState.value == SyncBannerState.OFFLINE) {
                showSyncedBanner("Back online")
            }
            return
        }
        _syncBannerState.value = SyncBannerState.SYNCING
        _syncBannerMessage.value = "Syncing ${saves.size + deletes.size} change(s) to cloud..."
        viewModelScope.launch {
            val localById = try {
                repository.getAllProjectsForUser(uid).first().associateBy { it.id }
            } catch (_: Exception) {
                emptyMap()
            }
            for (idStr in saves.toList()) {
                val id = idStr.toIntOrNull() ?: continue
                val proj = localById[id]
                if (proj != null) {
                    saveProjectToRealtimeDatabase(proj, fromFlush = true)
                } else {
                    clearPendingSave(uid, id)
                }
            }
            for (idStr in deletes.toList()) {
                val id = idStr.toIntOrNull() ?: continue
                deleteProjectFromRealtimeDatabase(id, fromFlush = true)
            }
        }
    }

    private val _currentUserId = MutableStateFlow<String?>(null)

    fun setCurrentUserId(uid: String?) {
        _currentUserId.value = uid
        _activeProject.value = BlockProject(name = "New Estimation", userId = uid ?: "")
        clearHistory()
        if (_isOnline.value) {
            flushPendingCloudSync(showSyncedEvenIfEmpty = false)
        } else {
            showOfflineBanner(uid)
        }
        
        // If logged in, associate any local anonymous projects with this user
        if (!uid.isNullOrBlank()) {
            viewModelScope.launch {
                try {
                    val anonymousProjects = repository.getAllProjectsForUser("").first()
                    for (proj in anonymousProjects) {
                        var updatedProj = proj.copy(userId = uid)
                        updatedProj = populateEstimate(updatedProj)
                        repository.updateProject(updatedProj)
                        saveProjectToRealtimeDatabase(updatedProj)
                    }
                } catch (e: Exception) {
                    // Safe catch
                }
            }
        }
    }

    // Database flow of historical projects partitioned by userId
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val allProjects: StateFlow<List<BlockProject>> = _currentUserId
        .flatMapLatest { uid ->
            if (!uid.isNullOrBlank()) {
                repository.getAllProjectsForUser(uid)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // For multi-select sharing pages
    private val _selectedShares = MutableStateFlow<Set<Int>>(emptySet())
    val selectedShares: StateFlow<Set<Int>> = _selectedShares.asStateFlow()

    // Estimation details calculated live based on active project state + design code / add-ons
    val activeProjectCalculations = combine(_activeProject, _engineeringOptions) { proj, opts ->
        calculateProjectMetrics(proj, opts)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProjectMetrics()
    )

    fun setTab(tabIndex: Int) {
        _currentTab.value = tabIndex
    }

    fun toggleDarkMode() {
        _isDarkMode.value = !_isDarkMode.value
    }

    fun updateActiveProject(updater: (BlockProject) -> BlockProject) {
        val prev = _activeProject.value
        val next = updater(prev)
        if (next == prev) return
        val label = inferEditLabel(prev, next)
        val now = System.currentTimeMillis()
        val shouldCoalesce = undoStack.isNotEmpty() &&
            lastHistoryLabel == label &&
            (now - lastHistoryPushMs) < 600L
        if (!shouldCoalesce) {
            undoStack.addLast(ProjectHistoryEntry(project = prev, label = label))
            while (undoStack.size > 30) undoStack.removeFirstOrNull()
        }
        redoStack.clear()
        lastHistoryPushMs = now
        lastHistoryLabel = label
        _activeProject.value = next
        refreshHistoryLabels()
    }

    fun loadProjectIntoEditor(project: BlockProject) {
        _activeProject.value = project
        _engineeringOptions.value = EngineeringOptionsStore.load(getApplication(), project.id)
        clearHistory()
        _currentTab.value = 1 // Switch to calculator tab immediately when custom loaded
    }

    fun loadExtractedPlan(project: BlockProject) {
        val currentUid = _currentUserId.value ?: ""
        val prepared = populateEstimate(
            project.copy(
                id = 0,
                userId = currentUid,
                timestamp = System.currentTimeMillis()
            )
        )
        _activeProject.value = prepared
        _engineeringOptions.value = EngineeringOptionsStore.load(getApplication(), 0)
        clearHistory()
        _currentTab.value = 1 // Open Calculator tab so user can calculate blocks, estimate cost & share
    }

    fun toggleShareSelection(id: Int) {
        val current = _selectedShares.value.toMutableSet()
        if (current.contains(id)) {
            current.remove(id)
        } else {
            current.add(id)
        }
        _selectedShares.value = current
    }

    fun selectAllForShare(ids: List<Int>) {
        if (_selectedShares.value.size == ids.size) {
            _selectedShares.value = emptySet()
        } else {
            _selectedShares.value = ids.toSet()
        }
    }

    private fun populateEstimate(project: BlockProject): BlockProject {
        val metrics = calculateProjectMetrics(project, _engineeringOptions.value)
        return project.copy(
            estimatedBlockCount = metrics.finalBlockCount,
            estimatedCementBags = metrics.cementBagsCount,
            estimatedSandTonnes = metrics.sandTonnes,
            estimatedLaborCost = metrics.laborCost,
            estimatedTotalCost = metrics.totalBoqCost,
            estimatedNetWallAreaM2 = metrics.netWallAreaM2,
            estimatedGrossWallAreaM2 = metrics.grossWallAreaM2,
            estimatedOpeningsAreaM2 = metrics.openingsAreaM2,
            estimatedBlockCost = metrics.blockCost,
            estimatedCementBagsCost = metrics.cementBagsCost,
            estimatedSandCost = metrics.sandCost
        )
    }

    fun saveActiveProject(targetTab: Int = 2) {
        viewModelScope.launch {
            val proj = _activeProject.value
            val currentUid = _currentUserId.value ?: ""
            // If project name is default dummy, let's set a timestamped name
            var finalProj = (if (proj.name.trim().isEmpty() || proj.name == "New Estimation") {
                proj.copy(name = "Project ${System.currentTimeMillis().toString().takeLast(4)}")
            } else {
                proj
            }).copy(userId = currentUid)
            
            finalProj = populateEstimate(finalProj)
            
            val savedProj = if (finalProj.id == 0) {
                // New record
                val newId = repository.insertProject(finalProj.copy(timestamp = System.currentTimeMillis()))
                finalProj.copy(id = newId.toInt())
            } else {
                // Update record
                val updatedProj = finalProj.copy(timestamp = System.currentTimeMillis())
                repository.updateProject(updatedProj)
                updatedProj
            }
            _activeProject.value = savedProj
            EngineeringOptionsStore.save(getApplication(), savedProj.id, _engineeringOptions.value)
            _selectedShares.value = _selectedShares.value + savedProj.id
            saveProjectToRealtimeDatabase(savedProj)
            _currentTab.value = targetTab
        }
    }

    fun saveAndGoToDashboard() {
        viewModelScope.launch {
            val proj = _activeProject.value
            val currentUid = _currentUserId.value ?: ""
            var finalProj = (if (proj.name.trim().isEmpty() || proj.name == "New Estimation") {
                proj.copy(name = "Project ${System.currentTimeMillis().toString().takeLast(4)}")
            } else {
                proj
            }).copy(userId = currentUid)
            
            finalProj = populateEstimate(finalProj)
            
            val savedProj = if (finalProj.id == 0) {
                val newId = repository.insertProject(finalProj.copy(timestamp = System.currentTimeMillis()))
                finalProj.copy(id = newId.toInt())
            } else {
                val updatedProj = finalProj.copy(timestamp = System.currentTimeMillis())
                repository.updateProject(updatedProj)
                updatedProj
            }
            _activeProject.value = savedProj
            EngineeringOptionsStore.save(getApplication(), savedProj.id, _engineeringOptions.value)
            saveProjectToRealtimeDatabase(savedProj)
            // Transition back to the dashboard!
            _currentTab.value = 0
        }
    }

    fun deleteProject(project: BlockProject) {
        viewModelScope.launch {
            repository.deleteProject(project)
            deleteProjectFromRealtimeDatabase(project.id)
            if (_activeProject.value.id == project.id) {
                _activeProject.value = BlockProject(name = "New Estimation", userId = _currentUserId.value ?: "")
                _engineeringOptions.value = EngineeringOptionsStore.load(getApplication(), 0)
            }
        }
    }

    fun resetEditor() {
        _activeProject.value = BlockProject(name = "New Estimation", userId = _currentUserId.value ?: "")
        _engineeringOptions.value = EngineeringOptions(
            designCodeId = _engineeringOptions.value.designCodeId
        )
        EngineeringOptionsStore.save(getApplication(), 0, _engineeringOptions.value)
        clearHistory()
    }

    private fun saveProjectToRealtimeDatabase(project: BlockProject, fromFlush: Boolean = false) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val uid = user.uid
        if (!_isOnline.value && !checkCurrentlyOnline()) {
            enqueuePendingSave(uid, project.id)
            showOfflineBanner(uid)
            return
        }
        try {
            if (!fromFlush) {
                syncedHideJob?.cancel()
                _syncBannerState.value = SyncBannerState.SYNCING
                _syncBannerMessage.value = "Syncing changes to cloud..."
            }
            val dbRef = FirebaseDatabase.getInstance().getReference("users")
                .child(uid)
                .child("projects")
                .child(project.id.toString())
            dbRef.setValue(project)
                .addOnSuccessListener {
                    clearPendingSave(uid, project.id)
                    if (getPendingTotalCount(uid) == 0) {
                        showSyncedBanner("Synced to cloud")
                    }
                }
                .addOnFailureListener {
                    enqueuePendingSave(uid, project.id)
                    showOfflineBanner(uid)
                }
        } catch (e: Exception) {
            enqueuePendingSave(uid, project.id)
            showOfflineBanner(uid)
        }
    }

    private fun deleteProjectFromRealtimeDatabase(projectId: Int, fromFlush: Boolean = false) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val uid = user.uid
        if (!_isOnline.value && !checkCurrentlyOnline()) {
            enqueuePendingDelete(uid, projectId)
            showOfflineBanner(uid)
            return
        }
        try {
            if (!fromFlush) {
                syncedHideJob?.cancel()
                _syncBannerState.value = SyncBannerState.SYNCING
                _syncBannerMessage.value = "Syncing deletion to cloud..."
            }
            val dbRef = FirebaseDatabase.getInstance().getReference("users")
                .child(uid)
                .child("projects")
                .child(projectId.toString())
            dbRef.removeValue()
                .addOnSuccessListener {
                    clearPendingDelete(uid, projectId)
                    if (getPendingTotalCount(uid) == 0) {
                        showSyncedBanner("Synced to cloud")
                    }
                }
                .addOnFailureListener {
                    enqueuePendingDelete(uid, projectId)
                    showOfflineBanner(uid)
                }
        } catch (e: Exception) {
            enqueuePendingDelete(uid, projectId)
            showOfflineBanner(uid)
        }
    }

    fun syncWithRealtimeDatabase() {
        try {
            val user = FirebaseAuth.getInstance().currentUser ?: return
            val dbRef = FirebaseDatabase.getInstance().getReference("users")
                .child(user.uid)
                .child("projects")

            dbRef.get()
                .addOnSuccessListener { dataSnapshot ->
                    viewModelScope.launch {
                        for (childSnapshot in dataSnapshot.children) {
                            try {
                                val cloudProject = childSnapshot.getValue(BlockProject::class.java)
                                if (cloudProject != null) {
                                    val finalProject = cloudProject.copy(id = childSnapshot.key?.toIntOrNull() ?: cloudProject.id)
                                    repository.insertProject(finalProject)
                                }
                            } catch (e: Exception) {
                                // Ignore parse errors
                            }
                        }

                        // Sync local non-uploaded projects of the current user to Realtime Database
                        try {
                            val localProjects = repository.getAllProjectsForUser(user.uid).first()
                            for (localProject in localProjects) {
                                saveProjectToRealtimeDatabase(localProject)
                            }
                        } catch (e: Exception) {
                            // Ignore fetch errors
                        }
                    }
                }
        } catch (e: Exception) {
            // Safe fallback for offline mode
        }
    }

    data class StoreyMetrics(
        val floorIndex: Int,
        val floorName: String,
        val wallCount: Int,
        val totalLengthM: Double,
        val avgHeightM: Double,
        val doorCount: Int,
        val windowCount: Int,
        val grossAreaM2: Double,
        val openingsAreaM2: Double,
        val netAreaM2: Double,
        val standaloneBlockCount: Int
    )

    // Direct metric estimation calculation data structure
    data class ProjectMetrics(
        val storeyCount: Int = 1,
        val storeyBreakdown: List<StoreyMetrics> = emptyList(),
        val grossWallAreaM2: Double = 0.0,
        val openingsAreaM2: Double = 0.0,
        val netWallAreaM2: Double = 0.0,
        val blockFaceAreaM2WithMortar: Double = 0.0,
        val rawBlockCount: Double = 0.0,
        val finalBlockCount: Int = 0,
        
        // BOQ / Bills of Quantities
        val blockCost: Double = 0.0,
        val mixCementParts: Double = 1.0,
        val mixSandParts: Double = 6.0,
        val solidVolumePerBlockM3: Double = 0.01526,
        val dryMixVolumeM3: Double = 0.0,
        val cementVolumeM3: Double = 0.0,
        val sandVolumeM3: Double = 0.0,
        val exactCementBags: Double = 0.0,
        val cementBagsCount: Int = 0,
        val cementBagsCost: Double = 0.0,
        val sandTonnes: Double = 0.0,
        val sandCost: Double = 0.0,
        val laborCost: Double = 0.0,
        val transportationCost: Double = 0.0,
        val totalBoqCost: Double = 0.0,

        // Design code standards, optional site add-ons & rule checks
        val designCodeId: String = "NIS_BS",
        val designCodeShort: String = "NIS 87 / BS / NBC",
        val mortarJointMm: Double = 12.5,
        val layingMortar: LayingMortarMetrics = LayingMortarMetrics(),
        val plastering: PlasteringMetrics = PlasteringMetrics(),
        val lintels: LintelMetrics = LintelMetrics(),
        val ruleCheck: RuleCheckSummary = RuleCheckSummary()
    )

    fun calculateProjectMetrics(proj: BlockProject): ProjectMetrics =
        calculateProjectMetrics(proj, EngineeringOptions())

    fun calculateProjectMetrics(proj: BlockProject, opts: EngineeringOptions): ProjectMetrics {
        val codeSpec = DesignCodeCatalog.byId(opts.designCodeId)
        val mortarJointMm = codeSpec.mortarJointMm
        val effLenMm = if (proj.blockLengthMm > 0.0) proj.blockLengthMm else 450.0
        val effHtMm = if (proj.blockHeightMm > 0.0) proj.blockHeightMm else 225.0
        val effWidthMm = if (proj.blockWidthMm > 0.0) proj.blockWidthMm else 225.0
        val avgBlockLengthWithMortarM = (effLenMm + mortarJointMm) / 1000.0
        val avgBlockHeightWithMortarM = (effHtMm + mortarJointMm) / 1000.0
        val blockFaceAreaWithMortar = avgBlockLengthWithMortarM * avgBlockHeightWithMortarM

        // Multiwall + Multi-storey calculations: sum areas across all walls of all storeys
        val wallsList = proj.getParsedWalls(proj.wallCount)
        val effStoreyCount = proj.getEffectiveStoreyCount()
        val wastageFactorMultiplier = 1.0 + (proj.wastageFactorPercent.coerceAtLeast(0.0) / 100.0)

        val perStorey = (0 until effStoreyCount).map { floorIdx ->
            val floorWalls = wallsList.filter { it.floorIndex == floorIdx }
            val fGross = floorWalls.sumOf { max(0.0, it.length) * max(0.0, it.height) }
            val fOpenings = floorWalls.sumOf { wall ->
                val dw = if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9
                val dh = if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1
                val ww = if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2
                val wh = if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2
                (dw * dh * wall.doorCount.coerceAtLeast(0)) + (ww * wh * wall.windowCount.coerceAtLeast(0))
            }
            val fNet = max(0.0, fGross - fOpenings)
            val fRaw = if (blockFaceAreaWithMortar > 0.0) fNet / blockFaceAreaWithMortar else 0.0
            val fBlocks = if (fRaw <= 0.0) 0 else ceil((fRaw * wastageFactorMultiplier) - 1e-9).toInt().coerceAtLeast(0)
            val fTotalLen = floorWalls.sumOf { max(0.0, it.length) }
            val fAvgH = if (floorWalls.isNotEmpty()) floorWalls.map { max(0.0, it.height) }.average() else proj.wallHeightM

            StoreyMetrics(
                floorIndex = floorIdx,
                floorName = BlockProject.formatStoreyName(floorIdx),
                wallCount = floorWalls.size,
                totalLengthM = fTotalLen,
                avgHeightM = fAvgH,
                doorCount = floorWalls.sumOf { it.doorCount.coerceAtLeast(0) },
                windowCount = floorWalls.sumOf { it.windowCount.coerceAtLeast(0) },
                grossAreaM2 = fGross,
                openingsAreaM2 = fOpenings,
                netAreaM2 = fNet,
                standaloneBlockCount = fBlocks
            )
        }

        val grossWallArea = wallsList.sumOf { max(0.0, it.length) * max(0.0, it.height) }

        val totalOpeningsArea = wallsList.sumOf { wall ->
            val dw = if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9
            val dh = if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1
            val ww = if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2
            val wh = if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2
            val wallDoorArea = dw * dh * wall.doorCount.coerceAtLeast(0)
            val wallWindowArea = ww * wh * wall.windowCount.coerceAtLeast(0)
            wallDoorArea + wallWindowArea
        }
        val netWallArea = max(0.0, grossWallArea - totalOpeningsArea)

        val rawCount = if (blockFaceAreaWithMortar > 0.0) netWallArea / blockFaceAreaWithMortar else 0.0
        val finalCount = if (rawCount <= 0.0) 0 else ceil((rawCount * wastageFactorMultiplier) - 1e-9).toInt().coerceAtLeast(0)

        // Nigerian Standard (NIS 87) Volume Method for molding hollow sandcrete blocks:
        // 1. Net solid volume per hollow block = (L * H * W in m3) * solid core fraction
        //    9" (>=210mm): ~33% hollow cores -> 67% solid (~0.01526 m3 for 450x225x225)
        //    6" (>=140mm): ~30% hollow cores -> 70% solid (~0.01063 m3 for 450x225x150)
        //    4" (<140mm):  ~25% hollow cores -> 75% solid (~0.00759 m3 for 450x225x100)
        val bLenM = effLenMm / 1000.0
        val bHtM = effHtMm / 1000.0
        val bWidthM = effWidthMm / 1000.0
        val solidFraction = when {
            effWidthMm >= 210.0 -> 0.67
            effWidthMm >= 140.0 -> 0.70
            else -> 0.75
        }
        val solidVolPerBlockM3 = bLenM * bHtM * bWidthM * solidFraction
        val wetSolidVolM3 = finalCount * solidVolPerBlockM3
        // Compaction / bulking dry volume factor = 1.25 for machine/tamped sandcrete
        val dryVolFactor = 1.25
        val dryMixVolM3 = wetSolidVolM3 * dryVolFactor

        val cParts = if (proj.mixCementParts > 0.0) proj.mixCementParts else 1.0
        val sParts = if (proj.mixSandParts > 0.0) proj.mixSandParts else 6.0
        val totalMixParts = cParts + sParts

        // Standard Nigeria OPC cement: 50kg bag @ 1440 kg/m3 bulk density -> 0.034722 m3 per bag
        val oneBagCementVolM3 = 50.0 / 1440.0
        val cementVolM3 = dryMixVolM3 * (cParts / totalMixParts)
        val cementBagsFraction = cementVolM3 / oneBagCementVolM3
        val cementBags = if (finalCount > 0 && cementBagsFraction > 0.0) max(1, ceil(cementBagsFraction - 1e-9).toInt()) else 0
        val cementCost = cementBags * proj.pricePerCementBagNaira

        // Standard Nigeria sharp sand bulk density: 1600 kg/m3 = 1.60 tonnes/m3
        val sandVolM3 = dryMixVolM3 * (sParts / totalMixParts)
        val calculatedSandTonnes = sandVolM3 * 1.60
        val sandCost = calculatedSandTonnes * proj.pricePerSandTonneNaira

        val blocksCost = finalCount * proj.pricePerBlockNaira
        val laborCostVal = finalCount * proj.pricePerLaborLayNaira
        // Grand total is price per individual block * no of blocks (including wastage) + logistics/transport
        val combinedTotal = blocksCost + proj.transportationCostNaira

        val layingMortarMetrics = EngineeringCalculator.computeLayingMortar(
            netAreaM2 = netWallArea,
            blockWidthMm = effWidthMm,
            enabled = opts.includeLayingMortar
        )
        val plasteringMetrics = EngineeringCalculator.computePlastering(
            netAreaM2 = netWallArea,
            enabled = opts.includePlastering
        )
        val lintelMetrics = EngineeringCalculator.computeLintels(
            proj = proj,
            code = codeSpec,
            enabled = opts.includeLintels
        )
        val ruleCheckSummary = EngineeringCalculator.runRuleChecks(proj, codeSpec)

        return ProjectMetrics(
            storeyCount = effStoreyCount,
            storeyBreakdown = perStorey,
            grossWallAreaM2 = grossWallArea,
            openingsAreaM2 = totalOpeningsArea,
            netWallAreaM2 = netWallArea,
            blockFaceAreaM2WithMortar = blockFaceAreaWithMortar,
            rawBlockCount = rawCount,
            finalBlockCount = finalCount,
            blockCost = blocksCost,
            mixCementParts = cParts,
            mixSandParts = sParts,
            solidVolumePerBlockM3 = solidVolPerBlockM3,
            dryMixVolumeM3 = dryMixVolM3,
            cementVolumeM3 = cementVolM3,
            sandVolumeM3 = sandVolM3,
            exactCementBags = cementBagsFraction,
            cementBagsCount = cementBags,
            cementBagsCost = cementCost,
            sandTonnes = calculatedSandTonnes,
            sandCost = sandCost,
            laborCost = laborCostVal,
            transportationCost = proj.transportationCostNaira,
            totalBoqCost = combinedTotal,
            designCodeId = codeSpec.id,
            designCodeShort = codeSpec.shortLabel,
            mortarJointMm = codeSpec.mortarJointMm,
            layingMortar = layingMortarMetrics,
            plastering = plasteringMetrics,
            lintels = lintelMetrics,
            ruleCheck = ruleCheckSummary
        )
    }
}
