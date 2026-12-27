package com.lockcanvas.app.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect

internal data class LockCondition(val large: Boolean, val count: Int) {
    companion object {
        val all = listOf(false, true).flatMap { large -> listOf(0, 1, 4).map { LockCondition(large, it) } }
    }
}

internal enum class LockPart { CLOCK, NOTIFICATIONS, AUTH, SONG, CONTROLS, DESIGN }
internal data class LockRegion(val part: LockPart, val area: ContentArea)

/** One source of geometry for the mock overlay, text checks and photo framing.
 * Positions come from [LockLayout], shared with the readability check. */
internal class LockExampleDrawing(
    private val w: Float,
    private val h: Float,
    private val time: String,
    private val condition: LockCondition,
    private val pixel: Boolean = PixelLockLayout.enabled,
    noticeText: Float = LockLayout.NOTICE_TEXT,
) {
    private val layout = LockLayout(h / w, condition, pixel, noticeText)
    private val clock = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = w * (if (condition.large) .30f else .17f)
        val length = measureText(time)
        if (length > .86f * w) textSize *= .86f * w / length
        setShadowLayer(w * .02f, 0f, 1f, Color.DKGRAY)
    }
    private val left = if (condition.large) (w - clock.measureText(time)) / 2 else w * .08f
    private val baseline = h * layout.clockBaseline
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt() }
    private val notificationText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF202124.toInt()
        textSize = w * noticeText
    }
    private val song = Paint(clock).apply {
        textSize = w * .038f
        textAlign = Paint.Align.CENTER
    }
    private val sensor = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA202124.toInt() }
    private val ridge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = w * .005f
    }
    val regions = buildList {
        val bounds = Rect()
        clock.getTextBounds(time, 0, time.length, bounds)
        add(LockRegion(LockPart.CLOCK, ContentArea(
            (left + bounds.left) / w - .01f, (baseline + bounds.top) / h - .005f,
            (left + bounds.right) / w + .01f, (baseline + bounds.bottom) / h + .005f,
        )))
        layout.notifications?.let { add(LockRegion(LockPart.NOTIFICATIONS, it)) }
        add(LockRegion(LockPart.AUTH, layout.sensor))
        if (pixel) {
            val dx = song.measureText(SONG) / (2 * w)
            val dy = (song.descent() - song.ascent()) / (2 * h)
            add(LockRegion(LockPart.SONG, ContentArea(
                .5f - dx, PixelLockLayout.songY - dy, .5f + dx, PixelLockLayout.songY + dy,
            )))
        }
        add(LockRegion(LockPart.CONTROLS, layout.controls))
    }

    fun draw(canvas: Canvas) {
        if (pixel) {
            val x = w / 2f
            val y = h * PixelLockLayout.fingerprintY
            val radius = w * PixelLockLayout.fingerprintRadius
            canvas.drawCircle(x, y, radius, sensor)
            for (i in 1..4) {
                val r = radius * .125f * i
                canvas.drawArc(x - r, y - r, x + r, y + r, 155f, 250f, false, ridge)
            }
            canvas.drawLine(x, y, x + radius * .15f, y + radius * .42f, ridge)
            val songY = h * PixelLockLayout.songY - (song.ascent() + song.descent()) / 2f
            canvas.drawText(SONG, x, songY, song)
        }
        canvas.drawText(time, left, baseline, clock)
        fun notice(area: ContentArea, text: String) {
            canvas.drawRoundRect(area.left * w, area.top * h, area.right * w, area.bottom * h, .045f*w, .045f*w, card)
            val y = h * (area.top + area.bottom) / 2 - (notificationText.ascent() + notificationText.descent()) / 2f
            canvas.drawText(text, .12f * w, y, notificationText)
        }
        layout.cards.forEachIndexed { index, area -> notice(area, samples[index]) }
        layout.shelf?.let { notice(it, "ほか${layout.hidden}件") }
    }

    private companion object {
        const val SONG = "♫  再生中の曲を確認"
        val samples = listOf("配達　お届け予定です", "予定　散歩の時間です", "天気　午後は晴れ", "メモ　買い物リスト")
    }
}
