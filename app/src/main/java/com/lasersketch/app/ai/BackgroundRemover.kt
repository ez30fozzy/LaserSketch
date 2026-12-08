package com.lasersketch.app.ai

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.lasersketch.app.engine.AlphaMask
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** On-device AI background removal using Google ML Kit subject segmentation (runs offline once the model is downloaded). */
object BackgroundRemover {

    private val segmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
        )
    }

    /** Returns a subject-confidence mask for the whole [source] photo (at most 1024 px on the long side). */
    suspend fun computeMask(context: Context, source: Bitmap): AlphaMask {
        ensureModel(context)
        val scale = min(1f, 1024f / max(source.width, source.height))
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).roundToInt().coerceAtLeast(1),
                (source.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else source

        val result = segmenter.process(InputImage.fromBitmap(small, 0)).await()
        val buf = result.foregroundConfidenceMask
            ?: throw IllegalStateException("No subject was found in this photo")
        buf.rewind()
        val arr = FloatArray(small.width * small.height)
        check(buf.remaining() >= arr.size) { "Unexpected mask size from ML Kit" }
        buf.get(arr)
        return AlphaMask(small.width, small.height, arr)
    }

    /** The model is delivered by Google Play services. Download it now if it is not on the device yet. */
    private suspend fun ensureModel(context: Context) {
        val client = ModuleInstall.getClient(context)
        val availability = client.areModulesAvailable(segmenter).await()
        if (!availability.areModulesAvailable()) {
            val request = ModuleInstallRequest.newBuilder().addApi(segmenter).build()
            client.installModules(request).await()
        }
    }
}

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
