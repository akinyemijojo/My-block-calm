package com.example.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val name: String,
    val region: String,
    val decimals: Int = 2
)

data class FxRatesState(
    val baseCode: String = "NGN",
    val ratesFromNgn: Map<String, Double> = DEFAULT_FALLBACK_RATES_FROM_NGN,
    val updatedAtMs: Long = 0L,
    val source: String = "cached",
    val isLoading: Boolean = false
)

data class LocalPriceEstimate(
    val currencyCode: String,
    val locationLabel: String,
    val unitBlockLow: Double,
    val unitBlockHigh: Double,
    val unitBlockSuggested: Double,
    val transportEstimate: Double,
    val note: String
)

object CurrencyCatalog {
    val ALL: List<CurrencyInfo> = listOf(
        CurrencyInfo("NGN", "₦", "Nigerian Naira", "Nigeria", decimals = 2),
        CurrencyInfo("USD", "$", "US Dollar", "United States", decimals = 2),
        CurrencyInfo("EUR", "€", "Euro", "Eurozone", decimals = 2),
        CurrencyInfo("GBP", "£", "British Pound", "United Kingdom", decimals = 2),
        CurrencyInfo("GHS", "₵", "Ghanaian Cedi", "Ghana", decimals = 2),
        CurrencyInfo("KES", "KSh ", "Kenyan Shilling", "Kenya", decimals = 2),
        CurrencyInfo("ZAR", "R", "South African Rand", "South Africa", decimals = 2),
        CurrencyInfo("CAD", "CA$", "Canadian Dollar", "Canada", decimals = 2),
        CurrencyInfo("AUD", "A$", "Australian Dollar", "Australia", decimals = 2),
        CurrencyInfo("INR", "₹", "Indian Rupee", "India", decimals = 2),
        CurrencyInfo("AED", "AED ", "UAE Dirham", "United Arab Emirates", decimals = 2),
        CurrencyInfo("SAR", "SAR ", "Saudi Riyal", "Saudi Arabia", decimals = 2),
        CurrencyInfo("XOF", "CFA ", "West African CFA", "Senegal / Ivory Coast", decimals = 0),
        CurrencyInfo("XAF", "FCFA ", "Central African CFA", "Cameroon", decimals = 0),
        CurrencyInfo("EGP", "E£", "Egyptian Pound", "Egypt", decimals = 2),
        CurrencyInfo("MAD", "MAD ", "Moroccan Dirham", "Morocco", decimals = 2),
        CurrencyInfo("JPY", "¥", "Japanese Yen", "Japan", decimals = 0),
        CurrencyInfo("CNY", "CN¥", "Chinese Yuan", "China", decimals = 2)
    )

    fun byCode(code: String?): CurrencyInfo {
        val norm = code?.trim()?.uppercase(Locale.US) ?: "NGN"
        return ALL.firstOrNull { it.code == norm }
            ?: CurrencyInfo(norm, "$norm ", norm, norm, decimals = 2)
    }

    fun codeForSymbol(symbol: String?): String {
        val s = symbol ?: "₦"
        return ALL.firstOrNull { it.symbol.trim() == s.trim() || it.code == s.trim().uppercase(Locale.US) }?.code ?: "NGN"
    }

    fun roundForCurrency(amount: Double, currencyCode: String): Double {
        if (!amount.isFinite()) return 0.0
        val info = byCode(currencyCode)
        return when {
            info.decimals == 0 -> round(amount)
            currencyCode == "NGN" && amount >= 10.0 -> round(amount)
            abs(amount) >= 100.0 -> round(amount)
            else -> round(amount * 100.0) / 100.0
        }
    }

    fun formatEditableAmount(amount: Double): String {
        if (amount == 0.0 || !amount.isFinite()) return ""
        return if (amount % 1.0 == 0.0) {
            amount.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", amount).trimEnd('0').trimEnd('.')
        }
    }

    fun convertAmount(
        amount: Double,
        fromCode: String,
        toCode: String,
        ratesFromNgn: Map<String, Double>
    ): Double {
        if (fromCode.equals(toCode, ignoreCase = true) || amount == 0.0) return amount
        val fromRate = if (fromCode == "NGN") 1.0 else (ratesFromNgn[fromCode] ?: return amount)
        val toRate = if (toCode == "NGN") 1.0 else (ratesFromNgn[toCode] ?: return amount)
        if (fromRate <= 0.0 || toRate <= 0.0) return amount
        val inNgn = amount / fromRate
        return roundForCurrency(inNgn * toRate, toCode)
    }
}

// Conservative offline fallback rates relative to 1 NGN (replaced automatically once live FX fetch succeeds)
val DEFAULT_FALLBACK_RATES_FROM_NGN: Map<String, Double> = mapOf(
    "NGN" to 1.0,
    "USD" to 0.000645,
    "EUR" to 0.000595,
    "GBP" to 0.000508,
    "GHS" to 0.0096,
    "KES" to 0.083,
    "ZAR" to 0.0118,
    "CAD" to 0.00089,
    "AUD" to 0.00099,
    "INR" to 0.0545,
    "AED" to 0.00237,
    "SAR" to 0.00242,
    "XOF" to 0.39,
    "XAF" to 0.39,
    "EGP" to 0.032,
    "MAD" to 0.0064,
    "JPY" to 0.098,
    "CNY" to 0.00468
)

object LiveFxService {
    private const val PREFS = "bm_fx_prefs"
    private const val KEY_SELECTED_CODE = "selected_currency_code"
    private const val KEY_CONVERT_ON_SWITCH = "convert_on_switch"
    private const val KEY_RATES_JSON = "cached_rates_json"
    private const val KEY_UPDATED_AT = "cached_rates_updated_at"
    private const val KEY_SOURCE = "cached_rates_source"

    fun loadSelectedCurrencyCode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SELECTED_CODE, "NGN") ?: "NGN"
    }

    fun saveSelectedCurrencyCode(context: Context, code: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SELECTED_CODE, code.uppercase(Locale.US)).apply()
    }

    fun loadConvertOnSwitch(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONVERT_ON_SWITCH, true)
    }

    fun saveConvertOnSwitch(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CONVERT_ON_SWITCH, enabled).apply()
    }

    fun loadCachedRates(context: Context): FxRatesState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RATES_JSON, null)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        val source = prefs.getString(KEY_SOURCE, "offline fallback") ?: "offline fallback"
        if (raw.isNullOrBlank()) {
            return FxRatesState(ratesFromNgn = DEFAULT_FALLBACK_RATES_FROM_NGN, updatedAtMs = 0L, source = "offline fallback")
        }
        return try {
            val obj = JSONObject(raw)
            val map = DEFAULT_FALLBACK_RATES_FROM_NGN.toMutableMap()
            obj.keys().forEach { k ->
                val v = obj.optDouble(k, Double.NaN)
                if (v.isFinite() && v > 0.0) map[k.uppercase(Locale.US)] = v
            }
            map["NGN"] = 1.0
            FxRatesState(ratesFromNgn = map, updatedAtMs = updatedAt, source = source)
        } catch (_: Exception) {
            FxRatesState(ratesFromNgn = DEFAULT_FALLBACK_RATES_FROM_NGN, updatedAtMs = 0L, source = "offline fallback")
        }
    }

    suspend fun fetchLiveRates(context: Context): FxRatesState = withContext(Dispatchers.IO) {
        // Primary: open.er-api.com (free, no key, includes NGN, GHS, KES, ZAR, XOF, XAF, EGP, MAD, USD, EUR, GBP, etc.)
        try {
            val json = httpGet("https://open.er-api.com/v6/latest/NGN")
            val obj = JSONObject(json)
            if (obj.optString("result") == "success") {
                val ratesObj = obj.getJSONObject("rates")
                val map = DEFAULT_FALLBACK_RATES_FROM_NGN.toMutableMap()
                ratesObj.keys().forEach { k ->
                    val v = ratesObj.optDouble(k, Double.NaN)
                    if (v.isFinite() && v > 0.0) map[k.uppercase(Locale.US)] = v
                }
                map["NGN"] = 1.0
                val now = System.currentTimeMillis()
                persistRates(context, map, now, "live")
                return@withContext FxRatesState(ratesFromNgn = map, updatedAtMs = now, source = "live")
            }
        } catch (_: Exception) {
            // Fall through to secondary feed
        }

        // Fallback: frankfurter.app (ECB rates via USD bridge)
        try {
            val cached = loadCachedRates(context)
            val usdPerNgn = cached.ratesFromNgn["USD"] ?: DEFAULT_FALLBACK_RATES_FROM_NGN.getValue("USD")
            val json = httpGet("https://api.frankfurter.app/latest?from=USD")
            val obj = JSONObject(json)
            val ratesObj = obj.getJSONObject("rates")
            val map = cached.ratesFromNgn.toMutableMap()
            map["NGN"] = 1.0
            map["USD"] = usdPerNgn
            ratesObj.keys().forEach { k ->
                val perUsd = ratesObj.optDouble(k, Double.NaN)
                if (perUsd.isFinite() && perUsd > 0.0) {
                    map[k.uppercase(Locale.US)] = usdPerNgn * perUsd
                }
            }
            val now = System.currentTimeMillis()
            persistRates(context, map, now, "live (ECB)")
            return@withContext FxRatesState(ratesFromNgn = map, updatedAtMs = now, source = "live (ECB)")
        } catch (_: Exception) {
            return@withContext loadCachedRates(context)
        }
    }

    private fun persistRates(context: Context, rates: Map<String, Double>, updatedAt: Long, source: String) {
        val jsonObj = JSONObject()
        rates.forEach { (k, v) -> jsonObj.put(k, v) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_RATES_JSON, jsonObj.toString())
            .putLong(KEY_UPDATED_AT, updatedAt)
            .putString(KEY_SOURCE, source)
            .apply()
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun formatRateSummary(currencyCode: String, state: FxRatesState): String {
        if (currencyCode == "NGN") {
            val usdRate = state.ratesFromNgn["USD"] ?: 0.0
            val ngnPerUsd = if (usdRate > 0.0) 1.0 / usdRate else 0.0
            val age = formatAge(state.updatedAtMs)
            return if (ngnPerUsd > 0.0) {
                "1 USD ≈ ₦${String.format(Locale.US, "%,.0f", ngnPerUsd)} • $age"
            } else {
                "Base currency • $age"
            }
        }
        val rateFromNgn = state.ratesFromNgn[currencyCode] ?: 0.0
        val ngnPerUnit = if (rateFromNgn > 0.0) 1.0 / rateFromNgn else 0.0
        val age = formatAge(state.updatedAtMs)
        return if (ngnPerUnit > 0.0) {
            val ngnLabel = if (ngnPerUnit >= 100.0) {
                String.format(Locale.US, "%,.0f", ngnPerUnit)
            } else {
                String.format(Locale.US, "%,.2f", ngnPerUnit)
            }
            "1 $currencyCode ≈ ₦$ngnLabel • $age"
        } else {
            "Using saved rate • $age"
        }
    }

    private fun formatAge(updatedAtMs: Long): String {
        if (updatedAtMs <= 0L) return "Offline estimate"
        val diffMin = ((System.currentTimeMillis() - updatedAtMs) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMin < 1L -> "Live just now"
            diffMin < 60L -> "Updated ${diffMin}m ago"
            diffMin < 1440L -> "Updated ${diffMin / 60L}h ago"
            else -> "Updated ${diffMin / 1440L}d ago"
        }
    }
}
