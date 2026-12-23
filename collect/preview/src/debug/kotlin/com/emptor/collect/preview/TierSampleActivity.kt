package com.emptor.collect.preview

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/** Synthetic merchant pages with a real in-window option selector. */
class TierSampleActivity : Activity() {
    private lateinit var tiers: RadioGroup

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = intent.getStringExtra("page") ?: "030"
        val merchant = when (page) {
            "030", "031", "032" -> Merchant(
                "清溪学堂", "基础班 199 元\n支持回放", "进阶班 259 元\n回放 90 天",
                Color.rgb(240, 247, 242), Color.rgb(22, 102, 84), column = true,
            )
            "033", "034", "035" -> Merchant(
                "松林夜校", "基础班 189 元\n支持回放", "进阶班 249 元\n回放 7 天",
                Color.rgb(250, 242, 233), Color.rgb(130, 60, 30), column = false,
            )
            else -> return finish()
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(24))
        }
        val title = label(TITLE, 28f, Color.rgb(30, 32, 40)).apply { setTypeface(typeface, Typeface.BOLD) }
        val seller = label(merchant.seller, 17f, merchant.accent)
        if (merchant.column) {
            body.addView(title)
            body.addView(seller)
        } else {
            seller.setBackgroundColor(Color.WHITE)
            body.addView(seller)
            body.addView(title)
        }
        body.addView(label("周六直播 · 共 8 节", 16f, Color.DKGRAY))
        body.addView(label("请选择班型", 18f, Color.DKGRAY))

        val basic = option(R.id.tier_basic, merchant.basic, merchant.accent)
        val advanced = option(R.id.tier_advanced, merchant.advanced, merchant.accent)
        tiers = RadioGroup(this).apply {
            orientation = if (merchant.column) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            for (choice in listOf(basic, advanced)) {
                val layout = if (merchant.column) RadioGroup.LayoutParams(-1, -2)
                else RadioGroup.LayoutParams(0, -1, 1f)
                layout.setMargins(dp(3), dp(4), dp(3), dp(4))
                addView(choice, layout)
            }
            setOnCheckedChangeListener { _, checked ->
                if (merchant.column && Build.VERSION.SDK_INT >= 30) {
                    for (choice in listOf(basic, advanced)) {
                        choice.stateDescription = if (choice.id == checked) "${choice.text}，已选" else null
                    }
                }
            }
            val initial = when (page) {
                "030", "034" -> R.id.tier_basic
                "031", "033" -> R.id.tier_advanced
                else -> View.NO_ID
            }
            check(state?.getInt("checked") ?: initial)
        }
        body.addView(tiers)
        body.addView(Button(this).apply {
            id = R.id.tier_clear
            setText(R.string.tier_clear)
            setOnClickListener { tiers.clearCheck() }
        })
        body.addView(Button(this).apply {
            id = R.id.tier_share
            setText(R.string.sample_share)
            setOnClickListener { share(merchant) }
        })
        body.addView(label(getString(R.string.sample_label), 14f, Color.DKGRAY))
        setContentView(ScrollView(this).apply {
            setBackgroundColor(merchant.background)
            addView(body)
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("checked", tiers.checkedRadioButtonId)
        super.onSaveInstanceState(outState)
    }

    private fun share(merchant: Merchant) {
        val text = buildString {
            appendLine(TITLE)
            appendLine(merchant.seller)
            appendLine("周六直播 · 共 8 节")
            appendLine(merchant.basic)
            append(merchant.advanced)
            // This merchant includes the active choice in its Android share text.
            if (merchant.column) when (tiers.checkedRadioButtonId) {
                R.id.tier_basic -> append("\n已选：基础班")
                R.id.tier_advanced -> append("\n已选：进阶班")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(intent, null))
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(dp(8), dp(8), dp(8), dp(8))
    }

    private fun option(viewId: Int, value: String, accent: Int) = RadioButton(this).apply {
        id = viewId
        text = value
        textSize = 17f
        setTextColor(Color.rgb(30, 32, 40))
        buttonTintList = ColorStateList.valueOf(accent)
        setBackgroundColor(Color.WHITE)
        setPadding(dp(8), dp(12), dp(8), dp(12))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private data class Merchant(
        val seller: String,
        val basic: String,
        val advanced: String,
        val background: Int,
        val accent: Int,
        val column: Boolean,
    )

    private companion object {
        const val TITLE = "周末写作课"
    }
}
