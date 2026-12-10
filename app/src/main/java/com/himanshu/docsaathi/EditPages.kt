package com.himanshu.docsaathi

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.viewinterop.AndroidView
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

// =====================================================
// DOCX edit mode: WebView (JS on) + contenteditable
// =====================================================

@Composable
fun HtmlEditPage(doc: HtmlDoc, handle: HtmlEditorHandle) {
    // edit mode me page ke apne scripts band rakhte hain (sirf hamara EDITOR_JS chalta hai)
    val html = remember(doc) {
        doc.html.replaceFirst("<head>", "<head><meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\">")
    }
    DisposableEffect(handle) {
        onDispose { handle.web = null }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.textZoom = 100
                addJavascriptInterface(JsBridge(handle), "DocBridge")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(EDITOR_JS, null)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        !request.url.toString().startsWith(DOC_BASE_URL)
                }
                handle.web = this
                loadDataWithBaseURL(DOC_BASE_URL, html, "text/html", "UTF-8", null)
            }
        }
    )
}

// =====================================================
// XLSX save: original file ko copy karte hue sirf edited cells badalte hain
// (styles, formulas, formatting baaki cells ki jaisi rehti hain)
// =====================================================

fun exportXlsx(ctx: Context, doc: SheetDoc): ByteArray {
    val src = doc.src ?: error("Original file nahi mili")
    val byFile = HashMap<String, MutableList<Triple<Int, Int, String>>>()
    for ((k, v) in doc.edits.toMap()) {
        val p = k.split(":")
        if (p.size != 3) continue
        val s = p[0].toIntOrNull() ?: continue
        val r = p[1].toIntOrNull() ?: continue
        val c = p[2].toIntOrNull() ?: continue
        val file = doc.files.getOrNull(s) ?: continue
        byFile.getOrPut(file) { ArrayList() }.add(Triple(r, c, v))
    }
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { zo ->
        ZipInputStream(ctx.contentResolver.openInputStream(src)!!).use { zi ->
            var e = zi.nextEntry
            while (e != null) {
                val name = e.name
                if (name == "xl/calcChain.xml") {
                    // formulas badal gaye ho sakte hain, Excel isse khud bana leta hai
                    e = zi.nextEntry
                    continue
                }
                var data = zi.readBytes()
                val edits = byFile[name]
                when {
                    edits != null -> data = patchSheet(data, edits)
                    name == "[Content_Types].xml" ->
                        data = String(data, Charsets.UTF_8).replace(Regex("<Override[^>]*calcChain[^>]*/>"), "").toByteArray(Charsets.UTF_8)
                    name == "xl/_rels/workbook.xml.rels" ->
                        data = String(data, Charsets.UTF_8).replace(Regex("<Relationship [^>]*calcChain[^>]*/>"), "").toByteArray(Charsets.UTF_8)
                }
                zo.putNextEntry(ZipEntry(name))
                zo.write(data)
                zo.closeEntry()
                e = zi.nextEntry
            }
        }
    }
    return bos.toByteArray()
}

private val NUM_RE = Regex("^-?(0|[1-9][0-9]*)(\\.[0-9]+)?$")

private fun kids(e: Element, name: String): List<Element> {
    val out = ArrayList<Element>()
    val n = e.childNodes
    for (i in 0 until n.length) {
        val c = n.item(i)
        if (c is Element && c.localName == name) out.add(c)
    }
    return out
}

private fun patchSheet(bytes: ByteArray, edits: List<Triple<Int, Int, String>>): ByteArray {
    val f = DocumentBuilderFactory.newInstance()
    f.isNamespaceAware = true
    val dom = f.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    val root = dom.documentElement
    val ns = root.namespaceURI
    val sd = root.getElementsByTagNameNS("*", "sheetData").item(0) as? Element ?: return bytes

    for ((r, c, v) in edits.sortedWith(compareBy({ it.first }, { it.second }))) {
        val rowNum = r + 1
        var rowEl = kids(sd, "row").firstOrNull { it.getAttribute("r").toIntOrNull() == rowNum }
        if (rowEl == null) {
            rowEl = dom.createElementNS(ns, "row")
            rowEl.setAttribute("r", rowNum.toString())
            val after = kids(sd, "row").firstOrNull { (it.getAttribute("r").toIntOrNull() ?: 0) > rowNum }
            if (after != null) sd.insertBefore(rowEl, after) else sd.appendChild(rowEl)
        }
        rowEl.removeAttribute("spans")

        val ref = colName(c) + rowNum
        var cell = kids(rowEl, "c").firstOrNull { it.getAttribute("r") == ref }
        if (cell == null) {
            cell = dom.createElementNS(ns, "c")
            cell.setAttribute("r", ref)
            val after = kids(rowEl, "c").firstOrNull { colIndex(it.getAttribute("r")) > c }
            if (after != null) rowEl.insertBefore(cell, after) else rowEl.appendChild(cell)
        }
        while (cell.firstChild != null) cell.removeChild(cell.firstChild)
        cell.removeAttribute("t")

        val t = v.trim()
        if (v.isEmpty()) {
            // khaali cell (style same rehti hai)
        } else if (NUM_RE.matches(t)) {
            val ve = dom.createElementNS(ns, "v")
            ve.appendChild(dom.createTextNode(t))
            cell.appendChild(ve)
        } else {
            cell.setAttribute("t", "inlineStr")
            val isEl = dom.createElementNS(ns, "is")
            val te = dom.createElementNS(ns, "t")
            te.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve")
            te.appendChild(dom.createTextNode(v))
            isEl.appendChild(te)
            cell.appendChild(isEl)
        }
    }

    val bos = ByteArrayOutputStream()
    TransformerFactory.newInstance().newTransformer().transform(DOMSource(dom), StreamResult(bos))
    return bos.toByteArray()
}
