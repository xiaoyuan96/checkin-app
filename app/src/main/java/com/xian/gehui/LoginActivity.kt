package com.xian.gehui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private lateinit var etPassword: EditText
    private lateinit var btnLogin: Button
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        // 已有令牌直接进入主界面：从桌面图标或后台切回时不会再看到登录页
        if (Config.getToken(this).isNotEmpty()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        etPassword = findViewById(R.id.etPassword)
        btnLogin = findViewById(R.id.btnLogin)
        progress = findViewById(R.id.progress)

        btnLogin.setOnClickListener { doLogin() }
        Motion.reveal(findViewById(R.id.hero), R.anim.fade_in_up)
    }

    private fun doLogin() {
        val password = etPassword.text.toString()
        if (password.isEmpty()) {
            Toast.makeText(this, "请输入管理密码", Toast.LENGTH_SHORT).show()
            return
        }

        btnLogin.isEnabled = false
        progress.visibility = ProgressBar.VISIBLE

        lifecycleScope.launch {
            try {
                val result = Api.login(this@LoginActivity, password)
                if (result.ok) {
                    Toast.makeText(this@LoginActivity, "登录成功", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@LoginActivity, MainActivity::class.java))
                    finish()
                } else {
                    Toast.makeText(this@LoginActivity, result.error.ifEmpty { "登录失败" }, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@LoginActivity, "连接失败：" + (e.message ?: "请检查网络"), Toast.LENGTH_LONG).show()
            } finally {
                btnLogin.isEnabled = true
                progress.visibility = ProgressBar.GONE
            }
        }
    }
}
