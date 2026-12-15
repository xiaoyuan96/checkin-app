package com.xian.gehui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 弱网离线核心：把精简名单缓存到本地，扫码先本地即时判定（无效/重复/未到时间/座位），
 * 再把签到请求放进待同步队列，联网后由 Sync 批量补传。服务端始终是最终权威。
 *
 * 只缓存 token / 昵称 / 座位 / 签到状态，不落地手机号与 QQ，与网页版口径一致。
 */
object OfflineStore {
    private const val PREF = "xg_offline"
    private const val KEY_MANIFEST = "manifest"
    private const val KEY_QUEUE = "queue"

    private val tokenRe = Regex("^XG:([0-9a-fA-F]{32})$")
    private val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    private val hmFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val hmsFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    // ---------- 名单缓存 ----------

    fun saveManifest(ctx: Context, obj: JSONObject) {
        // commit 同步落盘：进程被回收也不丢名单与乐观标记
        prefs(ctx).edit().putString(KEY_MANIFEST, obj.toString()).commit()
    }

    fun loadManifest(ctx: Context): JSONObject? {
        val raw = prefs(ctx).getString(KEY_MANIFEST, "") ?: ""
        if (raw.isEmpty()) return null
        return try {
            val m = JSONObject(raw)
            if (!m.has("v")) return null
            if (m.optJSONArray("list") == null) return null
            m
        } catch (e: Exception) {
            null
        }
    }

    /** 用服务端时间校正手机时钟偏差（毫秒），返回"服务器现在"。 */
    fun serverNowMs(ctx: Context): Long {
        val offset = loadManifest(ctx)?.optLong("clockOffset", 0L) ?: 0L
        return System.currentTimeMillis() + offset
    }

    private fun serverNowStr(ctx: Context): String = tsFmt.format(Date(serverNowMs(ctx)))
    private fun hhmm(ctx: Context): String = hmFmt.format(Date(serverNowMs(ctx)))
    private fun hhmmss(ctx: Context): String = hmsFmt.format(Date(serverNowMs(ctx)))

    /** 本地乐观标记已签，防止同一设备重复扫。 */
    fun markChecked(ctx: Context, key: String) {
        val token = parseToken(key) ?: return
        val m = loadManifest(ctx) ?: return
        val list = m.optJSONArray("list") ?: return
        for (i in 0 until list.length()) {
            val rec = list.optJSONObject(i) ?: continue
            if (rec.optString("t") == token) {
                rec.put("c", 1)
                rec.put("a", hhmm(ctx))
                break
            }
        }
        saveManifest(ctx, m)
    }

    /** 服务端确定性驳回时回滚本地乐观标记，避免下次扫被误判为重复。 */
    fun rollback(ctx: Context, key: String) {
        val token = parseToken(key) ?: return
        val m = loadManifest(ctx) ?: return
        val list = m.optJSONArray("list") ?: return
        for (i in 0 until list.length()) {
            val rec = list.optJSONObject(i) ?: continue
            if (rec.optString("t") == token) {
                rec.put("c", 0)
                rec.put("a", "")
                break
            }
        }
        saveManifest(ctx, m)
    }

    /** 刷新名单后，把本机待同步队列里的签到乐观合并进新名单，防止刚刷新就把本机已签的人判成未签。 */
    fun mergePending(ctx: Context, m: JSONObject) {
        val keys = queueKeys(ctx)
        val pendingTokens = HashSet<String>()
        for (k in keys) {
            parseToken(k)?.let { pendingTokens.add(it) }
        }
        if (pendingTokens.isEmpty()) return
        val list = m.optJSONArray("list") ?: return
        for (i in 0 until list.length()) {
            val rec = list.optJSONObject(i) ?: continue
            if (pendingTokens.contains(rec.optString("t"))) {
                rec.put("c", 1)
                if (rec.optString("a", "").isEmpty()) rec.put("a", hhmm(ctx))
            }
        }
    }

    // ---------- 待同步队列 ----------

    fun queueKeys(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_QUEUE, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.optString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun queueSave(ctx: Context, keys: List<String>) {
        val arr = JSONArray()
        keys.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_QUEUE, arr.toString()).commit()
    }

    /** 入队去重：返回 true 表示新加入，false 表示已在队列中。 */
    fun enqueue(ctx: Context, key: String): Boolean {
        if (key.isEmpty()) return false
        val keys = queueKeys(ctx).toMutableList()
        if (keys.contains(key)) return false
        keys.add(key)
        queueSave(ctx, keys)
        return true
    }

    fun removeKeys(ctx: Context, done: Set<String>) {
        if (done.isEmpty()) return
        val remain = queueKeys(ctx).filterNot { done.contains(it) }
        queueSave(ctx, remain)
    }

    fun queueSize(ctx: Context): Int = queueKeys(ctx).size

    // ---------- 本地即时校验 ----------

    fun parseToken(payload: String): String? =
        tokenRe.matchEntire(payload.trim())?.groupValues?.get(1)?.lowercase(Locale.ROOT)

    /**
     * 本地校验扫码结果。返回 null 表示名单未就绪，调用方需走联网兜底；
     * 否则返回结构化结果（本地成功时已乐观标记并入队）。
     */
    fun localVerify(ctx: Context, payload: String): ApiResult? {
        val m = loadManifest(ctx) ?: return null
        val list = m.optJSONArray("list") ?: return null
        if (list.length() == 0) return null

        val token = parseToken(payload)
            ?: return ApiResult(false, "无效的签到二维码。", "invalid")

        var rec: JSONObject? = null
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            if (r.optString("t") == token) {
                rec = r
                break
            }
        }
        if (rec == null) {
            return ApiResult(false, "该二维码不在本场报名名单中，请核对。", "not_found")
        }
        if (rec.optInt("c") == 1) {
            val at = rec.optString("a", "")
            val tip = if (at.isEmpty()) "该报名者已签到，不可重复签到。" else "该报名者已签到（$at），不可重复签到。"
            return ApiResult(false, tip, "duplicate")
        }

        val w = m.optJSONObject("window")
        if (w != null) {
            val nowS = serverNowStr(ctx)
            val start = w.optString("start", "")
            val end = w.optString("end", "")
            if (start.isNotEmpty() && nowS < start) return ApiResult(false, "签到尚未开始，请稍后再试。", "too_early")
            if (end.isNotEmpty() && nowS > end) return ApiResult(false, "签到时间已结束。", "too_late")
        }

        // 本地乐观判定成功：标记 + 入队，服务端异步同步为最终权威
        markChecked(ctx, payload)
        enqueue(ctx, payload)
        val data = JSONObject()
            .put("nickname", rec.optString("n", ""))
            .put("seat_value", rec.optString("v", ""))
            .put("time", hhmmss(ctx))
            .put("local", true)
        return ApiResult(true, data = data)
    }
}
