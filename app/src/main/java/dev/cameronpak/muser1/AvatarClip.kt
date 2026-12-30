package dev.cameronpak.muser1

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import java.io.File

/**
 * When each distinct picture of a clip is due. Muse's clips are drawn at 16 pictures a second and stored at 24,
 * so every third frame repeats the one before and the rest are spaced 1, 2, 1, 2: played as stored, they judder.
 *
 * [kept] is every distinct picture; only each [every]th of them, from the first, is in memory and gets shown.
 */
internal class ClipTiming(kept: List<Int>, frames: Int, private val frameMs: Float, every: Int = 1) {
    val durationMs = frames * frameMs
    /** Worked out from all distinct pictures, so leaving some out moves none of the others. */
    private val allAt = FloatArray(kept.size) { i ->
        val here = kept[i]; val before = kept.getOrNull(i - 1); val after = kept.getOrNull(i + 1)
        // Averaging with both neighbours evens out a 1, 2, 1, 2 run. A longer hold is meant, and stays.
        if (before != null && after != null && here - before <= 2 && after - here <= 2) (before + 2 * here + after) / 4f * frameMs
        else here * frameMs
    }
    private val at = FloatArray((kept.size + every - 1) / every) { allAt[it * every] }
    /** Whether the clip keeps moving from this picture to the next one shown, with no hold in between. */
    private val moving = BooleanArray(at.size) { i ->
        (i * every until minOf((i + 1) * every, kept.size)).all { (kept.getOrNull(it + 1) ?: frames) - kept[it] <= 2 }
    }
    /** What to show at a moment: one picture, the one fading in over it, and how far in it is, 0 to 1. */
    class Shot(val picture: Int, val next: Int, val mix: Float, /** Until the fade starts, or 0 during one. */ val stillMs: Float)
    fun shot(positionMs: Float): Shot {
        var i = at.binarySearch(positionMs).let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)
        if (i > at.lastIndex) i = at.lastIndex
        val next = if (i == at.lastIndex) 0 else i + 1
        val due = if (next == 0) durationMs else at[next]
        // Movement fades all the way from one picture to the next; after a hold only the last two frames do.
        val fade = (if (moving[i]) due - at[i] else minOf(due - at[i], 2 * frameMs)).coerceAtLeast(1f)
        val mix = ((positionMs - (due - fade)) / fade).coerceIn(0f, 1f)
        return Shot(i, next, mix, (due - fade - positionMs).coerceAtLeast(0f))
    }
}

/** One of Muse's clips, read once into memory: every second of the pictures that differ, and when each is due. */
internal class AvatarClip private constructor(val pictures: List<Bitmap>, val timing: ClipTiming) {
    val bytes = pictures.sumOf { it.allocationByteCount.toLong() }
    /** A clip made for a light screen fills its square with a pale colour; one made for a dark screen is black there. */
    val pale: Boolean = pictures.first().let { picture ->
        val w = picture.width; val h = picture.height
        // The top edge and upper sides: the Muse itself never reaches them, its body can reach the bottom.
        listOf(w / 24 to h / 24, w - 1 - w / 24 to h / 24, w / 24 to h / 4, w - 1 - w / 24 to h / 4).all { (x, y) ->
            val c = picture.getPixel(x, y); Color.red(c) + Color.green(c) + Color.blue(c) > 84
        }
    }
    companion object {
        private const val STEP = 24
        /** Of the pictures that differ, one in this many is kept in memory; the fades fill in for the others. */
        private const val EVERY = 2
        /** Takes a second or two, so never on the main thread. Throws when the file cannot be read. */
        fun read(file: File): AvatarClip {
            val source = MediaMetadataRetriever()
            try {
                source.setDataSource(file.path)
                fun number(key: Int) = source.extractMetadata(key)?.toIntOrNull() ?: 0
                val frames = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
                require(frames in 1..600 && duration > 0) { "unexpected clip: $frames frames, $duration ms" }
                val wanted = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
                val kept = ArrayList<Int>(); val pictures = ArrayList<Bitmap>(); var last: IntArray? = null
                // A few at a time: all of a clip's frames at once would take over 100 MB before the repeats are dropped.
                for (start in 0 until frames step STEP) source.getFramesAtIndex(start, minOf(STEP, frames - start), wanted).forEachIndexed { i, frame ->
                    val look = sample(frame)
                    if (last?.let { differs(it, look) } != false) {
                        if (kept.size % EVERY == 0) pictures += compact(frame)
                        kept += start + i; last = look
                    }
                    frame.recycle()
                }
                return AvatarClip(pictures, ClipTiming(kept, frames, duration.toFloat() / frames, EVERY))
            } finally { source.release() }
        }
        /**
         * A copy in 16 bits a pixel, half the size, dithered so that soft shading does not turn into bands.
         * Not decoded that way to begin with: [differs] looks for changes smaller than 16 bits can show.
         */
        private fun compact(frame: Bitmap): Bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.RGB_565)
            .also { Canvas(it).drawBitmap(frame, 0f, 0f, Paint(Paint.DITHER_FLAG)) }
        private fun sample(frame: Bitmap): IntArray {
            val rows = frame.height / 6; val line = IntArray(frame.width); val out = IntArray(rows * (frame.width / 3))
            var n = 0
            for (row in 0 until rows) { frame.getPixels(line, 0, frame.width, 0, row * 6, frame.width, 1)
                var x = 0; while (x + 2 < frame.width) { out[n++] = line[x] shr 8 and 255; x += 3 } }
            return out
        }
        /** Compared with the last picture kept, so slow movement adds up until it counts. */
        internal fun differs(a: IntArray, b: IntArray): Boolean {
            var sum = 0L; for (i in a.indices) sum += kotlin.math.abs(a[i] - b[i])
            return sum > a.size * .09
        }
    }
}
