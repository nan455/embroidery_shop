package com.example.embroideryshop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WesTheme { WesApp() } }
    }
}

@Composable
fun WesTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFFF5D73), onPrimary = Color(0xFF1A0A0E),
        background = Color(0xFF0F1626), surface = Color(0xFF18233B),
        onBackground = Color(0xFFEAEEF7), onSurface = Color(0xFFEAEEF7)
    ) else lightColorScheme(
        primary = Color(0xFFD6334A), onPrimary = Color.White,
        background = Color(0xFFEEF1F6), surface = Color.White,
        onBackground = Color(0xFF16223A), onSurface = Color(0xFF16223A)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

private val TABS = listOf("🏠" to "Home", "🗂️" to "Designs", "🔍" to "Matches", "🧾" to "Order", "⚙️" to "Settings")

@Composable
fun WesApp(vm: AppViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { b ->
        if (b != null) { vm.search(b); tab = 2 }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) { vm.searchUri(u); tab = 2 }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) vm.chooseFolder(u)
    }
    val saveOrders = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) vm.exportOrders(u)
    }
    val saveIndex = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) vm.exportIndex(u)
    }
    val loadIndex = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) vm.importIndex(u)
    }
    val pick: (Design) -> Unit = { vm.select(it); tab = 3 }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(icon) }, label = { Text(label) })
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).statusBarsPadding()) {
            Header(vm)
            when (tab) {
                0 -> HomeScreen(
                    vm,
                    onCamera = { camera.launch(null) },
                    onGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                )
                1 -> LibraryScreen(vm, onPickFolder = { folder.launch(null) }, onPick = pick)
                2 -> MatchesScreen(vm, onPick = pick)
                3 -> OrderScreen(vm, onSaved = { tab = 0 })
                else -> SettingsScreen(
                    vm,
                    onExportOrders = { saveOrders.launch("orders.json") },
                    onExportIndex = { saveIndex.launch("index.json") },
                    onImportIndex = { loadIndex.launch(arrayOf("*/*")) }
                )
            }
        }
    }
}
