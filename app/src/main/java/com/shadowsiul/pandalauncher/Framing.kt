package com.shadowsiul.pandalauncher

/**
 * Which part of a picture fills the screen. [x] and [y] are the middle of that part, from 0 to 1 across the
 * picture. A [zoom] of 1 is as much of the picture as fits without leaving gaps. Pure logic, unit tested.
 */
data class Framing(val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f) {

    class Part(val left: Float, val top: Float, val width: Float, val height: Float)

    /** The part of the picture to show, in picture pixels. It never goes past the edges. */
    fun part(picW: Int, picH: Int, outW: Int, outH: Int): Part {
        val scale = scale(picW, picH, outW, outH)
        val w = minOf(outW / scale, picW.toFloat())
        val h = minOf(outH / scale, picH.toFloat())
        return Part(
            (x * picW - w / 2).coerceIn(0f, picW - w), (y * picH - h / 2).coerceIn(0f, picH - h), w, h,
        )
    }

    /** The picture was dragged by this many screen pixels. */
    fun moved(dx: Float, dy: Float, picW: Int, picH: Int, outW: Int, outH: Int): Framing {
        val scale = scale(picW, picH, outW, outH)
        val now = settled(picW, picH, outW, outH)
        return now.copy(x = now.x - dx / scale / picW, y = now.y - dy / scale / picH).settled(picW, picH, outW, outH)
    }

    /** Zooms while keeping the spot under the fingers, at [atX], [atY] on the screen, where it is. */
    fun zoomed(by: Float, atX: Float, atY: Float, picW: Int, picH: Int, outW: Int, outH: Int): Framing {
        val before = scale(picW, picH, outW, outH)
        val now = settled(picW, picH, outW, outH)
        val next = now.copy(zoom = (zoom * by).coerceIn(1f, MAX_ZOOM))
        val after = next.scale(picW, picH, outW, outH)
        val shift = 1 / before - 1 / after
        return next.copy(
            x = now.x + (atX - outW / 2f) * shift / picW,
            y = now.y + (atY - outH / 2f) * shift / picH,
        ).settled(picW, picH, outW, outH)
    }

    private fun scale(picW: Int, picH: Int, outW: Int, outH: Int) =
        maxOf(outW / picW.toFloat(), outH / picH.toFloat()) * zoom

    /** The same view, with the middle moved to where it really is after stopping at the edges. */
    private fun settled(picW: Int, picH: Int, outW: Int, outH: Int): Framing {
        val p = part(picW, picH, outW, outH)
        return copy(x = (p.left + p.width / 2) / picW, y = (p.top + p.height / 2) / picH)
    }

    companion object {
        const val MAX_ZOOM = 6f
    }
}
