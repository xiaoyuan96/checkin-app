package com.xian.gehui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

class ScanActivity : AppCompatActivity() {
    private var dialog: AlertDialog? = null
    private var scanning = false

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val content = result?.contents
        if (content.isNullOrEmpty()) {
            finish()
            return@registerForActivityResult
        }
        doCheckin(content)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scan)
        startScan()
    }

    private fun startScan() {
        if (scanning) return
        scanning = true
        val options = ScanOptions()
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        options.setPrompt(getString(R.string.scan_prompt))
        options.setCameraId(0)
        options.setBeepEnabled(true)
        options.setCaptureActivity(PortraitCaptureActivity::class.java)
        options.setOrientationLocked(true)
        options.setBarcodeImageEnabled(false)
        scanLauncher.launch(options)
    }

    private fun doCheckin(payload: String) {
        lifecycleScope.launch {
            try {
                val res = Api.checkin(this@ScanActivity, payload)
                val title: String
                val message: String
                if (res.ok) {
                    title = "签到成功"
                    val seat = res.data.optString("seat_value", "")
                    val name = res.data.optString("nickname", "")
                    val time = res.data.optString("time", "")
                    message = buildString {
                        append(name)
                        if (seat.isNotEmpty()) append("\n座位：").append(seat)
                        if (time.isNotEmpty()) append("\n时间：").append(time)
                    }
                } else {
                    title = "签到未成功"
                    message = res.error.ifEmpty { "请核对二维码" }
                }
                showResult(title, message)
            } catch (e: Exception) {
                if (e is ApiException && e.apiReason == "unauthorized") {
                    Config.clearToken(this@ScanActivity)
                    Toast.makeText(this@ScanActivity, "登录已失效，请重新输入密码", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@ScanActivity, LoginActivity::class.java))
                } else {
                    Toast.makeText(this@ScanActivity, "连接失败：" + (e.message ?: "请检查网络"), Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }
    }

    private fun showResult(title: String, message: String) {
        if (dialog?.isShowing == true) return
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("继续扫码") { _, _ ->
                dialog = null
                scanning = false
                startScan()
            }
            .setNegativeButton("返回列表") { _, _ -> finish() }
            .show()
    }
}
