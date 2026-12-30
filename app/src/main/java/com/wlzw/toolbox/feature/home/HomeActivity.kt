package com.wlzw.toolbox.feature.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import com.wlzw.toolbox.R
import com.wlzw.toolbox.WlzwApp
import com.wlzw.toolbox.core.ToolCategory
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.feature.about.AboutActivity
import com.wlzw.toolbox.feature.toolhost.ToolHostActivity

class HomeActivity : AppCompatActivity() {

    private lateinit var adapter: ToolAdapter
    private var category: ToolCategory? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        adapter = ToolAdapter { spec -> ToolHostActivity.start(this, spec.id) }

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        val layoutManager = GridLayoutManager(this, 2).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (adapter.isHeader(position)) 2 else 1
            }
        }
        recycler.layoutManager = layoutManager
        recycler.adapter = adapter

        findViewById<TextInputEditText>(R.id.searchInput).doAfterTextChanged { refresh() }

        // 底部关于入口：带实际版本号
        findViewById<TextView>(R.id.aboutEntry).apply {
            val name = runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrNull()
            text = getString(R.string.about_entry) + if (name != null) " · v$name" else ""
            setOnClickListener {
                startActivity(Intent(this@HomeActivity, AboutActivity::class.java))
            }
        }

        buildChips()
        refresh()
    }

    private fun buildChips() {
        val group = findViewById<ChipGroup>(R.id.chipGroup)
        group.addView(
            Ui.chip(this, "全部", checked = true) { checked ->
                if (!checked) return@chip
                category = null
                refresh()
            }
        )
        ToolCategory.entries.forEach { cat ->
            group.addView(
                Ui.chip(this, cat.title) { checked ->
                    if (checked) {
                        category = cat
                        refresh()
                    }
                }
            )
        }
    }

    private fun refresh() {
        val container = WlzwApp.container(this)
        val query = findViewById<TextInputEditText>(R.id.searchInput).text?.toString().orEmpty()

        val rows = mutableListOf<HomeRow>()
        container.registry.grouped(category, query).forEach { (cat, specs) ->
            rows.add(HomeRow.Header(cat, specs.size))
            specs.forEach { rows.add(HomeRow.ToolItem(it)) }
        }
        adapter.submit(rows)

        val empty = findViewById<View>(R.id.emptyView)
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }
}
