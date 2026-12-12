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

    private fun base(ctx: Context): String {
        val s = Config.getServer(ctx)
        if (s.isEmpty()) throw ApiException("no_server", "服务器地址未配置")
        return s
    }

    private fun request(ctx: Context, path: String, body: JSONObject?, withToken: Boolean): JSONObject {
        val url = base(ctx) + path
        val builder = Request.Builder().url(url)
        if (withToken) {
            builder.header("Authorization", "Bearer " + Config.getToken(ctx))
        }
        val request = if (body != null) {
            builder.post(body.toString().toRequestBody(jsonType)).build()
        } else {
            builder.get().build()
        }

        val response = client.newCall(request).execute()
        response.use {
            // 带令牌的请求遇到 401/403，说明服务端令牌已失效；登录请求本身也可能返回 401（密码错），故不在此列
            if (withToken && (it.code == 401 || it.code == 403)) {
                throw ApiException("unauthorized", "登录状态已失效")
            }
            val text = it.body?.string() ?: throw ApiException("network", "服务器返回为空")
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("format", "服务器返回格式异常")
            }
        }
    }

    private fun parse(obj: JSONObject): ApiResult {
        val ok = obj.optBoolean("ok", false)
        return ApiResult(
            ok = ok,
            error = obj.optString("error", ""),
            reason = obj.optString("reason", ""),
            data = obj
        )
    }

    suspend fun login(ctx: Context, password: String): ApiResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("password", password).put("label", "安卓客户端")
        val obj = request(ctx, "/api/login.php", body, withToken = false)
        val result = parse(obj)
        if (result.ok) {
            Config.setToken(ctx, obj.optString("token", ""))
        }
        result
    }

    suspend fun logout(ctx: Context) = withContext(Dispatchers.IO) {
        try {
            request(ctx, "/api/logout.php", JSONObject(), withToken = true)
        } catch (_: Exception) {
        }
        Config.clearToken(ctx)
    }

    suspend fun list(ctx: Context, filter: String, query: String = ""): Pair<ApiResult, List<Person>> = withContext(Dispatchers.IO) {
        // 搜索词做 URL 编码，中文与特殊字符都能正确传给后端
        val qParam = if (query.isEmpty()) "" else "&q=" + URLEncoder.encode(query, "UTF-8")
        val obj = request(ctx, "/api/list.php?filter=$filter$qParam", null, withToken = true)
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
        val obj = request(ctx, "/api/list.php?filter=all", null, withToken = true)
        parse(obj)
    }

    suspend fun checkin(ctx: Context, payload: String): ApiResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("payload", payload)
        parse(request(ctx, "/api/checkin.php", body, withToken = true))
    }
}
