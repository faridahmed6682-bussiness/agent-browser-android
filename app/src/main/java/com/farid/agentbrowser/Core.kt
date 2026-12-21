package com.farid.agentbrowser

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Lane(val label: String, val provider: String, val baseUrl: String, val model: String, val apiKey: String)

object Catalog {
    // provider, base, models — free lanes only (Dec 2026, same verified set as DivePilot).
    val providers: List<Triple<String, String, List<Pair<String, String>>>> = listOf(
        Triple("gemini", "https://generativelanguage.googleapis.com/v1beta/openai", listOf(
            "Gemini 3.5 Flash-Lite" to "gemini-3.5-flash-lite",
            "Gemini 3.8 Flash" to "gemini-3.8-flash",
            "Gemini 4 Hydrogen" to "gemini-4-hydrogen",
            "Gemini 3.6 Flash" to "gemini-3.6-flash",
            "Gemini 3.1 Flash-Lite" to "gemini-3.1-flash-lite")),
        Triple("groq", "https://api.groq.com/openai/v1", listOf("Groq Qwen3.8" to "qwen/qwen3.8-27b")),
        Triple("openrouter", "https://openrouter.ai/api/v1", listOf(
            "OpenRouter Gemma4" to "google/gemma-4-31b-it:free",
            "OpenRouter Nemotron VL" to "nvidia/nemotron-3.5-super-vl:free")),
        Triple("sambanova", "https://api.sambanova.ai/v1", listOf("SambaNova Gemma4" to "gemma-4-31B-it")),
        Triple("nvidia", "https://integrate.api.nvidia.com/v1", listOf(
            "NVIDIA Nemotron VL" to "nvidia/nemotron-3.5-super-vl-120b-a12b")),
        Triple("zai", "https://api.z.ai/api/paas/v4", listOf("Z.ai GLM-4.6V Flash" to "glm-4.6v-flash"))
    )
    val allowedHosts = setOf(
        "generativelanguage.googleapis.com", "api.groq.com", "openrouter.ai",
        "api.sambanova.ai", "integrate.api.nvidia.com", "api.z.ai")
}

object Pure {
    fun detectProvider(line: String): String? {
        val t = line.trim()
        val prefix = t.substringBefore(':', "").lowercase()
        when (prefix) {
            "gemini", "google" -> return "gemini"
            "groq" -> return "groq"
            "openrouter", "or" -> return "openrouter"
            "sambanova", "samba" -> return "sambanova"
            "nvidia", "nim" -> return "nvidia"
            "zai", "z.ai" -> return "zai"
        }
        return when {
            t.startsWith("AIza") -> "gemini"
            t.startsWith("gsk_") -> "groq"
            t.startsWith("sk-or") -> "openrouter"
            t.startsWith("nvapi-") -> "nvidia"
            else -> null
        }
    }

    fun extractKey(line: String): String {
        val t = line.trim()
        val p = t.substringBefore(':', "").lowercase()
        return if (p in setOf("gemini", "google", "groq", "openrouter", "or", "sambanova", "samba", "nvidia", "nim", "zai", "z.ai"))
            t.substringAfter(':').trim() else t
    }

    private val sensitiveWords = listOf(
        "pay", "payment", "buy", "order", "checkout", "purchase", "send money", "transfer",
        "delete", "remove account", "install", "bkash", "nagad", "rocket", "bank", "card",
        "পেমেন্ট", "কিনুন", "অর্ডার", "টাকা পাঠান", "বিকাশ", "নগদ", "মুছে", "ডিলিট",
        "place order", "confirm order", "submit order", "send", "পাঠান")
    private val vagueWords = listOf("continue", "confirm", "ok", "yes", "submit", "proceed", "next", "এগিয়ে যান", "ঠিক আছে", "নিশ্চিত", "হ্যাঁ", "পরবর্তী")
    private val riskyContext = listOf(
        "checkout", "payment", "pay", "order", "transfer", "delete", "bkash", "nagad", "bank", "wallet", "send")

    /** Deterministic approval gate. Ambiguous submit on a risky page also gates. */
    fun needsApproval(elementText: String, pageUrl: String, action: String, isSubmit: Boolean): Boolean {
        if (action != "click" && action != "type") return false
        val t = elementText.lowercase()
        val u = pageUrl.lowercase()
        if (sensitiveWords.any { t.contains(it) }) return true
        if (isSubmit && riskyContext.any { u.contains(it) || t.contains(it) }) return true
        if (isSubmit && vagueWords.any { t.trim() == it }) return true
        if (vagueWords.any { t.trim() == it } && riskyContext.any { u.contains(it) }) return true
        return false
    }

    fun isSensitiveField(type: String, name: String, autocomplete: String, label: String): Boolean {
        val all = "$type $name $autocomplete $label".lowercase()
        return listOf("password", "otp", "one-time", "pin", "cc-", "card", "cvv", "পাসওয়ার্ড", "ওটিপি")
            .any { all.contains(it) }
    }

    fun sanitizeFilename(name: String): String {
        var n = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_").trim().trim('.')
        if (n.isBlank()) n = "download"
        if (n.length > 120) {
            val ext = n.substringAfterLast('.', "")
            n = if (ext.isNotEmpty() && ext.length <= 8) n.take(110) + "." + ext else n.take(120)
        }
        return n
    }

    fun normalizeUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty()) return null
        val lower = t.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") ||
            lower.startsWith("file:") || lower.startsWith("content:") ||
            lower.startsWith("intent:") || lower.startsWith("blob:") ||
            lower.startsWith("about:")) return null
        if (lower.startsWith("https://") || lower.startsWith("http://")) return t
        return if (!t.contains(' ') && t.contains('.') && !t.startsWith("."))
            "https://$t"
        else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
    }

    fun redact(text: String, limit: Int = 6000): String =
        text.replace(Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+"), "[email]")
            .replace(Regex("(?i)(otp|code|pin|password|কোড)\\D{0,20}\\d{4,8}"), "$1 [redacted]")
            .replace(Regex("\\b\\d{4,6}\\b"), "[code]")
            .replace(Regex("\\d[\\d\\s-]{6,}\\d"), "[number]")
            .take(limit)

    fun redactForTraining(text: String): String = redact(text, 120)

    fun containsSecret(text: String): Boolean =
        Regex("(?i)(otp|one[- ]time|password|pin|cvv|কোড|পাসওয়ার্ড)\\D{0,20}\\d{4,8}").containsMatchIn(text)
}

data class AgentAction(
    val action: String, val index: Int = -1, val text: String = "",
    val url: String = "", val reason: String = "")

object ActionParser {
    /** Tolerant JSON-object extraction without org.json (unit-testable). */
    fun parse(raw: String): AgentAction? {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val s = raw.substring(start, end + 1)
        fun str(key: String): String {
            val m = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(s) ?: return ""
            return m.groupValues[1]
                .replace("\\\"", "\"").replace("\\n", "\n").replace("\\/", "/")
                .replace("\\\\", "\\")
        }
        val action = str("action").lowercase().trim()
        if (action !in setOf("click", "type", "scroll_down", "scroll_up", "navigate", "back", "done", "ask"))
            return null
        val idx = Regex("\"index\"\\s*:\\s*(-?\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        return AgentAction(action, idx, str("text"), str("url"), str("reason"))
    }
}

/** Keys AES-GCM encrypted with an Android Keystore key; never in APK/logs. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("agentbrowser", Context.MODE_PRIVATE)

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop", false)
        set(v) = prefs.edit().putBoolean("desktop", v).apply()
    var thirdPartyCookies: Boolean
        get() = prefs.getBoolean("tpCookies", false)
        set(v) = prefs.edit().putBoolean("tpCookies", v).apply()
    var showBubble: Boolean
        get() = prefs.getBoolean("bubble", false)
        set(v) = prefs.edit().putBoolean("bubble", v).apply()
    var liveModel: String
        get() = prefs.getString("liveModel", "gemini-4-live") ?: "gemini-4-live"
        set(v) = prefs.edit().putString("liveModel", v.trim()).apply()

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry("ab_keys", null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("ab_keys",
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String = try {
        val (ivB64, ctB64) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(),
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) { "" }

    fun keyPool(provider: String): List<String> {
        val stored = prefs.getString("pool_$provider", "") ?: ""
        if (stored.isBlank()) return emptyList()
        return decrypt(stored).lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Bulk upload: one key per line, prefix auto-detect or provider:key. Returns counts. */
    fun bulkAdd(raw: String): Pair<Int, Int> {
        var added = 0; var skipped = 0
        val byProvider = HashMap<String, MutableList<String>>()
        for (line in raw.lines().take(500)) {
            val t = line.trim()
            if (t.length < 10 || t.length > 512) { if (t.isNotEmpty()) skipped++; continue }
            val provider = Pure.detectProvider(t)
            val key = Pure.extractKey(t)
            if (provider == null || key.length < 10) { skipped++; continue }
            val list = byProvider.getOrPut(provider) { keyPool(provider).toMutableList() }
            if (key in list) { skipped++; continue }
            list.add(key); added++
        }
        for ((provider, list) in byProvider) {
            prefs.edit().putString("pool_$provider", encrypt(list.joinToString("\n"))).apply()
        }
        return added to skipped
    }

    fun lanes(): List<Lane> {
        val out = ArrayList<Lane>()
        for ((provider, base, models) in Catalog.providers) {
            val keys = keyPool(provider)
            for ((label, model) in models) for ((i, key) in keys.withIndex()) {
                out.add(Lane(if (keys.size > 1) "$label #${i + 1}" else label, provider, base, model, key))
            }
        }
        return out
    }

    fun geminiKey(): String = keyPool("gemini").firstOrNull() ?: ""
    fun keyCounts(): String = Catalog.providers.joinToString("  ") {
        "${it.first}:${keyPool(it.first).size}"
    }
}

/** Training: element label + centre per host. No values, no screenshots, no query strings. */
class TrainingStore(context: Context) {
    private val prefs = context.getSharedPreferences("ab_training", Context.MODE_PRIVATE)

    fun save(host: String, entries: List<String>) {
        val clean = entries.map { Pure.redactForTraining(it) }.filter { it.isNotBlank() }.take(200)
        prefs.edit().putString("host_$host", clean.joinToString("\n")).apply()
    }

    fun forHost(host: String): List<String> =
        (prefs.getString("host_$host", "") ?: "").lines().filter { it.isNotBlank() }

    fun exportJson(): String {
        val sb = StringBuilder("{\"training\":{")
        var first = true
        for ((k, v) in prefs.all) {
            if (!k.startsWith("host_") || v !is String) continue
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(k.removePrefix("host_")).append("\":[")
            sb.append(v.lines().filter { it.isNotBlank() }
                .joinToString(",") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" })
            sb.append(']')
        }
        return sb.append("}}").toString()
    }

    fun clear() = prefs.edit().clear().apply()
}
