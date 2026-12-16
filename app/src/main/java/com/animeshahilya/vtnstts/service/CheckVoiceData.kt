package com.animeshahilya.vtnstts.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech.Engine
import com.animeshahilya.vtnstts.voices.VoiceRepository

class CheckVoiceData : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val voices = VoiceRepository.listVoices(this)
        val hasEng = voices.any { it.locale.language == "en" }
        val hasSpa = voices.any { it.locale.language == "es" }

        val available = ArrayList<String>()
        val unavailable = ArrayList<String>()

        if (hasEng) {
            available.addAll(listOf("eng-USA", "en-US", "eng", "en"))
        } else {
            unavailable.add("eng-USA")
        }
        if (hasSpa) {
            available.addAll(listOf("spa-USA", "es-US", "spa", "es"))
        } else if (!hasEng) {
            unavailable.add("spa-USA")
        }

        val returnData = Intent().apply {
            putStringArrayListExtra(Engine.EXTRA_AVAILABLE_VOICES, available)
            putStringArrayListExtra(Engine.EXTRA_UNAVAILABLE_VOICES, unavailable)
        }
        val code = if (available.isNotEmpty()) Engine.CHECK_VOICE_DATA_PASS else Engine.CHECK_VOICE_DATA_FAIL
        setResult(code, returnData)
        finish()
    }
}
