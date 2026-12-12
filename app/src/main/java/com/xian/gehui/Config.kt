package com.xian.gehui

import android.content.Context
import android.content.SharedPreferences

/** 本地配置：服务器地址与登录令牌，存在应用私有目录，其他应用读不到 */
object Config {
    private const val PREF = "xg_checkin"
    private const val KEY_SERVER = "server"
    private const val KEY_TOKEN = "token"

    // 云编译后填你的域名；App 首次打开也可在登录页修改并永久记住
    const val DEFAULT_SERVER = "https://你的域名"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getServer(ctx: Context): String =
        prefs(ctx).getString(KEY_SERVER, "") ?: ""

    fun setServer(ctx: Context, value: String) {
        var v = value.trim().trimEnd('/')
        if (v.isNotEmpty() && !v.startsWith("http://") && !v.startsWith("https://")) {
            v = "https://$v"
        }
        prefs(ctx).edit().putString(KEY_SERVER, v).apply()
    }

    fun getToken(ctx: Context): String =
        prefs(ctx).getString(KEY_TOKEN, "") ?: ""

    fun setToken(ctx: Context, value: String) {
        prefs(ctx).edit().putString(KEY_TOKEN, value).apply()
    }

    fun clearToken(ctx: Context) {
        prefs(ctx).edit().remove(KEY_TOKEN).apply()
    }
}
