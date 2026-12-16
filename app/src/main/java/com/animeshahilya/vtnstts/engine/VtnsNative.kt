package com.animeshahilya.vtnstts.engine

interface AudioChunkSink {
    fun onChunk(pcmLeBytes: ByteArray, byteLen: Int): Int
}

object VtnsNative {
    init {
        System.loadLibrary("vtns_core")
        System.loadLibrary("vtns_jni")
    }

    const val SAMPLE_RATE: Int = 16_000

    external fun nativeScanVoices(rootDir: String): String

    external fun nativeOpenVoice(rootDir: String, voiceDir: String, isSpa: Boolean): Long

    external fun nativeCloseVoice(handle: Long)

    external fun nativeSpeak(
        handle: Long,
        textUtf8: ByteArray,
        x64: Boolean,
        raw: Boolean,
        pitch: Int,
        speed: Int,
        volume: Int,
        sentPause: Int,
        commaPause: Int,
        emphasis: Int,
        sink: AudioChunkSink,
    )
}
