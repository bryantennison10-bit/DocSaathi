package com.himanshu.docsaathi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

// =====================================================
// PDF viewer (read mode): Word jaisa WebView = native pinch zoom / pan / fling
// Har page /pdfpage/N.jpg se on-demand render hota hai (annotations ke saath)
// =====================================================

private const val PDF_PAGE_URL = "https://docsaathi.invalid/pdfpage/"

private fun pageJpeg(doc: PdfDoc, i: Int): ByteArray {
    val src = doc.render(i, 1400)
    val anns = doc.anns.filter { it.page == i }
    val bmp = if (anns.isEmpty()) {
        src
    } else {
        val b = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(b)
        val w = b.width.toFloat()
        val h = b.height.toFloat()
        for (a in anns) {
            when (a) {
                is StrokeAnn -> drawStroke(c, a, w, h)
                is NoteAnn -> drawNote(c, a, w, h)
            }
        }
        b
    }
    val bos = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 88, bos)
    if (bmp !== src) bmp.recycle()
    return bos.toByteArray()
}

@Suppress("DEPRECATION")
@Composable
fun PdfWebPage(doc: PdfDoc, zoom: MutableState<Float>) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(0xFFE9EBF0.toInt())
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true

                var base = 0f
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val u = request.url.toString()
                        if (!u.startsWith(PDF_PAGE_URL)) return null
                        val idx = u.removePrefix(PDF_PAGE_URL).substringBefore('.').toIntOrNull() ?: return null
                        val bytes = runCatching { pageJpeg(doc, idx) }.getOrDefault(ByteArray(0))
                        return WebResourceResponse("image/jpeg", null, ByteArrayInputStream(bytes))
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (base <= 0f) {
                            base = view.scale
                            view.tag = base
                        }
                    }

                    override fun onScaleChanged(view: WebView?, oldScale: Float, newScale: Float) {
                        if (base > 0f) zoom.value = newScale / base
                    }
                }

                val sb = StringBuilder()
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                sb.append("<style>html,body{margin:0;padding:0;background:#e9ebf0;}")
                sb.append("body{padding:10px 8px 20px;}")
                sb.append("img{display:block;width:100%;height:auto;background:#fff;margin:0 0 10px;box-shadow:0 1px 4px rgba(0,0,0,.25);}")
                sb.append("</style></head><body>")
                for (i in 0 until doc.pageCount) {
                    val (pw, ph) = runCatching { doc.pageSize(i) }.getOrDefault(595 to 842)
                    sb.append("<img src=\"").append(PDF_PAGE_URL).append(i).append(".jpg\" loading=\"lazy\" ")
                        .append("style=\"aspect-ratio:").append(pw).append("/").append(ph).append("\">")
                }
                sb.append("</body></html>")
                loadDataWithBaseURL(DOC_BASE_URL, sb.toString(), "text/html", "UTF-8", null)
            }
        },
        update = { wv ->
            // menu ke zoom buttons: current zoom se target tak
            val target = zoom.value
            val base = wv.scale
            if (base > 0f) {
                val cur = (wv.tag as? Float) ?: 0f
                if (cur > 0f) {
                    val curZoom = base / cur
                    if (kotlin.math.abs(target - curZoom) > 0.02f && target in 0.5f..5f) {
                        wv.zoomBy((target / curZoom).coerceIn(0.5f, 3f))
                    }
                }
            }
        }
    )
}
