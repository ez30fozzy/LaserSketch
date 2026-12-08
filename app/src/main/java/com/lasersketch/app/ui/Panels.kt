@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.lasersketch.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lasersketch.app.engine.AspectMode
import com.lasersketch.app.engine.CropRect
import com.lasersketch.app.engine.DitherMethod
import com.lasersketch.app.engine.MAX_OUTPUT_PIXELS
import com.lasersketch.app.engine.Material
import com.lasersketch.app.engine.SizeUnit
import com.lasersketch.app.engine.SketchStyle
import com.lasersketch.app.engine.pixelHeight
import com.lasersketch.app.engine.pixelWidth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

// ------------------------------------------------------------------ building blocks

@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}

@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f))
}

@Composable
fun NumberField(
    label: String,
    value: Float,
    onValue: (Float) -> Unit,
    modifier: Modifier = Modifier,
    decimals: Int = 1,
) {
    fun fmt(v: Float): String =
        if (decimals == 0) v.roundToInt().toString()
        else "%.${decimals}f".format(Locale.US, v).trimEnd('0').trimEnd('.')

    var text by remember { mutableStateOf(fmt(value)) }
    LaunchedEffect(value) {
        val parsed = text.replace(',', '.').toFloatOrNull()
        if (parsed == null || abs(parsed - value) > 0.5f * 10f.pow(-decimals)) text = fmt(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.replace(',', '.').toFloatOrNull()?.takeIf { it > 0f }?.let(onValue)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

private fun Float.fmt1(): String = "%.1f".format(Locale.US, this)
private fun Float.fmt2(): String = "%.2f".format(Locale.US, this)

// ------------------------------------------------------------------ panels

@Composable
fun MaterialPanel(vm: MainViewModel) {
    val p = vm.params
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipRow(Material.entries, p.material, { it.label }) { vm.setMaterial(it) }
        Hint(p.material.note)
        SwitchRow("Invert image (white lines on black)", p.invert) { on -> vm.update { it.copy(invert = on) } }
        Hint(
            "Presets are starting points for tone, line weight, dithering and resolution. " +
                "If your laser software fires on dark pixels, turn Invert off or use its own negative-image option. " +
                "Always test on a scrap piece first."
        )
    }
}

@Composable
fun SizePanel(vm: MainViewModel) {
    val p = vm.params
    val u = p.unit
    val tooLarge = p.pixelWidth.toLong() * p.pixelHeight > MAX_OUTPUT_PIXELS
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Engraving size", style = MaterialTheme.typography.titleSmall)
        ChipRow(SizeUnit.entries, u, { it.label }) { unit -> vm.update { it.copy(unit = unit) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                label = "Width (${u.label})",
                value = p.widthMm / u.mmPerUnit,
                onValue = { v -> vm.update { it.copy(widthMm = v * u.mmPerUnit) } },
                modifier = Modifier.weight(1f),
                decimals = if (u == SizeUnit.MM) 1 else 2,
            )
            NumberField(
                label = "Height (${u.label})",
                value = p.heightMm / u.mmPerUnit,
                onValue = { v -> vm.setHeightMm(v * u.mmPerUnit) },
                modifier = Modifier.weight(1f),
                decimals = if (u == SizeUnit.MM) 1 else 2,
            )
        }
        Text("Resolution (DPI)", style = MaterialTheme.typography.titleSmall)
        ChipRow(listOf(150, 254, 300, 318, 508), p.dpi, { "$it" }) { d -> vm.update { it.copy(dpi = d) } }
        Hint("254 DPI = 0.10 mm line spacing, 318 DPI = 0.08 mm. Match your laser's line interval.")
        Text(
            "${p.pixelWidth} × ${p.pixelHeight} px  (%.1f MP)".format(Locale.US, p.pixelWidth.toLong() * p.pixelHeight / 1e6) +
                if (tooLarge) " – too large, limit ${MAX_OUTPUT_PIXELS / 1_000_000} MP" else "",
            color = if (tooLarge) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )

        Text("Crop shape", style = MaterialTheme.typography.titleSmall)
        ChipRow(AspectMode.entries, p.aspect, { it.label }) { m -> vm.update { it.copy(aspect = m) } }
        Hint(
            when (p.aspect) {
                AspectMode.FREE -> "Drag the crop box on the Crop view. Height follows the crop so nothing gets stretched."
                AspectMode.MATCH_SIZE -> "The crop box takes the shape of the width × height above."
                else -> "The crop box keeps this shape. Changing the width updates the height."
            }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.rotate90() }, enabled = vm.source != null) { Text("Rotate 90°") }
            OutlinedButton(onClick = { vm.update { it.copy(crop = CropRect.FULL) } }, enabled = vm.source != null) { Text("Reset crop") }
        }
    }
}

@Composable
fun SketchPanel(vm: MainViewModel, onOpenSettings: () -> Unit) {
    val p = vm.params
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchRow("Use GPT Image (cloud AI)", p.useAi) { on -> vm.update { it.copy(useAi = on) } }
        if (p.useAi) {
            Hint(
                "Your cropped photo is uploaded to OpenAI when you tap Generate. " +
                    "GPT Image redraws it as a pencil sketch; Material, Adjust and Dither then apply as usual."
            )
            if (vm.apiKey.isBlank()) {
                OutlinedButton(onClick = onOpenSettings) { Text("Add your OpenAI API key") }
            } else {
                Hint("Model ${vm.model}, quality ${vm.quality}. Change in AI settings.")
            }
            Button(onClick = { vm.generateAi() }, enabled = vm.source != null && vm.busy == null && vm.apiKey.isNotBlank()) {
                Text(if (vm.hasAiResult) "Generate again" else "Generate AI sketch")
            }
            Text(
                when {
                    vm.aiValid -> "AI sketch is ready for this crop."
                    vm.hasAiResult -> "Crop or background changed since the last AI sketch. Generate again."
                    else -> "No AI sketch yet. The preview shows the local pencil sketch meanwhile."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            ChipRow(SketchStyle.entries, p.style, { it.label }) { s -> vm.update { it.copy(style = s) } }
            if (p.style == SketchStyle.PENCIL) {
                LabeledSlider("Line detail (blur radius)", p.detail, 0.3f..4f, "${p.detail.fmt1()} %") { v -> vm.update { it.copy(detail = v) } }
                LabeledSlider("Line darkness", p.strength, 0.6f..3f, p.strength.fmt2()) { v -> vm.update { it.copy(strength = v) } }
                LabeledSlider("Shading from photo", p.shading, 0f..1f, "${(p.shading * 100).roundToInt()} %") { v -> vm.update { it.copy(shading = v) } }
                Hint("Smaller detail gives fine lines; larger gives bold outlines. Shading adds tone back so faces and fabric don't go empty.")
            } else {
                Hint("Plain grayscale photo. Pair it with a dither method for a halftone-style engraving.")
            }
        }
    }
}

@Composable
fun BackgroundPanel(vm: MainViewModel) {
    val p = vm.params
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchRow("Remove background", p.removeBg) { vm.setRemoveBg(it) }
        Hint(
            "On-device AI (Google ML Kit) finds the subject and turns everything else into blank material, so it won't engrave. " +
                "It needs Google Play services and downloads a small model the first time."
        )
        if (p.removeBg) {
            LabeledSlider("Cut-out tightness", p.bgThreshold, 0.2f..0.8f, p.bgThreshold.fmt2()) { v -> vm.update { it.copy(bgThreshold = v) } }
            LabeledSlider("Edge feather", p.feather, 0f..3f, "${p.feather.fmt1()} %") { v -> vm.update { it.copy(feather = v) } }
            if (p.useAi) {
                Hint("With GPT Image on, the cut-out is applied to your photo before it is sent, and the prompt also asks for a blank background.")
            }
        }
    }
}

@Composable
fun DitherPanel(vm: MainViewModel) {
    val p = vm.params
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipRow(DitherMethod.entries, p.dither, { it.label }) { m -> vm.update { it.copy(dither = m) } }
        Hint(p.dither.hint)
        if (p.dither.usesThreshold) {
            LabeledSlider("Threshold", p.threshold.toFloat(), 0f..255f, "${p.threshold}") { v -> vm.update { it.copy(threshold = v.roundToInt()) } }
        }
        if (p.dither.usesScale) {
            LabeledSlider(
                "Pattern size", p.ditherScale.toFloat(), 1f..8f, "${p.ditherScale}",
                steps = 6,
            ) { v -> vm.update { it.copy(ditherScale = v.roundToInt()) } }
            Hint("Larger patterns are easier to see and burn more reliably on coarse material.")
        }
        Hint("The preview is scaled down; the exported file uses the exact dot sizes at your DPI. Dithered files are saved as 1-bit PNGs.")
    }
}

@Composable
fun AdjustPanel(vm: MainViewModel) {
    val p = vm.params
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LabeledSlider("Brightness", p.brightness.toFloat(), -100f..100f, "${p.brightness}") { v -> vm.update { it.copy(brightness = v.roundToInt()) } }
        LabeledSlider("Contrast", p.contrast.toFloat(), -100f..100f, "${p.contrast}") { v -> vm.update { it.copy(contrast = v.roundToInt()) } }
        LabeledSlider("Gamma", p.gamma, 0.4f..2.5f, p.gamma.fmt2()) { v -> vm.update { it.copy(gamma = v) } }
        Hint("Adjustments are applied before inverting, so brighter always means less ink on the paper image.")
        OutlinedButton(onClick = { vm.update { it.copy(brightness = 0, contrast = 0, gamma = 1f) } }) { Text("Reset tone") }
    }
}
