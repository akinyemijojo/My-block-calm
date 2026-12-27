package com.example.hybrid

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.local.database.AppDatabase
import com.example.data.local.entity.BlockProject
import com.example.utils.shareFileUri
import com.example.utils.shareTextReport
import com.example.utils.shareToEmailReport
import com.example.utils.shareToInstagramReport
import com.example.utils.shareToWhatsAppReport
import com.example.utils.shareToXReport
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

private const val BRIDGE_TAG = "BlockMasterWebBridge"
private const val MIGRATION_PREFS = "bm_hybrid_room_migration"

class BlockMasterWebBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val evaluateJs: (String) -> Unit,
    private val onRequestGoogleSignIn: () -> Unit,
    private val onOpenNativeVoiceChat: () -> Unit,
    private val onSystemBarsDarkChange: (Boolean) -> Unit,
    private val onWebSignOutCallback: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    @JavascriptInterface
    fun isNativeAndroid(): Boolean = true

    @JavascriptInterface
    fun getAppVersion(): String = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

    @JavascriptInterface
    fun hasNativeFirebaseUser(): Boolean = runCatching {
        FirebaseAuth.getInstance().currentUser != null
    }.getOrDefault(false)

    @JavascriptInterface
    fun requestGoogleSignIn() {
        mainHandler.post { onRequestGoogleSignIn() }
    }

    @JavascriptInterface
    fun onWebSignOut() {
        mainHandler.post {
            runCatching { FirebaseAuth.getInstance().signOut() }
            onWebSignOutCallback()
        }
    }

    @JavascriptInterface
    fun openNativeVoiceChat() {
        mainHandler.post { onOpenNativeVoiceChat() }
    }

    @JavascriptInterface
    fun setSystemBarsDark(isDark: Boolean) {
        mainHandler.post { onSystemBarsDarkChange(isDark) }
    }

    @JavascriptInterface
    fun copyText(text: String, toastMsg: String) {
        mainHandler.post {
            runCatching {
                val cb = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Block Master", text))
                val msg = toastMsg.ifBlank { "Copied to clipboard!" }
                Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Log.w(BRIDGE_TAG, "copyText failed", err)
            }
        }
    }

    @JavascriptInterface
    fun shareText(text: String, subject: String, channel: String) {
        mainHandler.post {
            val safeSubject = subject.ifBlank { "Block Master by AJO" }
            when (channel.trim().lowercase()) {
                "whatsapp" -> shareToWhatsAppReport(context, text)
                "email" -> shareToEmailReport(context, safeSubject, text)
                "x", "twitter" -> shareToXReport(context, text)
                "instagram" -> shareToInstagramReport(context, text)
                else -> shareTextReport(context, text)
            }
        }
    }

    @JavascriptInterface
    fun openExternalUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme !in setOf("http", "https", "mailto", "tel", "whatsapp")) {
            Log.w(BRIDGE_TAG, "Blocked unsupported external URI scheme: $scheme")
            return
        }
        mainHandler.post {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure { err ->
                Log.w(BRIDGE_TAG, "openExternalUrl failed: $trimmed", err)
                Toast.makeText(appContext, "No app found to open this link.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @JavascriptInterface
    fun saveBase64File(
        filename: String,
        mimeType: String,
        base64Data: String,
        shareAfter: Boolean
    ): String {
        return try {
            val cleanName = filename
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "BlockMaster_Report_${System.currentTimeMillis()}.bin" }
            val safeMime = mimeType.ifBlank { "application/octet-stream" }
            val rawBase64 = if (base64Data.contains(",")) base64Data.substringAfter(",") else base64Data
            val bytes = Base64.decode(rawBase64, Base64.DEFAULT)

            val reportsCacheDir = File(appContext.cacheDir, "reports").apply { mkdirs() }
            val cacheFile = File(reportsCacheDir, cleanName)
            FileOutputStream(cacheFile).use { it.write(bytes) }
            val shareUri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                cacheFile
            )

            val savedMsg = if (!shareAfter) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                        put(MediaStore.Downloads.MIME_TYPE, safeMime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BlockMaster")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = appContext.contentResolver
                    val dlUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (dlUri != null) {
                        resolver.openOutputStream(dlUri)?.use { it.write(bytes) }
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(dlUri, values, null, null)
                        "Saved to Downloads/BlockMaster/$cleanName"
                    } else {
                        "Saved report: $cleanName"
                    }
                } else {
                    val dlDir = File(
                        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                        "BlockMaster"
                    ).apply { mkdirs() }
                    val outFile = File(dlDir, cleanName)
                    FileOutputStream(outFile).use { it.write(bytes) }
                    "Saved to ${outFile.absolutePath}"
                }
            } else {
                "Ready to share $cleanName"
            }

            mainHandler.post {
                if (shareAfter) {
                    shareFileUri(context, shareUri, safeMime, "Share Block Master Report")
                } else {
                    Toast.makeText(appContext, savedMsg, Toast.LENGTH_LONG).show()
                }
            }

            JSONObject().apply {
                put("ok", true)
                put("filename", cleanName)
                put("message", savedMsg)
            }.toString()
        } catch (err: Exception) {
            Log.e(BRIDGE_TAG, "saveBase64File failed", err)
            mainHandler.post {
                Toast.makeText(appContext, "Could not save file: ${err.message}", Toast.LENGTH_LONG).show()
            }
            JSONObject().apply {
                put("ok", false)
                put("message", err.message ?: "Save failed")
            }.toString()
        }
    }

    @JavascriptInterface
    fun getMigratedRoomProjectsJson(uid: String): String {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) return ""
        val key = "migrated_$cleanUid"
        if (prefs.getBoolean(key, false)) return ""

        return try {
            runBlocking(Dispatchers.IO) {
                val dao = AppDatabase.getDatabase(appContext).blockProjectDao()
                val all = dao.getAllProjects().first()
                val matching = all.filter { it.userId.isBlank() || it.userId == cleanUid }
                if (matching.isEmpty()) {
                    prefs.edit().putBoolean(key, true).apply()
                    return@runBlocking "[]"
                }
                val arr = JSONArray()
                matching.forEach { p -> arr.put(projectToJsonObject(p, cleanUid)) }
                arr.toString()
            }
        } catch (err: Exception) {
            Log.w(BRIDGE_TAG, "Room migration read failed", err)
            ""
        }
    }

    @JavascriptInterface
    fun markRoomMigrationDone(uid: String) {
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) return
        prefs.edit().putBoolean("migrated_$cleanUid", true).apply()
        Log.i(BRIDGE_TAG, "Marked Room project migration done for user=$cleanUid")
    }

    @JavascriptInterface
    fun callGeminiAi(reqId: String, payloadJson: String) {
        val safeReqId = reqId.trim()
        if (safeReqId.isEmpty()) return

        scope.launch(Dispatchers.IO) {
            try {
                val payload = JSONObject(payloadJson)
                val systemText = payload.optString("systemText", "")
                val responseMimeType = payload.optString("responseMimeType", "").takeIf { it.isNotBlank() }
                val isVoiceTurn = payload.optBoolean("isVoiceTurn", false)
                val useStream = payload.optBoolean("useStream", false)
                val maxOutputTokens = payload.optInt("maxOutputTokens", if (isVoiceTurn) 450 else 4096)
                    .coerceIn(128, 16384)
                val thinkingLevelStr = payload.optString("thinkingLevel", "")
                val timeoutMs = payload.optLong("timeoutMs", if (isVoiceTurn) 25_000L else 60_000L)
                    .coerceIn(10_000L, 120_000L)

                val contentsArr = payload.optJSONArray("contents") ?: JSONArray()
                val parsedContents = mutableListOf<Content>()
                for (i in 0 until contentsArr.length()) {
                    val obj = contentsArr.optJSONObject(i) ?: continue
                    val role = if (obj.optString("role") == "model") "model" else "user"
                    val partsArr = obj.optJSONArray("parts") ?: continue
                    val builder = Content.Builder().apply { this.role = role }
                    var hasAnyPart = false
                    for (j in 0 until partsArr.length()) {
                        val p = partsArr.optJSONObject(j) ?: continue
                        when {
                            p.has("text") -> {
                                val t = p.optString("text", "")
                                if (t.isNotEmpty()) {
                                    builder.part(TextPart(t))
                                    hasAnyPart = true
                                }
                            }
                            p.has("inlineData") -> {
                                val idata = p.optJSONObject("inlineData") ?: continue
                                val mime = idata.optString("mimeType", "image/jpeg")
                                val b64 = idata.optString("data", "")
                                if (b64.isNotBlank()) {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    builder.part(InlineDataPart(bytes, mime))
                                    hasAnyPart = true
                                }
                            }
                        }
                    }
                    if (hasAnyPart) parsedContents.add(builder.build())
                }
                if (parsedContents.isEmpty()) {
                    dispatchAiDone(safeReqId, "", "Empty AI prompt.")
                    return@launch
                }

                val sysInstruction = if (systemText.isNotBlank()) {
                    content(role = "system") { text(systemText) }
                } else {
                    null
                }

                val primaryModelName = if (isVoiceTurn) "gemini-3.5-flash-lite" else "gemini-4-hydrogen"
                val fallbackModelName = if (isVoiceTurn) "gemini-4-hydrogen" else "gemini-3.5-flash-lite"

                fun resolveThinking(modelName: String, requested: String): ThinkingLevel {
                    val upper = requested.uppercase()
                    val desired = when (upper) {
                        "MINIMAL" -> ThinkingLevel.MINIMAL
                        "LOW" -> ThinkingLevel.LOW
                        "MEDIUM" -> ThinkingLevel.MEDIUM
                        "HIGH" -> ThinkingLevel.HIGH
                        else -> if (modelName == "gemini-3.5-flash-lite") ThinkingLevel.MINIMAL else ThinkingLevel.LOW
                    }
                    // gemini-4-hydrogen requires LOW or higher (MINIMAL returns HTTP 400)
                    return if (modelName == "gemini-4-hydrogen" && desired == ThinkingLevel.MINIMAL) {
                        ThinkingLevel.LOW
                    } else {
                        desired
                    }
                }

                suspend fun runModel(modelName: String): String {
                    val genCfg = generationConfig {
                        this.maxOutputTokens = maxOutputTokens
                        if (isVoiceTurn) this.temperature = 0.5f
                        if (responseMimeType != null) this.responseMimeType = responseMimeType
                        this.thinkingConfig = thinkingConfig {
                            this.thinkingLevel = resolveThinking(modelName, thinkingLevelStr)
                        }
                    }
                    val model = Firebase.ai.generativeModel(
                        modelName = modelName,
                        generationConfig = genCfg,
                        systemInstruction = sysInstruction
                    )
                    return withTimeout(timeoutMs) {
                        if (useStream) {
                            val acc = StringBuilder()
                            model.generateContentStream(parsedContents).collect { chunk ->
                                val delta = chunk.text.orEmpty()
                                if (delta.isNotEmpty()) {
                                    acc.append(delta)
                                    dispatchAiChunk(safeReqId, delta, acc.toString())
                                }
                            }
                            acc.toString().trim()
                        } else {
                            val res = model.generateContent(parsedContents)
                            res.text.orEmpty().trim()
                        }
                    }
                }

                val resultText = try {
                    runModel(primaryModelName)
                } catch (firstErr: Exception) {
                    Log.w(BRIDGE_TAG, "Primary AI model $primaryModelName failed, trying fallback $fallbackModelName", firstErr)
                    runModel(fallbackModelName)
                }
                dispatchAiDone(safeReqId, resultText, "")
            } catch (err: Exception) {
                Log.e(BRIDGE_TAG, "callGeminiAi failed", err)
                dispatchAiDone(safeReqId, "", err.message ?: "BlockMaster AI request failed.")
            }
        }
    }

    @JavascriptInterface
    fun httpPostJson(reqId: String, url: String, headersJson: String, bodyJson: String) {
        val safeReqId = reqId.trim()
        if (safeReqId.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            try {
                val parsed = Uri.parse(url.trim())
                val scheme = parsed.scheme?.lowercase().orEmpty()
                val host = parsed.host?.lowercase().orEmpty()
                val allowedHost = host == "my-block-calm.vercel.app" || host.endsWith(".vercel.app")
                if (scheme != "https" || !allowedHost) {
                    dispatchHttpDone(safeReqId, 0, "", "Blocked disallowed backend URL.")
                    return@launch
                }
                val reqBuilder = Request.Builder()
                    .url(url.trim())
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                if (headersJson.isNotBlank()) {
                    val hdrs = JSONObject(headersJson)
                    val keys = hdrs.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hdrs.optString(k, "")
                        if (k.isNotBlank() && v.isNotBlank()) {
                            reqBuilder.header(k, v)
                        }
                    }
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    dispatchHttpDone(safeReqId, resp.code, text, "")
                }
            } catch (err: Exception) {
                Log.w(BRIDGE_TAG, "httpPostJson failed for $url", err)
                dispatchHttpDone(safeReqId, 0, "", err.message ?: "Network request failed.")
            }
        }
    }

    private fun dispatchHttpDone(reqId: String, status: Int, body: String, errorMsg: String) {
        val js = "window.__bmOnNativeHttpDone && window.__bmOnNativeHttpDone(" +
            "${JSONObject.quote(reqId)}, $status, ${JSONObject.quote(body)}, ${JSONObject.quote(errorMsg)});"
        mainHandler.post { evaluateJs(js) }
    }

    private fun dispatchAiChunk(reqId: String, delta: String, full: String) {
        val js = "window.__bmOnNativeAiChunk && window.__bmOnNativeAiChunk(" +
            "${JSONObject.quote(reqId)}, ${JSONObject.quote(delta)}, ${JSONObject.quote(full)});"
        mainHandler.post { evaluateJs(js) }
    }

    private fun dispatchAiDone(reqId: String, full: String, errorMsg: String) {
        val js = "window.__bmOnNativeAiDone && window.__bmOnNativeAiDone(" +
            "${JSONObject.quote(reqId)}, ${JSONObject.quote(full)}, ${JSONObject.quote(errorMsg)});"
        mainHandler.post { evaluateJs(js) }
    }

    private fun projectToJsonObject(p: BlockProject, uid: String): JSONObject = JSONObject().apply {
        put("id", if (p.id > 0) p.id else p.timestamp.toInt().let { if (it > 0) it else 1 })
        put("name", p.name)
        put("timestamp", p.timestamp)
        put("userId", uid)
        put("blockWidthInches", p.blockWidthInches)
        put("blockWidthMm", p.blockWidthMm)
        put("blockHeightMm", p.blockHeightMm)
        put("blockLengthMm", p.blockLengthMm)
        put("storeyCount", p.storeyCount)
        put("wallHeightM", p.wallHeightM)
        put("wallLengthM", p.wallLengthM)
        put("wallCount", p.wallCount)
        put("wallDimensionsText", p.wallDimensionsText)
        put("wallLayoutJson", p.wallLayoutJson)
        put("doorCount", p.doorCount)
        put("doorWidthM", p.doorWidthM)
        put("doorHeightM", p.doorHeightM)
        put("windowCount", p.windowCount)
        put("windowWidthM", p.windowWidthM)
        put("windowHeightM", p.windowHeightM)
        put("wastageFactorPercent", p.wastageFactorPercent)
        put("mixCementParts", p.mixCementParts)
        put("mixSandParts", p.mixSandParts)
        put("pricePerBlockNaira", p.pricePerBlockNaira)
        put("pricePerCementBagNaira", p.pricePerCementBagNaira)
        put("pricePerSandTonneNaira", p.pricePerSandTonneNaira)
        put("pricePerLaborLayNaira", p.pricePerLaborLayNaira)
        put("transportationCostNaira", p.transportationCostNaira)
        put("estimatedBlockCount", p.estimatedBlockCount)
        put("estimatedCementBags", p.estimatedCementBags)
        put("estimatedSandTonnes", p.estimatedSandTonnes)
        put("estimatedLaborCost", p.estimatedLaborCost)
        put("estimatedTotalCost", p.estimatedTotalCost)
        put("estimatedNetWallAreaM2", p.estimatedNetWallAreaM2)
        put("estimatedGrossWallAreaM2", p.estimatedGrossWallAreaM2)
        put("estimatedOpeningsAreaM2", p.estimatedOpeningsAreaM2)
        put("estimatedBlockCost", p.estimatedBlockCost)
        put("estimatedCementBagsCost", p.estimatedCementBagsCost)
        put("estimatedSandCost", p.estimatedSandCost)
    }
}
