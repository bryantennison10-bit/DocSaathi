package com.himanshu.docsaathi

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

// =====================================================
// DOCX -> formatted HTML (WebView me dikhane ke liye)
// Support: bold/italic/colors/sizes, alignment, borders, tabs (right-aligned dates),
// bullets + numbering (style se bhi), tables, images, text boxes, header/footer,
// footnotes/endnotes, hyperlinks.
// =====================================================

const val DOC_BASE_URL = "https://docsaathi.invalid/"

fun loadDocx(ctx: Context, uri: Uri): Doc =
    try {
        HtmlDoc(parseDocxHtml(ctx, uri), FileKind.WORD)
    } catch (e: Exception) {
        // kuch gadbad ho to purana plain-text mode
        TextDoc(parseDocx(ctx, uri), FileKind.WORD)
    }

fun parseDocxHtml(ctx: Context, uri: Uri): String {
    val parts = HashMap<String, ByteArray>()
    val media = HashMap<String, ByteArray>()
    var mediaTotal = 0L
    var docName: String? = null
    val docRegex = Regex("word/document\\d*\\.xml")
    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
        ZipInputStream(ins).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                val l = e.name.trimStart('/').lowercase()
                when {
                    l.startsWith("word/media/") -> {
                        if (mediaTotal < 30_000_000L) {
                            val b = zip.readBytes()
                            if (b.size <= 8_000_000) {
                                media[l] = b
                                mediaTotal += b.size
                            }
                        }
                    }
                    docRegex.matches(l) -> {
                        if (docName == null) {
                            docName = l
                            parts[l] = zip.readBytes()
                        }
                    }
                    l == "word/styles.xml" || l == "word/numbering.xml" ||
                        l == "word/footnotes.xml" || l == "word/endnotes.xml" ||
                        (l.startsWith("word/_rels/") && l.endsWith(".rels")) ||
                        (l.startsWith("word/header") && l.endsWith(".xml")) ||
                        (l.startsWith("word/footer") && l.endsWith(".xml")) -> parts[l] = zip.readBytes()
                }
                e = zip.nextEntry
            }
        }
    }
    val dn = docName ?: error("Ye valid .docx file nahi lag rahi")
    val env = Env(parseStyles(parts["word/styles.xml"]), parseNumbering(parts["word/numbering.xml"]), media)

    fun relsFor(partName: String): Map<String, Rel> =
        parseRels(parts["word/_rels/" + partName.substringAfterLast('/') + ".rels"])

    fun render(partName: String, mode: Int, col: Collector): String? {
        val b = parts[partName] ?: return null
        return renderPart(b, env, relsFor(partName), mode, col)
    }

    val col = Collector()
    val bodyHtml = render(dn, 0, col) ?: ""
    val docRels = relsFor(dn)

    fun hf(rid: String?): String? {
        if (rid == null) return null
        val rel = docRels[rid] ?: return null
        val h = render(partKey(rel.target), 0, Collector()) ?: return null
        val blank = h.replace(TAG_REGEX, "").replace("&nbsp;", "").isBlank() && !h.contains("<img")
        return if (blank) null else h
    }

    val header = hf(col.hdrRid)
    val footer = hf(col.ftrRid)

    // footnotes / endnotes
    val notes = StringBuilder()
    if (col.footOrder.isNotEmpty() && parts.containsKey("word/footnotes.xml")) render("word/footnotes.xml", 1, col)
    if (col.endOrder.isNotEmpty() && parts.containsKey("word/endnotes.xml")) render("word/endnotes.xml", 2, col)
    if (col.footOrder.isNotEmpty() || col.endOrder.isNotEmpty()) {
        notes.append("<div class=\"fnl\">")
        col.footOrder.forEachIndexed { i, id ->
            val h = col.footHtml[id]
            if (h != null) {
                notes.append("<div class=\"fn\" id=\"fn_").append(id).append("\"><span class=\"fnm\"><a href=\"#fr_")
                    .append(id).append("\">").append(i + 1).append("</a></span><div class=\"lc\">").append(h).append("</div></div>")
            }
        }
        col.endOrder.forEachIndexed { i, id ->
            val h = col.endHtml[id]
            if (h != null) {
                notes.append("<div class=\"fn\" id=\"en_").append(id).append("\"><span class=\"fnm\"><a href=\"#er_")
                    .append(id).append("\">").append(roman(i + 1).lowercase()).append("</a></span><div class=\"lc\">").append(h).append("</div></div>")
            }
        }
        notes.append("</div>")
    }

    val baseRp = env.st.paraRp(null)
    val bodyFam = fontCss(baseRp.font) ?: "sans-serif"
    val bodyColor = baseRp.color?.let { "#$it" } ?: "#111"

    val css = """
        html,body{margin:0;padding:0;background:#fff;}
        body{font-family:$bodyFam;font-size:12px;line-height:1.3;color:$bodyColor;padding:14px 12px 24px;overflow-wrap:anywhere;}
        .p{white-space:pre-wrap;}
        .row{display:flex;justify-content:space-between;gap:.7em;}
        .row .l{flex:1;min-width:0;}
        .row .r{white-space:nowrap;text-align:right;}
        .tab{display:inline-block;width:2em;}
        .li{display:flex;align-items:flex-start;}
        .mk{flex:none;min-width:1.3em;}
        .lc{flex:1;min-width:0;}
        .pgb{display:block;border-top:1px dashed #bbb;margin:1em 0;}
        .tb{white-space:normal;margin:.2em 0;}
        img{vertical-align:middle;}
        a.lk{color:#0563c1;text-decoration:underline;}
        sup a,.fnm a{color:#0563c1;text-decoration:none;}
        .hdr{border-bottom:1px solid #ddd;margin-bottom:.9em;padding-bottom:.4em;font-size:.85em;color:#555;}
        .ftr{border-top:1px solid #ddd;margin-top:1.2em;padding-top:.4em;font-size:.85em;color:#555;}
        .fnl{border-top:1px solid #ccc;margin-top:1.5em;padding-top:.5em;font-size:.85em;}
        .fn{display:flex;gap:.5em;margin:.2em 0;}
        .fnm{flex:none;min-width:1.3em;}
        table.t{border-collapse:collapse;table-layout:fixed;width:100%;margin:.4em 0;}
        table.t td{vertical-align:top;padding:.15em .35em;overflow-wrap:anywhere;}
        table.b td{border:1px solid #999;}
        sup,sub{line-height:0;}
    """.trimIndent()

    val sb = StringBuilder()
    sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
    sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
    sb.append("<style>").append(css).append("</style></head><body data-bpt=\"")
        .append(String.format(Locale.US, "%.1f", (baseRp.sz ?: 22).coerceAtLeast(8) / 2.0)).append("\">")
    if (header != null) sb.append("<div class=\"hdr\">").append(header).append("</div>")
    sb.append(bodyHtml)
    sb.append(notes)
    if (footer != null) sb.append("<div class=\"ftr\">").append(footer).append("</div>")
    sb.append("</body></html>")
    return sb.toString()
}

// ---------- helpers ----------

private val TAG_REGEX = Regex("<[^>]*>")

private val XmlPullParser.local: String get() = name.substringAfter(':')

private fun XmlPullParser.attr(key: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeName(i).substringAfter(':') == key) return getAttributeValue(i)
    }
    return null
}

private fun XmlPullParser.on(): Boolean {
    val v = attr("val")
    return v == null || (v != "0" && v != "false" && v != "off")
}

private fun esc(s: String): String {
    val sb = StringBuilder(s.length + 8)
    for (ch in s) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

private fun em(v: Double): String = String.format(Locale.US, "%.2fem", v)

private fun partKey(t: String): String {
    var s = t.trimStart('/')
    while (s.startsWith("../")) s = s.substring(3)
    if (!s.startsWith("word/")) s = "word/$s"
    return s.lowercase()
}

private fun borderCss(v: String?, sz: Int?, color: String?): String? {
    if (v == null || v == "nil" || v == "none") return null
    val px = ((sz ?: 4) / 8.0 * 1.33).coerceAtLeast(1.0)
    val c = if (color == null || color == "auto") "#000" else "#$color"
    return String.format(Locale.US, "%.1fpx solid %s", px, c)
}

private fun fontCss(f: String?): String? {
    val n = f?.lowercase() ?: return null
    val serif = listOf("times", "georgia", "cambria", "garamond", "palatino", "book antiqua")
    val mono = listOf("courier", "consolas", "mono", "lucida console")
    return when {
        serif.any { n.contains(it) } -> "serif"
        mono.any { n.contains(it) } -> "monospace"
        else -> null
    }
}

private fun hlColor(n: String): String? = when (n) {
    "yellow" -> "#ffff00"
    "green" -> "#00ff00"
    "cyan" -> "#00ffff"
    "magenta" -> "#ff00ff"
    "lightGray" -> "#d3d3d3"
    else -> null
}

private fun roman(n: Int): String {
    val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
    val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
    var x = n
    val sb = StringBuilder()
    for (k in v.indices) {
        while (x >= v[k]) {
            sb.append(s[k])
            x -= v[k]
        }
    }
    return sb.toString()
}

private fun marker(fmt: String, n: Int, lvl: Int): String = when (fmt) {
    "bullet" -> if (lvl == 0) "\u2022" else if (lvl == 1) "\u25E6" else "\u25AA"
    "decimal" -> "$n."
    "lowerLetter" -> "${'a' + (n - 1) % 26}."
    "upperLetter" -> "${'A' + (n - 1) % 26}."
    "lowerRoman" -> roman(n).lowercase() + "."
    "upperRoman" -> roman(n) + "."
    "none" -> ""
    else -> "$n."
}

// ---------- property models ----------

private class RP {
    var b: Boolean? = null
    var i: Boolean? = null
    var u: Boolean? = null
    var strike: Boolean? = null
    var caps: Boolean? = null
    var color: String? = null
    var sz: Int? = null
    var font: String? = null
    var hl: String? = null
    var vert: String? = null

    fun overlay(o: RP) {
        o.b?.let { b = it }
        o.i?.let { i = it }
        o.u?.let { u = it }
        o.strike?.let { strike = it }
        o.caps?.let { caps = it }
        o.color?.let { color = it }
        o.sz?.let { sz = it }
        o.font?.let { font = it }
        o.hl?.let { hl = it }
        o.vert?.let { vert = it }
    }
}

private class PP {
    var jc: String? = null
    var before: Int? = null
    var after: Int? = null
    var line: Int? = null
    var lineAuto: Boolean = true
    var indLeft: Int? = null
    var shd: String? = null
    var bBottom: String? = null
    var bTop: String? = null
    var rightTab: Boolean? = null
    var numId: String? = null
    var ilvl: Int? = null

    fun overlay(o: PP) {
        o.jc?.let { jc = it }
        o.before?.let { before = it }
        o.after?.let { after = it }
        val ol = o.line
        if (ol != null) {
            line = ol
            lineAuto = o.lineAuto
        }
        o.indLeft?.let { indLeft = it }
        o.shd?.let { shd = it }
        o.bBottom?.let { bBottom = it }
        o.bTop?.let { bTop = it }
        o.rightTab?.let { rightTab = it }
        o.numId?.let { numId = it }
        o.ilvl?.let { ilvl = it }
    }
}

private class PCtx {
    var bdr = false
    var tabs = false
}

private fun readRunProp(p: XmlPullParser, r: RP) {
    when (p.local) {
        "b" -> r.b = p.on()
        "i" -> r.i = p.on()
        "u" -> r.u = (p.attr("val") ?: "single") != "none"
        "strike", "dstrike" -> r.strike = p.on()
        "caps", "smallCaps" -> r.caps = p.on()
        "color" -> r.color = p.attr("val")?.takeIf { it.length == 6 }
        "sz" -> p.attr("val")?.toIntOrNull()?.let { r.sz = it }
        "rFonts" -> (p.attr("ascii") ?: p.attr("hAnsi"))?.let { r.font = it }
        "highlight" -> r.hl = p.attr("val")
        "vertAlign" -> r.vert = p.attr("val")
    }
}

private fun readPPrChild(p: XmlPullParser, n: String, pp: PP, c: PCtx) {
    when (n) {
        "jc" -> pp.jc = p.attr("val")
        "spacing" -> {
            p.attr("before")?.toIntOrNull()?.let { pp.before = it }
            p.attr("after")?.toIntOrNull()?.let { pp.after = it }
            p.attr("line")?.toIntOrNull()?.let {
                pp.line = it
                pp.lineAuto = (p.attr("lineRule") ?: "auto") == "auto"
            }
        }
        "ind" -> (p.attr("left") ?: p.attr("start"))?.toIntOrNull()?.let { pp.indLeft = it }
        "shd" -> p.attr("fill")?.takeIf { it.length == 6 }?.let { pp.shd = it }
        "numId" -> pp.numId = p.attr("val")
        "ilvl" -> pp.ilvl = p.attr("val")?.toIntOrNull()
        "pBdr" -> c.bdr = true
        "bottom" -> if (c.bdr) pp.bBottom = borderCss(p.attr("val"), p.attr("sz")?.toIntOrNull(), p.attr("color"))
        "top" -> if (c.bdr) pp.bTop = borderCss(p.attr("val"), p.attr("sz")?.toIntOrNull(), p.attr("color"))
        "tabs" -> c.tabs = true
        "tab" -> if (c.tabs) {
            val v = p.attr("val")
            if (v == "right" || v == "end") pp.rightTab = true
        }
    }
}

private fun readPPrEnd(n: String, c: PCtx) {
    if (n == "pBdr") c.bdr = false
    if (n == "tabs") c.tabs = false
}

// ---------- styles.xml ----------

private class Sty(val basedOn: String?, val rp: RP, val pp: PP)

private class Styles {
    val map = HashMap<String, Sty>()
    val defRp = RP()
    val defPp = PP()
    var defaultPara: String? = null

    private fun chain(id: String?): List<Sty> {
        val out = ArrayList<Sty>()
        var cur = id
        var guard = 0
        while (cur != null && guard++ < 12) {
            val s = map[cur] ?: break
            out.add(0, s)
            cur = s.basedOn
        }
        return out
    }

    fun paraRp(id: String?): RP {
        val r = RP()
        r.overlay(defRp)
        chain(id ?: defaultPara).forEach { r.overlay(it.rp) }
        return r
    }

    fun paraPp(id: String?): PP {
        val r = PP()
        r.overlay(defPp)
        chain(id ?: defaultPara).forEach { r.overlay(it.pp) }
        return r
    }

    fun charRp(id: String?): RP {
        val r = RP()
        chain(id).forEach { r.overlay(it.rp) }
        return r
    }
}

private fun parseStyles(bytes: ByteArray?): Styles {
    val st = Styles()
    if (bytes == null) return st
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    var tRp: RP? = null
    var tPp: PP? = null
    var inStyle = false
    var id: String? = null
    var basedOn: String? = null
    var inPPr = false
    var inRPr = false
    var inMark = false
    val c = PCtx()
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            val n = p.local
            when (n) {
                "rPrDefault" -> tRp = st.defRp
                "pPrDefault" -> tPp = st.defPp
                "style" -> {
                    val type = p.attr("type")
                    if (type == "paragraph" || type == "character") {
                        id = p.attr("styleId")
                        basedOn = null
                        tRp = RP()
                        tPp = PP()
                        inStyle = true
                        if (type == "paragraph" && p.attr("default") == "1") st.defaultPara = id
                    } else {
                        inStyle = false
                        tRp = null
                        tPp = null
                    }
                }
                "basedOn" -> if (inStyle) basedOn = p.attr("val")
                "pPr" -> inPPr = true
                "rPr" -> if (inPPr) inMark = true else inRPr = true
                else -> {
                    val r = tRp
                    val pp = tPp
                    if (inMark) {
                        // paragraph-mark run props: ignore
                    } else if (inRPr && r != null) {
                        readRunProp(p, r)
                    } else if (inPPr && pp != null) {
                        readPPrChild(p, n, pp, c)
                    }
                }
            }
        } else if (ev == XmlPullParser.END_TAG) {
            val n = p.local
            when (n) {
                "rPrDefault", "pPrDefault" -> {
                    if (!inStyle) {
                        tRp = null
                        tPp = null
                    }
                }
                "style" -> {
                    val sid = id
                    val r = tRp
                    val pp = tPp
                    if (inStyle && sid != null && r != null && pp != null) {
                        st.map[sid] = Sty(basedOn, r, pp)
                    }
                    inStyle = false
                    tRp = null
                    tPp = null
                }
                "pPr" -> inPPr = false
                "rPr" -> {
                    inRPr = false
                    inMark = false
                }
                else -> readPPrEnd(n, c)
            }
        }
        ev = p.next()
    }
    return st
}

// ---------- numbering.xml ----------

private class Numbering {
    val numToAbs = HashMap<String, String>()
    val fmt = HashMap<String, String>()
}

private fun parseNumbering(bytes: ByteArray?): Numbering {
    val nm = Numbering()
    if (bytes == null) return nm
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    var abs: String? = null
    var lvl: String? = null
    var num: String? = null
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            when (p.local) {
                "abstractNum" -> abs = p.attr("abstractNumId")
                "lvl" -> lvl = p.attr("ilvl")
                "numFmt" -> {
                    val a = abs
                    val l = lvl
                    if (a != null && l != null && !nm.fmt.containsKey("$a:$l")) {
                        nm.fmt["$a:$l"] = p.attr("val") ?: "bullet"
                    }
                }
                "num" -> num = p.attr("numId")
                "abstractNumId" -> {
                    val nn = num
                    val v = p.attr("val")
                    if (nn != null && v != null) nm.numToAbs[nn] = v
                }
            }
        } else if (ev == XmlPullParser.END_TAG) {
            when (p.local) {
                "abstractNum" -> {
                    abs = null
                    lvl = null
                }
                "num" -> num = null
            }
        }
        ev = p.next()
    }
    return nm
}

// ---------- relationships (images, links, header/footer) ----------

private class Rel(val target: String, val ext: Boolean)

private fun parseRels(bytes: ByteArray?): Map<String, Rel> {
    val m = HashMap<String, Rel>()
    if (bytes == null) return m
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG && p.local == "Relationship") {
            val id = p.attr("Id")
            val t = p.attr("Target")
            if (id != null && t != null) m[id] = Rel(t, p.attr("TargetMode") == "External")
        }
        ev = p.next()
    }
    return m
}

// ---------- document.xml (and header/footer/notes) -> HTML ----------

private class Env(val st: Styles, val nm: Numbering, val media: Map<String, ByteArray>)

private class Collector {
    var hdrRid: String? = null
    var ftrRid: String? = null
    val footOrder = ArrayList<String>()
    val endOrder = ArrayList<String>()
    val footHtml = HashMap<String, String>()
    val endHtml = HashMap<String, String>()
}

private class Saved(
    val out: StringBuilder,
    val pieces: ArrayList<Any>,
    val pStyle: String?,
    val pp: PP,
    val paraRp: RP?,
    val inPPr: Boolean,
    val inR: Boolean,
    val inT: Boolean,
    val rp: RP,
    val rStyle: String?,
    val link: String?
)

// mode: 0 = body/header/footer, 1 = footnotes.xml, 2 = endnotes.xml
private fun renderPart(bytes: ByteArray, env: Env, rels: Map<String, Rel>, mode: Int, col: Collector): String {
    val st = env.st
    val nm = env.nm
    val baseRp = st.paraRp(null)
    val baseSz = (baseRp.sz ?: 22).coerceAtLeast(8)
    val basePt = baseSz / 2.0
    val bodyFam = fontCss(baseRp.font) ?: "sans-serif"

    var out = StringBuilder()
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)

    val tabMark = Any()
    var pieces = ArrayList<Any>()
    val textBuf = StringBuilder()
    val counters = HashMap<String, Int>()
    val gridStack = ArrayList<Int>()
    val frames = ArrayList<Saved>()
    val pctx = PCtx()

    var skipDepth = -1
    var inPPr = false
    var inMarkRPr = false
    var inR = false
    var inRPr = false
    var inT = false
    var inTcPr = false
    var inTblBorders = false
    var inDrawing = false
    var extentW = 0
    var linkHref: String? = null
    var curNote: String? = null
    var pStyle: String? = null
    var pp = PP()
    var paraRp: RP? = null
    var rp = RP()
    var rStyle: String? = null
    var tblPending = false
    var tblBorder = false
    var tcPending = false
    var tcSpan = 1
    var tcFill: String? = null
    var tcW = 0

    fun pRp(): RP {
        var r = paraRp
        if (r == null) {
            r = st.paraRp(pStyle)
            paraRp = r
        }
        return r
    }

    // text box / footnote jaise nested content ke liye alag buffer
    fun pushFrame() {
        frames.add(Saved(out, pieces, pStyle, pp, paraRp, inPPr, inR, inT, rp, rStyle, linkHref))
        out = StringBuilder()
        pieces = ArrayList()
        pStyle = null
        pp = PP()
        paraRp = null
        inPPr = false
        inR = false
        inT = false
        rp = RP()
        rStyle = null
        linkHref = null
    }

    fun popFrame(): String {
        val html = out.toString()
        if (frames.isEmpty()) return html
        val f = frames.removeAt(frames.lastIndex)
        out = f.out
        pieces = f.pieces
        pStyle = f.pStyle
        pp = f.pp
        paraRp = f.paraRp
        inPPr = f.inPPr
        inR = f.inR
        inT = f.inT
        rp = f.rp
        rStyle = f.rStyle
        linkHref = f.link
        return html
    }

    fun imgHtml(rid: String, w: Int): String {
        val rel = rels[rid] ?: return ""
        if (rel.ext) return ""
        val key = partKey(rel.target)
        val data = env.media[key] ?: return ""
        val mime = when (key.substringAfterLast('.', "")) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> return ""
        }
        val b64 = Base64.encodeToString(data, Base64.NO_WRAP)
        val size = if (w > 0) "width:${w}px;max-width:100%;height:auto;" else "max-width:100%;height:auto;"
        return "<img src=\"data:$mime;base64,$b64\" style=\"$size\">"
    }

    fun runHtml(text: String): String {
        val e = RP()
        e.overlay(pRp())
        val rs = rStyle
        if (rs != null) e.overlay(st.charRp(rs))
        e.overlay(rp)
        val css = StringBuilder()
        if (e.b == true) css.append("font-weight:700;")
        if (e.i == true) css.append("font-style:italic;")
        val deco = ArrayList<String>()
        if (e.u == true) deco.add("underline")
        if (e.strike == true) deco.add("line-through")
        if (deco.isNotEmpty()) css.append("text-decoration:").append(deco.joinToString(" ")).append(';')
        e.color?.let { css.append("color:#").append(it).append(';') }
        e.sz?.let { if (it != baseSz) css.append("font-size:").append(em(it.toDouble() / baseSz)).append(';') }
        if (e.caps == true) css.append("text-transform:uppercase;")
        e.font?.let {
            val fam = fontCss(it) ?: "sans-serif"
            if (fam != bodyFam) css.append("font-family:").append(fam).append(';')
        }
        e.hl?.let { h -> hlColor(h)?.let { c -> css.append("background:").append(c).append(';') } }
        var h = esc(text)
        if (css.isNotEmpty()) h = "<span style=\"$css\">$h</span>"
        if (e.vert == "superscript") h = "<sup>$h</sup>"
        if (e.vert == "subscript") h = "<sub>$h</sub>"
        val link = linkHref
        if (link != null) h = "<a class=\"lk\" href=\"${esc(link)}\">$h</a>"
        return h
    }

    fun flushTc() {
        if (!tcPending) return
        tcPending = false
        val css = StringBuilder()
        tcFill?.let { css.append("background:#").append(it).append(';') }
        val total = if (gridStack.isEmpty()) 0 else gridStack[gridStack.lastIndex]
        if (total > 0 && tcW > 0) {
            css.append("width:").append(String.format(Locale.US, "%.1f", tcW * 100.0 / total)).append("%;")
        }
        out.append("<td")
        if (tcSpan > 1) out.append(" colspan=\"").append(tcSpan).append('"')
        if (css.isNotEmpty()) out.append(" style=\"").append(css).append('"')
        out.append('>')
    }

    fun endParagraph() {
        val e = PP()
        e.overlay(st.paraPp(pStyle))
        e.overlay(pp)
        val nid = e.numId
        val lvl = e.ilvl ?: 0
        val isList = nid != null && nid != "0"
        val css = StringBuilder()
        e.before?.let { css.append("margin-top:").append(em(minOf(it / 20.0 / basePt, 2.0))).append(';') }
        e.after?.let { css.append("margin-bottom:").append(em(minOf(it / 20.0 / basePt, 2.0))).append(';') }
        val ln = e.line
        if (ln != null && e.lineAuto) {
            css.append("line-height:").append(String.format(Locale.US, "%.2f", (ln / 240.0).coerceIn(1.0, 2.5))).append(';')
        }
        when (e.jc) {
            "center" -> css.append("text-align:center;")
            "right", "end" -> css.append("text-align:right;")
            "both", "distribute" -> css.append("text-align:justify;")
        }
        e.bBottom?.let { css.append("border-bottom:").append(it).append(";padding-bottom:1px;") }
        e.bTop?.let { css.append("border-top:").append(it).append(";padding-top:1px;") }
        e.shd?.let { css.append("background:#").append(it).append(";padding:0 .3em;") }
        if (!isList) {
            val il = e.indLeft
            if (il != null && il > 0) css.append("margin-left:").append(em(minOf(il / 20.0 / basePt, 6.0))).append(';')
        }

        // tab ke hisaab se segments (left text ... right-aligned date)
        val segs = ArrayList<StringBuilder>()
        segs.add(StringBuilder())
        for (pc in pieces) {
            if (pc === tabMark) segs.add(StringBuilder()) else segs[segs.lastIndex].append(pc as String)
        }
        val body: String = when {
            segs.size == 1 -> if (segs[0].isEmpty()) "&nbsp;" else segs[0].toString()
            segs.size == 2 && segs[0].isNotEmpty() && segs[1].isNotEmpty() &&
                (e.rightTab == true || segs[1].toString().replace(TAG_REGEX, "").length <= 30) ->
                "<div class=\"row\"><span class=\"l\">${segs[0]}</span><span class=\"r\">${segs[1]}</span></div>"
            else -> segs.joinToString("<span class=\"tab\"></span>")
        }

        if (isList && nid != null) {
            val abs = nm.numToAbs[nid]
            val fmt = (if (abs != null) nm.fmt["$abs:$lvl"] else null) ?: "bullet"
            val key = "$nid:$lvl"
            val n = (counters[key] ?: 0) + 1
            counters[key] = n
            for (l in (lvl + 1)..8) counters.remove("$nid:$l")
            val mk = marker(fmt, n, lvl)
            css.append("padding-left:").append(em(0.2 + lvl * 1.4)).append(';')
            out.append("<div class=\"p\" style=\"").append(css).append("\"><div class=\"li\"><span class=\"mk\">")
                .append(esc(mk)).append("</span><div class=\"lc\">").append(body).append("</div></div></div>\n")
        } else {
            out.append("<div class=\"p\" style=\"").append(css).append("\">").append(body).append("</div>\n")
        }
    }

    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (skipDepth >= 0) {
            if (ev == XmlPullParser.END_TAG && p.depth == skipDepth) skipDepth = -1
            ev = p.next()
            continue
        }
        when (ev) {
            XmlPullParser.START_TAG -> {
                val n = p.local
                if (n == "object" || n == "Fallback" || (n == "anchor" && p.attr("behindDoc") == "1")) {
                    skipDepth = p.depth
                } else if (inMarkRPr) {
                    // paragraph mark formatting: ignore
                } else if (inRPr) {
                    if (n == "rStyle") rStyle = p.attr("val") else readRunProp(p, rp)
                } else if (inTblBorders) {
                    if (n == "top" || n == "left" || n == "bottom" || n == "right" || n == "insideH" || n == "insideV") {
                        val v = p.attr("val")
                        if (v != null && v != "nil" && v != "none") tblBorder = true
                    }
                } else if (inTcPr) {
                    when (n) {
                        "gridSpan" -> tcSpan = p.attr("val")?.toIntOrNull() ?: 1
                        "shd" -> tcFill = p.attr("fill")?.takeIf { it.length == 6 }
                        "tcW" -> {
                            val t = p.attr("type")
                            if (t == null || t == "dxa") tcW = p.attr("w")?.toIntOrNull() ?: 0
                        }
                    }
                } else {
                    when (n) {
                        "p" -> {
                            flushTc()
                            pieces.clear()
                            pStyle = null
                            pp = PP()
                            paraRp = null
                            pctx.bdr = false
                            pctx.tabs = false
                        }
                        "pPr" -> inPPr = true
                        "rPr" -> if (inPPr) inMarkRPr = true else if (inR) inRPr = true
                        "pStyle" -> if (inPPr) pStyle = p.attr("val")
                        "r" -> {
                            inR = true
                            rp = RP()
                            rStyle = null
                        }
                        "t" -> if (inR) {
                            inT = true
                            textBuf.setLength(0)
                        }
                        "tab" -> if (inPPr) readPPrChild(p, n, pp, pctx) else if (inR) pieces.add(tabMark)
                        "br", "cr" -> if (inR) {
                            if (n == "br" && p.attr("type") == "page") pieces.add("<span class=\"pgb\"></span>")
                            else pieces.add("<br>")
                        }
                        "noBreakHyphen" -> if (inR) pieces.add("\u2011")
                        // ----- images -----
                        "drawing" -> {
                            inDrawing = true
                            extentW = 0
                        }
                        "extent" -> if (inDrawing) p.attr("cx")?.toLongOrNull()?.let { extentW = (it / 9525L).toInt() }
                        "blip" -> p.attr("embed")?.let { rid -> pieces.add(imgHtml(rid, extentW)) }
                        "imagedata" -> p.attr("id")?.let { rid -> pieces.add(imgHtml(rid, 0)) }
                        // ----- text boxes -----
                        "txbxContent" -> pushFrame()
                        // ----- hyperlinks / bookmarks -----
                        "hyperlink" -> {
                            val rid = p.attr("id")
                            val anchor = p.attr("anchor")
                            linkHref = when {
                                rid != null -> rels[rid]?.target?.takeIf {
                                    it.startsWith("http", true) || it.startsWith("mailto:", true) || it.startsWith("tel:", true)
                                }
                                anchor != null -> "#$anchor"
                                else -> null
                            }
                        }
                        "bookmarkStart" -> p.attr("name")?.let { nmv -> pieces.add("<a id=\"${esc(nmv)}\"></a>") }
                        // ----- header / footer references -----
                        "headerReference" -> if (mode == 0 && (p.attr("type") ?: "default") == "default" && col.hdrRid == null) col.hdrRid = p.attr("id")
                        "footerReference" -> if (mode == 0 && (p.attr("type") ?: "default") == "default" && col.ftrRid == null) col.ftrRid = p.attr("id")
                        // ----- footnotes / endnotes -----
                        "footnoteReference" -> if (inR && mode == 0) {
                            val id = p.attr("id")
                            if (id != null) {
                                if (!col.footOrder.contains(id)) col.footOrder.add(id)
                                val k = col.footOrder.indexOf(id) + 1
                                pieces.add("<sup><a id=\"fr_$id\" href=\"#fn_$id\">$k</a></sup>")
                            }
                        }
                        "endnoteReference" -> if (inR && mode == 0) {
                            val id = p.attr("id")
                            if (id != null) {
                                if (!col.endOrder.contains(id)) col.endOrder.add(id)
                                val k = roman(col.endOrder.indexOf(id) + 1).lowercase()
                                pieces.add("<sup><a id=\"er_$id\" href=\"#en_$id\">$k</a></sup>")
                            }
                        }
                        "footnote" -> if (mode == 1) {
                            curNote = p.attr("id")
                            pushFrame()
                        }
                        "endnote" -> if (mode == 2) {
                            curNote = p.attr("id")
                            pushFrame()
                        }
                        // ----- tables -----
                        "tbl" -> {
                            flushTc()
                            tblPending = true
                            tblBorder = false
                            gridStack.add(0)
                        }
                        "tblStyle" -> if (tblPending && (p.attr("val") ?: "").contains("Grid")) tblBorder = true
                        "tblBorders" -> inTblBorders = true
                        "gridCol" -> if (gridStack.isNotEmpty()) {
                            val w = p.attr("w")?.toIntOrNull() ?: 0
                            gridStack[gridStack.lastIndex] = gridStack[gridStack.lastIndex] + w
                        }
                        "tr" -> {
                            if (tblPending) {
                                out.append("<table class=\"t").append(if (tblBorder) " b" else "").append("\">")
                                tblPending = false
                            }
                            out.append("<tr>")
                        }
                        "tc" -> {
                            tcPending = true
                            tcSpan = 1
                            tcFill = null
                            tcW = 0
                        }
                        "tcPr" -> inTcPr = true
                        else -> if (inPPr) readPPrChild(p, n, pp, pctx)
                    }
                }
            }
            XmlPullParser.TEXT -> if (inT) textBuf.append(p.text)
            XmlPullParser.END_TAG -> {
                val n = p.local
                when (n) {
                    "t" -> {
                        if (inT && textBuf.isNotEmpty()) pieces.add(runHtml(textBuf.toString()))
                        textBuf.setLength(0)
                        inT = false
                    }
                    "r" -> inR = false
                    "rPr" -> {
                        inRPr = false
                        inMarkRPr = false
                    }
                    "pPr" -> inPPr = false
                    "pBdr", "tabs" -> readPPrEnd(n, pctx)
                    "tblBorders" -> inTblBorders = false
                    "tcPr" -> inTcPr = false
                    "drawing" -> inDrawing = false
                    "hyperlink" -> linkHref = null
                    "txbxContent" -> {
                        val inner = popFrame()
                        pieces.add("<div class=\"tb\">$inner</div>")
                    }
                    "footnote" -> if (mode == 1) {
                        val inner = popFrame()
                        curNote?.let { col.footHtml[it] = inner }
                    }
                    "endnote" -> if (mode == 2) {
                        val inner = popFrame()
                        curNote?.let { col.endHtml[it] = inner }
                    }
                    "p" -> endParagraph()
                    "tc" -> {
                        flushTc()
                        out.append("</td>")
                    }
                    "tr" -> out.append("</tr>")
                    "tbl" -> {
                        if (tblPending) tblPending = false else out.append("</table>\n")
                        if (gridStack.isNotEmpty()) gridStack.removeAt(gridStack.lastIndex)
                    }
                }
            }
        }
        ev = p.next()
    }
    return out.toString()
}
