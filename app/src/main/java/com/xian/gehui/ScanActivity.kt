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

        // 进入扫码页先静默刷新名单：失败也不影响（保留旧缓存继续离线用）
        lifecycleScope.launch {
            try {
                Sync.refreshManifest(this@ScanActivity)
            } catch (e: Exception) {
                handleUnauthorized(e)
            }
        }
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
            // 1) 本地即时校验：名单就绪时不再等待服务器往返，直接判定并入队
            val local = try {
                OfflineStore.localVerify(this@ScanActivity, payload)
            } catch (e: Exception) {
                null
            }
            if (local != null) {
                val nickname = local.data.optString("nickname", "")
                val seat = local.data.optString("seat_value", "")
                val time = local.data.optString("time", "")
                val isLocal = local.data.optBoolean("local", false)
                val message = buildString {
                    if (local.ok) {
                        append(nickname)
                        if (seat.isNotEmpty()) append("\n座位：").append(seat)
                        if (time.isNotEmpty()) append("\n时间：").append(time)
                        if (isLocal) append("\n\n（本机即时判定，后台同步中）")
                    } else {
                        append(local.error.ifEmpty { "请核对二维码" })
                    }
                }
                showResult(if (local.ok) "签到成功" else "签到未成功", message)
                if (local.ok) {
                    // 本地判定即入队，立即尝试补传（弱网失败会保留队列）
                    drainInBackground()
                }
                return@launch
            }

            // 2) 名单未就绪：走联网单条兜底
            try {
                val res = Api.checkin(this@ScanActivity, payload)
                if (res.ok) {
                    val seat = res.data.optString("seat_value", "")
                    val name = res.data.optString("nickname", "")
                    val time = res.data.optString("time", "")
                    val message = buildString {
                        append(name)
                        if (seat.isNotEmpty()) append("\n座位：").append(seat)
                        if (time.isNotEmpty()) append("\n时间：").append(time)
                    }
                    showResult("签到成功", message)
                } else {
                    showResult("签到未成功", res.error.ifEmpty { "请核对二维码" })
                }
            } catch (e: Exception) {
                if (handleUnauthorized(e)) return@launch
                // 网络失败：入队，联网后自动补传，界面即时反馈
                OfflineStore.enqueue(this@ScanActivity, payload)
                showResult(
                    "签到已记录",
                    "当前网络不稳定，本次签到已在本机记录，联网后会自动完成。请勿重复扫码。"
                )
            }
        }
    }

    /** 后台补传队列，并按需提示同步结果。 */
    private fun drainInBackground() {
        lifecycleScope.launch {
            try {
                val outcome = Sync.drainQueue(this@ScanActivity)
                if (outcome.synced > 0) {
                    Toast.makeText(this@ScanActivity, "已同步 ${outcome.synced} 条签到", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                handleUnauthorized(e)
            }
        }
    }

    /** 返回 true 表示已处理令牌失效（跳登录并结束页面）。 */
    private fun handleUnauthorized(e: Exception): Boolean {
        if (e is ApiException && e.apiReason == "unauthorized") {
            Config.clearToken(this@ScanActivity)
            Toast.makeText(this@ScanActivity, "登录已失效，请重新输入密码", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this@ScanActivity, LoginActivity::class.java))
            finish()
            return true
        }
        return false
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
