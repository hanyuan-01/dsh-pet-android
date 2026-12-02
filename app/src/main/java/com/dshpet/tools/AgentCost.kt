package com.dshpet.tools

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Port of `pet/agent_link/cost.py`.
 *
 * The desktop can only estimate one agent turn's spend: DeepSeek exposes no
 * per-request token accounting, but it does expose the account balance. So the
 * cost of a turn is measured as the balance delta, and because that balance is
 * account-wide and reported to 2 decimals, anything below half a cent reads as
 * "not measurable" instead of a fake 0.
 *
 * Android keeps the same semantics: a baseline is taken when a turn begins (the
 * app is brought to the foreground / chat is opened) and the delta is reported
 * when the turn ends.
 */
object AgentCost {

    /** Below this a delta is indistinguishable from rounding noise. */
    const val MIN_MEASURABLE = 0.005

    private const val TAG = "AgentCost"

    private var baseline: Double? = null
    private var baselineAt: Long = 0L

    /** Reads the account balance in CNY, or null when it cannot be read. */
    fun fetchBalance(baseUrl: String, apiKey: String, timeoutMs: Int = 8000): Double? {
        if (apiKey.isBlank()) return null
        val root = baseUrl.trimEnd('/').ifEmpty { "https://api.deepseek.com" }
        val url = if (root.endsWith("/v1")) "$root/user/balance" else "$root/user/balance"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val infos = json.optJSONArray("balance_infos") ?: return null
            if (infos.length() == 0) return null
            val first = infos.optJSONObject(0) ?: return null
            val raw = first.optString("total_balance", "")
            raw.toDoubleOrNull()
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "balance query failed: $t")
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    /** Marks the start of a turn; a null snapshot simply disables measurement. */
    fun begin(baseUrl: String, apiKey: String) {
        baseline = fetchBalance(baseUrl, apiKey)
        baselineAt = System.currentTimeMillis()
    }

    fun abort() {
        baseline = null
    }

    /**
     * Ends the turn and returns the desktop's exact wording:
     * "本轮消费不足 ¥0.01" / "本轮消费 ¥0.12" / with the shared-account suffix.
     */
    fun finish(current: Double?): String {
        val base = baseline
        baseline = null
        if (base == null || current == null) return "无法读取余额（请先在设置里填写 API Key）"
        val delta = base - current
        if (delta <= 0.0) return "本轮消费不足 ¥0.01"
        return if (delta < MIN_MEASURABLE) {
            "本轮消费不足 ¥0.01"
        } else {
            "本轮消费 ¥%.2f（含其他会话）".format(delta)
        }
    }

    /** Whether a baseline exists (a turn is in flight). */
    fun inFlight(): Boolean = baseline != null

    fun baselineAgeMs(): Long =
        if (baseline == null) 0L else System.currentTimeMillis() - baselineAt
}
