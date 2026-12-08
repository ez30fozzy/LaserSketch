package com.lasersketch.app.engine

import kotlin.math.roundToInt

enum class Material(val label: String, val note: String) {
    WOOD("Wood", "Dark lines burn into the surface, so the image is not inverted."),
    ACRYLIC("Acrylic", "Engraving frosts light on dark acrylic, so the image is inverted (light lines on black)."),
    SLATE("Slate", "Engraving turns light grey on slate, so the image is inverted (light lines on black)."),
    CUSTOM("Custom", "Your own settings."),
}

enum class SketchStyle(val label: String) {
    PENCIL("Pencil sketch"),
    GRAYSCALE("Photo (grayscale)"),
}

enum class SizeUnit(val label: String, val mmPerUnit: Float) {
    MM("mm", 1f),
    INCH("in", 25.4f),
}

/** Crop aspect. [ratio] is width / height for fixed ratios; FREE, ORIGINAL and MATCH_SIZE are resolved in [ratioOf]. */
enum class AspectMode(val label: String, val ratio: Float?) {
    FREE("Free", null),
    ORIGINAL("Original", null),
    MATCH_SIZE("Match size", null),
    SQUARE("1:1", 1f),
    R4_3("4:3", 4f / 3f),
    R3_4("3:4", 3f / 4f),
    R3_2("3:2", 3f / 2f),
    R2_3("2:3", 2f / 3f),
    R16_9("16:9", 16f / 9f),
    R9_16("9:16", 9f / 16f),
}

enum class DitherMethod(
    val label: String,
    val hint: String,
    val usesThreshold: Boolean = false,
    val usesScale: Boolean = false,
) {
    NONE("None (grayscale)", "Smooth 8-bit grayscale. Use when your laser software does its own dithering."),
    THRESHOLD("Threshold", "Pure black/white cut-off. Crisp line art, no shading.", usesThreshold = true),
    FLOYD_STEINBERG("Floyd–Steinberg", "The all-rounder. Good tone, slightly grainy."),
    ATKINSON("Atkinson", "Higher contrast, drops extreme highlights and shadows. Great on slate."),
    JARVIS("Jarvis–Judice–Ninke", "Smooth, fine texture. Large kernel, very even."),
    STUCKI("Stucki", "Like Jarvis but a touch sharper."),
    BURKES("Burkes", "Fast, clean, close to Stucki."),
    SIERRA("Sierra", "Smooth gradients with little banding."),
    SIERRA_LITE("Sierra Lite", "Small kernel, crisp, slightly more directional."),
    BAYER4("Bayer 4×4", "Ordered pattern. Regular, visible crosshatch texture.", usesScale = true),
    BAYER8("Bayer 8×8", "Ordered pattern with finer tone steps.", usesScale = true),
    HALFTONE("Halftone dots", "Newspaper-style dots at 45°. Forgiving on wood grain.", usesScale = true),
    LINE_SCREEN("Line screen", "Engraving-style lines at 45° that thicken in shadows.", usesScale = true),
    RANDOM("Random noise", "Stochastic grain. No repeating pattern."),
}

/** Crop rectangle in normalised (0..1) source-image coordinates. */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val FULL = CropRect(0f, 0f, 1f, 1f)
    }
}

data class Params(
    val material: Material = Material.WOOD,
    // crop + size
    val crop: CropRect = CropRect.FULL,
    val aspect: AspectMode = AspectMode.FREE,
    val unit: SizeUnit = SizeUnit.MM,
    val widthMm: Float = 100f,
    val heightMm: Float = 100f,
    val dpi: Int = 254,
    // sketch
    val useAi: Boolean = false,
    val style: SketchStyle = SketchStyle.PENCIL,
    val detail: Float = 1.5f,      // blur radius, % of the long side
    val strength: Float = 1.3f,    // line darkness (gamma on the sketch)
    val shading: Float = 0.25f,    // 0..1 tone mixed back in from the photo
    // background
    val removeBg: Boolean = false,
    val bgThreshold: Float = 0.5f, // cut-out tightness
    val feather: Float = 0.3f,     // edge feather, % of the long side
    // tone
    val brightness: Int = 0,       // -100..100
    val contrast: Int = 0,         // -100..100
    val gamma: Float = 1f,         // >1 lighter
    val invert: Boolean = false,
    // dithering
    val dither: DitherMethod = DitherMethod.FLOYD_STEINBERG,
    val ditherScale: Int = 2,      // 1..8
    val threshold: Int = 128,
)

val Params.pixelWidth: Int get() = (widthMm / 25.4f * dpi).roundToInt().coerceAtLeast(1)
val Params.pixelHeight: Int get() = (heightMm / 25.4f * dpi).roundToInt().coerceAtLeast(1)

/** Starting points per material. They are only presets: every value can still be changed afterwards. */
fun Params.withMaterial(m: Material): Params = when (m) {
    Material.WOOD -> copy(
        material = m, invert = false, brightness = 0, contrast = 10, gamma = 1f,
        detail = 1.5f, strength = 1.3f, shading = 0.25f,
        dither = DitherMethod.JARVIS, dpi = 254,
    )
    Material.ACRYLIC -> copy(
        material = m, invert = true, brightness = 0, contrast = 15, gamma = 1f,
        detail = 1.2f, strength = 1.5f, shading = 0.2f,
        dither = DitherMethod.FLOYD_STEINBERG, dpi = 318,
    )
    Material.SLATE -> copy(
        material = m, invert = true, brightness = 0, contrast = 25, gamma = 0.9f,
        detail = 1.5f, strength = 1.6f, shading = 0.35f,
        dither = DitherMethod.ATKINSON, dpi = 254,
    )
    Material.CUSTOM -> copy(material = m)
}

/** Crop aspect (width / height) the crop editor must keep, or null for a free crop. */
fun ratioOf(p: Params, srcW: Int, srcH: Int): Float? = when (p.aspect) {
    AspectMode.FREE -> null
    AspectMode.ORIGINAL -> srcW.toFloat() / srcH
    AspectMode.MATCH_SIZE -> p.widthMm / p.heightMm
    else -> p.aspect.ratio
}

const val MAX_OUTPUT_PIXELS = 12_000_000
