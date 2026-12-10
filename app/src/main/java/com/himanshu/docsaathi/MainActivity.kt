package com.himanshu.docsaathi

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.himanshu.docsaathi.ui.theme.DocTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Agar kisi file manager / WhatsApp se "Open with" karke aaye
        val initial = if (intent?.action == Intent.ACTION_VIEW) intent.data else null
        setContent { DocSaathiApp(initial) }
    }
}

@Composable
fun DocSaathiApp(initial: Uri?) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state = remember { AppState(ctx, scope) }
    val fontSize = remember { mutableStateOf(10) }
    val d = state.doc
    val zoom = remember(d) { mutableStateOf(1f) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.open(uri)
    }
    LaunchedEffect(initial) { if (initial != null) state.open(initial) }

    // Save As: user location choose karta hai, phir bytes wahan likhte hain
    val pending = remember { arrayOfNulls<ByteArray>(1) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val u = res.data?.data
        val b = pending[0]
        if (res.resultCode == Activity.RESULT_OK && u != null && b != null) state.writeBytes(u, b)
        pending[0] = null
    }
    val requestSave: (String, String, ByteArray) -> Unit = { name, mime, bytes ->
        pending[0] = bytes
        saver.launch(
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime
                putExtra(Intent.EXTRA_TITLE, name)
            }
        )
    }
    BackHandler(enabled = d != null) { state.close() }

    DocTheme {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (d == null) {
                    HomeScreen(state) { mimes -> picker.launch(mimes) }
                } else {
                    ViewerScreen(
                        title = state.title,
                        doc = d,
                        fontSize = fontSize,
                        zoom = zoom,
                        onBack = { state.close() },
                        onSave = requestSave
                    )
                }
            }
        }
    }
}
