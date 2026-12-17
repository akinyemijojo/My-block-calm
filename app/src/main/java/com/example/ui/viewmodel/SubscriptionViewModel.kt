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

    private val _isPaystackBusy = MutableStateFlow(false)
    val isPaystackBusy: StateFlow<Boolean> = _isPaystackBusy.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _pendingCheckoutUrl = MutableStateFlow<String?>(null)
    val pendingCheckoutUrl: StateFlow<String?> = _pendingCheckoutUrl.asStateFlow()

    private val _pendingPaystackRef = MutableStateFlow(repository.loadPendingPaystackRef(currentUserId))
    val pendingPaystackRef: StateFlow<String> = _pendingPaystackRef.asStateFlow()

    val paystackBackendUrl: StateFlow<String> = repository.observePaystackBackendUrl()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SubscriptionRepository.buildDefaultPaystackBackendFromBuildConfig()
        )

    private var hasCheckedPendingClaims = false

    val userTransferCode: String = SubscriptionRepository.buildTransferCode(currentUserId)

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun clearPendingCheckoutUrl() {
        _pendingCheckoutUrl.value = null
    }

    fun startPaystackUsdCheckout(plan: SubscriptionPlan) {
        if (_isPaystackBusy.value) return
        viewModelScope.launch {
            _isPaystackBusy.value = true
            val result = repository.initializePaystackUsd(plan, paystackBackendUrl.value)
            _isPaystackBusy.value = false
            result.onSuccess { init ->
                _pendingPaystackRef.value = init.reference
                _pendingCheckoutUrl.value = init.authorizationUrl
                if (init.fallbackNote.isNotBlank()) {
                    _feedbackMessage.value = init.fallbackNote
                }
            }.onFailure { err ->
                _feedbackMessage.value = err.localizedMessage ?: "Could not start Paystack USD checkout."
            }
        }
    }

    fun verifyPaystackPayment(referenceOverride: String? = null, silentIfPending: Boolean = false) {
        val targetRef = (referenceOverride ?: _pendingPaystackRef.value).trim()
        if (targetRef.isBlank() || _isPaystackBusy.value) return
        viewModelScope.launch {
            _isPaystackBusy.value = true
            if (!referenceOverride.isNullOrBlank()) {
                repository.savePendingPaystackRef(currentUserId, targetRef)
                _pendingPaystackRef.value = targetRef
            }
            val result = repository.verifyPaystackUsd(targetRef, paystackBackendUrl.value)
            _isPaystackBusy.value = false
            result.onSuccess { verify ->
                if (verify.verified) {
                    _pendingPaystackRef.value = ""
                    _feedbackMessage.value = verify.message
                } else if (!silentIfPending) {
                    _feedbackMessage.value = verify.message
                }
            }.onFailure { err ->
                if (!silentIfPending) {
                    _feedbackMessage.value = err.localizedMessage ?: "Could not verify USD payment."
                }
            }
        }
    }

    fun claimPendingPaystackPaymentsIfReady() {
        if (hasCheckedPendingClaims) return
        val backend = paystackBackendUrl.value
        if (!SubscriptionRepository.isValidHttpsBackendUrl(backend)) return
        hasCheckedPendingClaims = true
        viewModelScope.launch {
            val result = repository.claimPendingPaystackPayments(backend)
            val count = result.getOrDefault(0)
            if (count > 0) {
                _feedbackMessage.value = "Your USD Paystack subscription has been unlocked automatically!"
            }
        }
    }

    fun savePaystackBackendUrl(url: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            val result = repository.savePaystackBackendUrl(url)
            _isSubmitting.value = false
            _feedbackMessage.value = if (result.isSuccess) {
                "Paystack backend URL saved and synced to all app users!"
            } else {
                result.exceptionOrNull()?.localizedMessage ?: "Could not save Paystack backend URL."
            }
        }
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
