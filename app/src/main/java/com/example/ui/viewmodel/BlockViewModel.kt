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
        val totalBoqCost: Double = 0.0
    )

    fun calculateProjectMetrics(proj: BlockProject): ProjectMetrics {
        // Nigeria standard mortar joints add ~12.5mm / 0.5" thickness to length and height of blocks
        val mortarJointMm = 12.5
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
            totalBoqCost = combinedTotal
        )
    }
}
