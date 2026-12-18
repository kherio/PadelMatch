package com.kherio.padelmatch.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.kherio.padelmatch.R
import com.kherio.padelmatch.data.Player
import java.io.File

/**
 * Dibuja el podio y la clasificación en una imagen PNG (1080 x alto variable) para compartirla
 * por WhatsApp o redes. Usa solo android.graphics, así no depende de la pantalla.
 */
internal object PodiumImage {

    private const val W = 1080
    private val BG = Color.parseColor("#141414")
    private val GOLD = Color.parseColor("#C9A227")
    private val GOLD_LIGHT = Color.parseColor("#E8C55A")
    private val SILVER = Color.parseColor("#C0C0C0")
    private val BRONZE = Color.parseColor("#CD7F32")
    private val ROW = Color.parseColor("#1F1F1F")

    fun create(context: Context, tournamentName: String, ranking: List<Player>): File {
        val rest = ranking.drop(3).take(12)
        val restRowH = 78
        val height = 1010 + (if (rest.isEmpty()) 0 else 70 + rest.size * restRowH) + 150
        val bitmap = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.drawColor(BG)

        fun paint(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; textAlign = align
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }

        fun fit(text: String, p: Paint, maxWidth: Float): String {
            if (p.measureText(text) <= maxWidth) return text
            var t = text
            while (t.length > 1 && p.measureText("$t…") > maxWidth) t = t.dropLast(1)
            return "$t…"
        }

        // Logo
        BitmapFactory.decodeResource(context.resources, R.drawable.logo_emblem)?.let { logo ->
            val size = 170f
            c.drawBitmap(logo, null, RectF((W - size) / 2, 50f, (W + size) / 2, 50f + size), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        c.drawText("¡Torneo finalizado!", W / 2f, 300f, paint(64f, Color.WHITE, true))
        c.drawText(fit(tournamentName, paint(48f, GOLD, true), W - 120f), W / 2f, 370f, paint(48f, GOLD, true))

        // Podio: 2º - 1º - 3º
        val baseY = 880f
        val barW = 280f
        data class Stand(val player: Player?, val place: Int, val barH: Float, val cx: Float, val color: Int)
        listOf(
            Stand(ranking.getOrNull(1), 2, 210f, W / 2f - 310f, SILVER),
            Stand(ranking.getOrNull(0), 1, 310f, W / 2f, GOLD_LIGHT),
            Stand(ranking.getOrNull(2), 3, 150f, W / 2f + 310f, BRONZE)
        ).forEach { s ->
            val p = s.player ?: return@forEach
            val top = baseY - s.barH
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color }
            c.drawRoundRect(RectF(s.cx - barW / 2, top, s.cx + barW / 2, baseY), 22f, 22f, bar)
            c.drawText("${s.place}", s.cx, top + 95f, paint(84f, Color.BLACK, true))
            val nameP = paint(40f, Color.WHITE, true)
            c.drawText(fit(p.name, nameP, barW + 40f), s.cx, top - 62f, nameP)
            c.drawText("${p.totalPoints} pts", s.cx, top - 18f, paint(32f, Color.parseColor("#BFBFBF")))
        }

        // Resto de la clasificación
        var y = 1010f
        if (rest.isNotEmpty()) {
            c.drawText("Resto de la clasificación", 70f, y + 20f, paint(32f, Color.parseColor("#BFBFBF"), true, Paint.Align.LEFT))
            y += 50f
            rest.forEachIndexed { i, p ->
                val rowTop = y + i * restRowH
                c.drawRoundRect(RectF(60f, rowTop, W - 60f, rowTop + restRowH - 10f), 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ROW })
                c.drawText("${i + 4}", 100f, rowTop + 46f, paint(34f, GOLD, true, Paint.Align.LEFT))
                val nameP = paint(36f, Color.WHITE, false, Paint.Align.LEFT)
                c.drawText(fit(p.name, nameP, 650f), 170f, rowTop + 46f, nameP)
                c.drawText("${p.totalPoints} pts", W - 100f, rowTop + 46f, paint(34f, Color.parseColor("#BFBFBF"), true, Paint.Align.RIGHT))
            }
            y += rest.size * restRowH
        }

        c.drawText("Artaza Torresolo Pádel Club", W / 2f, height - 70f, paint(36f, GOLD, true))

        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "podio.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }
}
