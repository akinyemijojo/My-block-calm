package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppUser(
    val uid: String,
    val email: String,
    val name: String = ""
)

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    data class Success(val user: AppUser) : AuthState()
    data class NeedsVerification(val email: String) : AuthState()
    data class Error(val message: String) : AuthState()
}

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }

    private val _currentUser = MutableStateFlow<AppUser?>(null)
    val currentUser: StateFlow<AppUser?> = _currentUser.asStateFlow()

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    init {
        // Check current session state automatically
        try {
            auth.currentUser?.let { firebaseUser ->
                if (firebaseUser.isEmailVerified) {
                    _currentUser.value = AppUser(
                        uid = firebaseUser.uid,
                        email = firebaseUser.email ?: "",
                        name = firebaseUser.displayName ?: ""
                    )
                    fetchUserProfile(firebaseUser.uid)
                } else {
                    _currentUser.value = null
                }
            }
        } catch (e: Exception) {
            // FirebaseAuth might fail to initialize if keys are extremely invalid; handle gracefully
            _currentUser.value = null
        }
    }

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            application.getString(R.string.firestore_database_id)
        )
    }

    fun saveUserProfileToDatabase(
        uid: String,
        email: String,
        name: String,
        onFinished: (() -> Unit)? = null
    ) {
        try {
            val dbRef = FirebaseDatabase.getInstance().getReference("users").child(uid).child("profile")
            val profile = mapOf(
                "uid" to uid,
                "email" to email,
                "name" to name,
                "createdAt" to System.currentTimeMillis()
            )
            dbRef.setValue(profile)
        } catch (_: Exception) {
            // Safe fallback for RTDB
        }

        try {
            val userDocPath = "users/$uid"
            val firestoreProfile = mapOf(
                "uid" to uid,
                "email" to email,
                "name" to name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").document(uid)
                .set(firestoreProfile, SetOptions.merge())
                .addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        task.exception?.let { err ->
                            handleFirestoreError(err, OperationType.WRITE, userDocPath)
                        }
                    }
                    onFinished?.invoke()
                }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            onFinished?.invoke()
        }
    }

    fun fetchUserProfile(uid: String) {
        if (uid == "demo_sandbox_user") return
        try {
            val dbRef = FirebaseDatabase.getInstance().getReference("users").child(uid).child("profile")
            dbRef.get().addOnSuccessListener { snapshot ->
                val name = snapshot.child("name").getValue(String::class.java) ?: ""
                _currentUser.value = _currentUser.value?.copy(name = name)
            }
        } catch (e: Exception) {
            // Safe fallback
        }
    }

    fun login(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _authState.value = AuthState.Error("Email and password fields cannot be empty.")
            return
        }
        _authState.value = AuthState.Loading
        try {
            auth.signInWithEmailAndPassword(email.trim(), password)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        val firebaseUser = auth.currentUser
                        if (firebaseUser != null) {
                            // Check if email is verified
                            if (!firebaseUser.isEmailVerified) {
                                try {
                                    firebaseUser.sendEmailVerification()
                                } catch (e: Exception) {
                                    // ignore resend error
                                }
                                auth.signOut()
                                _currentUser.value = null
                                _authState.value = AuthState.NeedsVerification(firebaseUser.email ?: email.trim())
                                return@addOnCompleteListener
                            }

                            val appUser = AppUser(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email ?: "",
                                name = firebaseUser.displayName ?: ""
                            )
                            _currentUser.value = appUser
                            saveUserProfileToDatabase(
                                firebaseUser.uid,
                                firebaseUser.email ?: "",
                                firebaseUser.displayName ?: ""
                            )
                            fetchUserProfile(firebaseUser.uid)
                            _authState.value = AuthState.Success(appUser)
                        } else {
                            _authState.value = AuthState.Error("Authentication succeeded but user records could not be loaded.")
                        }
                    } else {
                        val errorMsg = task.exception?.localizedMessage ?: "Failed to log in."
                        if (errorMsg.contains("API key", ignoreCase = true) || errorMsg.contains("not valid", ignoreCase = true)) {
                            _authState.value = AuthState.Error(
                                "Invalid Firebase API Key setup. Please update your google-services.json file, or toggle local bypass below to preview."
                            )
                        } else {
                            _authState.value = AuthState.Error(errorMsg)
                        }
                    }
                }
        } catch (e: Exception) {
            _authState.value = AuthState.Error(e.localizedMessage ?: "Firebase error occurred.")
        }
    }

    fun signUp(email: String, password: String, displayName: String) {
        if (email.isBlank() || password.isBlank() || displayName.isBlank()) {
            _authState.value = AuthState.Error("All fields including your name are required.")
            return
        }
        _authState.value = AuthState.Loading
        try {
            auth.createUserWithEmailAndPassword(email.trim(), password)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        val firebaseUser = auth.currentUser
                        if (firebaseUser != null) {
                            // Update display name in Firebase Auth
                            try {
                                val profileUpdates = com.google.firebase.auth.UserProfileChangeRequest.Builder()
                                    .setDisplayName(displayName.trim())
                                    .build()
                                firebaseUser.updateProfile(profileUpdates)
                            } catch (e: Exception) {
                                // optional update
                            }

                            // Send email verification
                            try {
                                firebaseUser.sendEmailVerification()
                            } catch (e: Exception) {
                                // optional
                            }

                            val signupEmail = firebaseUser.email ?: email.trim()
                            val signupName = displayName.trim()
                            saveUserProfileToDatabase(firebaseUser.uid, signupEmail, signupName) {
                                // Do NOT stay signed in automatically. Require email verification first.
                                auth.signOut()
                                _currentUser.value = null
                                _authState.value = AuthState.NeedsVerification(email.trim())
                            }
                        } else {
                            _authState.value = AuthState.Error("Registration succeeded but user session could not be established.")
                        }
                    } else {
                        val errorMsg = task.exception?.localizedMessage ?: "Failed to sign up."
                        if (errorMsg.contains("API key", ignoreCase = true) || errorMsg.contains("not valid", ignoreCase = true)) {
                            _authState.value = AuthState.Error(
                                "Invalid Firebase API Key setup. Please update your google-services.json file, or toggle local bypass below to preview."
                            )
                        } else {
                            _authState.value = AuthState.Error(errorMsg)
                        }
                    }
                }
        } catch (e: Exception) {
            _authState.value = AuthState.Error(e.localizedMessage ?: "Firebase error occurred.")
        }
    }

    fun resendVerificationEmail(email: String, onCompleted: (Boolean, String?) -> Unit) {
        val user = auth.currentUser
        if (user != null) {
            user.sendEmailVerification().addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    onCompleted(true, null)
                } else {
                    onCompleted(false, task.exception?.localizedMessage ?: "Failed to resend verification email.")
                }
            }
        } else {
            onCompleted(true, "Please try logging in to trigger a new verification link.")
        }
    }

    fun backToLogin() {
        _authState.value = AuthState.Idle
    }

    fun loginWithDemoAccount() {
        _authState.value = AuthState.Loading
        val demoUser = AppUser(
            uid = "demo_sandbox_user",
            email = "demo.workspace@aistudio.local"
        )
        _currentUser.value = demoUser
        _authState.value = AuthState.Success(demoUser)
    }

    fun signInWithGoogle(idToken: String) {
        _authState.value = AuthState.Loading
        try {
            val credential = com.google.firebase.auth.GoogleAuthProvider.getCredential(idToken, null)
            auth.signInWithCredential(credential)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        val firebaseUser = auth.currentUser
                        if (firebaseUser != null) {
                            val appUser = AppUser(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email ?: "",
                                name = firebaseUser.displayName ?: ""
                            )
                            _currentUser.value = appUser
                            saveUserProfileToDatabase(firebaseUser.uid, firebaseUser.email ?: "", firebaseUser.displayName ?: "")
                            fetchUserProfile(firebaseUser.uid)
                            _authState.value = AuthState.Success(appUser)
                        } else {
                            _authState.value = AuthState.Error("Google Sign-In succeeded, but user records could not be retrieved.")
                        }
                    } else {
                        val errorMsg = task.exception?.localizedMessage ?: "Failed to sign in with Google."
                        _authState.value = AuthState.Error(errorMsg)
                    }
                }
        } catch (e: Exception) {
            _authState.value = AuthState.Error(e.localizedMessage ?: "Google Sign-In Firebase error.")
        }
    }

    fun sendPasswordReset(email: String, onCompleted: (Boolean, String?) -> Unit) {
        if (email.isBlank()) {
            onCompleted(false, "Please enter your email address to recover your password.")
            return
        }
        try {
            auth.sendPasswordResetEmail(email.trim())
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        onCompleted(true, null)
                    } else {
                        onCompleted(false, task.exception?.localizedMessage ?: "Failed to initiate password reset email link.")
                    }
                }
        } catch (e: Exception) {
            onCompleted(false, e.localizedMessage ?: "Firebase error occurred.")
        }
    }

    fun logout(context: Context? = null) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (context != null) {
                    try {
                        CredentialManager.create(context.applicationContext)
                            .clearCredentialState(ClearCredentialStateRequest())
                    } catch (e: Exception) {
                        Log.w("Auth", "Failed to clear credential state: ${e.message}")
                    }
                }
                try {
                    auth.signOut()
                } catch (_: Exception) {
                    // Ignore if auth wasn't initialized cleanly
                }
                _currentUser.value = null
                _authState.value = AuthState.Idle
            }
        }
    }

    fun clearError() {
        _authState.value = AuthState.Idle
    }
}
