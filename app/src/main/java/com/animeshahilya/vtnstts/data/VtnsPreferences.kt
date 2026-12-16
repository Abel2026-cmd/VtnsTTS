package com.animeshahilya.vtnstts.data

import android.content.Context
import android.content.SharedPreferences

data class VtnsSettings(
    val selectedVoiceId: String = "",
    val rate: Int = DEFAULT_RATE,
    val pitch: Int = DEFAULT_PITCH,
    val volume: Int = DEFAULT_VOLUME,
    val sentencePauseMs: Int = DEFAULT_SENTENCE_PAUSE_MS,
    val commaPauseMs: Int = DEFAULT_COMMA_PAUSE_MS,
    val emphasis: Int = DEFAULT_EMPHASIS,
    val x64Mode: Boolean = false,
    val useSystemRatePitch: Boolean = true,
) {
    companion object {
        const val DEFAULT_RATE = 100
        const val DEFAULT_PITCH = 100
        const val DEFAULT_VOLUME = 100
        const val DEFAULT_SENTENCE_PAUSE_MS = 687
        const val DEFAULT_COMMA_PAUSE_MS = 200
        const val DEFAULT_EMPHASIS = 0
    }
}

object VtnsPreferences {
    private const val PREFS_NAME = "vtns_tts_prefs"
    private const val KEY_VOICE_ID = "selected_voice_id"
    private const val KEY_RATE = "rate"
    private const val KEY_PITCH = "pitch"
    private const val KEY_VOLUME = "volume"
    private const val KEY_SENTENCE_PAUSE = "sentence_pause_ms"
    private const val KEY_COMMA_PAUSE = "comma_pause_ms"
    private const val KEY_EMPHASIS = "emphasis"
    private const val KEY_X64 = "x64_mode"
    private const val KEY_USE_SYSTEM_RATE_PITCH = "use_system_rate_pitch"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): VtnsSettings {
        val p = prefs(context)
        return VtnsSettings(
            selectedVoiceId = p.getString(KEY_VOICE_ID, "") ?: "",
            rate = p.getInt(KEY_RATE, VtnsSettings.DEFAULT_RATE).coerceIn(50, 400),
            pitch = p.getInt(KEY_PITCH, VtnsSettings.DEFAULT_PITCH).coerceIn(50, 200),
            volume = p.getInt(KEY_VOLUME, VtnsSettings.DEFAULT_VOLUME).coerceIn(0, 500),
            sentencePauseMs = p.getInt(KEY_SENTENCE_PAUSE, VtnsSettings.DEFAULT_SENTENCE_PAUSE_MS).coerceIn(0, 2000),
            commaPauseMs = p.getInt(KEY_COMMA_PAUSE, VtnsSettings.DEFAULT_COMMA_PAUSE_MS).coerceIn(0, 2000),
            emphasis = p.getInt(KEY_EMPHASIS, VtnsSettings.DEFAULT_EMPHASIS).coerceIn(-95, 95),
            x64Mode = p.getBoolean(KEY_X64, false),
            useSystemRatePitch = p.getBoolean(KEY_USE_SYSTEM_RATE_PITCH, true),
        )
    }

    fun save(context: Context, s: VtnsSettings) {
        prefs(context).edit()
            .putString(KEY_VOICE_ID, s.selectedVoiceId)
            .putInt(KEY_RATE, s.rate)
            .putInt(KEY_PITCH, s.pitch)
            .putInt(KEY_VOLUME, s.volume)
            .putInt(KEY_SENTENCE_PAUSE, s.sentencePauseMs)
            .putInt(KEY_COMMA_PAUSE, s.commaPauseMs)
            .putInt(KEY_EMPHASIS, s.emphasis)
            .putBoolean(KEY_X64, s.x64Mode)
            .putBoolean(KEY_USE_SYSTEM_RATE_PITCH, s.useSystemRatePitch)
            .apply()
    }

    fun setSelectedVoiceId(context: Context, voiceId: String) {
        prefs(context).edit().putString(KEY_VOICE_ID, voiceId).apply()
    }
}
