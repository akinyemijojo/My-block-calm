package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.database.AppDatabase
import com.example.data.local.entity.BlockProject
import com.example.data.repository.BlockRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max

class BlockViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val repository = BlockRepository(database.blockProjectDao())

    // UI state for navigation tab: 0=Dashboard, 1=Calculator, 2=Estimation, 3=Share
    private val _currentTab = MutableStateFlow(0)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    // Settings panel state
    private val _isDarkMode = MutableStateFlow(true) // Dark mode as default premium vibe
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _currencySymbol = MutableStateFlow("₦")
    val currencySymbol: StateFlow<String> = _currencySymbol.asStateFlow()

    // Active project editor state - starts with Nigerian 9-inch blocks template
    private val _activeProject = MutableStateFlow(BlockProject(name = "New Estimation"))
    val activeProject: StateFlow<BlockProject> = _activeProject.asStateFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)

    fun setCurrentUserId(uid: String?) {
        _currentUserId.value = uid
        _activeProject.value = BlockProject(name = "New Estimation", userId = uid ?: "")
        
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

    // Estimation details calculated live based on active project state
    val activeProjectCalculations = _activeProject.map { proj ->
        calculateProjectMetrics(proj)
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
        _activeProject.value = updater(_activeProject.value)
    }

    fun loadProjectIntoEditor(project: BlockProject) {
        _activeProject.value = project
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
        val metrics = calculateProjectMetrics(project)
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
            }
        }
    }

    fun resetEditor() {
        _activeProject.value = BlockProject(name = "New Estimation", userId = _currentUserId.value ?: "")
    }

    private fun saveProjectToRealtimeDatabase(project: BlockProject) {
        try {
            val user = FirebaseAuth.getInstance().currentUser
            if (user != null) {
                val dbRef = FirebaseDatabase.getInstance().getReference("users")
                    .child(user.uid)
                    .child("projects")
                    .child(project.id.toString())
                dbRef.setValue(project)
            }
        } catch (e: Exception) {
            // Safe fallback for offline mode
        }
    }

    private fun deleteProjectFromRealtimeDatabase(projectId: Int) {
        try {
            val user = FirebaseAuth.getInstance().currentUser
            if (user != null) {
                val dbRef = FirebaseDatabase.getInstance().getReference("users")
                    .child(user.uid)
                    .child("projects")
                    .child(projectId.toString())
                dbRef.removeValue()
            }
        } catch (e: Exception) {
            // Safe fallback for offline mode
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

    // Direct metric estimation calculation data structure
    data class ProjectMetrics(
        val grossWallAreaM2: Double = 0.0,
        val openingsAreaM2: Double = 0.0,
        val netWallAreaM2: Double = 0.0,
        val blockFaceAreaM2WithMortar: Double = 0.0,
        val rawBlockCount: Double = 0.0,
        val finalBlockCount: Int = 0,
        
        // BOQ / Bills of Quantities
        val blockCost: Double = 0.0,
        val cementBagsCount: Int = 0,
        val cementBagsCost: Double = 0.0,
        val sandTonnes: Double = 0.0,
        val sandCost: Double = 0.0,
        val laborCost: Double = 0.0,
        val transportationCost: Double = 0.0,
        val totalBoqCost: Double = 0.0
    )

    fun calculateProjectMetrics(proj: BlockProject): ProjectMetrics {
        // Nigeria standard mortar joints add ~12.5mm / 0.5" thickness to length and height of blocks
        val mortarJointMm = 12.5
        val avgBlockLengthWithMortarM = (proj.blockLengthMm + mortarJointMm) / 1000.0
        val avgBlockHeightWithMortarM = (proj.blockHeightMm + mortarJointMm) / 1000.0
        val blockFaceAreaWithMortar = avgBlockLengthWithMortarM * avgBlockHeightWithMortarM

        // Multiwall calculations: sum the areas of all individual walls
        val wallsList = proj.getParsedWalls(proj.wallCount)
        val grossWallArea = wallsList.sumOf { it.length * it.height }

        val totalOpeningsArea = wallsList.sumOf { wall ->
            val wallDoorArea = proj.doorWidthM * proj.doorHeightM * wall.doorCount
            val wallWindowArea = proj.windowWidthM * proj.windowHeightM * wall.windowCount
            wallDoorArea + wallWindowArea
        }
        val netWallArea = max(0.0, grossWallArea - totalOpeningsArea)

        val rawCount = if (blockFaceAreaWithMortar > 0) netWallArea / blockFaceAreaWithMortar else 0.0
        val wastageFactorMultiplier = 1.0 + (proj.wastageFactorPercent / 100.0)
        val finalCount = ceil(rawCount * wastageFactorMultiplier).toInt()

        // Cement efficiency factor depending on block size/thickness
        // 9 inches (225mm) -> ~50 blocks per bag of cement
        // 6 inches (150mm) -> ~65 blocks per bag of cement
        // 4 inches (100mm) -> ~80 blocks per bag of cement
        val blocksPerBag = when {
            proj.blockWidthMm >= 210.0 -> 50
            proj.blockWidthMm >= 140.0 -> 65
            else -> 80
        }

        val cementBagsFraction = if (blocksPerBag > 0) finalCount.toDouble() / blocksPerBag else 0.0
        val cementBags = ceil(cementBagsFraction).toInt()
        val cementCost = cementBags * proj.pricePerCementBagNaira

        // Sand tonnage estimator: roughly 0.35 tonnes of sharp sand per bag of cement mixed 1:6
        val calculatedSandTonnes = cementBags * 0.35
        val sandCost = calculatedSandTonnes * proj.pricePerSandTonneNaira

        val blocksCost = finalCount * proj.pricePerBlockNaira
        val laborCostVal = finalCount * proj.pricePerLaborLayNaira
        // Grand total is price per individual block * no of blocks (including wastage) + logistics/transport
        val combinedTotal = blocksCost + proj.transportationCostNaira

        return ProjectMetrics(
            grossWallAreaM2 = grossWallArea,
            openingsAreaM2 = totalOpeningsArea,
            netWallAreaM2 = netWallArea,
            blockFaceAreaM2WithMortar = blockFaceAreaWithMortar,
            rawBlockCount = rawCount,
            finalBlockCount = finalCount,
            blockCost = blocksCost,
            cementBagsCount = cementBags,
            cementBagsCost = cementCost,
            sandTonnes = calculatedSandTonnes,
            sandCost = sandCost,
            laborCost = laborCostVal,
            transportationCost = proj.transportationCostNaira,
            totalBoqCost = combinedTotal
        )
    }
}
