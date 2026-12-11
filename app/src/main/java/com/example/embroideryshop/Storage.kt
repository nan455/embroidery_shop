package com.example.embroideryshop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Everything is a plain JSON file in the app's private folder. No database. */
class Storage(private val ctx: Context) {
    private fun f(name: String) = File(ctx.filesDir, name)
    private val thumbDir get() = File(ctx.filesDir, "thumbs").apply { mkdirs() }

    private fun writeAtomic(name: String, text: String) {
        val tmp = f("$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f(name))) { f(name).writeText(text); tmp.delete() }
    }

    // ---- settings.json ----
    fun loadSettings(): Settings = try {
        val o = JSONObject(f("settings.json").readText())
        Settings(
            o.optDouble("rate", 1.0), o.optDouble("color", 2.0), o.optDouble("setup", 50.0),
            o.optString("cur", "₹"), o.optString("folderUri").ifBlank { null }
        )
    } catch (e: Exception) { Settings() }

    fun saveSettings(s: Settings) = writeAtomic("settings.json", JSONObject().apply {
        put("rate", s.rate); put("color", s.color); put("setup", s.setup); put("cur", s.cur)
        s.folderUri?.let { put("folderUri", it) }
    }.toString())

    // ---- orders.json ----
    fun loadOrders(): List<Order> = try {
        val a = JSONArray(f("orders.json").readText())
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Order(
                o.getLong("id"), o.getString("customer"), o.optString("received"),
                o.getString("delivery"), o.getString("design"), o.optString("folder"),
                o.optInt("stitches"), o.optInt("colors"),
                if (o.has("price")) o.getDouble("price") else null
            )
        }
    } catch (e: Exception) { emptyList() }

    fun ordersJson(list: List<Order>): String = JSONArray().apply {
        list.forEach { o ->
            put(JSONObject().apply {
                put("id", o.id); put("customer", o.customer); put("received", o.received)
                put("delivery", o.delivery); put("design", o.design); put("folder", o.folder)
                put("stitches", o.stitches); put("colors", o.colors)
                o.price?.let { put("price", it) }
            })
        }
    }.toString(1)

    fun saveOrders(list: List<Order>) = writeAtomic("orders.json", ordersJson(list))

    // ---- index.json (image signatures, keyed by relative path) ----
    fun parseIndex(text: String): Map<String, FloatArray> = try {
        val a = JSONArray(text)
        buildMap {
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val e = o.optJSONArray("emb") ?: continue
                put(o.getString("path"), FloatArray(e.length()) { e.getDouble(it).toFloat() })
            }
        }
    } catch (e: Exception) { emptyMap() }

    fun loadIndex(): Map<String, FloatArray> = try { parseIndex(f("index.json").readText()) } catch (e: Exception) { emptyMap() }

    fun indexJson(designs: List<Design>): String = JSONArray().apply {
        designs.forEach { d ->
            d.emb?.let { e ->
                put(JSONObject().apply {
                    put("name", d.name); put("path", d.path)
                    put("emb", JSONArray().apply { e.forEach { put(Math.round(it * 10000) / 10000.0) } })
                })
            }
        }
    }.toString()

    fun saveIndex(designs: List<Design>) = writeAtomic("index.json", indexJson(designs))
    fun writeIndexText(text: String) = writeAtomic("index.json", text)

    // ---- small thumbnails so the order list still works with the pendrive unplugged ----
    fun thumbFile(id: Long) = File(thumbDir, "$id.jpg")

    fun saveThumb(id: Long, bmp: Bitmap) {
        val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
        thumbFile(id).outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 75, it) }
    }

    fun deleteThumb(id: Long) { thumbFile(id).delete() }

    // ---- preview pictures drawn from .dst files (cached so rescans are fast) ----
    private val previewDir get() = File(ctx.filesDir, "previews").apply { mkdirs() }

    fun previewFile(relPath: String): File {
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(relPath.toByteArray())
        return File(previewDir, md5.joinToString("") { "%02x".format(it) } + ".jpg")
    }

    fun savePreview(file: File, bmp: Bitmap) {
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }
}