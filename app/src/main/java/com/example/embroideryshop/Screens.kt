package com.example.embroideryshop

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

fun money(s: Settings, v: Double) = s.cur + String.format(Locale.getDefault(), "%,.2f", v)

@Composable
fun Header(vm: AppViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp, 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("WES Embroidery Desk", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text(if (vm.designs.isEmpty()) "No design folder loaded" else "${vm.designs.size} designs loaded", fontSize = 13.sp)
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(bottom = 14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

// ---------------- Home ----------------
@Composable
fun HomeScreen(vm: AppViewModel, onCamera: () -> Unit, onGallery: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Section("Search a design") {
                Button(onClick = onCamera, modifier = Modifier.fillMaxWidth().height(72.dp)) {
                    Text("Tap to search design", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onGallery, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Pick a photo from gallery")
                }
            }
        }
        item {
            Section("Upcoming deliveries") {
                if (vm.orders.isEmpty()) Text("No orders yet. Search a design to take the first one.")
                else vm.orders.sortedBy { it.delivery }.forEach { OrderRow(vm, it) }
            }
        }
    }
}

@Composable
fun OrderRow(vm: AppViewModel, o: Order) {
    val days = ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(o.delivery)).toInt()
    val label = when {
        days < 0 -> "${-days} day${if (days == -1) "" else "s"} overdue"
        days == 0 -> "Due today"
        days == 1 -> "Due tomorrow"
        else -> "Due in $days days"
    }
    val color = when {
        days < 0 -> Color(0xFFD6334A)
        days <= 2 -> Color(0xFFB86A00)
        else -> MaterialTheme.colorScheme.onSurface
    }
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = vm.thumbFile(o.id), contentDescription = null,
            modifier = Modifier.size(56.dp).background(Color.White, RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Fit
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(o.customer, fontWeight = FontWeight.Bold)
            Text(o.design + (o.price?.let { " · " + money(vm.settings, it) } ?: ""), fontSize = 13.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(label, color = color, fontWeight = FontWeight.SemiBold)
            Text(o.delivery, fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { ask = true }) { Text("Done") }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Mark as delivered?") },
        text = { Text("${o.customer} · ${o.design}") },
        confirmButton = { TextButton(onClick = { ask = false; vm.markDone(o) }) { Text("Delivered") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } }
    )
}

// ---------------- Design tile / library / matches ----------------
@Composable
fun DesignTile(d: Design, score: Float?, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        AsyncImage(
            model = Uri.parse(d.uri), contentDescription = d.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White),
            contentScale = ContentScale.Fit
        )
        Column(Modifier.padding(8.dp)) {
            Text(d.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 2)
            Text(
                d.path.substringBeforeLast('/', "") +
                        (score?.let { " · ${(it.coerceAtLeast(0f) * 100).toInt()}% match" } ?: "") +
                        (if (d.dstUri == null) " · no .dst" else ""),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun LibraryScreen(vm: AppViewModel, onPickFolder: () -> Unit, onPick: (Design) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Section("Design library") {
            Text("Plug in the pendrive, then choose its design folder. Images (JPG/PNG) are matched with the .dst file of the same name.", fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onPickFolder) { Text("Choose design folder") }
                OutlinedButton(onClick = { vm.rescan() }) { Text("Rescan") }
            }
            vm.progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) }
            Text(vm.message, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp), modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(vm.designs, key = { it.path }) { d -> DesignTile(d, null) { onPick(d) } }
        }
    }
}

@Composable
fun MatchesScreen(vm: AppViewModel, onPick: (Design) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Section("Closest matches") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                vm.queryBitmap?.let { Image(it.asImageBitmap(), "Customer reference", Modifier.height(90.dp)) }
                Text(if (vm.matchMsg.isEmpty()) "Search from the Home tab first." else vm.matchMsg)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp), modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(vm.matches, key = { it.first.path }) { (d, s) -> DesignTile(d, s) { onPick(d) } }
        }
    }
}

// ---------------- Order ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(if (value.isBlank()) "$label: pick date" else "$label: $value")
    }
    if (open) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    open = false
                }) { Text("OK") }
            }
        ) { DatePicker(state = state) }
    }
}

@Composable
fun OrderScreen(vm: AppViewModel, onSaved: () -> Unit) {
    val d = vm.selected
    var customer by rememberSaveable { mutableStateOf("") }
    var received by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var delivery by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (d == null) {
            Section("No design selected") { Text("Search for a design, or pick one from the Designs tab.") }
            return@Column
        }
        val info = vm.dst
        Section(d.name) {
            AsyncImage(
                model = Uri.parse(d.uri), contentDescription = d.name,
                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).background(Color.White),
                contentScale = ContentScale.Fit
            )
            Text("Folder: " + d.path.substringBeforeLast('/', ""), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Text(
                when {
                    d.dstUri == null -> "No matching .dst file found. Price cannot be calculated."
                    info == null -> "Reading .dst file…"
                    else -> "${"%,d".format(info.stitches)} stitches · ${info.colors} colours"
                },
                fontWeight = FontWeight.SemiBold
            )
        }
        Section("Order details") {
            OutlinedTextField(
                value = customer, onValueChange = { customer = it }, label = { Text("Customer name") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            DateField("Apparel received", received) { received = it }
            Spacer(Modifier.height(8.dp))
            DateField("Delivery date", delivery) { delivery = it }
            Spacer(Modifier.height(12.dp))
            Text("Price", fontSize = 13.sp)
            Text(
                vm.price()?.let { money(vm.settings, it) } ?: "–",
                fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary
            )
            info?.let {
                val s = vm.settings
                Text("${it.stitches / 1000.0} × ${s.rate} + ${it.colors} × ${s.color} + ${s.setup}", fontSize = 12.sp)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (customer.isBlank() || delivery.isBlank()) error = "Enter the customer name and delivery date."
                    else {
                        vm.saveOrder(customer.trim(), received, delivery)
                        customer = ""; delivery = ""; error = null
                        onSaved()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) { Text("Save order", fontSize = 18.sp) }
        }
    }
}

// ---------------- Settings ----------------
@Composable
fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}

@Composable
fun SettingsScreen(vm: AppViewModel, onExportOrders: () -> Unit, onExportIndex: () -> Unit, onImportIndex: () -> Unit) {
    var rate by rememberSaveable { mutableStateOf(vm.settings.rate.toString()) }
    var color by rememberSaveable { mutableStateOf(vm.settings.color.toString()) }
    var setup by rememberSaveable { mutableStateOf(vm.settings.setup.toString()) }
    var cur by rememberSaveable { mutableStateOf(vm.settings.cur) }
    var confirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section("Pricing") {
            NumField("Rate per 1,000 stitches", rate) { rate = it; vm.updateSettings(vm.settings.copy(rate = it.toDoubleOrNull() ?: 0.0)) }
            NumField("Cost per thread colour", color) { color = it; vm.updateSettings(vm.settings.copy(color = it.toDoubleOrNull() ?: 0.0)) }
            NumField("Base setup fee", setup) { setup = it; vm.updateSettings(vm.settings.copy(setup = it.toDoubleOrNull() ?: 0.0)) }
            OutlinedTextField(
                value = cur, onValueChange = { cur = it.take(3); vm.updateSettings(vm.settings.copy(cur = cur)) },
                label = { Text("Currency symbol") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Price = (stitches ÷ 1000 × rate) + (colours × colour cost) + setup fee",
                fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            )
        }
        Section("Backup (pendrive)") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onExportOrders) { Text("Save orders.json") }
                OutlinedButton(onClick = onExportIndex) { Text("Save index.json") }
            }
            OutlinedButton(onClick = onImportIndex, modifier = Modifier.padding(top = 8.dp)) { Text("Load index.json") }
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Clear all orders") }
            Text(
                "Orders stay on this device. Save orders.json to the pendrive for a backup.",
                fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            )
            Text(vm.message, fontSize = 12.sp)
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete all saved orders?") },
        confirmButton = { TextButton(onClick = { confirm = false; vm.clearOrders() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
}
