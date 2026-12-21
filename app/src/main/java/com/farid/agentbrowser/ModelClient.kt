package com.farid.agentbrowser

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible chat client with provider/model/key failover.
 * A key is only ever sent to its own provider's allowlisted HTTPS origin.
 */
class ModelClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    private val cooldownUntil = HashMap<String, Long>()
    @Volatile private var activeCall: okhttp3.Call? = null
    fun cancelActive() { activeCall?.cancel() }

    private fun laneId(l: Lane) = l.baseUrl + "|" + l.model + "|" + l.apiKey.hashCode()

    fun callWithFailover(
        lanes: List<Lane>, system: String, userText: String,
        imageBase64Jpeg: String?, isCancelled: () -> Boolean,
        log: (String) -> Unit
    ): String {
        if (lanes.isEmpty()) throw IllegalStateException("কোনো API key নেই — ⚙ API tab-এ key বসান")
        var lastError = ""
        val now = System.currentTimeMillis()
        val ordered = lanes.sortedBy { if ((cooldownUntil[laneId(it)] ?: 0) > now) 1 else 0 }
        for (lane in ordered) {
            if (isCancelled()) throw InterruptedException("STOP")
            try {
                val out = call(lane, system, userText, imageBase64Jpeg)
                if (out.isBlank()) throw IllegalStateException("খালি উত্তর")
                log("✓ ${lane.label}")
                return out
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                cooldownUntil[laneId(lane)] = System.currentTimeMillis() + 60_000
                log("✗ ${lane.label}: ${lastError.take(120)} — পরের lane")
            }
        }
        throw IllegalStateException("সব lane ব্যর্থ: ${lastError.take(160)}")
    }

    fun testLane(lane: Lane): String = try {
        val out = call(lane, "Reply with exactly: OK", "ping", null)
        if (out.isBlank()) "খালি উত্তর" else "OK"
    } catch (e: Exception) {
        (e.message ?: e.javaClass.simpleName).take(120)
    }

    private fun call(lane: Lane, system: String, userText: String, imageB64: String?): String {
        val uri = URI(lane.baseUrl)
        require(uri.scheme == "https" && uri.host in Catalog.allowedHosts) {
            "অননুমোদিত provider origin"
        }
        val content = JSONArray()
        content.put(JSONObject().put("type", "text").put("text", userText))
        if (!imageB64.isNullOrBlank()) {
            content.put(JSONObject().put("type", "image_url").put("image_url",
                JSONObject().put("url", "data:image/jpeg;base64,$imageB64")))
        }
        val body = JSONObject()
            .put("model", lane.model)
            .put("temperature", 0.1)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", content)))
        val req = Request.Builder()
            .url(lane.baseUrl.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer " + lane.apiKey)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newCall(req); activeCall = call
        try { call.execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                // Never echo response bodies that might contain key material.
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val json = JSONObject(text)
            val choices = json.optJSONArray("choices")
                ?: throw IllegalStateException("choices নেই")
            if (choices.length() == 0) throw IllegalStateException("choices খালি")
            val msg = choices.getJSONObject(0).optJSONObject("message")
                ?: throw IllegalStateException("message নেই")
            val c = msg.opt("content")
            return when (c) {
                is String -> c
                is JSONArray -> buildString {
                    for (i in 0 until c.length()) {
                        val part = c.optJSONObject(i) ?: continue
                        append(part.optString("text"))
                    }
                }
                else -> ""
            }
        } } finally { if (activeCall === call) activeCall = null }
    }
}
