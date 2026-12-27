package com.lockcanvas.app.engine

/**
 * Where the stock lock screen parts are expected, as fractions of the screen.
 *
 * AOSP stacks notifications below the clock and never past the lock icon or in-display
 * sensor. Those that do not fit move into a slim shelf. Only the sensor and song on
 * [PixelLockLayout] are observed on a device; everything else is an estimate, because
 * a wallpaper is told neither the number nor the bounds of the real notifications.
 */
internal class LockLayout(
    private val aspect: Float,
    condition: LockCondition,
    pixel: Boolean,
    /** Height of 14sp notification text as a fraction of the screen width. */
    noticeText: Float = NOTICE_TEXT,
) {
    val clockBaseline = if (condition.large) .345f else .28f
    val sensor = if (pixel) {
        val r = PixelLockLayout.fingerprintRadius
        val y = PixelLockLayout.fingerprintY
        ContentArea(.5f - r, y - r / aspect, .5f + r, y + r / aspect)
    } else {
        // No API exposes the position of a vendor's in-display sensor.
        ContentArea(.38f, OTHER_SENSOR_TOP, .62f, .84f)
    }
    val controls = ContentArea(0f, .89f, 1f, 1f)

    /** Full cards from top to bottom, then the shelf holding [hidden] more. */
    val cards: List<ContentArea>
    val shelf: ContentArea?
    val hidden: Int

    init {
        val top = clockBaseline + CLOCK_GAP / aspect
        val room = (sensor.top - top) * aspect - GAP
        val card = maxOf(CARD, noticeText * 1.3f + CARD_PADDING)
        val shelfHeight = noticeText * 1.3f + SHELF_PADDING
        fun stack(count: Int) = card * count + CARD_GAP * (count - 1).coerceAtLeast(0)
        val shown = if (stack(condition.count) <= room) condition.count else {
            (condition.count - 1 downTo 0).firstOrNull {
                stack(it) + (if (it > 0) CARD_GAP else 0f) + shelfHeight <= room
            } ?: 0
        }
        fun area(from: Float, height: Float) =
            ContentArea(.06f, top + from / aspect, .94f, top + (from + height) / aspect)
        cards = List(shown) { area((card + CARD_GAP) * it, card) }
        hidden = condition.count - shown
        shelf = if (hidden > 0 && room > 0f) {
            area((card + CARD_GAP) * shown, minOf(shelfHeight, room))
        } else null
    }

    val notifications: ContentArea? = (cards + listOfNotNull(shelf)).let { all ->
        if (all.isEmpty()) null else all.first().copy(bottom = all.last().bottom)
    }

    companion object {
        /** At least 8dp on phones 360dp wide or more, relative to the width. */
        const val GAP = 8f / 360f
        const val NOTICE_TEXT = .041f
        const val OTHER_SENSOR_TOP = .72f
        private const val CARD = .163f
        private const val CARD_GAP = .0176f
        private const val CARD_PADDING = .0972f
        private const val SHELF_PADDING = .024f
        private const val CLOCK_GAP = .04f
    }
}

/** Not touching, but closer than the minimum margin on both axes. */
internal fun ContentArea.crowds(other: ContentArea, aspect: Float): Boolean {
    val x = LockLayout.GAP - .0001f
    val y = x / aspect
    return !intersects(other) &&
        ContentArea(left - x, top - y, right + x, bottom + y).intersects(other)
}
