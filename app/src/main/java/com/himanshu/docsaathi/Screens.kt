package com.himanshu.docsaathi

import android.graphics.Bitmap
import android.net.Uri
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import android.webkit.WebView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.runtime.withFrameNanos
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val HeroStart = Color(0xFF4958D6)
private val HeroEnd = Color(0xFF3442B4)

// =====================================================
// Common pieces
// =====================================================

@Composable
fun KindBadge(kind: FileKind, size: Dp, shape: Shape, textSize: TextUnit) {
    Box(
        Modifier.size(size).clip(shape).background(kind.color.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center
    ) {
        Text(kind.tag, color = kind.color, fontWeight = FontWeight.Bold, fontSize = textSize)
    }
}

fun timeAgo(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60000
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 1440 -> "${m / 60} hr ago"
        else -> "${m / 1440} d ago"
    }
}

// =====================================================
// HOME
// =====================================================

@Composable
fun HomeScreen(state: AppState, onPick: (Array<String>) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var showAll by remember { mutableStateOf(false) }
    val recents = if (showAll) state.recents else state.recents.take(4)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp)
    ) {
        item {
            Column {
                Text("DocSaathi", fontSize = 33.sp, fontWeight = FontWeight.Bold, color = cs.onBackground)
                Spacer(Modifier.height(2.dp))
                Text("Sab documents, ek app me", fontSize = 15.sp, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(22.dp))
                Hero { onPick(arrayOf("*/*")) }
                if (state.loading) {
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                }
                state.error?.let { msg ->
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cs.errorContainer)
                            .clickable { state.error = null }
                            .padding(14.dp)
                    ) {
                        Text(msg, color = cs.onErrorContainer, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(26.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Browse by type", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = cs.onBackground)
                    Text("4 types", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FileKind.values().toList().chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { k -> TypeTile(k, Modifier.weight(1f)) { onPick(k.mimes) } }
                        }
                    }
                }
                Spacer(Modifier.height(26.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent files", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = cs.onBackground)
                    if (state.recents.size > 4) {
                        Text(
                            if (showAll) "Show less" else "See all",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = cs.primary,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showAll = !showAll }.padding(6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                RecentsCard(recents) { state.open(Uri.parse(it.uri)) }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent files stay on this device", Modifier.weight(1f), fontSize = 12.sp, color = cs.onSurfaceVariant)
                    if (state.recents.isNotEmpty()) {
                        TextButton(onClick = { state.clearRecents() }) { Text("Clear", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
fun Hero(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(25.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "YOUR DOCUMENTS, READY",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color(0xFFDDE1FF)
            )
            Spacer(Modifier.height(8.dp))
            Text("Open a file", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text("File choose karo aur padhna shuru karo", fontSize = 14.sp, color = Color(0xFFE2E5FF))
        }
        Spacer(Modifier.width(12.dp))
        Button(
            onClick = onOpen,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF3948BF)),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Text("+  Open", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

@Composable
fun TypeTile(kind: FileKind, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.clip(shape)
            .background(cs.surface)
            .border(1.dp, cs.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KindBadge(kind, 46.dp, RoundedCornerShape(14.dp), 17.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(kind.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(kind.sub, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun RecentsCard(recents: List<Recent>, onClick: (Recent) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(cs.surface).border(1.dp, cs.outline, shape)
    ) {
        if (recents.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Abhi koi file nahi khuli", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Spacer(Modifier.height(4.dp))
                Text("Upar se file choose karo, yahan recent files dikhengi", fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
        } else {
            recents.forEachIndexed { i, r ->
                if (i > 0) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(cs.outline))
                RecentRow(r) { onClick(r) }
            }
        }
    }
}

@Composable
fun RecentRow(r: Recent, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val kind = kindOf(r.name)
    val sub = if (r.size >= 0) "${kind.label} · ${formatSize(r.size)}" else kind.label
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KindBadge(kind, 42.dp, RoundedCornerShape(13.dp), 13.sp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Text(timeAgo(r.time), fontSize = 12.sp, color = cs.onSurfaceVariant)
    }
}

// =====================================================
// VIEWER
// =====================================================

@Composable
fun ViewerScreen(
    title: String,
    doc: Doc,
    fontSize: MutableState<Int>,
    zoom: MutableState<Float>,
    onBack: () -> Unit,
    onSave: (String, String, ByteArray) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember(doc) { mutableStateOf(false) }
    var dirty by remember(doc) { mutableStateOf(false) }
    var pendingExit by remember(doc) { mutableStateOf<(() -> Unit)?>(null) }
    val web = remember(doc) { HtmlEditorHandle() }
    val pen = remember(doc) { PenState() }

    // unsaved edits ho to pehle poochho
    fun guard(action: () -> Unit) {
        if (editing && dirty) pendingExit = action else action()
    }
    BackHandler { guard(onBack) }

    fun saveAsync(name: String, mime: String, make: () -> ByteArray) {
        scope.launch {
            val bytes = withContext(Dispatchers.Default) { runCatching(make).getOrNull() }
            if (bytes == null) {
                Toast.makeText(ctx, "Save file banane me dikkat aayi", Toast.LENGTH_LONG).show()
            } else {
                dirty = false
                onSave(name, mime, bytes)
            }
        }
    }
    web.onDirty = { dirty = true }
    web.onJson = { json -> saveAsync(editedName(title, "docx"), MIME_DOCX) { buildDocx(json) } }

    // ek hi jagah se save: har file type ke hisaab se
    val doSave: () -> Unit = {
        when (doc) {
            is TextDoc -> saveAsync(editedName(title, "txt"), MIME_TXT) { doc.text.toByteArray(Charsets.UTF_8) }
            is HtmlDoc -> web.save()
            is PdfDoc -> saveAsync(editedName(title, "pdf"), MIME_PDF) { exportAnnotatedPdf(doc) }
            is SheetDoc -> saveAsync(editedName(title, "xlsx"), MIME_XLSX) { exportXlsx(ctx, doc) }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(8.dp))
        ViewerHeader(
            title, doc, fontSize, zoom,
            onBack = { guard(onBack) },
            editing = editing,
            onToggleEdit = { guard { editing = !editing; dirty = false } }
        )
        if (editing) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    when (doc) {
                        is TextDoc -> EditBar { Text("Likhne ke liye text pe tap karo", fontSize = 13.sp, color = cs.onSurfaceVariant) }
                        is HtmlDoc -> HtmlEditBar(web)
                        is PdfDoc -> PdfAnnBar(
                            pen,
                            onUndo = { if (doc.anns.isNotEmpty()) doc.anns.removeAt(doc.anns.lastIndex) },
                            onSave = doSave
                        )
                        is SheetDoc -> EditBar { Text("Cell pe tap karke edit karo", fontSize = 13.sp, color = cs.onSurfaceVariant) }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = doSave,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surfaceVariant)
        ) {
            when (doc) {
                is PdfDoc -> if (editing) PdfView(doc, zoom, pen, editing) { dirty = true } else PdfWebPage(doc, zoom)
                is TextDoc -> if (editing) EditableTextPage(doc, fontSize.value) { dirty = true } else TextPage(doc, fontSize.value)
                is HtmlDoc -> if (editing) HtmlEditPage(doc, web) else HtmlPage(doc, fontSize.value)
                is SheetDoc -> SheetView(doc, editing) { dirty = true }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    pendingExit?.let { act ->
        AlertDialog(
            onDismissRequest = { pendingExit = null },
            title = { Text("Changes save nahi hue") },
            text = { Text("Bina save kiye aage badhoge to edits chale jayenge.") },
            confirmButton = { TextButton(onClick = { pendingExit = null; dirty = false; act() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { pendingExit = null }) { Text("Wapas") } }
        )
    }
}

@Composable
fun ViewerHeader(
    title: String,
    doc: Doc,
    fontSize: MutableState<Int>,
    zoom: MutableState<Float>,
    onBack: () -> Unit,
    editing: Boolean,
    onToggleEdit: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(19.dp)
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(cs.surface).border(1.dp, cs.outline, shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Text("\u2190", fontSize = 20.sp, color = cs.onSurface)
        }
        Spacer(Modifier.width(4.dp))
        KindBadge(doc.kind, 38.dp, CircleShape, 12.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(docSubtitle(doc), fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(cs.surfaceVariant.copy(alpha = 0.6f)).clickable { menu = true },
                contentAlignment = Alignment.Center
            ) {
                Text("\u22EE", fontSize = 18.sp, color = cs.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (doc is TextDoc || doc is HtmlDoc) {
                    Text(
                        "Text size",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        fontSize = 13.sp,
                        color = cs.onSurfaceVariant
                    )
                    listOf(10, 12, 14, 16, 18, 20, 24, 28).chunked(4).forEach { rowSizes ->
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowSizes.forEach { n ->
                                val sel = fontSize.value == n
                                Box(
                                    Modifier.size(width = 52.dp, height = 40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) cs.primary else cs.surfaceVariant)
                                        .clickable { fontSize.value = n; menu = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$n",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sel) cs.onPrimary else cs.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
                if (doc is PdfDoc) {
                    Text(
                        "Zoom",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        fontSize = 13.sp,
                        color = cs.onSurfaceVariant
                    )
                    listOf(100, 125, 150, 200, 250, 300).chunked(3).forEach { rowZ ->
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowZ.forEach { n ->
                                val sel = kotlin.math.abs(zoom.value * 100f - n) < 1f
                                Box(
                                    Modifier.size(width = 66.dp, height = 40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) cs.primary else cs.surfaceVariant)
                                        .clickable { zoom.value = n / 100f; menu = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$n%",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sel) cs.onPrimary else cs.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
                DropdownMenuItem(
                    text = { Text(if (editing) "Edit band karo" else "Edit karo") },
                    onClick = { menu = false; onToggleEdit() }
                )
                DropdownMenuItem(text = { Text("File band karo") }, onClick = { menu = false; onBack() })
            }
        }
    }
}

@Composable
fun PdfView(doc: PdfDoc, zoom: MutableState<Float>, pen: PenState, editing: Boolean, onEdited: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    var scale by zoom
    var boxW by remember { mutableStateOf(0) }
    val page = (listState.firstVisibleItemIndex + 1).coerceIn(1, doc.pageCount.coerceAtLeast(1))

    // ---- focal-point zoom: ungliyon ke beech wale point par zoom ----
    val hScroll = rememberScrollState()
    val spacingPx = with(density) { 14.dp.toPx() }
    var hAbs by remember { mutableStateOf(0f) }
    var vAbs by remember { mutableStateOf(0f) }
    var tick by remember { mutableStateOf(0) }

    fun itemStep(): Float {
        val vis = listState.layoutInfo.visibleItemsInfo
        return if (vis.isEmpty()) 1f else (vis.map { it.size }.average().toFloat() + spacingPx).coerceAtLeast(1f)
    }

    fun syncAbs() {
        hAbs = hScroll.value.toFloat()
        vAbs = listState.firstVisibleItemIndex * itemStep() + listState.firstVisibleItemScrollOffset
    }

    fun zoomAt(newScale: Float, cx: Float, cy: Float, panX: Float = 0f, panY: Float = 0f) {
        val old = scale
        val nw = newScale.coerceIn(1f, 3f)
        val r = nw / old
        hAbs = ((hAbs + cx) * r - cx - panX).coerceAtLeast(0f)
        vAbs = ((vAbs + cy) * r - cy - panY).coerceAtLeast(0f)
        scale = nw
        tick++
    }

    // layout nayi width par aa jaye, uske baad scroll position set karo
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        hScroll.scrollTo(hAbs.roundToInt())
        val step = itemStep()
        val idx = (vAbs / step).toInt().coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
        listState.scrollToItem(idx, (vAbs - idx * step).toInt().coerceAtLeast(0))
    }

    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { boxW = it.width }
            // double tap: zoom in / reset
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { o ->
                    syncAbs()
                    zoomAt(if (scale > 1f) 1f else 2f, o.x, o.y)
                })
            }
            // do ungli se pinch zoom + pan (ek ungli se scroll chalta rehta hai)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var pinching = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            if (!pinching) {
                                pinching = true
                                syncAbs()
                            }
                            val z = event.calculateZoom()
                            val c = event.calculateCentroid(useCurrent = true)
                            val pan = event.calculatePan()
                            zoomAt(scale * z, c.x, c.y, pan.x, pan.y)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(with(density) { (boxW * scale).toDp() }).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(doc.pageCount) { i ->
                    var bmp by remember(doc, i) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(doc, i) {
                        bmp = withContext(Dispatchers.IO) { runCatching { doc.render(i, 1400) }.getOrNull() }
                    }
                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                    ) {
                        val b = bmp
                        if (b != null) {
                            Box {
                                Image(
                                    b.asImageBitmap(), "Page ${i + 1}",
                                    Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth
                                )
                                PdfAnnLayer(doc, i, pen, editing, onEdited, Modifier.matchParentSize())
                            }
                        } else {
                            Box(Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                            }
                        }
                    }
                }
            }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            shape = RoundedCornerShape(18.dp),
            color = cs.inverseSurface
        ) {
            Text(
                "$page  /  ${doc.pageCount}",
                Modifier.padding(horizontal = 22.dp, vertical = 9.dp),
                color = cs.inverseOnSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun TextPage(doc: TextDoc, fontSize: Int) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(4.dp),
            colors = CardDefaults.cardColors(containerColor = cs.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
            SelectionContainer {
                Text(
                    doc.text.ifBlank { "(File khali hai)" },
                    Modifier.padding(20.dp),
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.5f).sp,
                    color = cs.onSurface
                )
            }
        }
    }
}

// Formatted Word document: HTML ko WebView me dikhata hai (pinch-zoom + text select support)
@Composable
fun HtmlPage(doc: HtmlDoc, fontSize: Int) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url.toString()
                        // document ke andar ke links (footnotes / bookmarks) WebView khud handle kare
                        if (url.startsWith(DOC_BASE_URL)) return false
                        val scheme = request.url.scheme ?: ""
                        if (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") {
                            try {
                                view.context.startActivity(
                                    Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (e: Exception) {
                            }
                        }
                        return true
                    }
                }
                loadDataWithBaseURL(DOC_BASE_URL, doc.html, "text/html", "UTF-8", null)
            }
        },
        update = { it.settings.textZoom = (fontSize * 100f / 16f).toInt() }
    )
}

fun colName(i: Int): String {
    var n = i
    val sb = StringBuilder()
    do {
        sb.insert(0, 'A' + (n % 26))
        n = n / 26 - 1
    } while (n >= 0)
    return sb.toString()
}

@Composable
fun SheetView(doc: SheetDoc, editing: Boolean, onEdited: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var sel by remember(doc) { mutableStateOf(0) }
    val rows = doc.sheets[sel].second
    val cols = ((rows.maxOfOrNull { it.size } ?: 0) + (if (editing) 2 else 0)).coerceAtLeast(1)
    var editCell by remember(doc) { mutableStateOf<Triple<Int, Int, Int>?>(null) }

    Column(Modifier.fillMaxSize().background(cs.surface)) {
        editCell?.let { (si, ri, ci) ->
            val key = "$si:$ri:$ci"
            val orig = doc.sheets[si].second.getOrNull(ri)?.getOrNull(ci) ?: ""
            var t by remember(key) { mutableStateOf(doc.edits[key] ?: orig) }
            AlertDialog(
                onDismissRequest = { editCell = null },
                title = { Text("${colName(ci)}${ri + 1}") },
                text = { OutlinedTextField(value = t, onValueChange = { t = it }, modifier = Modifier.fillMaxWidth()) },
                confirmButton = {
                    TextButton(onClick = {
                        doc.edits[key] = t
                        onEdited()
                        editCell = null
                    }) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { editCell = null }) { Text("Cancel") } }
            )
        }
        if (doc.sheets.size > 1) {
            ScrollableTabRow(selectedTabIndex = sel, edgePadding = 12.dp, containerColor = cs.surface) {
                doc.sheets.forEachIndexed { i, s ->
                    Tab(selected = sel == i, onClick = { sel = i }, text = { Text(s.first, maxLines = 1) })
                }
            }
        }
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxHeight()) {
                Row {
                    SheetCell("", 44.dp, header = true)
                    repeat(cols) { c -> SheetCell(colName(c), 120.dp, header = true) }
                }
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(List(if (editing) rows.size + 5 else rows.size) { rows.getOrNull(it) ?: emptyList() }) { idx, r ->
                        Row(Modifier.background(if (idx % 2 == 1) cs.surfaceVariant.copy(alpha = 0.35f) else cs.surface)) {
                            SheetCell("${idx + 1}", 44.dp, header = true)
                            repeat(cols) { c ->
                                val key = "$sel:$idx:$c"
                                SheetCell(
                                    doc.edits[key] ?: r.getOrNull(c) ?: "",
                                    120.dp,
                                    header = false,
                                    clickMod = if (editing) Modifier.clickable { editCell = Triple(sel, idx, c) } else Modifier
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SheetCell(text: String, width: Dp, header: Boolean, clickMod: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.width(width).height(38.dp).then(clickMod)
            .background(if (header) cs.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
            .border(0.5.dp, cs.outline)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text,
            fontSize = if (header) 12.sp else 13.sp,
            fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
            color = if (header) cs.primary else cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
