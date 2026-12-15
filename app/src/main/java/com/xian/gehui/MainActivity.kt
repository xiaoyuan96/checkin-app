package com.xian.gehui

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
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
    private lateinit var etSearch: EditText
    private lateinit var btnClearSearch: Button
    private lateinit var tvSyncStatus: TextView

    private var currentFilter = "signed"
    private var currentQuery = ""
    private var adapter = PersonAdapter(emptyList())

    companion object {
        const val REQ_SCAN = 1001
        const val REQ_MANUAL = 1002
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
        etSearch = findViewById(R.id.etSearch)
        btnClearSearch = findViewById(R.id.btnClearSearch)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        tabUnsigned.setOnClickListener { switchFilter("signed") }
        tabSigned.setOnClickListener { switchFilter("checked") }
        tabAll.setOnClickListener { switchFilter("all") }

        // 搜索：点击按钮或输入法搜索键都触发
        findViewById<Button>(R.id.btnSearch).setOnClickListener { applySearch() }
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                applySearch()
                true
            } else {
                false
            }
        }
        btnClearSearch.setOnClickListener {
            etSearch.setText("")
            currentQuery = ""
            btnClearSearch.visibility = Button.GONE
            loadData()
        }

        swipe.setOnRefreshListener { loadData() }
        swipe.setColorSchemeResources(R.color.accent, R.color.green)

        findViewById<Button>(R.id.btnScan).setOnClickListener {
            startActivityForResult(Intent(this, ScanActivity::class.java), REQ_SCAN)
        }

        findViewById<Button>(R.id.btnManual).setOnClickListener {
            startActivityForResult(Intent(this, ManualCheckinActivity::class.java), REQ_MANUAL)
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
        renderSyncStatus()
    }

    override fun onResume() {
        super.onResume()
        // 每次回到列表：静默刷新名单 + 补传离线队列（网络失败自动保留，不影响使用）
        lifecycleScope.launch {
            try {
                Sync.refreshManifest(this@MainActivity)
                val outcome = Sync.drainQueue(this@MainActivity)
                if (outcome.synced > 0) {
                    loadData()
                    Toast.makeText(this@MainActivity, "已同步 ${outcome.synced} 条签到", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (e is ApiException && e.apiReason == "unauthorized") {
                    Config.clearToken(this@MainActivity)
                    Toast.makeText(this@MainActivity, "登录已失效，请重新输入密码", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@MainActivity, LoginActivity::class.java))
                    finish()
                }
            } finally {
                renderSyncStatus()
            }
        }
    }

    /** 显示离线状态：仅在本机有待同步记录时提示，避免平时打扰。 */
    private fun renderSyncStatus() {
        val queued = OfflineStore.queueSize(this)
        if (queued > 0) {
            tvSyncStatus.visibility = TextView.VISIBLE
            tvSyncStatus.text = "本机有 $queued 条签到待同步 · 联网后自动完成"
        } else {
            tvSyncStatus.visibility = TextView.GONE
        }
    }

    private fun switchFilter(filter: String) {
        currentFilter = filter
        updateTabs()
        loadData()
    }

    private fun applySearch() {
        // 与网页版一致：最多 50 字符，去掉首尾空白
        val typed = etSearch.text.toString().trim()
        currentQuery = if (typed.length > 50) typed.substring(0, 50) else typed
        etSearch.setText(currentQuery)
        etSearch.setSelection(currentQuery.length)
        btnClearSearch.visibility = if (currentQuery.isEmpty()) Button.GONE else Button.VISIBLE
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
                val (result, people) = Api.list(this@MainActivity, currentFilter, currentQuery)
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
        if (requestCode == REQ_SCAN || requestCode == REQ_MANUAL) {
            loadData()
            renderSyncStatus()
        }
    }
}
