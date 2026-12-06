// the jni half of 3d sims; handles are only ever passed back from StageNative.kt on the playback thread
#include <jni.h>

#include "engine.h"
#include "karaoke.h"

using stage::Engine;
using stage::KaraokeEngine;

namespace {
Engine* engineOf(jlong handle) { return reinterpret_cast<Engine*>(handle); }
KaraokeEngine* karaokeOf(jlong handle) { return reinterpret_cast<KaraokeEngine*>(handle); }
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_app_musiku_eq_stage_StageNative_loadHrtf(JNIEnv* env, jobject, jbyteArray data) {
    jsize size = env->GetArrayLength(data);
    jbyte* bytes = env->GetByteArrayElements(data, nullptr);
    if (bytes == nullptr) return JNI_FALSE;
    bool ok = stage::loadHrtf(reinterpret_cast<const uint8_t*>(bytes), static_cast<size_t>(size));
    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_app_musiku_eq_stage_StageNative_create(JNIEnv*, jobject, jint sampleRate, jint channels) {
    if (sampleRate <= 0 || channels < 2 || channels > 8) return 0;
    return reinterpret_cast<jlong>(new Engine(sampleRate, channels));
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_stage_StageNative_setParams(JNIEnv* env, jobject, jlong handle, jfloatArray params) {
    Engine* engine = engineOf(handle);
    if (engine == nullptr) return;
    jsize count = env->GetArrayLength(params);
    if (count != stage::ParamCount) return;
    float values[stage::ParamCount];
    env->GetFloatArrayRegion(params, 0, count, values);
    engine->setParams(values, count);
}

JNIEXPORT jboolean JNICALL
Java_app_musiku_eq_stage_StageNative_process(JNIEnv* env, jobject, jlong handle, jobject input, jint inputOffset,
                                                       jobject output, jint frames) {
    Engine* engine = engineOf(handle);
    auto* in = static_cast<uint8_t*>(env->GetDirectBufferAddress(input));
    auto* out = static_cast<int16_t*>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || in == nullptr || out == nullptr || frames <= 0) return JNI_TRUE;
    return engine->process(reinterpret_cast<const int16_t*>(in + inputOffset), out, frames) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_stage_StageNative_levels(JNIEnv* env, jobject, jlong handle, jfloatArray out) {
    Engine* engine = engineOf(handle);
    if (engine == nullptr || env->GetArrayLength(out) < stage::KindCount) return;
    float values[stage::KindCount];
    engine->levels(values);
    env->SetFloatArrayRegion(out, 0, stage::KindCount, values);
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_stage_StageNative_clear(JNIEnv*, jobject, jlong handle) {
    if (Engine* engine = engineOf(handle)) engine->clear();
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_stage_StageNative_destroy(JNIEnv*, jobject, jlong handle) {
    delete engineOf(handle);
}

// ---- karaoke vocal remover ---------------------------------------------------------------

JNIEXPORT jlong JNICALL
Java_app_musiku_eq_audio_KaraokeNative_create(JNIEnv*, jobject, jint sampleRate) {
    if (sampleRate <= 0) return 0;
    return reinterpret_cast<jlong>(new KaraokeEngine(sampleRate));
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_audio_KaraokeNative_setParams(JNIEnv*, jobject, jlong handle, jboolean enabled, jfloat vocalLevel) {
    if (KaraokeEngine* k = karaokeOf(handle)) {
        k->setParams(enabled == JNI_TRUE, vocalLevel);
    }
}

JNIEXPORT jboolean JNICALL
Java_app_musiku_eq_audio_KaraokeNative_process(JNIEnv* env, jobject, jlong handle, jobject input, jint inputOffset,
                                               jobject output, jint frames) {
    KaraokeEngine* k = karaokeOf(handle);
    auto* in = static_cast<uint8_t*>(env->GetDirectBufferAddress(input));
    auto* out = static_cast<int16_t*>(env->GetDirectBufferAddress(output));
    if (k == nullptr || in == nullptr || out == nullptr || frames <= 0) return JNI_TRUE;
    return k->process(reinterpret_cast<const int16_t*>(in + inputOffset), out, frames) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_audio_KaraokeNative_clear(JNIEnv*, jobject, jlong handle) {
    if (KaraokeEngine* k = karaokeOf(handle)) k->clear();
}

JNIEXPORT void JNICALL
Java_app_musiku_eq_audio_KaraokeNative_destroy(JNIEnv*, jobject, jlong handle) {
    delete karaokeOf(handle);
}

}
