package com.example.embroideryshop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlin.math.sqrt

data class Entry(val name: String, val uri: Uri, val relPath: String)

/** Walks the pendrive folder chosen with the system folder picker (Storage Access Framework). */
object FolderScanner {
    fun scan(ctx: Context, tree: Uri): List<Entry> {
        val out = ArrayList<Entry>()
        fun walk(docId: String, rel: String) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            ctx.contentResolver.query(
                children,
                arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1); val mime = c.getString(2)
                    val p = if (rel.isEmpty()) name else "$rel/$name"
                    if (mime == Document.MIME_TYPE_DIR) walk(id, p)
                    else out += Entry(name, DocumentsContract.buildDocumentUriUsingTree(tree, id), p)
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), "")
        return out
    }
}

/** Reads stitch count and colour changes from the 512-byte Tajima .dst header ("ST:" and "CO:" fields). */
object DstParser {
    private val ST = Regex("""ST:\s*(\d+)""")
    private val CO = Regex("""CO:\s*(\d+)""")

    fun parse(ctx: Context, uri: Uri): DstInfo? = try {
        ctx.contentResolver.openInputStream(uri)?.use { s ->
            val head = ByteArray(512)
            var n = 0
            while (n < 512) { val r = s.read(head, n, 512 - n); if (r < 0) break; n += r }
            val text = String(head, 0, n, Charsets.ISO_8859_1)
            val st = ST.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val co = CO.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            var stitches = st
            if (stitches == 0) {            // header field missing: estimate from size (3 bytes per stitch)
                var rest = 0L
                val buf = ByteArray(8192)
                while (true) { val r = s.read(buf); if (r < 0) break; rest += r }
                stitches = (rest / 3).toInt()
            }
            DstInfo(stitches, co + 1)       // CO counts colour changes, so colours = CO + 1
        }
    } catch (e: Exception) { null }
}

/**
 * Image signature: 16x16 greyscale layout + 4x4x4 colour histogram, compared with cosine similarity.
 * This is the only place to change if you later switch to a TFLite (MobileNet) embedding.
 */
object Embedder {
    fun decode(ctx: Context, uri: Uri, target: Int = 128): Bitmap? {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun flatten(src: Bitmap, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(src, null, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun embed(src: Bitmap): FloatArray {
        val mid = flatten(src, 64)
        val small = flatten(mid, 16)
        mid.recycle()
        val px = IntArray(256)
        small.getPixels(px, 0, 16, 0, 0, 16, 16)
        small.recycle()
        val v = FloatArray(320)
        val hist = FloatArray(64)
        var mean = 0f
        for (i in 0 until 256) {
            val r = Color.red(px[i]); val g = Color.green(px[i]); val b = Color.blue(px[i])
            val lum = .3f * r + .59f * g + .11f * b
            v[i] = lum; mean += lum
            hist[(r shr 6) * 16 + (g shr 6) * 4 + (b shr 6)] += 1f
        }
        mean /= 256f
        for (i in 0 until 256) v[i] = (v[i] - mean) / 64f
        for (i in 0 until 64) v[256 + i] = hist[i] / 256f * 4f
        var n = 0f
        for (x in v) n += x * x
        n = sqrt(n); if (n == 0f) n = 1f
        for (i in v.indices) v[i] /= n
        return v
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}

/** Draws a preview picture from the stitch data of a .dst file (used when a design has no JPG/PNG). */
object DstRenderer {
    private val PALETTE = intArrayOf(
        0xFFC81E1E.toInt(), 0xFF1E5AC8.toInt(), 0xFF148C3C.toInt(),
        0xFFE69600.toInt(), 0xFF7828A0.toInt(), 0xFF000000.toInt()
    )

    fun render(ctx: Context, uri: Uri, size: Int = 256): Bitmap? {
        val data = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (e: Exception) { null }
        return if (data == null) null else draw(data, size)
    }

    fun draw(data: ByteArray, size: Int): Bitmap? {
        val n = (data.size - 512) / 3
        if (n <= 0) return null
        val px = IntArray(n); val py = IntArray(n); val kind = IntArray(n) // 0 stitch, 1 jump, 2 colour change
        var x = 0; var y = 0; var count = 0
        for (i in 0 until n) {
            val o = 512 + i * 3
            val b0 = data[o].toInt() and 0xFF
            val b1 = data[o + 1].toInt() and 0xFF
            val b2 = data[o + 2].toInt() and 0xFF
            if ((b2 and 0xF3) == 0xF3) break                       // end of design
            var dx = 0; var dy = 0
            if ((b0 and 0x01) != 0) dx += 1
            if ((b0 and 0x02) != 0) dx -= 1
            if ((b0 and 0x04) != 0) dx += 9
            if ((b0 and 0x08) != 0) dx -= 9
            if ((b1 and 0x01) != 0) dx += 3
            if ((b1 and 0x02) != 0) dx -= 3
            if ((b1 and 0x04) != 0) dx += 27
            if ((b1 and 0x08) != 0) dx -= 27
            if ((b2 and 0x04) != 0) dx += 81
            if ((b2 and 0x08) != 0) dx -= 81
            if ((b0 and 0x80) != 0) dy += 1
            if ((b0 and 0x40) != 0) dy -= 1
            if ((b0 and 0x20) != 0) dy += 9
            if ((b0 and 0x10) != 0) dy -= 9
            if ((b1 and 0x80) != 0) dy += 3
            if ((b1 and 0x40) != 0) dy -= 3
            if ((b1 and 0x20) != 0) dy += 27
            if ((b1 and 0x10) != 0) dy -= 27
            if ((b2 and 0x20) != 0) dy += 81
            if ((b2 and 0x10) != 0) dy -= 81
            x += dx; y -= dy                                        // DST y points up, screen y points down
            px[count] = x; py[count] = y
            kind[count] = when {
                (b2 and 0xC3) == 0xC3 -> 2
                (b2 and 0x83) == 0x83 -> 1
                else -> 0
            }
            count++
        }
        var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var minY = Int.MAX_VALUE; var maxY = Int.MIN_VALUE
        for (i in 0 until count) if (kind[i] != 2) {
            minX = minOf(minX, px[i]); maxX = maxOf(maxX, px[i])
            minY = minOf(minY, py[i]); maxY = maxOf(maxY, py[i])
        }
        if (minX > maxX) return null
        val w = maxOf(maxX - minX, 1); val h = maxOf(maxY - minY, 1)
        val pad = size * 0.04f
        val s = (size - 2 * pad) / maxOf(w, h)
        val ox = (size - w * s) / 2f; val oy = (size - h * s) / 2f
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = maxOf(1f, size / 220f); strokeCap = Paint.Cap.ROUND }
        var col = 0; var hasPrev = false; var prevX = 0f; var prevY = 0f
        for (i in 0 until count) {
            if (kind[i] == 2) { col++; hasPrev = false; continue }
            val fx = ox + (px[i] - minX) * s
            val fy = oy + (py[i] - minY) * s
            if (kind[i] == 0 && hasPrev) {
                paint.color = PALETTE[col % PALETTE.size]
                c.drawLine(prevX, prevY, fx, fy, paint)
            }
            prevX = fx; prevY = fy; hasPrev = true                   // jumps only move the needle
        }
        return bmp
    }
}