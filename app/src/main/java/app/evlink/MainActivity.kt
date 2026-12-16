package app.evlink

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

private val Bg = Color(0xFF0A0C0B)
private val Surf = Color(0xFF141816)
private val Lime = Color(0xFFC8F24A)
private val Muted = Color(0xFF9AA39D)
private val Track = Color(0xFF232A26)
private val Warn = Color(0xFFFFB84A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Lime, onPrimary = Color(0xFF0A0C0B),
                    background = Bg, surface = Surf, onSurface = Color(0xFFEFF3EE),
                    onBackground = Color(0xFFEFF3EE),
                ),
            ) {
                Root()
            }
        }
    }
}

fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        val l = mutableListOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        l.toTypedArray()
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

fun hasPermissions(ctx: Context): Boolean =
    requiredPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

data class Found(val name: String, val address: String, val rssi: Int)

@SuppressLint("MissingPermission")
class BleScanner(private val ctx: Context) {
    val found = mutableStateListOf<Found>()
    var scanning by mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())

    private val cb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, r: ScanResult) {
            val name = r.scanRecord?.deviceName ?: r.device.name ?: "(sense nom)"
            val f = Found(name, r.device.address, r.rssi)
            val i = found.indexOfFirst { it.address == f.address }
            if (i >= 0) found[i] = f else found.add(f)
        }
    }

    fun start() {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return
        val scanner = adapter.bluetoothLeScanner ?: return
        found.clear()
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(BleClient.SERVICE_UUID)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(listOf(filter), settings, cb)
            scanning = true
            handler.postDelayed({ stop() }, 15000)
        } catch (_: Exception) {
            scanning = false
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
        scanning = false
    }
}

@Composable
fun Root() {
    var tab by remember { mutableStateOf(0) }
    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> HomeScreen()
                1 -> SettingsScreen()
                else -> DataScreen()
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Surf)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            listOf("Inici", "Ajustos", "Dades").forEachIndexed { i, label ->
                Text(
                    label,
                    color = if (tab == i) Lime else Muted,
                    fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { tab = i }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surf)
            .padding(18.dp),
    ) { content() }
}

@Composable
fun StatusChip(link: Link, message: String) {
    val color = when (link) {
        Link.CONNECTED -> Lime
        Link.NO_SIGNAL -> Warn
        else -> Muted
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Surf)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(message, color = color, fontSize = 13.sp)
    }
}

@Composable
fun SocRing(soc: Int?) {
    val sweep = (soc ?: 0).coerceIn(0, 100) / 100f * 360f
    Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 18.dp.toPx()
            val inset = stroke / 2
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(Track, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            if (sweep > 0f) {
                drawArc(Lime, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (soc != null) "$soc %" else "—",
                fontSize = 52.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            )
            Text("Càrrega", color = Muted, fontSize = 14.sp)
        }
    }
}

@Composable
fun Tile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Surf)
            .padding(16.dp),
    ) {
        Text(label, color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
fun appVersion(): String {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
}

@Composable
fun HomeScreen() {
    val s by BikeRepo.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("La meva moto", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            StatusChip(s.link, s.message)
        }
        Card {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SocRing(s.soc) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(
                "Km totals",
                s.odoKm?.let { String.format(Locale("ca"), "%,.1f km", it) } ?: "—",
                Modifier.weight(1f),
            )
            Tile(
                "Autonomia",
                Protocol.rangeKm(s.rangeTenths)?.let { String.format(Locale("ca"), "%.0f km", it) }
                    ?: s.soc?.let { "~${(it * 0.9).toInt()} km" } ?: "—",
                Modifier.weight(1f),
            )
        }
        var tripRef by remember { mutableStateOf(prefs.tripRefTenths) }
        val tripKm = if (tripRef >= 0) s.odoKm?.let { it - tripRef / 10.0 } else null
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Tile(
                    "Trip",
                    tripKm?.let { String.format(Locale("ca"), "%,.1f km", it.coerceAtLeast(0.0)) } ?: "—",
                    Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    enabled = s.odoKm != null,
                    onClick = { s.odoKm?.let { tripRef = Math.round(it * 10).toInt(); prefs.tripRefTenths = tripRef } },
                ) { Text("Posa el trip a zero", fontSize = 12.sp) }
            }
            Column(Modifier.weight(1f)) {
                Tile(
                    "Mode (deduït)",
                    Protocol.modeGuess(s.rangeTenths, s.soc),
                    Modifier.fillMaxWidth(),
                )
                Text(
                    "Segons l'autonomia que dona la moto",
                    color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                )
            }
        }
        if (s.temps.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(
                    "Temperatura",
                    s.temps.getOrNull(4)?.let { "$it °C" } ?: "—",
                    Modifier.weight(1f),
                )
                Tile(
                    "Altres sensors",
                    s.temps.filterIndexed { i, _ -> i != 4 }.joinToString(" · ") { if (it != null) "$it" else "—" } + " °C",
                    Modifier.weight(1f),
                )
            }
        }
        if (!prefs.isConfigured()) {
            Card {
                Text("Falta configurar la moto", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Ves a Ajustos: tria la moto, escriu el VIN i activa la connexió automàtica.", color = Muted, fontSize = 14.sp)
            }
        }
        Text(
            "App independent. No és oficial ni pertany a cap fabricant.  ·  Versió ${appVersion()}",
            color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scanner = remember { BleScanner(ctx) }
    var address by remember { mutableStateOf(prefs.address) }
    var name by remember { mutableStateOf(prefs.name) }
    var vin by remember { mutableStateOf(prefs.vin) }
    var keep by remember { mutableStateOf(prefs.keepAlive) }
    var perms by remember { mutableStateOf(hasPermissions(ctx)) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        perms = hasPermissions(ctx)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Ajustos · v${appVersion()}", fontSize = 24.sp, fontWeight = FontWeight.Bold)

        if (!perms) {
            Card {
                Text("Permisos", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Cal el permís de Bluetooth (i notificacions) per trobar la moto i mantenir la connexió.", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { permLauncher.launch(requiredPermissions()) },
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Bg),
                ) { Text("Concedir permisos") }
            }
        }

        Card {
            Text("Moto", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (address.isBlank()) "Cap moto triada" else "$name\n$address",
                color = if (address.isBlank()) Muted else Lime, fontSize = 14.sp,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                enabled = perms,
                onClick = { if (scanner.scanning) scanner.stop() else scanner.start() },
            ) { Text(if (scanner.scanning) "Aturar la cerca" else "Cercar moto") }
            scanner.found.forEach { f ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            address = f.address; name = f.name
                            prefs.address = f.address; prefs.name = f.name
                            scanner.stop()
                        }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(f.name)
                        Text(f.address, color = Muted, fontSize = 12.sp)
                    }
                    Text("${f.rssi} dBm", color = Muted, fontSize = 12.sp)
                }
            }
            if (scanner.scanning && scanner.found.isEmpty()) {
                Text("Cercant… (la moto ha d'estar engegada i a prop)", color = Muted, fontSize = 13.sp)
            }
        }

        Card {
            Text("VIN de la moto", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("17 caràcters. El trobaràs al permís de circulació. La moto el fa servir a les seves trames.", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = vin,
                onValueChange = { v ->
                    val clean = v.uppercase().filter { it.isLetterOrDigit() }.take(17)
                    vin = clean; prefs.vin = clean
                },
                singleLine = true,
                label = { Text("VIN") },
                modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace),
            )
        }

        Card {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Connectar automàticament", fontWeight = FontWeight.SemiBold)
                    Text("Es connecta sola quan la moto és a prop, amb l'app tancada.", color = Muted, fontSize = 13.sp)
                }
                Switch(
                    checked = keep,
                    enabled = perms,
                    onCheckedChange = { on ->
                        if (on && !prefs.isConfigured()) return@Switch
                        keep = on; prefs.keepAlive = on
                        if (on) BikeService.start(ctx) else BikeService.stop(ctx)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = Lime, checkedThumbColor = Bg),
                )
            }
            if (!prefs.isConfigured()) {
                Spacer(Modifier.height(8.dp))
                Text("Tria primer la moto i escriu el VIN.", color = Warn, fontSize = 13.sp)
            }
        }

        Card {
            Text("Important", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "La moto només accepta una app connectada alhora. Si vols fer servir l'app oficial, " +
                    "atura aquí la connexió automàtica abans (o tanca-la des de la notificació).",
                color = Muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text("Aquesta versió només llegeix dades. No envia ordres a la moto.", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
fun DataScreen() {
    val s by BikeRepo.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    // Mentre veus aquesta pestanya, la pantalla no s'apaga (per poder fer proves amb la moto)
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Dades · v${appVersion()}", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Card {
            Text("Camps sense identificar", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            if (s.unknown.isEmpty()) Text("Encara no hi ha dades.", color = Muted, fontSize = 13.sp)
            s.unknown.forEach { (k, v) ->
                Text("$k = $v", fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Muted)
            }
            if (s.lastFrameHex.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(s.lastFrameHex, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Muted)
            }
        }
        Card {
            Text("Marca què fas", fontWeight = FontWeight.SemiBold)
            Text(
                "Toca el botó just quan fas l'acció. Queda anotat amb l'hora dins els canvis.",
                color = Muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            val marks = listOf(
                "P posada", "P treta", "SPORT", "NORMAL", "ECO", "Llum",
                "Clàxon", "Accelero", "Freno", "Aturat", "Cavallet", "Carrego",
            )
            marks.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { m ->
                        OutlinedButton(
                            onClick = { BikeRepo.mark(m) },
                            modifier = Modifier.weight(1f),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) { Text(m, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Card {
            Text("Canvis detectats", fontWeight = FontWeight.SemiBold)
            Text(
                "Bytes que canvien en qualsevol trama (sense temperatures) i les teves marques ★",
                color = Muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(BikeRepo.changesDump())) },
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Bg),
                ) { Text("Copia els canvis") }
                OutlinedButton(onClick = { BikeRepo.clearChanges() }) { Text("Esborra") }
            }
            Spacer(Modifier.height(8.dp))
            if (s.changes.isEmpty()) Text("Cap canvi encara.", color = Muted, fontSize = 13.sp)
            s.changes.take(60).forEach {
                Text(
                    it, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    color = if ("★" in it) Lime else Muted,
                )
            }
        }
        Card {
            Text("Trames rebudes (${s.rxCount})", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            if (s.frames.isEmpty()) Text("—", color = Muted)
            s.frames.entries.sortedBy { it.key }.forEach { (k, v) ->
                Text(k, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Text(v, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Muted)
                Spacer(Modifier.height(6.dp))
            }
            androidx.compose.material3.Button(onClick = {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(BikeRepo.rxDump()))
            }) { Text("Copia les últimes trames") }
        }
        Card {
            Text("Registre", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            if (s.log.isEmpty()) Text("—", color = Muted)
            s.log.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Muted) }
        }
    }
}
