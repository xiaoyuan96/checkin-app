package com.xian.gehui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ApiResult(
    val ok: Boolean,
    val error: String = "",
    val reason: String = "",
    val data: JSONObject = JSONObject()
)

/** 名单同步结果：notModified 表示 ETag 命中，名单未变化。 */
data class ManifestResult(
    val ok: Boolean,
    val notModified: Boolean = false,
    val data: JSONObject = JSONObject(),
    val error: String = ""
)

class Person(
    val id: Int,
    val name: String,
    val phone: String,
    val qq: String,
    val seat: String,
    val seatKind: String,
    val checkedIn: Boolean,
    val time: String
)

class ApiException(val apiReason: String, message: String) : Exception(message)

object Api {
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // 弱网签到/名单用短超时：快速失败入队，不让界面长时间卡住
    private val fastClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun base(ctx: Context): String {
        val s = Config.getServer(ctx)
        if (s.isEmpty()) throw ApiException("no_server", "服务器地址未配置")
        return s
    }

    /**
     * 原始请求，返回 (HTTP 状态码, 响应体字符串, ETag)。
     * 带令牌的请求遇 401/403 统一抛 unauthorized，由界面跳登录。
     */
    private fun raw(
        ctx: Context,
        path: String,
        body: JSONObject?,
        withToken: Boolean,
        fast: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap()
    ): Triple<Int, String, String> {
        val url = base(ctx) + path
        val builder = Request.Builder().url(url)
        if (withToken) {
            builder.header("Authorization", "Bearer " + Config.getToken(ctx))
        }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        val request = if (body != null) {
            builder.post(body.toString().toRequestBody(jsonType)).build()
        } else {
            builder.get().build()
        }

        val cli = if (fast) fastClient else client
        cli.newCall(request).execute().use { resp ->
            if (withToken && (resp.code == 401 || resp.code == 403)) {
                throw ApiException("unauthorized", "登录状态已失效")
            }
            val text = resp.body?.string() ?: ""
            return Triple(resp.code, text, resp.header("ETag") ?: "")
        }
    }

    private fun parse(obj: JSONObject): ApiResult = ApiResult(
        ok = obj.optBoolean("ok", false),
        error = obj.optString("error", ""),
        reason = obj.optString("reason", ""),
        data = obj
    )

    suspend fun login(ctx: Context, password: String): ApiResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("password", password).put("label", "安卓客户端")
        val obj = JSONObject(raw(ctx, "/api/login.php", body, withToken = false).second)
        val result = parse(obj)
        if (result.ok) {
            Config.setToken(ctx, obj.optString("token", ""))
        }
        result
    }

    suspend fun logout(ctx: Context) = withContext(Dispatchers.IO) {
        try {
            raw(ctx, "/api/logout.php", JSONObject(), withToken = true)
        } catch (_: Exception) {
        }
        Config.clearToken(ctx)
    }

    suspend fun list(ctx: Context, filter: String, query: String = ""): Pair<ApiResult, List<Person>> = withContext(Dispatchers.IO) {
        // 搜索词做 URL 编码，中文与特殊字符都能正确传给后端
        val qParam = if (query.isEmpty()) "" else "&q=" + URLEncoder.encode(query, "UTF-8")
        val obj = JSONObject(raw(ctx, "/api/list.php?filter=$filter$qParam", null, withToken = true).second)
        val result = parse(obj)
        if (!result.ok) {
            return@withContext Pair(result, emptyList())
        }
        val arr: JSONArray = obj.optJSONArray("list") ?: JSONArray()
        val people = mutableListOf<Person>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            people.add(
                Person(
                    id = row.optInt("id"),
                    name = row.optString("nickname"),
                    phone = row.optString("phone"),
                    qq = row.optString("qq"),
                    seat = row.optString("seat_value"),
                    seatKind = row.optString("seat_kind"),
                    checkedIn = row.optInt("checked_in") == 1,
                    time = row.optString("checked_in_at")
                )
            )
        }
        Pair(result, people)
    }

    suspend fun stats(ctx: Context): ApiResult = withContext(Dispatchers.IO) {
        val obj = JSONObject(raw(ctx, "/api/list.php?filter=all", null, withToken = true).second)
        parse(obj)
    }

    /** 拉取精简签到名单；version 非空时带 If-None-Match，未变化返回 304。 */
    suspend fun manifest(ctx: Context, version: String): ManifestResult = withContext(Dispatchers.IO) {
        val headers = if (version.isEmpty()) emptyMap() else mapOf("If-None-Match" to "\"$version\"")
        val (code, text, _) = raw(
            ctx, "/api/checkin_manifest.php", null, withToken = true,
            fast = true, extraHeaders = headers
        )
        if (code == 304) {
            return@withContext ManifestResult(ok = true, notModified = true)
        }
        if (code != 200) {
            return@withContext ManifestResult(ok = false, error = "名单加载失败（$code）")
        }
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            return@withContext ManifestResult(ok = false, error = "名单格式异常")
        }
        if (!obj.optBoolean("ok")) {
            return@withContext ManifestResult(ok = false, error = obj.optString("error", "名单加载失败"))
        }
        ManifestResult(ok = true, data = obj)
    }

    /** 单条签到：payload 支持二维码 XG:<token>，也支持完整手机号兜底。 */
    suspend fun checkin(ctx: Context, payload: String): ApiResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("payload", payload)
        parse(JSONObject(raw(ctx, "/api/checkin.php", body, withToken = true, fast = true).second))
    }

    /** 手机号签到兜底：扫码扫不上时用完整手机号。 */
    suspend fun checkinByPhone(ctx: Context, phone: String): ApiResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("phone", phone)
        parse(JSONObject(raw(ctx, "/api/checkin.php", body, withToken = true, fast = true).second))
    }

    /** 离线队列批量补传：一次请求提交多条，弱网下减少往返。 */
    suspend fun checkinBatch(ctx: Context, keys: List<String>): ApiResult = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        keys.forEach { arr.put(JSONObject().put("k", it)) }
        val body = JSONObject().put("batch", arr)
        parse(JSONObject(raw(ctx, "/api/checkin.php", body, withToken = true, fast = true).second))
    }
}
