package cz.rabbithollow.field

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Jemná CCTV vrstva nad obrazem kamery.
 * Je čistě prezentační: nepředstírá detekci, záznam ani telemetrii zařízení.
 * Skutečné cílové rámečky a měření nadále vykresluje HudView.
 */
class SurveillanceChromeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frame = RectF()

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val inset = 12f * density
        val arm = 17f * density
        val stroke = 1.15f * density
        val right = width - inset
        val bottom = height - inset
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = 0x6656DCEB
        // Rohové značky definují obrazovou plochu, ale nezakrývají obsah.
        canvas.drawLine(inset, inset, inset + arm, inset, paint)
        canvas.drawLine(inset, inset, inset, inset + arm, paint)
        canvas.drawLine(right - arm, inset, right, inset, paint)
        canvas.drawLine(right, inset, right, inset + arm, paint)
        canvas.drawLine(inset, bottom - arm, inset, bottom, paint)
        canvas.drawLine(inset, bottom, inset + arm, bottom, paint)
        canvas.drawLine(right - arm, bottom, right, bottom, paint)
        canvas.drawLine(right, bottom - arm, right, bottom, paint)

        // Stupnice po okraji je pouze orientační grafika, nikoli měřítko vzdálenosti.
        paint.color = 0x4456DCEB
        paint.strokeWidth = density
        val centerX = width / 2f
        val centerY = height / 2f

        // Středový zaměřovací kruh je pouze kompoziční pomůcka.
        // Skutečné zaostření a detekce zůstávají řízené kamerovým pipeline a HudView.
        paint.color = 0x5556DCEB
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.9f * density
        canvas.drawCircle(centerX, centerY, 18f * density, paint)
        canvas.drawCircle(centerX, centerY, 3f * density, paint)
        canvas.drawLine(centerX - 27f * density, centerY, centerX - 9f * density, centerY, paint)
        canvas.drawLine(centerX + 9f * density, centerY, centerX + 27f * density, centerY, paint)
        canvas.drawLine(centerX, centerY - 27f * density, centerX, centerY - 9f * density, paint)
        canvas.drawLine(centerX, centerY + 9f * density, centerX, centerY + 27f * density, paint)

        // Jemné postranní rysky dodávají obrazu charakter dohledového hledáčku.
        for (i in 0..8) {
            val y = height * (0.28f + i * 0.055f)
            val length = if (i % 2 == 0) 7f else 3f
            canvas.drawLine(inset, y, inset + length * density, y, paint)
            canvas.drawLine(right - length * density, y, right, y, paint)
        }
        for (i in -5..5) {
            val x = centerX + i * 12f * density
            val tick = if (i == 0) 8f else 4f
            canvas.drawLine(x, inset, x, inset + tick * density, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = 0xB3070B11.toInt()
        frame.set(inset, inset + 22f * density, inset + 138f * density, inset + 43f * density)
        canvas.drawRoundRect(frame, 4f * density, 4f * density, paint)
        paint.color = 0xFF56DCEB.toInt()
        paint.textSize = 8.5f * density
        paint.typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        canvas.drawCircle(inset + 9f * density, inset + 32.5f * density, 2.7f * density, paint)
        paint.color = 0xFFE7F2F9.toInt()
        canvas.drawText("CAMERA / PREVIEW", inset + 17f * density, inset + 35.5f * density, paint)

        paint.color = 0x99070B11.toInt()
        frame.set(inset, bottom - 25f * density, inset + 142f * density, bottom - 5f * density)
        canvas.drawRoundRect(frame, 4f * density, 4f * density, paint)
        paint.color = 0xFF89A0B0.toInt()
        paint.textSize = 7.5f * density
        paint.typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
        canvas.drawText("ON-DEVICE ANALYSIS", inset + 6f * density, bottom - 12f * density, paint)
    }
}
