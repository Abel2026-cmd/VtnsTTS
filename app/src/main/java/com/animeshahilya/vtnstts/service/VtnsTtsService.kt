package com.animeshahilya.vtnstts.service

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import com.animeshahilya.vtnstts.data.VtnsPreferences
import com.animeshahilya.vtnstts.engine.AudioChunkSink
import com.animeshahilya.vtnstts.engine.VtnsEngineManager
import com.animeshahilya.vtnstts.engine.VtnsNative
import com.animeshahilya.vtnstts.voices.ImportedVoice
import com.animeshahilya.vtnstts.voices.VoiceRepository
import kotlin.math.roundToInt

class VtnsTtsService : TextToSpeechService() {

    @Volatile
    private var stopped = false

    private fun normalizeLang(lang: String?): String? = when (lang?.lowercase()) {
        "en", "eng" -> "en"
        "es", "spa" -> "es"
        else -> null
    }

    private fun normalizeCountry(country: String?): String = when (country?.uppercase()) {
        "US", "USA" -> "USA"
        else -> country.orEmpty().uppercase()
    }

    private fun resolveVoice(
        voices: List<ImportedVoice>,
        requestedVoiceName: String?,
        lang: String?,
        savedVoiceId: String,
    ): ImportedVoice? {
        if (voices.isEmpty()) return null
        if (!requestedVoiceName.isNullOrBlank()) {
            voices.firstOrNull { it.id == requestedVoiceName }?.let { return it }
        }
        val norm = normalizeLang(lang)
        val saved = voices.firstOrNull { it.id == savedVoiceId }
        if (norm == null) {
            return saved ?: voices.first()
        }
        if (saved != null && saved.locale.language == norm) {
            return saved
        }
        return voices.firstOrNull { it.locale.language == norm } ?: saved ?: voices.first()
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val norm = normalizeLang(lang) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        val voices = VoiceRepository.listVoices(this)
        val hasLang = voices.any { it.locale.language == norm }
        if (!hasLang) return TextToSpeech.LANG_MISSING_DATA
        val c = normalizeCountry(country)
        return when {
            c.isEmpty() -> TextToSpeech.LANG_AVAILABLE
            c == "USA" -> if (variant.isNullOrEmpty()) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            else -> TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun onGetLanguage(): Array<String> {
        val settings = VtnsPreferences.load(this)
        val voices = VoiceRepository.listVoices(this)
        val v = resolveVoice(voices, null, null, settings.selectedVoiceId)
        return if (v?.isSpa == true) arrayOf("spa", "USA", "") else arrayOf("eng", "USA", "")
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetVoices(): List<Voice> =
        VoiceRepository.listVoices(this).map { v ->
            Voice(
                v.id,
                v.locale,
                Voice.QUALITY_HIGH,
                Voice.LATENCY_VERY_LOW,
                false,
                emptySet(),
            )
        }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val settings = VtnsPreferences.load(this)
        val voices = VoiceRepository.listVoices(this)
        return resolveVoice(voices, null, lang, settings.selectedVoiceId)?.id
    }

    override fun onIsValidVoiceName(voiceName: String?): Int {
        if (voiceName.isNullOrBlank()) return TextToSpeech.ERROR
        return if (VoiceRepository.listVoices(this).any { it.id == voiceName }) {
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onLoadVoice(voiceName: String?): Int = onIsValidVoiceName(voiceName)

    override fun onStop() {
        stopped = true
    }

    override fun onDestroy() {
        VtnsEngineManager.closeAll()
        super.onDestroy()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val text = request.charSequenceText?.toString().orEmpty()
        val settings = VtnsPreferences.load(this)
        val voices = VoiceRepository.listVoices(this)
        val voice = resolveVoice(voices, request.voiceName, request.language, settings.selectedVoiceId)
        if (voice == null) {
            callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET)
            return
        }

        if (text.isBlank()) {
            callback.start(VtnsNative.SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
            callback.done()
            return
        }

        val effectiveRate = if (settings.useSystemRatePitch) {
            ((settings.rate * request.speechRate) / 100.0).roundToInt().coerceIn(50, 400)
        } else {
            settings.rate.coerceIn(50, 400)
        }
        val effectivePitch = if (settings.useSystemRatePitch) {
            ((settings.pitch * request.pitch) / 100.0).roundToInt().coerceIn(50, 200)
        } else {
            settings.pitch.coerceIn(50, 200)
        }

        callback.start(VtnsNative.SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
        val maxChunkBytes = callback.maxBufferSize.coerceIn(64, 4096)
        try {
            VtnsEngineManager.synthesize(
                voice = voice,
                text = text,
                x64 = settings.x64Mode,
                raw = false,
                pitch = effectivePitch,
                speed = effectiveRate,
                volume = settings.volume,
                sentPause = settings.sentencePauseMs,
                commaPause = settings.commaPauseMs,
                emphasis = settings.emphasis,
                sink = object : AudioChunkSink {
                    override fun onChunk(pcmLeBytes: ByteArray, byteLen: Int): Int {
                        if (stopped) return 1
                        var off = 0
                        while (off < byteLen) {
                            if (stopped) return 1
                            val n = minOf(maxChunkBytes, byteLen - off)
                            val rc = callback.audioAvailable(pcmLeBytes, off, n)
                            if (rc != TextToSpeech.SUCCESS) return 1
                            off += n
                        }
                        return 0
                    }
                },
            )
            callback.done()
        } catch (_: Throwable) {
            callback.error(TextToSpeech.ERROR_SYNTHESIS)
        }
    }
}
