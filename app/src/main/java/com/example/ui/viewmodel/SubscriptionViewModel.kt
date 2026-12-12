package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.EntitlementStatus
import com.example.data.remote.OPayBillingInfo
import com.example.data.remote.SubscriptionPlan
import com.example.data.remote.SubscriptionRepository
import com.example.data.remote.SubscriptionRequestDoc
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SubscriptionViewModel(
    private val repository: SubscriptionRepository,
    private val currentUserId: String
) : ViewModel() {

    val entitlementStatus: StateFlow<EntitlementStatus> = repository.observeEntitlement(currentUserId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = EntitlementStatus(isAdmin = repository.isCurrentUserVerifiedAdmin())
        )

    val billingInfo: StateFlow<OPayBillingInfo> = repository.observeBillingConfig(currentUserId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = SubscriptionRepository.buildDefaultBillingFromBuildConfig()
        )

    val myRequests: StateFlow<List<SubscriptionRequestDoc>> = repository.observeMySubscriptionRequests(currentUserId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val adminRequests: StateFlow<List<SubscriptionRequestDoc>> = repository.observeAllRequestsForAdmin()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val pendingAdminRequestCount: StateFlow<Int> = adminRequests
        .map { list -> list.count { it.status == "pending" } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = 0
        )

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    val userTransferCode: String = SubscriptionRepository.buildTransferCode(currentUserId)

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun submitOpayPaymentProof(plan: SubscriptionPlan, senderName: String, opayRef: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.submitOpayPaymentProof(plan, senderName, opayRef)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "OPay payment proof submitted! Your Pro plan unlocks automatically once verified."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to submit OPay reference."
            }
        }
    }

    fun saveBillingConfig(
        bankName: String,
        accountNumber: String,
        accountName: String,
        whatsappNumber: String
    ) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.saveBillingConfig(bankName, accountNumber, accountName, whatsappNumber)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "OPay receiving account saved! All app users now see these details."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Failed to save OPay details."
            }
        }
    }

    fun approveRequest(request: SubscriptionRequestDoc) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.approveAndActivateRequest(request)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "Verified! ${request.userEmail} now has ${request.planId.uppercase()} Pro access (non-admin)."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Approval failed."
            }
        }
    }

    fun rejectRequest(requestId: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.rejectRequest(requestId)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "Request rejected."
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Action failed."
            }
        }
    }

    fun adminGrantProByUid(targetUid: String, plan: SubscriptionPlan, refNote: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.adminGrantProByUid(targetUid, plan, refNote)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "Activated ${plan.label} for UID $targetUid (Pro only)"
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Grant failed."
            }
        }
    }
}
