#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <string.h>

typedef int (*vtns_audio_cb)(void *ctx, const int16_t *pcm, size_t n_samples);

extern void vtns_free_str(char *s);
extern char *vtns_scan_voices(const char *root_dir);
extern void *vtns_open(const char *root_dir, const char *voice_dir, int is_spa, char *err_buf, size_t err_cap);
extern void vtns_close(void *handle);
extern int vtns_speak(
    void *handle,
    const uint8_t *text_utf8,
    size_t text_len,
    int x64,
    int raw,
    int pitch,
    int speed,
    int volume,
    int sent_pause,
    int comma_pause,
    int emphasis,
    void *cb_ctx,
    vtns_audio_cb cb,
    char *err_buf,
    size_t err_cap
);

static void throw_state_ex(JNIEnv *env, const char *msg) {
    jclass ex = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (ex != NULL) {
        (*env)->ThrowNew(env, ex, (msg && msg[0]) ? msg : "VoiceText native error");
    }
}

typedef struct {
    JNIEnv *env;
    jobject sink;
    jmethodID on_chunk;
    jbyteArray buf;
    jsize buf_cap_bytes;
} JniAudioCtx;

static int jni_audio_cb(void *ctx_ptr, const int16_t *pcm, size_t n_samples) {
    JniAudioCtx *c = (JniAudioCtx *)ctx_ptr;
    if (n_samples == 0 || c->sink == NULL) {
        return 0;
    }
    JNIEnv *env = c->env;
    size_t offset = 0;
    while (offset < n_samples) {
        size_t chunk_samples = n_samples - offset;
        size_t max_samples = (size_t)(c->buf_cap_bytes / 2);
        if (chunk_samples > max_samples) {
            chunk_samples = max_samples;
        }
        jsize byte_len = (jsize)(chunk_samples * 2);
        (*env)->SetByteArrayRegion(env, c->buf, 0, byte_len, (const jbyte *)(pcm + offset));
        jint rc = (*env)->CallIntMethod(env, c->sink, c->on_chunk, c->buf, byte_len);
        if ((*env)->ExceptionCheck(env) || rc != 0) {
            return 1;
        }
        offset += chunk_samples;
    }
    return 0;
}

JNIEXPORT jstring JNICALL
Java_com_animeshahilya_vtnstts_engine_VtnsNative_nativeScanVoices(JNIEnv *env, jclass clazz, jstring root_dir) {
    (void)clazz;
    if (root_dir == NULL) {
        return (*env)->NewStringUTF(env, "[]");
    }
    const char *root_c = (*env)->GetStringUTFChars(env, root_dir, NULL);
    if (root_c == NULL) {
        return (*env)->NewStringUTF(env, "[]");
    }
    char *json = vtns_scan_voices(root_c);
    (*env)->ReleaseStringUTFChars(env, root_dir, root_c);
    jstring out = (*env)->NewStringUTF(env, json ? json : "[]");
    vtns_free_str(json);
    return out;
}

JNIEXPORT jlong JNICALL
Java_com_animeshahilya_vtnstts_engine_VtnsNative_nativeOpenVoice(
    JNIEnv *env, jclass clazz, jstring root_dir, jstring voice_dir, jboolean is_spa
) {
    (void)clazz;
    const char *root_c = (*env)->GetStringUTFChars(env, root_dir, NULL);
    const char *dir_c = (*env)->GetStringUTFChars(env, voice_dir, NULL);
    if (root_c == NULL || dir_c == NULL) {
        if (root_c != NULL) (*env)->ReleaseStringUTFChars(env, root_dir, root_c);
        if (dir_c != NULL) (*env)->ReleaseStringUTFChars(env, voice_dir, dir_c);
        throw_state_ex(env, "out of memory reading voice path");
        return 0;
    }
    char err[512];
    err[0] = '\0';
    void *h = vtns_open(root_c, dir_c, is_spa ? 1 : 0, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, root_dir, root_c);
    (*env)->ReleaseStringUTFChars(env, voice_dir, dir_c);
    if (h == NULL) {
        throw_state_ex(env, err);
        return 0;
    }
    return (jlong)(intptr_t)h;
}

JNIEXPORT void JNICALL
Java_com_animeshahilya_vtnstts_engine_VtnsNative_nativeCloseVoice(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    if (handle != 0) {
        vtns_close((void *)(intptr_t)handle);
    }
}

JNIEXPORT void JNICALL
Java_com_animeshahilya_vtnstts_engine_VtnsNative_nativeSpeak(
    JNIEnv *env,
    jclass clazz,
    jlong handle,
    jbyteArray text_utf8,
    jboolean x64,
    jboolean raw,
    jint pitch,
    jint speed,
    jint volume,
    jint sent_pause,
    jint comma_pause,
    jint emphasis,
    jobject sink
) {
    (void)clazz;
    if (handle == 0) {
        throw_state_ex(env, "no voice loaded");
        return;
    }
    if (text_utf8 == NULL || sink == NULL) {
        return;
    }
    jsize len = (*env)->GetArrayLength(env, text_utf8);
    if (len <= 0) {
        return;
    }
    jclass sink_cls = (*env)->GetObjectClass(env, sink);
    jmethodID on_chunk = (*env)->GetMethodID(env, sink_cls, "onChunk", "([BI)I");
    (*env)->DeleteLocalRef(env, sink_cls);
    if (on_chunk == NULL) {
        throw_state_ex(env, "missing AudioChunkSink.onChunk");
        return;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, text_utf8, NULL);
    if (bytes == NULL) {
        throw_state_ex(env, "out of memory reading text");
        return;
    }
    const jsize chunk_cap = 4096;
    jbyteArray buf = (*env)->NewByteArray(env, chunk_cap);
    if (buf == NULL) {
        (*env)->ReleaseByteArrayElements(env, text_utf8, bytes, JNI_ABORT);
        throw_state_ex(env, "out of memory allocating audio buffer");
        return;
    }

    JniAudioCtx ctx = {
        .env = env,
        .sink = sink,
        .on_chunk = on_chunk,
        .buf = buf,
        .buf_cap_bytes = chunk_cap,
    };
    char err[512];
    err[0] = '\0';
    int rc = vtns_speak(
        (void *)(intptr_t)handle,
        (const uint8_t *)bytes,
        (size_t)len,
        x64 ? 1 : 0,
        raw ? 1 : 0,
        pitch,
        speed,
        volume,
        sent_pause,
        comma_pause,
        emphasis,
        &ctx,
        jni_audio_cb,
        err,
        sizeof(err)
    );
    (*env)->DeleteLocalRef(env, buf);
    (*env)->ReleaseByteArrayElements(env, text_utf8, bytes, JNI_ABORT);
    if (rc != 0 && !(*env)->ExceptionCheck(env)) {
        throw_state_ex(env, err);
    }
}
