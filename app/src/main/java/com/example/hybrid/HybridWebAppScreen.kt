package com.example.hybrid

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.remote.AiChatRepository
import com.example.data.remote.SubscriptionRepository
import com.example.ui.screens.LiveVoiceChatOverlay
import com.example.ui.screens.SplashScreen
import com.example.ui.viewmodel.AiChatViewModel
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

private const val HYBRID_TAG = "HybridWebAppScreen"
private const val APP_ASSETS_HOST = "appassets.androidplatform.net"
private const val APP_START_URL = "https://$APP_ASSETS_HOST/webapp/index.html"

private fun mimeTypeForPath(path: String): String {
    val lower = path.lowercase(Locale.US)
    return when {
        lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
        lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript"
        lower.endsWith(".css") -> "text/css"
        lower.endsWith(".json") -> "application/json"
        lower.endsWith(".webmanifest") -> "application/manifest+json"
        lower.endsWith(".png") -> "image/png"
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
        lower.endsWith(".svg") -> "image/svg+xml"
        lower.endsWith(".ico") -> "image/x-icon"
        lower.endsWith(".webp") -> "image/webp"
        lower.endsWith(".woff2") -> "font/woff2"
        lower.endsWith(".woff") -> "font/woff"
        lower.endsWith(".ttf") -> "font/ttf"
        else -> {
            val ext = MimeTypeMap.getFileExtensionFromUrl(lower)
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HybridWebAppScreen(
    deepLinkPaystackRef: String?,
    paystackResumeTick: Int,
    onConsumeDeepLinkPaystackRef: () -> Unit,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var isDark by remember { mutableStateOf(true) }
    var pageLoaded by remember { mutableStateOf(false) }
    var showSplash by remember { mutableStateOf(true) }
    var showNativeVoiceOverlay by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb != null) {
            cb.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showNativeVoiceOverlay = true
        } else {
            Toast.makeText(context, "Microphone permission is required for Live Voice AI.", Toast.LENGTH_LONG).show()
        }
    }

    // Update Android status & navigation bar icon colors dynamically to match Web App theme
    LaunchedEffect(isDark) {
        activity?.window?.let { win ->
            val controller = WindowCompat.getInsetsController(win, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    LaunchedEffect(pageLoaded) {
        if (pageLoaded) {
            delay(180L)
            showSplash = false
        }
    }

    // Safety fallback so splash never lingers on unexpected errors
    LaunchedEffect(Unit) {
        delay(2800L)
        showSplash = false
    }

    val evalJs: (String) -> Unit = remember {
        { js ->
            webViewRef?.post {
                webViewRef?.evaluateJavascript(js, null)
            }
        }
    }

    val launchGoogleSignIn: () -> Unit = remember(context, activity) {
        {
            val act = activity
            if (act == null) {
                Toast.makeText(context, "Unable to launch Google Sign-In.", Toast.LENGTH_SHORT).show()
            } else {
                scope.launch {
                    try {
                        val clientId = context.getString(R.string.default_web_client_id)
                        val cm = CredentialManager.create(context)
                        val option = GetSignInWithGoogleOption.Builder(clientId).build()
                        val req = GetCredentialRequest.Builder()
                            .addCredentialOption(option)
                            .build()
                        val result = cm.getCredential(act, req)
                        val cred = result.credential
                        if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                            val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                            // Sign in native Firebase Auth too (powers Firebase.ai + Live Voice quota/history)
                            runCatching {
                                val fbCred = GoogleAuthProvider.getCredential(idToken, null)
                                FirebaseAuth.getInstance().signInWithCredential(fbCred).await()
                            }.onFailure { err ->
                                Log.w(HYBRID_TAG, "Native FirebaseAuth signInWithCredential failed", err)
                            }
                            evalJs("window.__bmOnNativeGoogleAuth && window.__bmOnNativeGoogleAuth(${JSONObject.quote(idToken)});")
                        } else {
                            evalJs("window.__bmOnNativeGoogleAuthError && window.__bmOnNativeGoogleAuthError('Unexpected Google credential type.');")
                        }
                    } catch (_: GetCredentialCancellationException) {
                        evalJs("window.__bmOnNativeGoogleAuthError && window.__bmOnNativeGoogleAuthError('');")
                    } catch (err: Exception) {
                        Log.w(HYBRID_TAG, "Google Sign-In failed", err)
                        val msg = err.message ?: "Google Sign-In failed. Please try again."
                        evalJs("window.__bmOnNativeGoogleAuthError && window.__bmOnNativeGoogleAuthError(${JSONObject.quote(msg)});")
                    }
                }
            }
        }
    }

    val openVoiceOverlay: () -> Unit = remember {
        {
            if (FirebaseAuth.getInstance().currentUser == null) {
                Toast.makeText(context, "Sign in with Google once to enable native Live Voice AI.", Toast.LENGTH_LONG).show()
            } else {
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    showNativeVoiceOverlay = true
                } else {
                    micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    // Forward Paystack deep-link return into the Web App verifier
    LaunchedEffect(deepLinkPaystackRef, pageLoaded) {
        val ref = deepLinkPaystackRef?.trim()
        if (!ref.isNullOrEmpty() && pageLoaded) {
            evalJs("window.__bmOnNativePaystackReturn && window.__bmOnNativePaystackReturn(${JSONObject.quote(ref)});")
            onConsumeDeepLinkPaystackRef()
        }
    }

    // Refresh entitlements when returning from external Paystack browser
    LaunchedEffect(paystackResumeTick) {
        if (paystackResumeTick > 1 && pageLoaded) {
            evalJs("window.__bmOnNativeResume && window.__bmOnNativeResume();")
        }
    }

    // Android hardware/gesture Back button routes into Web App overlays/tabs first
    BackHandler(enabled = !showNativeVoiceOverlay) {
        val wv = webViewRef
        if (wv == null) {
            onExitApp()
        } else {
            wv.evaluateJavascript("Boolean(window.__bmHandleAndroidBack && window.__bmHandleAndroidBack())") { raw ->
                val handled = raw?.trim() == "true"
                if (!handled) {
                    onExitApp()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface("BlockMasterNative")
                destroy()
            }
            webViewRef = null
        }
    }

    val containerColor = if (isDark) Color(0xFF090A0F) else Color(0xFFF8FAFC)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(containerColor)
            .systemBarsPadding()
            .imePadding()
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(AndroidColor.parseColor("#090A0F"))

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        @Suppress("DEPRECATION")
                        databaseEnabled = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        allowFileAccess = false
                        allowContentAccess = true
                        mediaPlaybackRequiresUserGesture = false
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        setSupportMultipleWindows(true)
                        textZoom = 100
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }

                    val bridge = BlockMasterWebBridge(
                        context = ctx,
                        scope = scope,
                        evaluateJs = { js -> post { evaluateJavascript(js, null) } },
                        onRequestGoogleSignIn = launchGoogleSignIn,
                        onOpenNativeVoiceChat = openVoiceOverlay,
                        onSystemBarsDarkChange = { dark -> isDark = dark },
                        onWebSignOutCallback = { showNativeVoiceOverlay = false }
                    )
                    addJavascriptInterface(bridge, "BlockMasterNative")

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            val url = request.url ?: return null
                            if (!url.host.equals(APP_ASSETS_HOST, ignoreCase = true)) {
                                return null
                            }
                            val rawPath = url.path.orEmpty()
                            val relPath = when {
                                rawPath.isEmpty() || rawPath == "/" || rawPath == "/webapp" || rawPath == "/webapp/" -> "webapp/index.html"
                                rawPath.startsWith("/webapp/") -> rawPath.removePrefix("/")
                                else -> "webapp/${rawPath.removePrefix("/")}"
                            }
                            // Prevent path traversal outside assets/webapp/
                            if (relPath.contains("..") || !relPath.startsWith("webapp/")) {
                                return WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    403,
                                    "Forbidden",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0))
                                )
                            }
                            return try {
                                val stream = ctx.assets.open(relPath)
                                val mime = mimeTypeForPath(relPath)
                                val encoding = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json")) "UTF-8" else null
                                WebResourceResponse(mime, encoding, stream)
                            } catch (_: Exception) {
                                // SPA fallback for client routes inside /webapp/
                                if (!relPath.contains(".")) {
                                    runCatching {
                                        WebResourceResponse("text/html", "UTF-8", ctx.assets.open("webapp/index.html"))
                                    }.getOrNull()
                                } else {
                                    WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        404,
                                        "Not Found",
                                        emptyMap(),
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            val uri = request.url ?: return false
                            val host = uri.host.orEmpty()
                            val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
                            if (host.equals(APP_ASSETS_HOST, ignoreCase = true)) {
                                return false
                            }
                            if (scheme in setOf("http", "https", "mailto", "tel", "whatsapp")) {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, uri).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }.onFailure {
                                    Log.w(HYBRID_TAG, "Could not launch external URL: $uri", it)
                                }
                                return true
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            pageLoaded = true
                            view.evaluateJavascript(
                                "document.body && !document.body.classList.contains('light')"
                            ) { raw ->
                                isDark = raw?.trim() != "false"
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(
                            webView: WebView?,
                            callback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            filePathCallback?.onReceiveValue(null)
                            filePathCallback = callback
                            return try {
                                val acceptTypes = fileChooserParams?.acceptTypes
                                    ?.filter { it.isNotBlank() }
                                    ?.toTypedArray()
                                    ?.takeIf { it.isNotEmpty() }
                                    ?: arrayOf("image/*", "application/pdf", "*/*")
                                filePickerLauncher.launch(acceptTypes)
                                true
                            } catch (err: Exception) {
                                Log.w(HYBRID_TAG, "onShowFileChooser failed", err)
                                filePathCallback?.onReceiveValue(null)
                                filePathCallback = null
                                false
                            }
                        }

                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if (request == null) return
                            val audioOnly = request.resources.all {
                                it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                            }
                            if (audioOnly) {
                                request.grant(request.resources)
                            } else {
                                request.deny()
                            }
                        }

                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?
                        ): Boolean {
                            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                            val tempWebView = WebView(ctx).apply {
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        w: WebView?,
                                        req: WebResourceRequest?
                                    ): Boolean {
                                        val uri = req?.url ?: return true
                                        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
                                        if (scheme in setOf("http", "https", "mailto", "tel", "whatsapp")) {
                                            runCatching {
                                                ctx.startActivity(
                                                    Intent(Intent.ACTION_VIEW, uri).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            }
                                        }
                                        w?.destroy()
                                        return true
                                    }
                                }
                            }
                            transport.webView = tempWebView
                            resultMsg.sendToTarget()
                            return true
                        }
                    }

                    loadUrl(APP_START_URL)
                    webViewRef = this
                }
            }
        )

        // Native Live Voice AI overlay (reuses reliable SpeechRecognizer + TextToSpeech)
        val fbUser = FirebaseAuth.getInstance().currentUser
        if (showNativeVoiceOverlay && fbUser != null) {
            val aiViewModel: AiChatViewModel = viewModel(
                key = "hybrid_ai_${fbUser.uid}",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        AiChatViewModel(
                            repository = AiChatRepository(db),
                            subscriptionRepository = SubscriptionRepository(db),
                            currentUserId = fbUser.uid
                        )
                    }
                }
            )
            LiveVoiceChatOverlay(
                aiViewModel = aiViewModel,
                pendingPlanBitmap = null,
                onClose = { showNativeVoiceOverlay = false }
            )
        }

        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(animationSpec = tween(durationMillis = 280))
        ) {
            SplashScreen()
        }
    }
}
