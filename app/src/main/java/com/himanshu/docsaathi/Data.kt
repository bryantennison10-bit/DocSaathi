package com.himanshu.docsaathi

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Xml
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

// ---------- File types ----------

enum class FileKind(
    val label: String,
    val tag: String,
    val title: String,
    val sub: String,
    val color: Color,
    val mimes: Array<String>
) {
    PDF("PDF", "PDF", "PDF files", "Read & zoom", Color(0xFFD94E55), arrayOf("application/pdf")),
    WORD("Word", "DOC", "Word files", "DOCX documents", Color(0xFF3975D6), arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
    EXCEL("Excel", "XLS", "Excel files", "Spreadsheets", Color(0xFF23885A), arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")),
    TEXT("Text", "TXT", "Text files", "Plain text", Color(0xFF727B8D), arrayOf("text/plain"))
}

fun kindOf(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> FileKind.PDF
    "docx", "doc" -> FileKind.WORD
    "xlsx", "xls" -> FileKind.EXCEL
    else -> FileKind.TEXT
}

// ---------- Models ----------

sealed interface Doc {
    val kind: FileKind
}

class TextDoc(text: String, override val kind: FileKind) : Doc {
    var text by mutableStateOf(text)
}

// Formatted Word document (HTML) - WebView me dikhta hai
class HtmlDoc(val html: String, override val kind: FileKind) : Doc

class SheetDoc(
    val sheets: List<Pair<String, List<List<String>>>>,
    val src: Uri? = null,
    val files: List<String> = emptyList()
) : Doc {
    override val kind: FileKind get() = FileKind.EXCEL

    // edited cells: key = "sheetIndex:row:col" (0-based)
    val edits = mutableStateMapOf<String, String>()
}

// PDF annotations (normalized 0..1 coordinates, page ke hisaab se)
sealed class Ann(val page: Int)

class StrokeAnn(page: Int, val color: Color, val width: Float, val alpha: Float) : Ann(page) {
    val pts = mutableStateListOf<Offset>()
}

class NoteAnn(page: Int, val x: Float, val y: Float, text: String) : Ann(page) {
    var text by mutableStateOf(text)
}

class PdfDoc(file: File) : Doc {
    override val kind: FileKind get() = FileKind.PDF
    val anns = mutableStateListOf<Ann>()
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val cache = LruCache<Int, Bitmap>(5)
    val pageCount: Int get() = renderer.pageCount

    @Synchronized
    fun pageSize(index: Int): Pair<Int, Int> {
        val p = renderer.openPage(index)
        try {
            return p.width to p.height
        } finally {
            p.close()
        }
    }

    // PdfRenderer me ek time pe sirf ek page open ho sakta hai
    @Synchronized
    fun render(index: Int, width: Int): Bitmap {
        cache.get(index)?.let { return it }
        val page = renderer.openPage(index)
        try {
            val h = (width.toFloat() / page.width * page.height).toInt()
            val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(AndroidColor.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            cache.put(index, bmp)
            return bmp
        } finally {
            page.close()
        }
    }

    @Synchronized
    fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

// ---------- Recent files ----------

data class Recent(val uri: String, val name: String, val time: Long, val size: Long = -1L)

object RecentStore {
    private const val KEY = "recents"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("docsaathi", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<Recent> = runCatching {
        val arr = JSONArray(prefs(ctx).getString(KEY, "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Recent(o.getString("uri"), o.getString("name"), o.getLong("time"), o.optLong("size", -1L))
        }
    }.getOrDefault(emptyList())

    private fun save(ctx: Context, list: List<Recent>): List<Recent> {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("uri", it.uri).put("name", it.name).put("time", it.time).put("size", it.size)) }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
        return list
    }

    fun add(ctx: Context, r: Recent) = save(ctx, (listOf(r) + load(ctx).filter { it.uri != r.uri }).take(15))
    fun remove(ctx: Context, uri: String) = save(ctx, load(ctx).filter { it.uri != uri })
    fun clear(ctx: Context) = save(ctx, emptyList())
}

// ---------- App state ----------

class AppState(private val ctx: Context, private val scope: CoroutineScope) {
    var doc by mutableStateOf<Doc?>(null)
    var title by mutableStateOf("")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var recents by mutableStateOf(RecentStore.load(ctx))

    fun open(uri: Uri) {
        if (loading) return
        scope.launch {
            loading = true
            error = null
            close()
            try {
                val name = displayName(ctx, uri)
                val loaded = withContext(Dispatchers.IO) { loadDoc(ctx, uri, name) }
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                title = name
                doc = loaded
                recents = RecentStore.add(ctx, Recent(uri.toString(), name, System.currentTimeMillis(), fileSize(ctx, uri)))
            } catch (e: Exception) {
                error = e.message ?: "File open nahi ho payi"
                recents = RecentStore.remove(ctx, uri.toString())
            }
            loading = false
        }
    }

    fun close() {
        (doc as? PdfDoc)?.close()
        doc = null
    }

    fun clearRecents() {
        recents = RecentStore.clear(ctx)
    }

    // Save As: user ke chune hue location par bytes likhta hai
    fun writeBytes(uri: Uri, bytes: ByteArray) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess
            }
            Toast.makeText(ctx, if (ok) "File save ho gayi" else "Save nahi ho paya", Toast.LENGTH_LONG).show()
        }
    }
}

// ---------- Loading ----------

fun displayName(ctx: Context, uri: Uri): String {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (i >= 0 && c.moveToFirst()) return c.getString(i)
    }
    return uri.lastPathSegment ?: "file"
}

fun fileSize(ctx: Context, uri: Uri): Long {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.SIZE)
        if (i >= 0 && c.moveToFirst() && !c.isNull(i)) return c.getLong(i)
    }
    return -1L
}

fun formatSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / 1048576.0)
}

fun docSubtitle(doc: Doc): String = when (doc) {
    is PdfDoc -> "PDF document · ${doc.pageCount} pages"
    is SheetDoc -> "Spreadsheet · ${doc.sheets.size} sheet${if (doc.sheets.size > 1) "s" else ""}"
    is HtmlDoc -> "Word document"
    is TextDoc -> if (doc.kind == FileKind.WORD) "Word document" else "Plain text file"
}

fun loadDoc(ctx: Context, uri: Uri, name: String): Doc {
    var ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isEmpty()) {
        val mime = ctx.contentResolver.getType(uri) ?: ""
        ext = when {
            "pdf" in mime -> "pdf"
            "wordprocessingml" in mime -> "docx"
            "spreadsheetml" in mime -> "xlsx"
            else -> "txt"
        }
    }
    return when (ext) {
        "pdf" -> {
            val f = File(ctx.cacheDir, "current.pdf")
            ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            PdfDoc(f)
        }
        "docx" -> loadDocx(ctx, uri)
        "xlsx" -> {
            val files = ArrayList<String>()
            SheetDoc(parseXlsx(ctx, uri, files), uri, files)
        }
        "doc", "xls" -> error("Purana .doc/.xls format supported nahi hai. Usse .docx/.xlsx me save karke try karo.")
        else -> TextDoc(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }, FileKind.TEXT)
    }
}

// ---------- DOCX ----------

fun parseDocx(ctx: Context, uri: Uri): String {
    val names = ArrayList<String>()
    var docSize = -1
    var head = ""
    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
        ZipInputStream(ins).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                names.add(e.name)
                if (Regex("word/document\\d*\\.xml").matches(e.name.trimStart('/').lowercase())) {
                    val bytes = zip.readBytes()
                    var text = docxText(bytes)
                    if (text.isBlank()) text = docxTextRaw(String(bytes, Charsets.UTF_8))
                    if (text.isNotBlank()) return text
                    docSize = bytes.size
                    head = String(bytes, Charsets.UTF_8).take(300)
                }
                e = zip.nextEntry
            }
        }
    }
    if (names.isEmpty()) error("Ye valid .docx file nahi lag rahi")
    error("DEBUG: text nahi mila. entries=${names.take(15)} | document.xml size=$docSize | start=$head")
}

// Fallback: raw XML se <...:t>text</...:t> nikalo
fun docxTextRaw(xml: String): String {
    val sb = StringBuilder()
    Regex("<(?:\\w+:)?(t|p|tab|br)(?:\\s[^>]*)?(/?)>([^<]*)").findAll(xml).forEach { m ->
        when (m.groupValues[1]) {
            "t" -> sb.append(m.groupValues[3].replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">"))
            "p" -> sb.append('\n')
            "tab" -> sb.append('\t')
            "br" -> sb.append('\n')
        }
    }
    return sb.toString().trim()
}

fun docxText(bytes: ByteArray): String {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    val sb = StringBuilder()
    var inT = false
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        when (ev) {
            XmlPullParser.START_TAG -> when (p.name.substringAfter(':')) {
                "t" -> inT = true
                "tab" -> sb.append('\t')
                "br", "cr" -> sb.append('\n')
            }
            XmlPullParser.TEXT -> if (inT) sb.append(p.text)
            XmlPullParser.END_TAG -> when (p.name.substringAfter(':')) {
                "t" -> inT = false
                "tc" -> sb.append('\t')
                "p" -> sb.append('\n')
            }
        }
        ev = p.next()
    }
    return sb.toString().trim()
}

// ---------- XLSX ----------

fun parseXlsx(ctx: Context, uri: Uri, outFiles: MutableList<String>? = null): List<Pair<String, List<List<String>>>> {
    val files = HashMap<String, ByteArray>()
    val sheetRegex = Regex("xl/worksheets/sheet(\\d+)\\.xml")
    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
        ZipInputStream(ins).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (e.name == "xl/sharedStrings.xml" || e.name == "xl/workbook.xml" || sheetRegex.matches(e.name)) {
                    files[e.name] = zip.readBytes()
                }
                e = zip.nextEntry
            }
        }
    }
    val shared = files["xl/sharedStrings.xml"]?.let { sharedStrings(it) } ?: emptyList()
    val names = files["xl/workbook.xml"]?.let { sheetNames(it) } ?: emptyList()
    val sheetFiles = files.keys
        .mapNotNull { k -> sheetRegex.matchEntire(k)?.let { k to it.groupValues[1].toInt() } }
        .sortedBy { it.second }
    if (sheetFiles.isEmpty()) error("Is file me koi sheet nahi mili")
    outFiles?.addAll(sheetFiles.map { it.first })
    return sheetFiles.mapIndexed { i, (k, _) ->
        (names.getOrNull(i) ?: "Sheet${i + 1}") to parseSheet(files[k]!!, shared)
    }
}

fun sharedStrings(bytes: ByteArray): List<String> {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    val out = ArrayList<String>()
    var sb: StringBuilder? = null
    var inT = false
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        when (ev) {
            XmlPullParser.START_TAG -> when (p.name) {
                "si" -> sb = StringBuilder()
                "t" -> inT = true
            }
            XmlPullParser.TEXT -> if (inT) sb?.append(p.text)
            XmlPullParser.END_TAG -> when (p.name) {
                "t" -> inT = false
                "si" -> { out.add(sb?.toString() ?: ""); sb = null }
            }
        }
        ev = p.next()
    }
    return out
}

fun sheetNames(bytes: ByteArray): List<String> {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    val out = ArrayList<String>()
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG && p.name == "sheet") {
            out.add(p.getAttributeValue(null, "name") ?: "Sheet")
        }
        ev = p.next()
    }
    return out
}

fun colIndex(ref: String): Int {
    var n = 0
    for (ch in ref) {
        if (ch.isLetter()) n = n * 26 + (ch.uppercaseChar() - 'A' + 1) else break
    }
    return (n - 1).coerceAtLeast(0)
}

fun parseSheet(bytes: ByteArray, shared: List<String>): List<List<String>> {
    val maxRows = 2000
    val maxCols = 100
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    val rows = ArrayList<MutableList<String>>()
    var row: MutableList<String>? = null
    var col = 0
    var type: String? = null
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            when (p.name) {
                "row" -> {
                    val r = p.getAttributeValue(null, "r")?.toIntOrNull() ?: (rows.size + 1)
                    if (r > maxRows) break
                    while (rows.size < r - 1) rows.add(ArrayList())
                    row = ArrayList()
                    rows.add(row)
                }
                "c" -> {
                    col = colIndex(p.getAttributeValue(null, "r") ?: "")
                    type = p.getAttributeValue(null, "t")
                }
                "v", "t" -> {
                    val tag = p.name
                    val raw = p.nextText()
                    val value = when {
                        tag == "v" && type == "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1) ?: ""
                        tag == "v" && type == "b" -> if (raw == "1") "TRUE" else "FALSE"
                        else -> raw
                    }
                    val r = row
                    if (r != null && col < maxCols) {
                        while (r.size <= col) r.add("")
                        r[col] = value
                    }
                }
            }
        }
        ev = p.next()
    }
    return rows
}
