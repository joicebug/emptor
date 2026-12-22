package com.emptor.collect.preview

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Offline source for the production app's share, screenshot and accessibility paths. */
class SamplePageActivity : Activity() {
    private val pages by lazy {
        assets.list("").orEmpty().filter { Regex("[0-9]{3}\\.txt").matches(it) }.sorted()
    }
    private var index = 0
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val name = state?.getString("page") ?: intent.getStringExtra("page") ?: "001"
        val start = pages.indexOf("$name.txt")
        if (start < 0) return finish()
        showPage(start)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", pages[index].substringBefore('.'))
        super.onSaveInstanceState(outState)
    }

    private fun showPage(position: Int) {
        index = position
        val raw = assets.open(pages[index]).bufferedReader().use { it.readText() }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(246, 248, 244))
            setPadding(dp(22), dp(36), dp(22), dp(24))
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val ids = listOf(R.id.page_title, R.id.page_seller, R.id.page_detail, R.id.page_option)
        raw.trimEnd().lines().forEachIndexed { i, line ->
            body.addView(TextView(this).apply {
                id = ids.getOrNull(i) ?: View.NO_ID
                text = line
                setOnLongClickListener {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText(null, line))
                    true
                }
                textSize = when (i) { 0 -> 26f; 1 -> 15f; else -> 18f }
                if (i == 0) setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (i == 1) Color.rgb(22, 102, 84) else Color.rgb(25, 45, 42))
                setPadding(dp(6), dp(12), dp(6), dp(if (i == 1) 30 else 12))
            })
        }
        column.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun action(label: String, enabled: Boolean, onClick: () -> Unit) {
            controls.addView(Button(this).apply {
                text = label
                isEnabled = enabled
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        action(getString(R.string.sample_previous), index > 0) { showPage(index - 1) }
        action(getString(R.string.sample_share), true) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, raw)
            startActivity(Intent.createChooser(send, null))
        }
        action(getString(R.string.sample_next), index < pages.lastIndex) { showPage(index + 1) }
        column.addView(controls)
        column.addView(TextView(this).apply {
            // Test IDs must stay outside screenshots and the accessibility tree.
            setText(R.string.sample_label)
            gravity = Gravity.CENTER
        })
        setContentView(column)
    }
}
