package com.lasersketch.app.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

/** Calls the OpenAI Images "edits" endpoint with a GPT Image model. */
class OpenAiClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS) // image edits can take a couple of minutes
        .build()

    suspend fun editImage(
        apiKey: String,
        model: String,
        prompt: String,
        png: ByteArray,
        size: String,
        quality: String,
    ): Bitmap {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("prompt", prompt)
            .addFormDataPart("size", size)
            .addFormDataPart("quality", quality)
            .addFormDataPart("n", "1")
            .addFormDataPart("image[]", "input.png", png.toRequestBody("image/png".toMediaType()))
            .build()
        val request = Request.Builder()
            .url("https://api.openai.com/v1/images/edits")
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        return http.newCall(request).await().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(errorMessage(text, response.code))
            val b64 = JSONObject(text).getJSONArray("data").getJSONObject(0).optString("b64_json", "")
            if (b64.isEmpty()) throw IOException("The response did not contain an image")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IOException("Could not decode the returned image")
        }
    }

    private fun errorMessage(body: String, code: Int): String {
        val msg = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrNull()
        return when {
            code == 401 -> "OpenAI rejected the API key (401). Check it in Settings."
            code == 403 -> "OpenAI denied access (403). ${msg ?: "Your account may need organisation verification for this model."}"
            code == 429 -> "OpenAI rate limit or quota reached (429). ${msg ?: ""}".trim()
            msg != null -> "OpenAI error $code: $msg"
            else -> "OpenAI error $code"
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }
    })
}

/** The API only accepts a few canvas sizes, so the photo is letterboxed onto white and cut back out of the result. */
object AiImageIO {
    class Prepared(val png: ByteArray, val apiSize: String, val fit: RectF)

    fun prepare(region: Bitmap): Prepared {
        val ratio = region.width.toFloat() / region.height
        val (cw, ch) = when {
            ratio >= 1.2f -> 1536 to 1024
            ratio <= 1f / 1.2f -> 1024 to 1536
            else -> 1024 to 1024
        }
        val canvasBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(Color.WHITE)
        val s = min(cw.toFloat() / region.width, ch.toFloat() / region.height)
        val dw = region.width * s
        val dh = region.height * s
        val l = (cw - dw) / 2f
        val t = (ch - dh) / 2f
        canvas.drawBitmap(region, null, RectF(l, t, l + dw, t + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        val bos = ByteArrayOutputStream()
        canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        canvasBmp.recycle()
        return Prepared(bos.toByteArray(), "${cw}x$ch", RectF(l / cw, t / ch, (l + dw) / cw, (t + dh) / ch))
    }

    /** Cuts the photo area back out of the AI result. */
    fun extract(result: Bitmap, fit: RectF): Bitmap {
        val x = (fit.left * result.width).roundToInt().coerceIn(0, result.width - 1)
        val y = (fit.top * result.height).roundToInt().coerceIn(0, result.height - 1)
        val w = (fit.width() * result.width).roundToInt().coerceIn(1, result.width - x)
        val h = (fit.height() * result.height).roundToInt().coerceIn(1, result.height - y)
        return Bitmap.createBitmap(result, x, y, w, h)
    }

    fun sketchPrompt(removeBackground: Boolean, letterboxed: Boolean, extra: String): String = buildString {
        append("Convert this photo into a clean hand-drawn graphite pencil sketch. ")
        append("Black pencil lines on pure white only, with confident line work and light hatching for shading. ")
        append("High contrast and no grey wash, so it engraves cleanly with a laser. ")
        append("Keep the subject, pose, proportions and framing exactly as in the photo. ")
        append("No paper texture, no border, no frame, no signature, no text. ")
        if (removeBackground) append("Draw only the main subject on a completely blank pure white background. ")
        if (letterboxed) append("The photo sits on a white canvas with white margins; leave the margins blank. ")
        if (extra.isNotBlank()) append(extra.trim())
    }.trim()
}
