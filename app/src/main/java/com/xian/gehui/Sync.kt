package com.xian.gehui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 同步协调器：负责名单刷新与离线队列补传。
 * - 名单刷新：带 ETag 增量拉取，写入本地缓存并合并待同步队列的乐观状态。
 * - 队列补传：批量提交到服务端，按结果决定清除/回滚；网络失败保留队列下次再试。
 * 所有方法在 IO 线程执行，调用方用 lifecycleScope 包一层即可。
 */
object Sync {
    /** 同步状态：供界面显示"在线/离线模式 + 待同步条数"。 */
    data class Status(val queued: Int, val hasManifest: Boolean)

    fun status(ctx: Context): Status {
        val list = OfflineStore.loadManifest(ctx)?.optJSONArray("list")
        return Status(
            queued = OfflineStore.queueSize(ctx),
            hasManifest = list != null && list.length() > 0
        )
    }

    /**
     * 刷新名单。成功则写入缓存；失败（弱网/无网）时保留旧缓存，界面仍可离线扫码。
     * 返回 true 表示名单可用（本次拉取成功或 ETag 命中或有旧缓存）。
     */
    suspend fun refreshManifest(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val cached = OfflineStore.loadManifest(ctx)
            val version = cached?.optString("v", "") ?: ""
            val res = Api.manifest(ctx, version)
            when {
                res.notModified -> true
                res.ok -> {
                    val m = res.data
                    // 记录时钟偏差：服务器毫秒 - 本地毫秒，供本地时间窗判定
                    val serverTime = m.optLong("serverTime", 0L)
                    if (serverTime > 0L) {
                        m.put("clockOffset", serverTime - System.currentTimeMillis())
                    }
                    OfflineStore.mergePending(ctx, m)
                    OfflineStore.saveManifest(ctx, m)
                    true
                }
                else -> OfflineStore.loadManifest(ctx) != null // 拉取失败但有旧缓存，仍可离线用
            }
        } catch (e: Exception) {
            // 401/403 令牌失效不在这里吞：抛给界面统一跳登录
            if (e is ApiException && e.apiReason == "unauthorized") throw e
            OfflineStore.loadManifest(ctx) != null
        }
    }

    /**
     * 补传离线队列。返回结果摘要供界面决定是否提示。
     * 网络失败时原样保留队列，等待下次触发（进入页面/下拉刷新/扫码后/定时）。
     */
    suspend fun drainQueue(ctx: Context): DrainOutcome = withContext(Dispatchers.IO) {
        val keys = OfflineStore.queueKeys(ctx)
        if (keys.isEmpty()) {
            return@withContext DrainOutcome(attempted = 0, synced = 0, failedHard = emptyList())
        }
        try {
            val res = Api.checkinBatch(ctx, keys)
            if (!res.ok) {
                return@withContext DrainOutcome(attempted = keys.size, synced = 0, failedHard = emptyList())
            }
            val arr = res.data.optJSONArray("results")
            if (arr == null) {
                return@withContext DrainOutcome(attempted = keys.size, synced = 0, failedHard = emptyList())
            }
            val resultByKey = HashMap<String, JSONObject>()
            for (i in 0 until arr.length()) {
                val one = arr.optJSONObject(i) ?: continue
                resultByKey[one.optString("k", "")] = one
            }
            val done = HashSet<String>()
            val failedHard = mutableListOf<String>()
            var synced = 0
            for (key in keys) {
                val one = resultByKey[key] ?: continue // 本次响应没覆盖到，保留待下次
                val ok = one.optBoolean("ok", false)
                val reason = one.optString("reason", "")
                when {
                    ok || reason == "duplicate" -> {
                        // 已签到（含他端已签）视为完成。duplicate 时本地乐观标记正确保留。
                        done.add(key)
                        synced++
                    }
                    reason == "network" || one.optString("error", "").contains("稍后") -> {
                        // 服务端暂时性错误：保留队列下次重试
                    }
                    else -> {
                        // 确定性失败（无效/不在名单/未到时间/时间窗结束）：回滚本地标记并出队
                        OfflineStore.rollback(ctx, key)
                        done.add(key)
                        failedHard.add(key)
                    }
                }
            }
            OfflineStore.removeKeys(ctx, done)
            DrainOutcome(attempted = keys.size, synced = synced, failedHard = failedHard)
        } catch (e: Exception) {
            if (e is ApiException && e.apiReason == "unauthorized") throw e
            // 网络异常：队列原样保留
            DrainOutcome(attempted = keys.size, synced = 0, failedHard = emptyList())
        }
    }

    data class DrainOutcome(
        val attempted: Int,
        val synced: Int,
        val failedHard: List<String>
    )
}
