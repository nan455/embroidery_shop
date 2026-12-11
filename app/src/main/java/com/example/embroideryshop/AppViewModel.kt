package com.example.embroideryshop

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val IMG = Regex(""".*\.(jpe?g|png)$""", RegexOption.IGNORE_CASE)

class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app)

    var settings by mutableStateOf(storage.loadSettings())
        private set
    var orders by mutableStateOf(storage.loadOrders())
        private set
    var designs by mutableStateOf<List<Design>>(emptyList())
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var message by mutableStateOf("Plug in the pendrive, then choose its design folder.")
        private set
    var queryBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var matches by mutableStateOf<List<Pair<Design, Float>>>(emptyList())
        private set
    var matchMsg by mutableStateOf("")
        private set
    var selected by mutableStateOf<Design?>(null)
        private set
    var dst by mutableStateOf<DstInfo?>(null)
        private set

    init { settings.folderUri?.let { scan(Uri.parse(it)) } }

    // ---------- design library ----------
    fun chooseFolder(uri: Uri) {
        try { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        updateSettings(settings.copy(folderUri = uri.toString()))
        scan(uri)
    }

    fun rescan() { settings.folderUri?.let { scan(Uri.parse(it)) } }

    private fun scan(tree: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                progress = 0f; message = "Reading folder…"
                val all = FolderScanner.scan(app, tree)
                val entries = all.filter { !it.name.startsWith(".") } // skips macOS ._ files
                val imgs = entries.filter { it.name.matches(IMG) }
                val dsts = entries.filter { it.name.endsWith(".dst", ignoreCase = true) }
                val dstByPath = dsts.associateBy { it.relPath.substringBeforeLast('.').lowercase() }
                val dstByName = dsts.associateBy { it.name.substringBeforeLast('.').lowercase() }
                val cache = storage.loadIndex()
                val out = ArrayList<Design>(imgs.size + dsts.size)
                val used = HashSet<String>()
                var fresh = 0
                var failed = 0
                var firstError: String? = null
                var done = 0
                val total = maxOf(imgs.size + dsts.size, 1)
                fun tick() { done++; if (done % 5 == 0) { progress = done.toFloat() / total; message = "Indexing $done of $total…" } }
                fun fail(name: String, why: String) { failed++; if (firstError == null) firstError = "$name: $why" }

                // 1) designs that have a JPG/PNG picture
                imgs.forEach { e ->
                    try {
                        var emb = cache[e.relPath]
                        if (emb == null) {
                            emb = Embedder.decode(app, e.uri)?.let { b -> Embedder.embed(b).also { b.recycle() } }
                            fresh++
                        }
                        val match = dstByPath[e.relPath.substringBeforeLast('.').lowercase()]
                            ?: dstByName[e.name.substringBeforeLast('.').lowercase()]
                        if (match != null) used += match.uri.toString()
                        out += Design(e.name, e.relPath, e.uri.toString(), match?.uri?.toString(), emb)
                    } catch (x: Throwable) { fail(e.name, "${x.javaClass.simpleName} ${x.message}") }
                    tick()
                }

                // 2) designs that only have a .dst file: draw a preview picture from the stitches
                dsts.forEach { e ->
                    if (e.uri.toString() !in used) {
                        try {
                            val file = storage.previewFile(e.relPath)
                            var emb = cache[e.relPath]
                            if (emb == null || !file.exists()) {
                                val bmp = DstRenderer.render(app, e.uri)
                                if (bmp == null) {
                                    fail(e.name, "could not read stitches")
                                } else {
                                    storage.savePreview(file, bmp)
                                    emb = Embedder.embed(bmp)
                                    bmp.recycle()
                                    fresh++
                                }
                            }
                            if (file.exists()) out += Design(e.name, e.relPath, Uri.fromFile(file).toString(), e.uri.toString(), emb)
                        } catch (x: Throwable) { fail(e.name, "${x.javaClass.simpleName} ${x.message}") }
                    }
                    tick()
                }

                designs = out
                if (fresh > 0 || cache.size != out.size) storage.saveIndex(out)
                message = when {
                    all.isEmpty() -> "No files found in this folder. Choose the folder that directly contains your design files."
                    imgs.isEmpty() && dsts.isEmpty() -> "Saw ${all.size} files but none are .dst or JPG/PNG. Choose the folder that contains them."
                    else -> "Indexed ${out.size} designs (${dsts.size} .dst, ${imgs.size} images found, $failed failed)." +
                            (firstError?.let { " First error: $it" } ?: "")
                }
            } catch (e: Throwable) {
                message = "Could not read the folder: ${e.javaClass.simpleName} ${e.message}. Is the pendrive plugged in? Choose the folder again."
            } finally { progress = null }
        }
    }

    // ---------- search ----------
    fun search(bmp: Bitmap) {
        queryBitmap = bmp
        if (designs.isEmpty()) { matches = emptyList(); matchMsg = "Load the design folder first (Designs tab)."; return }
        viewModelScope.launch(Dispatchers.Default) {
            val q = Embedder.embed(bmp)
            val top = designs.mapNotNull { d -> d.emb?.let { d to Embedder.cosine(q, it) } }
                .sortedByDescending { it.second }.take(5)
            matches = top
            matchMsg = if (top.isEmpty()) "No signatures available." else "Top 5 designs. Tap one to quote it."
        }
    }

    fun searchUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) { Embedder.decode(app, uri, 512)?.let { search(it) } }
    }

    // ---------- quote + order ----------
    fun select(d: Design) {
        selected = d; dst = null
        d.dstUri?.let { u ->
            viewModelScope.launch(Dispatchers.IO) {
                val info = DstParser.parse(app, Uri.parse(u))
                if (selected == d) dst = info
            }
        }
    }

    fun price(): Double? = dst?.let { it.stitches / 1000.0 * settings.rate + it.colors * settings.color + settings.setup }

    fun saveOrder(customer: String, received: String, delivery: String) {
        val d = selected ?: return
        val info = dst
        val id = System.currentTimeMillis()
        val order = Order(id, customer, received, delivery, d.name, d.path, info?.stitches ?: 0, info?.colors ?: 0, price())
        selected = null; dst = null
        viewModelScope.launch(Dispatchers.IO) {
            Embedder.decode(app, Uri.parse(d.uri), 96)?.let { storage.saveThumb(id, it) }
            orders = orders + order
            storage.saveOrders(orders)
        }
    }

    fun markDone(o: Order) {
        orders = orders.filter { it.id != o.id }
        viewModelScope.launch(Dispatchers.IO) { storage.saveOrders(orders); storage.deleteThumb(o.id) }
    }

    fun clearOrders() {
        val old = orders
        orders = emptyList()
        viewModelScope.launch(Dispatchers.IO) { storage.saveOrders(orders); old.forEach { storage.deleteThumb(it.id) } }
    }

    fun thumbFile(id: Long) = storage.thumbFile(id)

    // ---------- settings + backup ----------
    fun updateSettings(s: Settings) { settings = s; storage.saveSettings(s) }

    fun exportOrders(uri: Uri) = write(uri, storage.ordersJson(orders))
    fun exportIndex(uri: Uri) = write(uri, storage.indexJson(designs))

    private fun write(uri: Uri, text: String) {
        viewModelScope.launch(Dispatchers.IO) {
            message = try {
                app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                "Saved."
            } catch (e: Exception) { "Could not save the file." }
        }
    }

    fun importIndex(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = try { app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } } catch (e: Exception) { null }
            if (text == null || storage.parseIndex(text).isEmpty()) { message = "That file is not a valid index.json."; return@launch }
            storage.writeIndexText(text)
            message = "Index loaded."
            rescan()
        }
    }
}