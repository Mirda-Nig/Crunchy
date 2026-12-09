package com.example.crunchy

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.crunchy.ui.theme.CrunchyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        setContent {
            CrunchyTheme {
                App(store)
            }
        }
    }
}

private fun groupText(g: Group) = g.codes.joinToString("\n")

@Composable
fun App(store: Store) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val group = store.groups.firstOrNull { it.id == openId }
    if (group == null) {
        GroupsScreen(store, onOpen = { openId = it })
    } else {
        BackHandler { openId = null }
        GroupScreen(store, group, onBack = { openId = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(store: Store, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Group?>(null) }
    var selected by rememberSaveable { mutableStateOf(setOf<String>()) }
    val chosen = store.groups.filter { it.id in selected }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crunchy – skupiny") },
                actions = {
                    if (store.groups.isNotEmpty()) {
                        TextButton(onClick = {
                            selected = if (chosen.size == store.groups.size) emptySet()
                            else store.groups.map { it.id }.toSet()
                        }) { Text(if (chosen.size == store.groups.size) "Zrušit výběr" else "Vybrat vše") }
                    }
                    TextButton(
                        onClick = { shareGroupsAsTxt(context, chosen) },
                        enabled = chosen.isNotEmpty(),
                    ) { Text("Sdílet (${chosen.size})") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) { Text("+", style = MaterialTheme.typography.headlineMedium) }
        },
    ) { pad ->
        if (store.groups.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text("Zatím žádná skupina.\nKlepni na + a vytvoř první.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(store.groups, key = { _, g -> g.id }) { _, g ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(g.id) }) {
                        Row(Modifier.padding(end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = g.id in selected,
                                onCheckedChange = { on -> selected = if (on) selected + g.id else selected - g.id },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${g.codes.size} kódů", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = {
                                copyToClipboard(context, g.name, groupText(g))
                            }, enabled = g.codes.isNotEmpty()) { Text("Kopírovat") }
                            TextButton(onClick = { deleting = g }) { Text("Smazat") }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        NameDialog(title = "Nová skupina", initial = "", onDismiss = { creating = false }) {
            creating = false
            onOpen(store.addGroup(it))
        }
    }
    deleting?.let { g ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Smazat skupinu?") },
            text = { Text("„${g.name}“ a ${g.codes.size} kódů se smaže.") },
            confirmButton = { TextButton(onClick = { store.deleteGroup(g.id); deleting = null }) { Text("Smazat") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Zrušit") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(store: Store, group: Group, onBack: () -> Unit) {
    val context = LocalContext.current
    var scanning by rememberSaveable { mutableStateOf(false) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var allowDuplicates by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var lastCode by remember { mutableStateOf("") }
    var lastTime by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("Namiř kameru na čárový kód") }

    fun hasCamera() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        scanning = ok
        if (!ok) Toast.makeText(context, "Bez povolení kamery nejde skenovat", Toast.LENGTH_LONG).show()
    }

    // Kamera se vypne, když není povolení (např. po restartu s uloženým stavem).
    val cameraOn = scanning && hasCamera()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("←", style = MaterialTheme.typography.titleLarge) }
                },
                actions = { TextButton(onClick = { renaming = true }) { Text("Přejmenovat") } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (cameraOn) {
                Box(Modifier.fillMaxWidth().height(320.dp)) {
                    ScannerView(
                        torch = torch,
                        onTorchSupport = { hasTorch = it },
                        onCode = { code ->
                            val now = System.currentTimeMillis()
                            if (code == lastCode && now - lastTime < 2500) return@ScannerView
                            lastCode = code; lastTime = now
                            if (store.addCode(group.id, code, allowDuplicates)) {
                                status = "Přidáno: $code"
                                feedback(context)
                            } else {
                                status = "Už ve skupině: $code"
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Text(
                        status,
                        Modifier.align(Alignment.BottomCenter).padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .then(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)),
                        color = androidx.compose.ui.graphics.Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (cameraOn) { scanning = false; torch = false }
                    else if (hasCamera()) scanning = true
                    else permission.launch(Manifest.permission.CAMERA)
                }, Modifier.weight(1f)) { Text(if (cameraOn) "Zastavit" else "Skenovat") }
                if (cameraOn && hasTorch) {
                    FilledTonalButton(onClick = { torch = !torch }) { Text(if (torch) "Světlo: ZAP" else "Světlo: VYP") }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Povolit duplicity", Modifier.weight(1f))
                Switch(allowDuplicates, { allowDuplicates = it })
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { copyToClipboard(context, group.name, groupText(group)) },
                    enabled = group.codes.isNotEmpty(), modifier = Modifier.weight(1f),
                ) { Text("Kopírovat vše (${group.codes.size})") }
                FilledTonalButton(
                    onClick = {
                        context.startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, groupText(group)), null))
                    },
                    enabled = group.codes.isNotEmpty(),
                ) { Text("Sdílet") }
                TextButton(onClick = { confirmClear = true }, enabled = group.codes.isNotEmpty()) { Text("Vymazat") }
            }
            HorizontalDivider()
            if (group.codes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Skupina je prázdná") }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(group.codes) { i, code ->
                        ListItem(
                            headlineContent = { Text(code, fontFamily = FontFamily.Monospace) },
                            leadingContent = { Text("${i + 1}.") },
                            trailingContent = { TextButton(onClick = { store.removeCode(group.id, i) }) { Text("✕") } },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (renaming) {
        NameDialog("Přejmenovat skupinu", group.name, { renaming = false }) {
            renaming = false; store.renameGroup(group.id, it)
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Vymazat všechny kódy?") },
            confirmButton = { TextButton(onClick = { store.clearCodes(group.id); confirmClear = false }) { Text("Vymazat") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Zrušit") } },
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Název") }) },
        confirmButton = { TextButton(onClick = { onOk(text) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Sdílí vybrané skupiny jako .txt: „Název:“ a pod ním jednotlivá SN, skupiny oddělené prázdným řádkem. */
private fun shareGroupsAsTxt(context: Context, groups: List<Group>) {
    if (groups.isEmpty()) return
    val text = groups.joinToString("\n\n") { g -> (listOf("${g.name}:") + g.codes).joinToString("\n") } + "\n"
    runCatching {
        val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
        val fileName = if (groups.size == 1) groups[0].name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60) else "crunchy"
        val file = java.io.File(dir, "$fileName.txt").apply { writeText(text) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    }.onFailure { Toast.makeText(context, "Sdílení se nepovedlo", Toast.LENGTH_LONG).show() }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ ukazuje vlastní potvrzení, jinde ukážeme toast.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Zkopírováno", Toast.LENGTH_SHORT).show()
}

private fun feedback(context: Context) {
    runCatching {
        val vib = if (Build.VERSION.SDK_INT >= 31)
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
        vib.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 100)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tone.release() }, 300)
    }
}
