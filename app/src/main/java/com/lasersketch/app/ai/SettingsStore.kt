package com.lasersketch.app.ai

import android.content.Context

/**
 * Stores the OpenAI settings in the app's private storage.
 * A key kept on the device can be extracted from a rooted phone, so use a restricted key with a spend limit,
 * and put your own server in front of the API if you ever distribute this app to other people.
 */
class SettingsStore(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("api_key", "").orEmpty()
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL }
        set(v) = sp.edit().putString("model", v.trim()).apply()

    var quality: String
        get() = sp.getString("quality", "medium").orEmpty()
        set(v) = sp.edit().putString("quality", v).apply()

    var extraPrompt: String
        get() = sp.getString("extra_prompt", "").orEmpty()
        set(v) = sp.edit().putString("extra_prompt", v).apply()

    companion object {
        const val DEFAULT_MODEL = "gpt-image-2"
        val QUALITIES = listOf("low", "medium", "high")
    }
}
