package com.xian.gehui

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * 手机号签到兜底：二维码扫不上时，输入报名填写的完整手机号完成签到。
 * 与扫码共用同一签到接口和服务端原子更新，弱网失败同样入队补传。
 */
class ManualCheckinActivity : AppCompatActivity() {
    private lateinit var etPhone: EditText
    private lateinit var btnSubmit: Button
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_manual_checkin)

        etPhone = findViewById(R.id.etPhone)
        btnSubmit = findViewById(R.id.btnManualSubmit)

        btnSubmit.setOnClickListener { submit() }
        etPhone.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEARCH) {
                submit()
                true
            } else {
                false
            }
        }
        findViewById<Button>(R.id.btnManualBack).setOnClickListener { finish() }
    }

    private fun submit() {
        val phone = etPhone.text.toString().trim()
        if (!Regex("^1[0-9]{10}$").matches(phone)) {
            Toast.makeText(this, "请输入 11 位完整手机号", Toast.LENGTH_SHORT).show()
            return
        }
        btnSubmit.isEnabled = false
        lifecycleScope.launch {
            try {
                val res = Api.checkinByPhone(this@ManualCheckinActivity, phone)
                if (res.ok) {
                    val name = res.data.optString("nickname", "")
                    val seat = res.data.optString("seat_value", "")
                    val time = res.data.optString("time", "")
                    val message = buildString {
                        append(name)
                        if (seat.isNotEmpty()) append("\n座位：").append(seat)
                        if (time.isNotEmpty()) append("\n时间：").append(time)
                    }
                    showResult("签到成功", message)
                    etPhone.setText("")
                } else {
                    showResult("签到未成功", res.error.ifEmpty { "请核对手机号" })
                }
            } catch (e: Exception) {
                if (e is ApiException && e.apiReason == "unauthorized") {
                    Config.clearToken(this@ManualCheckinActivity)
                    Toast.makeText(this@ManualCheckinActivity, "登录已失效，请重新输入密码", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@ManualCheckinActivity, LoginActivity::class.java))
                    finish()
                } else {
                    // 网络失败：手机号入队，联网后由批量接口补传（服务端按手机号定位）
                    OfflineStore.enqueue(this@ManualCheckinActivity, phone)
                    showResult(
                        "签到已记录",
                        "当前网络不稳定，本次签到已在本机记录，联网后会自动完成。请勿重复提交。"
                    )
                }
            } finally {
                btnSubmit.isEnabled = true
            }
        }
    }

    private fun showResult(title: String, message: String) {
        if (dialog?.isShowing == true) return
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("继续签到") { _, _ -> dialog = null }
            .show()
    }
}
