@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.lasersketch.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lasersketch.app.ai.SettingsStore
import com.lasersketch.app.engine.MAX_OUTPUT_PIXELS
import com.lasersketch.app.engine.ratioOf
import com.lasersketch.app.engine.pixelHeight
import com.lasersketch.app.engine.pixelWidth

private val TABS = listOf("Material", "Size & crop", "Sketch", "Background", "Dither", "Adjust")

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    var view by remember { mutableIntStateOf(0) } // 0 = crop, 1 = result
    var tab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.loadImage(uri)
            view = 0
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    val openPicker = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            snack.showSnackbar(it)
            vm.message = null
        }
    }

    val p = vm.params
    val src = vm.source
    val tooLarge = p.pixelWidth.toLong() * p.pixelHeight > MAX_OUTPUT_PIXELS

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Laser Sketch") },
                actions = {
                    TextButton(onClick = openPicker) { Text("Open photo") }
                    TextButton(onClick = { showSettings = true }) { Text("AI settings") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = view == 0, onClick = { view = 0 }, label = { Text("Crop") })
                FilterChip(selected = view == 1, onClick = { view = 1 }, label = { Text("Result") })
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0B0D10)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    src == null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Pick a photo to turn into a laser-ready sketch", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = openPicker) { Text("Open photo") }
                    }
                    view == 0 -> CropEditor(
                        bitmap = src,
                        crop = p.crop,
                        ratio = ratioOf(p, src.width, src.height),
                        onCrop = { c -> vm.update { it.copy(crop = c) } },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                    )
                    else -> {
                        val pv = vm.preview
                        if (pv != null) {
                            Image(
                                bitmap = pv.asImageBitmap(),
                                contentDescription = "Result preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                            )
                        }
                    }
                }
                val status = vm.busy ?: if (vm.rendering) "Rendering…" else null
                if (status != null) {
                    Surface(
                        color = Color(0xCC000000),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(status, style = MaterialTheme.typography.bodySmall, color = Color.White)
                        }
                    }
                }
            }

            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                TABS.forEachIndexed { i, title ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                when (tab) {
                    0 -> MaterialPanel(vm)
                    1 -> SizePanel(vm)
                    2 -> SketchPanel(vm, onOpenSettings = { showSettings = true })
                    3 -> BackgroundPanel(vm)
                    4 -> DitherPanel(vm)
                    else -> AdjustPanel(vm)
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { saver.launch(vm.fileName()) },
                    enabled = src != null && vm.busy == null && !tooLarge,
                    modifier = Modifier.weight(1f),
                ) { Text("Save PNG") }
                OutlinedButton(
                    onClick = {
                        vm.exportForShare { uri ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share sketch"))
                        }
                    },
                    enabled = src != null && vm.busy == null && !tooLarge,
                    modifier = Modifier.weight(1f),
                ) { Text("Share") }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(vm, onDismiss = { showSettings = false })
    }
}

@Composable
private fun SettingsDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf(vm.apiKey) }
    var model by remember { mutableStateOf(vm.model) }
    var quality by remember { mutableStateOf(vm.quality) }
    var extra by remember { mutableStateOf(vm.extraPrompt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GPT Image settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("OpenAI API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Image model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Quality", style = MaterialTheme.typography.titleSmall)
                ChipRow(SettingsStore.QUALITIES, quality, { it }) { quality = it }
                OutlinedTextField(
                    value = extra,
                    onValueChange = { extra = it },
                    label = { Text("Extra instructions (optional)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint(
                    "Photos are sent to OpenAI only when you tap Generate. The key stays on this phone in private app storage. " +
                        "Use a restricted key with a spend limit. Model names change over time; type the one your account can use."
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.saveSettings(key, model, quality, extra)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
