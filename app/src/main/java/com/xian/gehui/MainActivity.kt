package com.xian.gehui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var recycler: RecyclerView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var tvTotal: TextView
    private lateinit var tvChecked: TextView
    private lateinit var tvSigned: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var tabUnsigned: Button
    private lateinit var tabSigned: Button
    private lateinit var tabAll: Button

    private var currentFilter = "signed"
    private var adapter = PersonAdapter(emptyList())

    companion object {
        const val REQ_SCAN = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Config.getToken(this).isEmpty()) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        recycler = findViewById(R.id.recycler)
        swipe = findViewById(R.id.swipe)
        tvTotal = findViewById(R.id.tvTotal)
        tvChecked = findViewById(R.id.tvChecked)
        tvSigned = findViewById(R.id.tvSigned)
        tvEmpty = findViewById(R.id.tvEmpty)
        tabUnsigned = findViewById(R.id.tabUnsigned)
        tabSigned = findViewById(R.id.tabSigned)
        tabAll = findViewById(R.id.tabAll)

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        tabUnsigned.setOnClickListener { switchFilter("signed") }
        tabSigned.setOnClickListener { switchFilter("checked") }
        tabAll.setOnClickListener { switchFilter("all") }

        swipe.setOnRefreshListener { loadData() }
        swipe.setColorSchemeResources(R.color.accent, R.color.green)

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            startActivityForResult(Intent(this, ScanActivity::class.java), REQ_SCAN)
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            lifecycleScope.launch {
                Api.logout(this@MainActivity)
                startActivity(Intent(this@MainActivity, LoginActivity::class.java))
                finish()
            }
        }

        Motion.reveal(findViewById(R.id.header), R.anim.fade_in_up)
        loadData()
    }

    private fun switchFilter(filter: String) {
        currentFilter = filter
        updateTabs()
        loadData()
    }

    private fun updateTabs() {
        fun style(btn: Button, active: Boolean) {
            btn.setBackgroundResource(
                if (active) R.drawable.bg_tab_active else R.drawable.bg_tab_idle
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    this, if (active) R.color.tab_active_text else R.color.text_secondary
                )
            )
        }
        style(tabUnsigned, currentFilter == "signed")
        style(tabSigned, currentFilter == "checked")
        style(tabAll, currentFilter == "all")
    }

    private fun loadData() {
        swipe.isRefreshing = true
        lifecycleScope.launch {
            try {
                val (result, people) = Api.list(this@MainActivity, currentFilter)
                if (result.ok) {
                    adapter = PersonAdapter(people)
                    recycler.adapter = adapter
                    tvEmpty.visibility = if (people.isEmpty()) TextView.VISIBLE else TextView.GONE
                    val stats = result.data.optJSONObject("stats")
                    if (stats != null) {
                        tvTotal.text = stats.optInt("total").toString()
                        tvChecked.text = stats.optInt("checked").toString()
                        tvSigned.text = stats.optInt("signed").toString()
                    }
                } else {
                    Toast.makeText(this@MainActivity, result.error.ifEmpty { "加载失败" }, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (e is ApiException && e.apiReason == "unauthorized") {
                    Config.clearToken(this@MainActivity)
                    Toast.makeText(this@MainActivity, "登录已失效，请重新输入密码", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@MainActivity, LoginActivity::class.java))
                    finish()
                } else {
                    Toast.makeText(this@MainActivity, "连接失败：" + (e.message ?: "请检查网络"), Toast.LENGTH_LONG).show()
                }
            } finally {
                swipe.isRefreshing = false
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SCAN) {
            loadData()
        }
    }
}
