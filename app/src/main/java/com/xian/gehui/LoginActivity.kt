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
    private lateinit var etServer: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnLogin: Button
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etServer = findViewById(R.id.etServer)
        etPassword = findViewById(R.id.etPassword)
        btnLogin = findViewById(R.id.btnLogin)
        progress = findViewById(R.id.progress)

        val saved = Config.getServer(this)
        etServer.setText(if (saved.isEmpty()) Config.DEFAULT_SERVER else saved)

        btnLogin.setOnClickListener { doLogin() }
    }

    private fun doLogin() {
        val server = etServer.text.toString().trim()
        val password = etPassword.text.toString()
        if (server.isEmpty() || server == Config.DEFAULT_SERVER) {
            Toast.makeText(this, "请填写你的服务器地址", Toast.LENGTH_SHORT).show()
            return
        }
        if (password.isEmpty()) {
            Toast.makeText(this, "请输入管理密码", Toast.LENGTH_SHORT).show()
            return
        }

        Config.setServer(this, server)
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
