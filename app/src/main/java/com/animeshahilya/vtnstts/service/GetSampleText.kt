package com.animeshahilya.vtnstts.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.Engine

class GetSampleText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = intent?.getStringExtra("language")?.lowercase().orEmpty()
        val sample = if (lang == "es" || lang == "spa") {
            "Este es un ejemplo de síntesis de voz en español."
        } else {
            "This is an example of speech synthesis in English."
        }
        val returnData = Intent().apply {
            putExtra(Engine.EXTRA_SAMPLE_TEXT, sample)
        }
        setResult(TextToSpeech.LANG_AVAILABLE, returnData)
        finish()
    }
}
