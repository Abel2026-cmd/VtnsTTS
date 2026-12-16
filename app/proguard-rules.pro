-keep class com.animeshahilya.vtnstts.engine.VtnsNative {
    *;
}
-keep interface com.animeshahilya.vtnstts.engine.AudioChunkSink {
    public int onChunk(byte[], int);
}
-keepclassmembers class * implements com.animeshahilya.vtnstts.engine.AudioChunkSink {
    public int onChunk(byte[], int);
}
-keep class com.animeshahilya.vtnstts.service.VtnsTtsService {
    *;
}
-keep class com.animeshahilya.vtnstts.service.CheckVoiceData {
    *;
}
-keep class com.animeshahilya.vtnstts.service.GetSampleText {
    *;
}
