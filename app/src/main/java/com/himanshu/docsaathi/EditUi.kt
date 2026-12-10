package com.himanshu.docsaathi

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.text.StaticLayout
import android.text.TextPaint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
const val MIME_PDF = "application/pdf"
const val MIME_TXT = "text/plain"

fun editedName(title: String, ext: String): String = title.substringBeforeLast('.', title) + "_edited." + ext

// =====================================================
// Small UI pieces
// =====================================================

@Composable
fun ToolBtn(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.clip(shape)
            .background(if (selected) cs.primary else cs.surface)
            .border(1.dp, cs.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (selected) cs.onPrimary else cs.onSurface)
    }
}

@Composable
fun ColorDot(color: Color, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(color)
            .border(if (selected) 3.dp else 1.dp, if (selected) cs.primary else cs.outline, CircleShape)
            .clickable(onClick = onClick)
    )
}

@Composable
fun EditBar(content: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(cs.surface).border(1.dp, cs.outline, shape)
            .horizontalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

// =====================================================
// TXT editor
// =====================================================

@Composable
fun EditableTextPage(doc: TextDoc, fontSize: Int, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(4.dp),
            colors = CardDefaults.cardColors(containerColor = cs.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
            BasicTextField(
                value = doc.text,
                onValueChange = {
                    doc.text = it
                    onEdit()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp).padding(20.dp),
                textStyle = TextStyle(color = cs.onSurface, fontSize = fontSize.sp, lineHeight = (fontSize * 1.5f).sp),
                cursorBrush = SolidColor(cs.primary)
            )
        }
    }
}

// =====================================================
// DOCX editor (WebView contenteditable)
// =====================================================

class HtmlEditorHandle {
    var web: WebView? = null
    var onJson: ((String) -> Unit)? = null
    var onDirty: (() -> Unit)? = null

    fun js(code: String) {
        web?.evaluateJavascript("$code; void 0;", null)
    }

    fun exec(cmd: String, arg: String? = null) {
        val a = if (arg == null) "null" else "'$arg'"
        js("document.execCommand('$cmd', false, $a)")
    }

    fun save() {
        js("DocBridge.save(convertDoc())")
    }
}

class JsBridge(private val h: HtmlEditorHandle) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun save(json: String) {
        main.post { h.onJson?.invoke(json) }
    }

    @JavascriptInterface
    fun dirty() {
        main.post { h.onDirty?.invoke() }
    }
}

@Composable
fun HtmlEditBar(web: HtmlEditorHandle) {
    var size by remember { mutableStateOf(0) }

    EditBar {
        ToolBtn("Undo") { web.exec("undo") }
        ToolBtn("Redo") { web.exec("redo") }
        ToolBtn("B") { web.exec("bold") }
        ToolBtn("I") { web.exec("italic") }
        ToolBtn("U") { web.exec("underline") }
        ToolBtn("S") { web.exec("strikeThrough") }
        listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 36).forEach { n ->
            ToolBtn("$n", selected = size == n) {
                size = n
                web.js("szSet($n)")
            }
        }
        ToolBtn("Left") { web.exec("justifyLeft") }
        ToolBtn("Center") { web.exec("justifyCenter") }
        ToolBtn("Right") { web.exec("justifyRight") }
        ToolBtn("\u2022 List") { web.exec("insertUnorderedList") }
        ToolBtn("1. List") { web.exec("insertOrderedList") }
        listOf(0xFF111111, 0xFFD32F2F, 0xFF1976D2, 0xFF388E3C).forEach { argb ->
            val col = Color(argb)
            ColorDot(col, false) {
                val hex = String.format("#%06X", argb and 0xFFFFFF)
                web.exec("foreColor", hex)
            }
        }
        ToolBtn("Highlight") { web.exec("hiliteColor", "#FFEB3B") }
        ToolBtn("Save .docx") { web.save() }
    }
}

// JS jo edit mode me WebView me inject hota hai: contenteditable on + HTML -> JSON converter
val EDITOR_JS = """
(function(){
var bodyPx=12,bpt=11,scale=1,imgf=1,bodyColor='111111',bodyKind='sans',items=[],out=items,stack=[],cur=null;
function hex(c){var m=/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)/.exec(c||'');if(!m)return null;if(m[4]!==undefined&&parseFloat(m[4])===0)return null;return(((1<<24)+(+m[1]<<16)+(+m[2]<<8)+(+m[3])).toString(16)).slice(1).toUpperCase();}
function famKind(f){f=(f||'').toLowerCase();if(f.indexOf('monospace')>=0)return'mono';if(f.indexOf('sans-serif')>=0)return'sans';if(f.indexOf('serif')>=0)return'serif';return'sans';}
function tw(px){var v=Math.round(px*scale);return v<0?0:(v>3000?3000:v);}
function blk(e){if(e.nodeType!==1)return false;if(e.tagName==='TABLE')return true;var c=e.classList;if(c.contains('pgb')||c.contains('tab'))return false;var d=getComputedStyle(e).display;return d==='block'||d==='flex'||d==='list-item'||d==='table'||d==='grid';}
function bw(cs,side){var w=parseFloat(cs['border'+side+'Width'])||0;var s=cs['border'+side+'Style'];if(w>0&&s!=='none'&&s!=='hidden'){return{w:Math.max(2,Math.round(w*6)),c:hex(cs['border'+side+'Color'])||'000000'};}return null;}
function props(el){var cs=getComputedStyle(el);var o={};var ta=cs.textAlign;if(ta==='center'||ta==='right'||ta==='justify'||ta==='end')o.al=(ta==='end'?'right':ta);var b=bw(cs,'Bottom');if(b)o.bb=b;var t=bw(cs,'Top');if(t)o.bt=t;var bg=hex(cs.backgroundColor);if(bg&&bg!=='FFFFFF')o.bg=bg;o.mt=tw(parseFloat(cs.marginTop)||0);o.mb=tw(parseFloat(cs.marginBottom)||0);var ml=parseFloat(cs.marginLeft)||0;if(ml>0)o.ml=tw(ml);return o;}
function ensure(){if(!cur){var top=stack.length?stack[stack.length-1]:{};cur={runs:[]};for(var k in top)cur[k]=top[k];}return cur;}
function flush(){if(cur){if(cur.runs.length){cur.t='p';out.push(cur);}cur=null;}}
function runProps(el){var cs=getComputedStyle(el);var r={};if(parseInt(cs.fontWeight,10)>=600)r.b=1;if(cs.fontStyle==='italic')r.i=1;var col=hex(cs.color);if(col&&col!==bodyColor)r.c=col;var ratio=(parseFloat(cs.fontSize)||bodyPx)/bodyPx;if(Math.abs(ratio-1)>0.03)r.sz=Math.max(2,Math.round(ratio*bpt*2));if(cs.textTransform==='uppercase')r.up=1;var k=famKind(cs.fontFamily);if(k!==bodyKind)r.f=k;var e=el,h=0;while(e&&e!==document.body&&h<12){if(blk(e))break;var c=getComputedStyle(e);var d=c.textDecorationLine||c.textDecoration||'';if(d.indexOf('underline')>=0)r.u=1;if(d.indexOf('line-through')>=0)r.s=1;var bg=hex(c.backgroundColor);if(bg&&!r.hl)r.hl=bg;var va=c.verticalAlign;if(va==='super')r.sup=1;if(va==='sub')r.sub=1;if(e.tagName==='A'){var hr=e.getAttribute('href');if(hr&&!r.href)r.href=hr;}e=e.parentNode;h++;}if(r.sup||r.sub)delete r.sz;return r;}
function text(n){var t=n.nodeValue;if(!t)return;if(/^[ \t\r\n]*${'$'}/.test(t)){var a=n.previousSibling,b=n.nextSibling;if(!a||!b||(a.nodeType===1&&blk(a))||(b.nodeType===1&&blk(b)))return;}var rp=runProps(n.parentNode);var parts=t.replace(/\u00a0/g,' ').split('\n');for(var i=0;i<parts.length;i++){if(i>0)ensure().runs.push({br:1});if(parts[i].length){var r={x:parts[i]};for(var k in rp)r[k]=rp[k];ensure().runs.push(r);}}}
function br(ch){var p=ch.parentNode;if(!ch.nextSibling&&cur&&cur.runs.length&&blk(p))return;if(p.childNodes.length===1&&blk(p)){ensure().runs.push({x:' '});return;}ensure().runs.push({br:1});}
function img(el){var s=el.getAttribute('src')||'';if(s.indexOf('data:image/')!==0)return;var r=el.getBoundingClientRect();ensure().runs.push({img:{src:s,w:Math.round((r.width||100)*imgf),h:Math.round((r.height||100)*imgf)}});}
function row(el){flush();var pr=props(el);pr.rtab=true;var top=stack.length?stack[stack.length-1]:null;if(top&&top.list)pr.list=top.list;stack.push(pr);var l=el.querySelector('.l'),r=el.querySelector('.r');if(l)walk(l);ensure().runs.push({tab:1});if(r)walk(r);flush();stack.pop();}
function block(el){flush();var pr=props(el);var top=stack.length?stack[stack.length-1]:null;if(top&&top.list)pr.list=top.list;var li=(el.firstElementChild&&el.firstElementChild.classList.contains('li'))?el.firstElementChild:null;if(li){var mk=li.querySelector('.mk');var t=mk?mk.textContent.trim():'';var cs=getComputedStyle(el);var px=parseFloat(cs.paddingLeft)||0;var fs=parseFloat(cs.fontSize)||12;pr.list={num:/[0-9a-zA-Z]+[.)]${'$'}/.test(t),lvl:Math.max(0,Math.min(4,Math.round((px/fs-0.2)/1.4)))};}else if(el.tagName==='LI'){var d=0,q=el.parentNode;while(q&&q!==document.body){if(q.tagName==='UL'||q.tagName==='OL')d++;q=q.parentNode;}pr.list={num:el.parentNode.tagName==='OL',lvl:Math.max(0,Math.min(4,d-1))};}stack.push(pr);if(li){var lc=li.querySelector('.lc');if(lc)walk(lc);}else walk(el);flush();stack.pop();}
function table(t){flush();var T={t:'tbl',rows:[],border:t.classList.contains('b')};out.push(T);var tw0=t.getBoundingClientRect().width||1;var trs=t.querySelectorAll(':scope > tr, :scope > tbody > tr');for(var i=0;i<trs.length;i++){var rw=[];T.rows.push(rw);var tds=trs[i].children;for(var j=0;j<tds.length;j++){var td=tds[j];var cell={span:parseInt(td.getAttribute('colspan')||'1',10)||1,wp:Math.round(td.getBoundingClientRect().width/tw0*1000)/10,paras:[]};var bg=hex(getComputedStyle(td).backgroundColor);if(bg&&bg!=='FFFFFF')cell.bg=bg;rw.push(cell);var saved=out;out=cell.paras;stack.push({});walk(td);flush();stack.pop();out=saved;}}}
function walk(node){var kids=Array.prototype.slice.call(node.childNodes);for(var i=0;i<kids.length;i++){var ch=kids[i];if(ch.nodeType===3){text(ch);continue;}if(ch.nodeType!==1)continue;var tag=ch.tagName;if(tag==='BR'){br(ch);continue;}if(tag==='IMG'){img(ch);continue;}if(tag==='SCRIPT'||tag==='STYLE')continue;if(tag==='TABLE'){table(ch);continue;}var c=ch.classList;if(c.contains('pgb')){ensure().runs.push({pb:1});continue;}if(c.contains('tab')){ensure().runs.push({tab:1});continue;}if(c.contains('row')){row(ch);continue;}if(c.contains('mk'))continue;if(blk(ch)){block(ch);continue;}walk(ch);}}
window.convertDoc=function(){var b=document.body;var cs=getComputedStyle(b);bodyPx=parseFloat(cs.fontSize)||12;bpt=parseFloat(b.getAttribute('data-bpt'))||11;scale=bpt*20/bodyPx;imgf=(bpt*4/3)/bodyPx;bodyColor=hex(cs.color)||'111111';bodyKind=famKind(cs.fontFamily);items=[];out=items;stack=[];cur=null;walk(b);flush();return JSON.stringify({bpt:bpt,bk:bodyKind,items:items});};
window.szStep=function(f){var sel=window.getSelection();if(!sel.rangeCount)return;var an=sel.anchorNode;var el=an&&an.nodeType===3?an.parentNode:an;if(!el)return;var base=parseFloat(getComputedStyle(el).fontSize)||12;document.execCommand('styleWithCSS',false,false);document.execCommand('fontSize',false,'7');var fs=document.querySelectorAll('font[size="7"]');for(var i=0;i<fs.length;i++){var s=document.createElement('span');s.style.fontSize=(base*f).toFixed(1)+'px';while(fs[i].firstChild)s.appendChild(fs[i].firstChild);fs[i].parentNode.replaceChild(s,fs[i]);}document.execCommand('styleWithCSS',false,true);};
window.szGet=function(){var sel=window.getSelection();if(!sel.rangeCount)return 0;var an=sel.anchorNode;var el=an&&an.nodeType===3?an.parentNode:an;if(!el)return 0;var b=document.body;var bp=parseFloat(getComputedStyle(b).fontSize)||12;var bt=parseFloat(b.getAttribute('data-bpt'))||11;return Math.round((parseFloat(getComputedStyle(el).fontSize)||bp)*bt/bp);};
window.szSet=function(pt){var b=document.body;var bp=parseFloat(getComputedStyle(b).fontSize)||12;var bt=parseFloat(b.getAttribute('data-bpt'))||11;var px=pt*bp/bt;document.execCommand('styleWithCSS',false,false);document.execCommand('fontSize',false,'7');var fs=document.querySelectorAll('font[size="7"]');for(var i=0;i<fs.length;i++){var s=document.createElement('span');s.style.fontSize=px.toFixed(1)+'px';while(fs[i].firstChild)s.appendChild(fs[i].firstChild);fs[i].parentNode.replaceChild(s,fs[i]);}document.execCommand('styleWithCSS',false,true);DocBridge.dirty();};
if(!window.__edInit){window.__edInit=true;document.body.addEventListener('input',function(){DocBridge.dirty();});}
document.body.contentEditable='true';
try{document.execCommand('styleWithCSS',false,true);}catch(e){}
})();
"""

// =====================================================
// PDF annotate
// =====================================================

enum class PenTool { HAND, PEN, HIGHLIGHT, NOTE }

class PenState {
    var tool by mutableStateOf(PenTool.HAND)
    var color by mutableStateOf(Color(0xFFD32F2F))
}

val PEN_COLORS = listOf(Color(0xFF111111), Color(0xFFD32F2F), Color(0xFF1976D2), Color(0xFF388E3C))

@Composable
fun PdfAnnBar(pen: PenState, onUndo: () -> Unit, onSave: () -> Unit) {
    EditBar {
        ToolBtn("Scroll", pen.tool == PenTool.HAND) { pen.tool = PenTool.HAND }
        ToolBtn("Pen", pen.tool == PenTool.PEN) { pen.tool = PenTool.PEN }
        ToolBtn("Highlight", pen.tool == PenTool.HIGHLIGHT) { pen.tool = PenTool.HIGHLIGHT }
        ToolBtn("Note", pen.tool == PenTool.NOTE) { pen.tool = PenTool.NOTE }
        PEN_COLORS.forEach { c ->
            ColorDot(c, pen.color == c) {
                pen.color = c
                pen.tool = PenTool.PEN
            }
        }
        ToolBtn("Undo") { onUndo() }
        ToolBtn("Save PDF") { onSave() }
    }
}

@Composable
fun PdfAnnLayer(doc: PdfDoc, page: Int, pen: PenState, editing: Boolean, onEdited: () -> Unit, modifier: Modifier) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    var newNote by remember { mutableStateOf<Offset?>(null) }
    var editNote by remember { mutableStateOf<NoteAnn?>(null) }
    val anns = doc.anns.filter { it.page == page }
    val tool = pen.tool
    val color = pen.color

    Box(
        modifier
            .onSizeChanged { box = it }
            .pointerInput(editing, tool, color) {
                if (!editing) return@pointerInput
                if (tool == PenTool.PEN || tool == PenTool.HIGHLIGHT) {
                    var cur: StrokeAnn? = null
                    detectDragGestures(
                        onDragStart = { o ->
                            val w = box.width.toFloat().coerceAtLeast(1f)
                            val h = box.height.toFloat().coerceAtLeast(1f)
                            val hl = tool == PenTool.HIGHLIGHT
                            val s = StrokeAnn(
                                page,
                                if (hl) Color(0xFFFFEB3B) else color,
                                if (hl) 0.03f else 0.005f,
                                if (hl) 0.4f else 1f
                            )
                            s.pts.add(Offset(o.x / w, o.y / h))
                            doc.anns.add(s)
                            cur = s
                            onEdited()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val s = cur
                            if (s != null) {
                                val w = box.width.toFloat().coerceAtLeast(1f)
                                val h = box.height.toFloat().coerceAtLeast(1f)
                                s.pts.add(Offset(change.position.x / w, change.position.y / h))
                            }
                        },
                        onDragEnd = { cur = null },
                        onDragCancel = { cur = null }
                    )
                } else if (tool == PenTool.NOTE) {
                    detectTapGestures { o ->
                        val w = box.width.toFloat().coerceAtLeast(1f)
                        val h = box.height.toFloat().coerceAtLeast(1f)
                        newNote = Offset(o.x / w, o.y / h)
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            for (a in anns) {
                if (a is StrokeAnn && a.pts.isNotEmpty()) {
                    val sw = a.width * w
                    if (a.pts.size == 1) {
                        val p = a.pts[0]
                        drawCircle(a.color.copy(alpha = a.alpha), radius = sw / 2f, center = Offset(p.x * w, p.y * h))
                    } else {
                        val path = Path()
                        a.pts.forEachIndexed { k, p ->
                            if (k == 0) path.moveTo(p.x * w, p.y * h) else path.lineTo(p.x * w, p.y * h)
                        }
                        drawPath(
                            path,
                            a.color.copy(alpha = a.alpha),
                            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
            }
        }
        anns.filterIsInstance<NoteAnn>().forEach { n ->
            Box(
                Modifier
                    .offset { IntOffset((n.x * box.width).roundToInt(), (n.y * box.height).roundToInt()) }
                    .widthIn(max = 170.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFFFF59D))
                    .clickable(enabled = editing) { editNote = n }
                    .padding(6.dp)
            ) {
                Text(n.text, fontSize = 12.sp, color = Color.Black)
            }
        }
    }

    newNote?.let { pos ->
        var t by remember(pos) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newNote = null },
            title = { Text("Note") },
            text = { OutlinedTextField(value = t, onValueChange = { t = it }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    if (t.isNotBlank()) {
                        doc.anns.add(NoteAnn(page, pos.x, pos.y, t.trim()))
                        onEdited()
                    }
                    newNote = null
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { newNote = null }) { Text("Cancel") } }
        )
    }

    editNote?.let { n ->
        var t by remember(n) { mutableStateOf(n.text) }
        AlertDialog(
            onDismissRequest = { editNote = null },
            title = { Text("Note") },
            text = { OutlinedTextField(value = t, onValueChange = { t = it }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    n.text = t.trim()
                    onEdited()
                    editNote = null
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = {
                    doc.anns.remove(n)
                    onEdited()
                    editNote = null
                }) { Text("Delete") }
            }
        )
    }
}

// Annotated PDF export: har page ko render karke upar annotations draw karta hai
fun exportAnnotatedPdf(doc: PdfDoc): ByteArray {
    val pdf = PdfDocument()
    try {
        for (i in 0 until doc.pageCount) {
            val src = doc.render(i, 1400)
            val bmp = src.copy(Bitmap.Config.ARGB_8888, true)
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val c = AndroidCanvas(bmp)
            for (a in doc.anns.toList()) {
                if (a.page != i) continue
                when (a) {
                    is StrokeAnn -> drawStroke(c, a, w, h)
                    is NoteAnn -> drawNote(c, a, w, h)
                }
            }
            val pw = 595
            val ph = (pw * h / w).toInt().coerceAtLeast(1)
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
            page.canvas.drawBitmap(bmp, null, Rect(0, 0, pw, ph), Paint(Paint.FILTER_BITMAP_FLAG))
            pdf.finishPage(page)
            bmp.recycle()
        }
        val bos = ByteArrayOutputStream()
        pdf.writeTo(bos)
        return bos.toByteArray()
    } finally {
        pdf.close()
    }
}

fun drawStroke(c: AndroidCanvas, a: StrokeAnn, w: Float, h: Float) {
    val pts = a.pts.toList()
    if (pts.isEmpty()) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.style = Paint.Style.STROKE
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = a.color.toArgb()
    paint.alpha = (a.alpha * 255).toInt()
    paint.strokeWidth = a.width * w
    val path = android.graphics.Path()
    path.moveTo(pts[0].x * w, pts[0].y * h)
    if (pts.size == 1) path.lineTo(pts[0].x * w + 0.1f, pts[0].y * h)
    for (k in 1 until pts.size) path.lineTo(pts[k].x * w, pts[k].y * h)
    c.drawPath(path, paint)
}

fun drawNote(c: AndroidCanvas, a: NoteAnn, w: Float, h: Float) {
    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    tp.textSize = w * 0.026f
    tp.color = android.graphics.Color.BLACK
    val maxW = (w * 0.42f).toInt()
    val layout = StaticLayout.Builder.obtain(a.text, 0, a.text.length, tp, maxW).build()
    var textW = 0f
    for (k in 0 until layout.lineCount) textW = maxOf(textW, layout.getLineWidth(k))
    val pad = w * 0.01f
    val boxW = textW + 2 * pad
    val boxH = layout.height + 2 * pad
    val left = (a.x * w).coerceIn(0f, (w - boxW).coerceAtLeast(0f))
    val top = (a.y * h).coerceIn(0f, (h - boxH).coerceAtLeast(0f))
    val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    bg.color = android.graphics.Color.rgb(255, 245, 157)
    c.drawRoundRect(RectF(left, top, left + boxW, top + boxH), 8f, 8f, bg)
    c.save()
    c.translate(left + pad, top + pad)
    layout.draw(c)
    c.restore()
}
