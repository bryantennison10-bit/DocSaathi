package com.himanshu.docsaathi

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

// =====================================================
// Editor ka JSON (EDITOR_JS ka convertDoc) -> .docx file
// =====================================================

private const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"

fun buildDocx(json: String): ByteArray = DocxW(JSONObject(json)).build()

private fun xe(s: String): String {
    val sb = StringBuilder(s.length + 8)
    for (ch in s) {
        when {
            ch == '&' -> sb.append("&amp;")
            ch == '<' -> sb.append("&lt;")
            ch == '>' -> sb.append("&gt;")
            ch == '"' -> sb.append("&quot;")
            ch == '\t' -> sb.append(' ')
            ch.code < 32 -> {}
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

private fun fontOf(k: String?): String = when (k) {
    "serif" -> "Times New Roman"
    "mono" -> "Courier New"
    else -> "Arial"
}

private fun hex6(s: String?): String? =
    s?.takeIf { it.length == 6 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }

private class DocxW(root: JSONObject) {
    private val bpt = root.optDouble("bpt", 11.0)
    private val kind = root.optString("bk", "sans")
    private val items = root.getJSONArray("items")
    private val media = ArrayList<Pair<String, ByteArray>>()
    private val rels = StringBuilder()
    private var relN = 2 // rId1 = styles, rId2 = numbering
    private var picN = 0
    private var numRuns = 0

    private val pageW = 11906
    private val pageH = 16838
    private val margin = 850
    private val textW = pageW - 2 * margin

    private fun border(side: String, b: JSONObject): String {
        val sz = b.optInt("w", 4).coerceIn(2, 96)
        val c = hex6(b.optString("c", "")) ?: "000000"
        return "<w:$side w:val=\"single\" w:sz=\"$sz\" w:space=\"1\" w:color=\"$c\"/>"
    }

    private fun runPr(r: JSONObject, link: Boolean): String {
        val sb = StringBuilder()
        val f = r.optString("f", "")
        if (f.isNotEmpty() && f != kind) {
            val n = fontOf(f)
            sb.append("<w:rFonts w:ascii=\"$n\" w:hAnsi=\"$n\" w:cs=\"$n\"/>")
        }
        if (r.has("b")) sb.append("<w:b/>")
        if (r.has("i")) sb.append("<w:i/>")
        if (r.has("up")) sb.append("<w:caps/>")
        if (r.has("s")) sb.append("<w:strike/>")
        val col = hex6(r.optString("c", "")) ?: if (link) "0563C1" else null
        if (col != null) sb.append("<w:color w:val=\"$col\"/>")
        if (r.has("sz")) sb.append("<w:sz w:val=\"${r.optInt("sz").coerceIn(2, 400)}\"/>")
        if (r.has("u") || link) sb.append("<w:u w:val=\"single\"/>")
        hex6(r.optString("hl", ""))?.let { sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$it\"/>") }
        if (r.has("sup")) sb.append("<w:vertAlign w:val=\"superscript\"/>")
        if (r.has("sub")) sb.append("<w:vertAlign w:val=\"subscript\"/>")
        return if (sb.isEmpty()) "" else "<w:rPr>$sb</w:rPr>"
    }

    private fun image(img: JSONObject, sb: StringBuilder) {
        val src = img.optString("src")
        if (!src.startsWith("data:image/")) return
        val semi = src.indexOf(";base64,")
        if (semi < 0) return
        val ext = when (src.substring(11, semi).lowercase()) {
            "png" -> "png"
            "jpeg", "jpg" -> "jpeg"
            "gif" -> "gif"
            "bmp" -> "bmp"
            else -> return
        }
        val data = try {
            Base64.decode(src.substring(semi + 8), Base64.DEFAULT)
        } catch (e: Exception) {
            return
        }
        var cx = img.optDouble("w", 100.0).coerceAtLeast(1.0) * 9525.0
        var cy = img.optDouble("h", 100.0).coerceAtLeast(1.0) * 9525.0
        val maxCx = textW * 635.0
        if (cx > maxCx) {
            cy = cy * maxCx / cx
            cx = maxCx
        }
        val n = ++picN
        val name = "image$n.$ext"
        media.add("word/media/$name" to data)
        val id = "rId${++relN}"
        rels.append("<Relationship Id=\"$id\" Type=\"$NS_R/image\" Target=\"media/$name\"/>")
        val w = cx.roundToInt()
        val h = cy.roundToInt()
        sb.append("<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
            .append("<wp:extent cx=\"$w\" cy=\"$h\"/><wp:docPr id=\"$n\" name=\"Picture $n\"/><wp:cNvGraphicFramePr/>")
            .append("<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">")
            .append("<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
            .append("<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
            .append("<pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"$name\"/><pic:cNvPicPr/></pic:nvPicPr>")
            .append("<pic:blipFill><a:blip r:embed=\"$id\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
            .append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm>")
            .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>")
            .append("</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>")
    }

    private fun runs(arr: JSONArray, sb: StringBuilder) {
        var open: String? = null
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val href = r.optString("href", "").takeIf {
                it.startsWith("http", true) || it.startsWith("mailto:", true) || it.startsWith("tel:", true)
            }
            if (href != open) {
                if (open != null) sb.append("</w:hyperlink>")
                open = null
                if (href != null) {
                    val id = "rId${++relN}"
                    rels.append("<Relationship Id=\"$id\" Type=\"$NS_R/hyperlink\" Target=\"${xe(href)}\" TargetMode=\"External\"/>")
                    sb.append("<w:hyperlink r:id=\"$id\">")
                    open = href
                }
            }
            when {
                r.has("br") -> sb.append("<w:r><w:br/></w:r>")
                r.has("tab") -> sb.append("<w:r><w:tab/></w:r>")
                r.has("pb") -> sb.append("<w:r><w:br w:type=\"page\"/></w:r>")
                r.has("img") -> image(r.getJSONObject("img"), sb)
                r.has("x") -> {
                    val t = r.optString("x")
                    if (t.isNotEmpty()) {
                        sb.append("<w:r>").append(runPr(r, href != null))
                            .append("<w:t xml:space=\"preserve\">").append(xe(t)).append("</w:t></w:r>")
                    }
                }
            }
        }
        if (open != null) sb.append("</w:hyperlink>")
    }

    private fun para(o: JSONObject, width: Int, numId: Int, sb: StringBuilder) {
        val list = o.optJSONObject("list")
        sb.append("<w:p><w:pPr>")
        if (list != null && numId > 0) {
            sb.append("<w:numPr><w:ilvl w:val=\"${list.optInt("lvl").coerceIn(0, 8)}\"/><w:numId w:val=\"$numId\"/></w:numPr>")
        }
        val bt = o.optJSONObject("bt")
        val bb = o.optJSONObject("bb")
        if (bt != null || bb != null) {
            sb.append("<w:pBdr>")
            if (bt != null) sb.append(border("top", bt))
            if (bb != null) sb.append(border("bottom", bb))
            sb.append("</w:pBdr>")
        }
        hex6(o.optString("bg", ""))?.let { sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$it\"/>") }
        if (o.optBoolean("rtab")) sb.append("<w:tabs><w:tab w:val=\"right\" w:pos=\"$width\"/></w:tabs>")
        val mt = o.optInt("mt", 0).coerceIn(0, 1200)
        val mb = o.optInt("mb", 0).coerceIn(0, 1200)
        sb.append("<w:spacing w:before=\"$mt\" w:after=\"$mb\"/>")
        val ml = o.optInt("ml", 0)
        if (list == null && ml > 0) sb.append("<w:ind w:left=\"${ml.coerceAtMost(6000)}\"/>")
        when (o.optString("al")) {
            "center" -> sb.append("<w:jc w:val=\"center\"/>")
            "right" -> sb.append("<w:jc w:val=\"right\"/>")
            "justify" -> sb.append("<w:jc w:val=\"both\"/>")
        }
        sb.append("</w:pPr>")
        o.optJSONArray("runs")?.let { runs(it, sb) }
        sb.append("</w:p>")
    }

    private fun table(t: JSONObject, width: Int, sb: StringBuilder) {
        val rows = t.getJSONArray("rows")
        if (rows.length() == 0) return
        var grid = 1
        var ref: JSONArray? = null
        for (i in 0 until rows.length()) {
            val r = rows.getJSONArray(i)
            var s = 0
            var all1 = true
            for (j in 0 until r.length()) {
                val sp = r.getJSONObject(j).optInt("span", 1).coerceAtLeast(1)
                s += sp
                if (sp != 1) all1 = false
            }
            if (s > grid) {
                grid = s
                ref = if (all1) r else null
            } else if (s == grid && all1 && ref == null) {
                ref = r
            }
        }
        val widths = IntArray(grid) { width / grid }
        val rf = ref
        if (rf != null && rf.length() == grid) {
            var tot = 0.0
            for (j in 0 until grid) tot += rf.getJSONObject(j).optDouble("wp", 0.0)
            if (tot > 0) {
                for (j in 0 until grid) {
                    widths[j] = (rf.getJSONObject(j).optDouble("wp", 0.0) / tot * width).toInt().coerceAtLeast(200)
                }
            }
        }
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"$width\" w:type=\"dxa\"/>")
        if (t.optBoolean("border")) {
            sb.append("<w:tblBorders>")
            for (s in listOf("top", "left", "bottom", "right", "insideH", "insideV")) {
                sb.append("<w:$s w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"999999\"/>")
            }
            sb.append("</w:tblBorders>")
        }
        sb.append("<w:tblLayout w:type=\"fixed\"/></w:tblPr><w:tblGrid>")
        for (w in widths) sb.append("<w:gridCol w:w=\"$w\"/>")
        sb.append("</w:tblGrid>")
        for (i in 0 until rows.length()) {
            val r = rows.getJSONArray(i)
            if (r.length() == 0) continue
            sb.append("<w:tr>")
            var col = 0
            for (j in 0 until r.length()) {
                val c = r.getJSONObject(j)
                val span = c.optInt("span", 1).coerceAtLeast(1)
                val end = minOf(grid, col + span)
                var cw = 0
                for (k in col until end) cw += widths[k]
                if (cw <= 0) cw = 200
                val realSpan = (end - col).coerceAtLeast(1)
                col = end
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"$cw\" w:type=\"dxa\"/>")
                if (realSpan > 1) sb.append("<w:gridSpan w:val=\"$realSpan\"/>")
                hex6(c.optString("bg", ""))?.let { sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$it\"/>") }
                sb.append("</w:tcPr>")
                val inner = StringBuilder()
                c.optJSONArray("paras")?.let { blocks(it, (cw - 220).coerceAtLeast(200), inner) }
                if (inner.isEmpty() || inner.endsWith("</w:tbl>")) inner.append("<w:p/>")
                sb.append(inner).append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
    }

    private fun blocks(arr: JSONArray, width: Int, sb: StringBuilder) {
        var cur = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("t") == "tbl") {
                cur = 0
                table(o, width, sb)
                continue
            }
            val list = o.optJSONObject("list")
            val numId = when {
                list == null -> {
                    cur = 0
                    0
                }
                !list.optBoolean("num") -> 1
                else -> {
                    if (cur == 0) {
                        numRuns++
                        cur = 1 + numRuns
                    }
                    cur
                }
            }
            para(o, width, numId, sb)
        }
    }

    private fun numberingXml(): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:numbering xmlns:w=\"$NS_W\">")
        for (abs in 0..1) {
            sb.append("<w:abstractNum w:abstractNumId=\"$abs\"><w:multiLevelType w:val=\"hybridMultilevel\"/>")
            for (l in 0..8) {
                val left = 720 + 360 * l
                val fmt = if (abs == 0) "bullet" else "decimal"
                val txt = if (abs == 0) "\u2022" else "%${l + 1}."
                sb.append("<w:lvl w:ilvl=\"$l\"><w:start w:val=\"1\"/><w:numFmt w:val=\"$fmt\"/><w:lvlText w:val=\"$txt\"/>")
                    .append("<w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"$left\" w:hanging=\"360\"/></w:pPr></w:lvl>")
            }
            sb.append("</w:abstractNum>")
        }
        sb.append("<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>")
        for (k in 1..numRuns) {
            sb.append("<w:num w:numId=\"${k + 1}\"><w:abstractNumId w:val=\"1\"/>")
                .append("<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>")
        }
        sb.append("</w:numbering>")
        return sb.toString()
    }

    private fun put(z: ZipOutputStream, name: String, data: ByteArray) {
        z.putNextEntry(ZipEntry(name))
        z.write(data)
        z.closeEntry()
    }

    fun build(): ByteArray {
        val body = StringBuilder()
        blocks(items, textW, body)
        if (body.isEmpty() || body.endsWith("</w:tbl>")) body.append("<w:p/>")

        val docXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"$NS_W\" xmlns:r=\"$NS_R\" xmlns:wp=\"$NS_WP\"><w:body>" + body +
            "<w:sectPr><w:pgSz w:w=\"$pageW\" w:h=\"$pageH\"/>" +
            "<w:pgMar w:top=\"$margin\" w:right=\"$margin\" w:bottom=\"$margin\" w:left=\"$margin\" w:header=\"450\" w:footer=\"450\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"

        val font = fontOf(kind)
        val sz = (bpt * 2).roundToInt().coerceIn(8, 72)
        val stylesXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:styles xmlns:w=\"$NS_W\"><w:docDefaults><w:rPrDefault><w:rPr>" +
            "<w:rFonts w:ascii=\"$font\" w:hAnsi=\"$font\" w:cs=\"$font\"/><w:sz w:val=\"$sz\"/><w:szCs w:val=\"$sz\"/>" +
            "</w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
            "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style></w:styles>"

        val ct = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>" +
            "<Default Extension=\"gif\" ContentType=\"image/gif\"/><Default Extension=\"bmp\" ContentType=\"image/bmp\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
            "<Override PartName=\"/word/numbering.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>" +
            "</Types>"

        val rootRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"$NS_R/officeDocument\" Target=\"word/document.xml\"/></Relationships>"

        val docRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"$NS_R/styles\" Target=\"styles.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"$NS_R/numbering\" Target=\"numbering.xml\"/>" + rels + "</Relationships>"

        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            put(z, "[Content_Types].xml", ct.toByteArray(Charsets.UTF_8))
            put(z, "_rels/.rels", rootRels.toByteArray(Charsets.UTF_8))
            put(z, "word/document.xml", docXml.toByteArray(Charsets.UTF_8))
            put(z, "word/_rels/document.xml.rels", docRels.toByteArray(Charsets.UTF_8))
            put(z, "word/styles.xml", stylesXml.toByteArray(Charsets.UTF_8))
            put(z, "word/numbering.xml", numberingXml().toByteArray(Charsets.UTF_8))
            for ((n, d) in media) put(z, n, d)
        }
        return bos.toByteArray()
    }
}
