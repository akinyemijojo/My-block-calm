package com.example.utils

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val intentToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.takeIf { it.isNotBlank() }
            val configuredToken = BuildConfig.FIREBASE_APPCHECK_DEBUG_TOKEN
                .trim()
                .takeIf { it.isNotBlank() && it != "configure_in_secrets" }
            val debugToken = intentToken ?: configuredToken

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before DebugAppCheckProviderFactory reads it
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra or BuildConfig.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "PlayIntegrityAppCheckProviderFactory installed.")
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

fun getDebugAppCheckSecret(context: Context): String? {
    if (!BuildConfig.DEBUG) return null
    return try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val prefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val direct = prefs.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
        if (direct != null) return direct

        // Fallback: scan shared_prefs in case persistenceKey format differs
        val prefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
        prefsDir.listFiles()
            ?.firstOrNull { it.name.startsWith(DEBUG_STORE_PREFIX) && it.name.endsWith(".xml") }
            ?.let { file ->
                val storeName = file.name.removeSuffix(".xml")
                context.getSharedPreferences(storeName, Context.MODE_PRIVATE)
                    .getString(DEBUG_SECRET_KEY, null)
                    ?.takeIf { it.isNotBlank() }
            }
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read App Check debug secret", e)
        null
    }
}

fun resolveDebugAppCheckSecret(context: Context, onResolved: (String?) -> Unit) {
    if (!BuildConfig.DEBUG) {
        onResolved(null)
        return
    }
    val cached = getDebugAppCheckSecret(context)
    if (!cached.isNullOrBlank()) {
        onResolved(cached)
        return
    }
    try {
        FirebaseAppCheck.getInstance()
            .getAppCheckToken(false)
            .addOnCompleteListener {
                onResolved(getDebugAppCheckSecret(context))
            }
    } catch (e: Exception) {
        Log.w(TAG, "Unable to trigger App Check debug token generation", e)
        onResolved(null)
    }
}
