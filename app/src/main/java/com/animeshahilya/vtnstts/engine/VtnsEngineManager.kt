package com.animeshahilya.vtnstts.engine

import com.animeshahilya.vtnstts.voices.ImportedVoice

/**
 * Keeps at most one native VoiceText engine instance open and synchronizes
 * synthesis calls against that handle so reloads and deletions never race.
 */
object VtnsEngineManager {

    private val lock = Any()
    private var loadedKey: String? = null
    private var handle: Long = 0L

    private fun keyFor(voice: ImportedVoice): String =
        "${voice.id}|${voice.rootPath}|${voice.dirName}|${voice.isSpa}"

    private fun ensureOpenLocked(voice: ImportedVoice): Long {
        val key = keyFor(voice)
        if (handle != 0L && loadedKey == key) {
            return handle
        }
        if (handle != 0L) {
            VtnsNative.nativeCloseVoice(handle)
            handle = 0L
            loadedKey = null
        }
        val opened = VtnsNative.nativeOpenVoice(voice.rootPath, voice.dirName, voice.isSpa)
        handle = opened
        loadedKey = key
        return opened
    }

    fun synthesize(
        voice: ImportedVoice,
        text: String,
        x64: Boolean,
        raw: Boolean,
        pitch: Int,
        speed: Int,
        volume: Int,
        sentPause: Int,
        commaPause: Int,
        emphasis: Int,
        sink: AudioChunkSink,
    ) {
        if (text.isBlank()) return
        val bytes = text.toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            val h = ensureOpenLocked(voice)
            VtnsNative.nativeSpeak(
                handle = h,
                textUtf8 = bytes,
                x64 = x64,
                raw = raw,
                pitch = pitch,
                speed = speed,
                volume = volume,
                sentPause = sentPause,
                commaPause = commaPause,
                emphasis = emphasis,
                sink = sink,
            )
        }
    }

    /** Verifies a newly staged voice install actually loads cleanly before committing. */
    fun probeInstall(rootPath: String, dirName: String, isSpa: Boolean) {
        val h = VtnsNative.nativeOpenVoice(rootPath, dirName, isSpa)
        VtnsNative.nativeCloseVoice(h)
    }

    fun invalidateIfLoadedRoot(rootPath: String) {
        synchronized(lock) {
            if (loadedKey?.contains("|$rootPath|") == true && handle != 0L) {
                VtnsNative.nativeCloseVoice(handle)
                handle = 0L
                loadedKey = null
            }
        }
    }

    fun closeAll() {
        synchronized(lock) {
            if (handle != 0L) {
                VtnsNative.nativeCloseVoice(handle)
                handle = 0L
                loadedKey = null
            }
        }
    }
}
