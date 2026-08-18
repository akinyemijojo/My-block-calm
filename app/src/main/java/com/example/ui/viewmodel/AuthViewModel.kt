package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppUser(
    val uid: String,
    val email: String,
    val name: String = ""
)

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    data class Success(val user: AppUser) : AuthState()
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
                _currentUser.value = AppUser(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    name = firebaseUser.displayName ?: ""
                )
                fetchUserProfile(firebaseUser.uid)
            }
        } catch (e: Exception) {
            // FirebaseAuth might fail to initialize if keys are extremely invalid; handle gracefully
            _currentUser.value = null
        }
    }

    fun saveUserProfileToDatabase(uid: String, email: String, name: String) {
        try {
            val dbRef = FirebaseDatabase.getInstance().getReference("users").child(uid).child("profile")
            val profile = mapOf(
                "uid" to uid,
                "email" to email,
                "name" to name,
                "createdAt" to System.currentTimeMillis()
            )
            dbRef.setValue(profile)
        } catch (e: Exception) {
            // Safe fallback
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
                            val appUser = AppUser(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email ?: "",
                                name = firebaseUser.displayName ?: ""
                            )
                            _currentUser.value = appUser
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

                            val appUser = AppUser(
                                uid = firebaseUser.uid,
                                email = firebaseUser.email ?: "",
                                name = displayName.trim()
                            )
                            _currentUser.value = appUser
                            saveUserProfileToDatabase(firebaseUser.uid, firebaseUser.email ?: "", displayName.trim())
                            _authState.value = AuthState.Success(appUser)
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

    fun logout() {
        try {
            auth.signOut()
        } catch (e: Exception) {
            // Ignore if auth wasn't initialized cleanly
        }
        _currentUser.value = null
        _authState.value = AuthState.Idle
    }

    fun clearError() {
        _authState.value = AuthState.Idle
    }
}
