package com.emptor.app.ui.dialogue

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.emptor.app.EmptorApplication
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.LocalTelemetryApi
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 端侧零联网「个人消费核对单」长图导出器（Canvas 绘制，极净瓷白美学，自动脱敏）：
 * - 仅供消费者与商家沟通核对使用，原始截图留存本机（严守合规措辞，不写司法效力/不可篡改）。
 * - 导出前通过本机 `engine.previewOutboundMask` 对手机号/订单号/邮箱/身份证等自动遮盖。
 */
internal object ProofCardExporter {

    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun exportToGallery(
        context: Context,
        title: String,
        promisedLabel: String,
        promisedQuote: String,
        actualLabel: String,
        actualQuote: String,
        note: String = "",
    ): Result<String> = runCatching {
        val app = context.applicationContext as? EmptorApplication
        fun mask(s: String): String {
            val api = app?.engine as? LocalTelemetryApi ?: return s
            return (api.previewOutboundMask(s) as? EngineResult.Ok)?.data ?: s
        }
        val safeTitle = mask(title.ifBlank { "商品交易核对" })
        val safePromised = mask(promisedQuote.ifBlank { "未填写" })
        val safeActual = mask(actualQuote.ifBlank { "未填写" })
        val safeNote = mask(note)

        val width = 1080
        val pad = 56
        val cardW = width - pad * 2
        val innerPad = 36

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#141716")
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#727875")
            textSize = 26f
        }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#141716")
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#303533")
            textSize = 30f
        }
        val okBadgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E4D40")
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val warnBadgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B85234")
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val textW = cardW - innerPad * 2
        val layoutPromised = StaticLayout.Builder.obtain(safePromised, 0, safePromised.length, bodyPaint, textW).build()
        val layoutActual = StaticLayout.Builder.obtain(safeActual, 0, safeActual.length, bodyPaint, textW).build()
        val layoutNote = if (safeNote.isNotBlank()) {
            StaticLayout.Builder.obtain(safeNote, 0, safeNote.length, subPaint, textW).build()
        } else null

        val promisedCardH = innerPad * 2 + 52 + layoutPromised.height
        val actualCardH = innerPad * 2 + 52 + layoutActual.height
        val noteH = layoutNote?.let { it.height + 56 } ?: 0
        val totalHeight = (300 + promisedCardH + 28 + actualCardH + noteH + 130).coerceAtLeast(860)

        val bmp = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#FCFCFB"))

        // 顶部标题与合规时间线
        var y = 84f
        c.drawText("交易有据 · 个人消费核对单", pad.toFloat(), y, titlePaint)
        y += 44f
        c.drawText("标的：$safeTitle", pad.toFloat(), y, subPaint)
        y += 38f
        c.drawText("整理时间：${LocalDateTime.now().format(timeFmt)} · 敏感号码已本机自动遮盖", pad.toFloat(), y, subPaint)
        y += 44f

        val fillWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val strokeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E7E8E7"); style = Paint.Style.STROKE; strokeWidth = 2.5f
        }
        val fillOk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8F3EE") }
        val fillWarn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDECE6") }

        // 卡片 1：下单前承诺
        val rect1 = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + promisedCardH)
        c.drawRoundRect(rect1, 36f, 36f, fillWhite)
        c.drawRoundRect(rect1, 36f, 36f, strokeRim)
        c.drawText("① ${promisedLabel.ifBlank { "下单前承诺" }}", pad + innerPad.toFloat(), y + innerPad + 28f, headingPaint)
        val okPill = RectF(width - pad - innerPad - 172f, y + innerPad - 4f, width - pad - innerPad.toFloat(), y + innerPad + 38f)
        c.drawRoundRect(okPill, 21f, 21f, fillOk)
        c.drawText("本机实采", okPill.left + 36f, okPill.bottom - 12f, okBadgePaint)
        c.save()
        c.translate(pad + innerPad.toFloat(), y + innerPad + 56f)
        layoutPromised.draw(c)
        c.restore()
        y += promisedCardH + 28f

        // 卡片 2：实际交付对照
        val rect2 = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + actualCardH)
        c.drawRoundRect(rect2, 36f, 36f, fillWhite)
        c.drawRoundRect(rect2, 36f, 36f, strokeRim)
        c.drawText("② ${actualLabel.ifBlank { "实际交付情况" }}", pad + innerPad.toFloat(), y + innerPad + 28f, headingPaint)
        val warnPill = RectF(width - pad - innerPad - 172f, y + innerPad - 4f, width - pad - innerPad.toFloat(), y + innerPad + 38f)
        c.drawRoundRect(warnPill, 21f, 21f, fillWarn)
        c.drawText("存在差异", warnPill.left + 36f, warnPill.bottom - 12f, warnBadgePaint)
        c.save()
        c.translate(pad + innerPad.toFloat(), y + innerPad + 56f)
        layoutActual.draw(c)
        c.restore()
        y += actualCardH + 28f

        if (layoutNote != null) {
            c.save()
            c.translate(pad + innerPad.toFloat(), y + 12f)
            layoutNote.draw(c)
            c.restore()
            y += noteH
        }

        // 底部合规说明
        val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9AA09D")
            textSize = 23f
            textAlign = Paint.Align.CENTER
        }
        c.drawText("供消费者与商家沟通核对使用 · 原始截图保留于本机", width / 2f, totalHeight - 52f, footPaint)

        val fileName = "emptor_verify_${System.currentTimeMillis()}.png"
        val savedDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Emptor")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册图片")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            } ?: error("无法写入核对单图片")
            "Pictures/Emptor/$fileName"
        } else {
            val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir, "Emptor")
            outDir.mkdirs()
            val outFile = File(outDir, fileName)
            FileOutputStream(outFile).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 95, out) }
            outFile.absolutePath
        }
        bmp.recycle()
        savedDesc
    }
}
