package com.xian.gehui

import android.content.Context
import android.content.SharedPreferences

/** 本地配置：服务器地址内置，令牌存在应用私有目录，其他应用读不到 */
object Config {
    private const val PREF = "xg_checkin"
    private const val KEY_TOKEN = "token"

    /** 服务器地址已内置，登录页不再需要输入 */
    const val DEFAULT_SERVER = "https://gehui2026.vae.plus"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    @Suppress("UNUSED_PARAMETER")
    fun getServer(ctx: Context): String = DEFAULT_SERVER

    fun getToken(ctx: Context): String =
        prefs(ctx).getString(KEY_TOKEN, "") ?: ""

    fun setToken(ctx: Context, value: String) {
        // commit 同步落盘：即使切后台后进程被系统回收，令牌也不会因异步写入丢失
        prefs(ctx).edit().putString(KEY_TOKEN, value).commit()
    }

    fun clearToken(ctx: Context) {
        prefs(ctx).edit().remove(KEY_TOKEN).commit()
    }
}
