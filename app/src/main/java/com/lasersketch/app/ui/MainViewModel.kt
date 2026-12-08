package com.lasersketch.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lasersketch.app.ai.AiImageIO
import com.lasersketch.app.ai.BackgroundRemover
import com.lasersketch.app.ai.OpenAiClient
import com.lasersketch.app.ai.SettingsStore
import com.lasersketch.app.engine.AlphaMask
import com.lasersketch.app.engine.AspectMode
import com.lasersketch.app.engine.CropRect
import com.lasersketch.app.engine.MAX_OUTPUT_PIXELS
import com.lasersketch.app.engine.Material
import com.lasersketch.app.engine.Params
import com.lasersketch.app.engine.PngWriter
import com.lasersketch.app.engine.SketchEngine
import com.lasersketch.app.engine.pixelHeight
import com.lasersketch.app.engine.pixelWidth
import com.lasersketch.app.engine.ratioOf
import com.lasersketch.app.engine.toBitmap
import com.lasersketch.app.engine.withMaterial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val client = OpenAiClient()

    var source by mutableStateOf<Bitmap?>(null); private set
    var params by mutableStateOf(Params().withMaterial(Material.WOOD)); private set
    var preview by mutableStateOf<Bitmap?>(null); private set
    var rendering by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)

    // OpenAI settings
    var apiKey by mutableStateOf(store.apiKey); private set
    var model by mutableStateOf(store.model); private set
    var quality by mutableStateOf(store.quality); private set
    var extraPrompt by mutableStateOf(store.extraPrompt); private set

    private val busyLabels = mutableStateListOf<String>()
    val busy: String? get() = busyLabels.lastOrNull()

    private var mask: AlphaMask? = null
    private var maskJob: Job? = null
    private var previewJob: Job? = null
    private var aiJob: Job? = null

    private var aiBitmap by mutableStateOf<Bitmap?>(null)
    private var aiCrop: CropRect? = null
    private var aiRemoveBg = false

    val hasAiResult: Boolean get() = aiBitmap != null

    /** True when an AI sketch exists for exactly the current crop and background setting. */
    val aiValid: Boolean get() = aiBitmap != null && aiCrop == params.crop && aiRemoveBg == params.removeBg

    // ---------------------------------------------------------------- settings

    fun saveSettings(key: String, model: String, quality: String, extra: String) {
        store.apiKey = key
        store.model = model
        store.quality = quality
        store.extraPrompt = extra
        apiKey = store.apiKey
        this.model = store.model
        this.quality = store.quality
        extraPrompt = store.extraPrompt
    }

    // ---------------------------------------------------------------- image + params

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val bmp = withBusy("Opening photo…") { withContext(Dispatchers.IO) { decode(uri) } }
                resetDerived()
                source = bmp
                commit(normalize(params.copy(crop = CropRect.FULL), bmp))
                if (params.removeBg) ensureMask()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "Could not open that image: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun rotate90() {
        val s = source ?: return
        viewModelScope.launch {
            try {
                val rotated = withBusy("Rotating…") {
                    withContext(Dispatchers.Default) {
                        Bitmap.createBitmap(s, 0, 0, s.width, s.height, Matrix().apply { postRotate(90f) }, true)
                    }
                }
                resetDerived()
                source = rotated
                val p = params
                commit(normalize(p.copy(crop = CropRect.FULL, widthMm = p.heightMm, heightMm = p.widthMm), rotated))
                if (params.removeBg) ensureMask()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "Could not rotate: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Change any parameter. Crop, aspect and size are kept consistent with each other automatically. */
    fun update(block: (Params) -> Params) = commit(normalize(block(params)))

    fun setMaterial(m: Material) = update { it.withMaterial(m) }

    fun setHeightMm(mm: Float) {
        val s = source
        update { p ->
            if (p.aspect == AspectMode.MATCH_SIZE || s == null) p.copy(heightMm = mm)
            else p.copy(widthMm = mm * cropRatio(p.crop, s))
        }
    }

    fun setRemoveBg(on: Boolean) {
        update { it.copy(removeBg = on) }
        if (on) ensureMask()
    }

    private fun resetDerived() {
        maskJob?.cancel()
        mask = null
        aiJob?.cancel()
        aiBitmap = null
        aiCrop = null
    }

    private fun commit(p: Params) {
        params = p
        schedulePreview()
    }

    /**
     * Keeps crop, aspect and size consistent:
     * a fixed aspect re-fits the crop; otherwise the height always follows the crop so nothing is stretched.
     * "Match size" is the exception: width and height are free and the crop follows them.
     */
    private fun normalize(p: Params, s: Bitmap? = source): Params {
        if (s == null) return p
        var q = p
        val r = ratioOf(q, s.width, s.height)
        if (r != null && abs(cropRatio(q.crop, s) / r - 1f) > 0.002f) {
            q = q.copy(crop = fitToRatio(q.crop, r, s.width, s.height))
        }
        if (q.aspect != AspectMode.MATCH_SIZE) {
            q = q.copy(heightMm = q.widthMm / cropRatio(q.crop, s))
        }
        return q
    }

    // ---------------------------------------------------------------- background removal

    private fun ensureMask() {
        val s = source ?: return
        if (mask != null || maskJob?.isActive == true) return
        maskJob = viewModelScope.launch {
            try {
                mask = withBusy("Finding the subject…") { BackgroundRemover.computeMask(getApplication<Application>(), s) }
                schedulePreview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val why = e.message ?: e.javaClass.simpleName
                message = if (params.useAi) {
                    "On-device cut-out unavailable ($why). The AI sketch will be asked to drop the background instead."
                } else {
                    "Background removal failed: $why. It needs Google Play services to download its model."
                }
                if (!params.useAi) commit(params.copy(removeBg = false))
            }
        }
    }

    // ---------------------------------------------------------------- AI sketch

    fun generateAi() {
        val s = source ?: return
        if (apiKey.isBlank()) {
            message = "Add your OpenAI API key in Settings first."
            return
        }
        val p = params
        val m = mask
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            try {
                withBusy("Asking GPT Image for a sketch… this can take a minute") {
                    val prepared = withContext(Dispatchers.Default) {
                        val cw = (p.crop.width * s.width).roundToInt().coerceAtLeast(1)
                        val ch = (p.crop.height * s.height).roundToInt().coerceAtLeast(1)
                        val k = min(1f, 1536f / max(cw, ch))
                        var region = SketchEngine.cropScaled(
                            s, p.crop,
                            (cw * k).roundToInt().coerceAtLeast(1),
                            (ch * k).roundToInt().coerceAtLeast(1),
                        )
                        if (p.removeBg && m != null) {
                            region = SketchEngine.whiten(region, p.crop, m.refined(p.bgThreshold, p.feather))
                        }
                        AiImageIO.prepare(region)
                    }
                    val prompt = AiImageIO.sketchPrompt(p.removeBg, true, extraPrompt)
                    val raw = client.editImage(apiKey, model, prompt, prepared.png, prepared.apiSize, quality)
                    aiBitmap = AiImageIO.extract(raw, prepared.fit)
                    aiCrop = p.crop
                    aiRemoveBg = p.removeBg
                }
                update { it.copy(useAi = true) }
                message = "AI sketch ready."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = e.message ?: "AI request failed (${e.javaClass.simpleName})"
            }
        }
    }

    // ---------------------------------------------------------------- preview

    private fun schedulePreview() {
        val s = source ?: return
        previewJob?.cancel()
        val p = params
        val m = mask
        val ai = if (aiValid) aiBitmap else null
        previewJob = viewModelScope.launch {
            delay(120)
            rendering = true
            try {
                preview = withContext(Dispatchers.Default) {
                    val fw = p.pixelWidth
                    val fh = p.pixelHeight
                    val f = min(1f, 1200f / max(fw, fh))
                    val pw = (fw * f).roundToInt().coerceAtLeast(1)
                    val ph = (fh * f).roundToInt().coerceAtLeast(1)
                    SketchEngine.render(s, p, pw, ph, m, ai, f).toBitmap()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "Preview failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                rendering = false
            }
        }
    }

    // ---------------------------------------------------------------- export

    fun fileName(p: Params = params): String =
        "sketch_${p.material.name.lowercase()}_${p.widthMm.roundToInt()}x${p.heightMm.roundToInt()}mm_${p.dpi}dpi.png"

    /** Renders at full size and writes the PNG to a location the user picked in the system file dialog. */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            try {
                withBusy("Rendering full-size image…") {
                    val bytes = renderFull() ?: return@withBusy
                    withContext(Dispatchers.IO) {
                        getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            ?: error("Could not open the destination file")
                    }
                    message = "Saved (${bytes.size / 1024} KB)."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "Save failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Renders at full size into the app cache and hands back a shareable content:// URI. */
    fun exportForShare(onReady: (Uri) -> Unit) {
        viewModelScope.launch {
            try {
                val uri = withBusy("Rendering full-size image…") {
                    val p = params
                    val bytes = renderFull() ?: return@withBusy null
                    withContext(Dispatchers.IO) {
                        val app = getApplication<Application>()
                        val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                        dir.listFiles()?.forEach { it.delete() }
                        val file = File(dir, fileName(p)).apply { writeBytes(bytes) }
                        FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                    }
                }
                if (uri != null) onReady(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "Share failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private suspend fun renderFull(): ByteArray? {
        val s = source ?: return null
        val p = params
        val m = mask
        val ai = if (aiValid) aiBitmap else null
        val w = p.pixelWidth
        val h = p.pixelHeight
        if (w.toLong() * h > MAX_OUTPUT_PIXELS) {
            message = "That is %.1f megapixels; the limit is %d. Reduce the size or DPI."
                .format(w.toLong() * h / 1e6, MAX_OUTPUT_PIXELS / 1_000_000)
            return null
        }
        return withContext(Dispatchers.Default) {
            PngWriter.encode(SketchEngine.render(s, p, w, h, m, ai, 1f), p.dpi)
        }
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun <T> withBusy(label: String, block: suspend () -> T): T {
        busyLabels.add(label)
        try {
            return block()
        } finally {
            busyLabels.remove(label)
        }
    }

    private fun decode(uri: Uri): Bitmap {
        val cr = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SOURCE_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("The file is not a readable image")
        val orientation = cr.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private companion object {
        const val MAX_SOURCE_SIDE = 4096
    }
}

/** Width / height of the crop in source pixels. */
internal fun cropRatio(c: CropRect, s: Bitmap): Float = (c.width * s.width) / (c.height * s.height)

/** Largest rectangle with [ratio] that fits inside [c], centred on it. */
internal fun fitToRatio(c: CropRect, ratio: Float, srcW: Int, srcH: Int): CropRect {
    val cw = c.width * srcW
    val ch = c.height * srcH
    val w: Float
    val h: Float
    if (cw / ch > ratio) { h = ch; w = ch * ratio } else { w = cw; h = cw / ratio }
    val cx = (c.left + c.right) / 2f
    val cy = (c.top + c.bottom) / 2f
    val hw = w / srcW / 2f
    val hh = h / srcH / 2f
    return CropRect(cx - hw, cy - hh, cx + hw, cy + hh)
}
