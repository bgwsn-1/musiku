// output_backends.cpp
// Shared AAudio (API 26+) and OpenSL ES (API 24+) playback backends for normal (non-exclusive) output.

#include <jni.h>
#include <aaudio/AAudio.h>
#include <SLES/OpenSLES.h>
#include <SLES/OpenSLES_Android.h>
#include <dlfcn.h>
#include <cstdint>
#include <cstring>
#include <algorithm>
#include <atomic>
#include <mutex>
#include <vector>
#include <android/log.h>

#define TAG "OutputBackends"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

void throwState(JNIEnv *env, const char *message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}

void applyVolumeI16(uint8_t *buf, size_t bytes, float volume) {
    if (volume >= 0.999f) return;
    auto *s = reinterpret_cast<int16_t *>(buf);
    size_t count = bytes / 2;
    if (volume <= 0.0001f) {
        memset(buf, 0, bytes);
        return;
    }
    for (size_t i = 0; i < count; ++i) {
        s[i] = static_cast<int16_t>(s[i] * volume);
    }
}

void applyVolumeFloat(uint8_t *buf, size_t bytes, float volume) {
    if (volume >= 0.999f) return;
    auto *s = reinterpret_cast<float *>(buf);
    size_t count = bytes / 4;
    if (volume <= 0.0001f) {
        memset(buf, 0, bytes);
        return;
    }
    for (size_t i = 0; i < count; ++i) {
        s[i] *= volume;
    }
}

// ============================================================================
// Shared AAudio
// ============================================================================

struct AAudioApi {
    bool ready = false;
    aaudio_result_t (*createBuilder)(AAudioStreamBuilder **) = nullptr;
    void (*setSharingMode)(AAudioStreamBuilder *, aaudio_sharing_mode_t) = nullptr;
    void (*setPerformanceMode)(AAudioStreamBuilder *, aaudio_performance_mode_t) = nullptr;
    void (*setFormat)(AAudioStreamBuilder *, aaudio_format_t) = nullptr;
    void (*setSampleRate)(AAudioStreamBuilder *, int32_t) = nullptr;
    void (*setChannelCount)(AAudioStreamBuilder *, int32_t) = nullptr;
    void (*setDirection)(AAudioStreamBuilder *, aaudio_direction_t) = nullptr;
    void (*setUsage)(AAudioStreamBuilder *, aaudio_usage_t) = nullptr;
    void (*setContentType)(AAudioStreamBuilder *, aaudio_content_type_t) = nullptr;
    void (*setDataCallback)(AAudioStreamBuilder *, AAudioStream_dataCallback, void *) = nullptr;
    void (*setErrorCallback)(AAudioStreamBuilder *, AAudioStream_errorCallback, void *) = nullptr;
    aaudio_result_t (*openStream)(AAudioStreamBuilder *, AAudioStream **) = nullptr;
    aaudio_result_t (*deleteBuilder)(AAudioStreamBuilder *) = nullptr;
    aaudio_result_t (*start)(AAudioStream *) = nullptr;
    aaudio_result_t (*pause)(AAudioStream *) = nullptr;
    aaudio_result_t (*flush)(AAudioStream *) = nullptr;
    aaudio_result_t (*stop)(AAudioStream *) = nullptr;
    aaudio_result_t (*close)(AAudioStream *) = nullptr;
    int32_t (*sampleRate)(AAudioStream *) = nullptr;
    int32_t (*channelCount)(AAudioStream *) = nullptr;
    aaudio_format_t (*format)(AAudioStream *) = nullptr;
    int32_t (*bufferSizeFrames)(AAudioStream *) = nullptr;
};

AAudioApi &aaudioApi() {
    static AAudioApi a;
    static std::once_flag once;
    std::call_once(once, [] {
        void *lib = dlopen("libaaudio.so", RTLD_NOW);
        if (!lib) return;
        auto find = [lib](const char *name) { return dlsym(lib, name); };
        a.createBuilder = reinterpret_cast<decltype(a.createBuilder)>(find("AAudio_createStreamBuilder"));
        a.setSharingMode = reinterpret_cast<decltype(a.setSharingMode)>(find("AAudioStreamBuilder_setSharingMode"));
        a.setPerformanceMode = reinterpret_cast<decltype(a.setPerformanceMode)>(find("AAudioStreamBuilder_setPerformanceMode"));
        a.setFormat = reinterpret_cast<decltype(a.setFormat)>(find("AAudioStreamBuilder_setFormat"));
        a.setSampleRate = reinterpret_cast<decltype(a.setSampleRate)>(find("AAudioStreamBuilder_setSampleRate"));
        a.setChannelCount = reinterpret_cast<decltype(a.setChannelCount)>(find("AAudioStreamBuilder_setChannelCount"));
        a.setDirection = reinterpret_cast<decltype(a.setDirection)>(find("AAudioStreamBuilder_setDirection"));
        a.setUsage = reinterpret_cast<decltype(a.setUsage)>(find("AAudioStreamBuilder_setUsage"));
        a.setContentType = reinterpret_cast<decltype(a.setContentType)>(find("AAudioStreamBuilder_setContentType"));
        a.setDataCallback = reinterpret_cast<decltype(a.setDataCallback)>(find("AAudioStreamBuilder_setDataCallback"));
        a.setErrorCallback = reinterpret_cast<decltype(a.setErrorCallback)>(find("AAudioStreamBuilder_setErrorCallback"));
        a.openStream = reinterpret_cast<decltype(a.openStream)>(find("AAudioStreamBuilder_openStream"));
        a.deleteBuilder = reinterpret_cast<decltype(a.deleteBuilder)>(find("AAudioStreamBuilder_delete"));
        a.start = reinterpret_cast<decltype(a.start)>(find("AAudioStream_requestStart"));
        a.pause = reinterpret_cast<decltype(a.pause)>(find("AAudioStream_requestPause"));
        a.flush = reinterpret_cast<decltype(a.flush)>(find("AAudioStream_requestFlush"));
        a.stop = reinterpret_cast<decltype(a.stop)>(find("AAudioStream_requestStop"));
        a.close = reinterpret_cast<decltype(a.close)>(find("AAudioStream_close"));
        a.sampleRate = reinterpret_cast<decltype(a.sampleRate)>(find("AAudioStream_getSampleRate"));
        a.channelCount = reinterpret_cast<decltype(a.channelCount)>(find("AAudioStream_getChannelCount"));
        a.format = reinterpret_cast<decltype(a.format)>(find("AAudioStream_getFormat"));
        a.bufferSizeFrames = reinterpret_cast<decltype(a.bufferSizeFrames)>(find("AAudioStream_getBufferSizeInFrames"));
        a.ready = a.createBuilder && a.setSharingMode && a.setPerformanceMode && a.setFormat && a.setSampleRate &&
                  a.setChannelCount && a.setDirection && a.setDataCallback && a.openStream && a.deleteBuilder &&
                  a.start && a.pause && a.flush && a.stop && a.close && a.sampleRate && a.channelCount && a.format;
    });
    return a;
}

struct SharedAAudio {
    AAudioStream *stream = nullptr;
    size_t frameBytes = 4;
    bool isFloat = false;
    std::mutex lock;
    std::vector<uint8_t> ring;
    size_t ringStart = 0, ringSize = 0;
    uint64_t played = 0;
    bool playing = false;
    std::atomic<float> volume{1.0f};
    std::atomic<bool> lost{false};
};

aaudio_data_callback_result_t onAAudioData(AAudioStream *, void *user, void *audio, int32_t frames) {
    auto *s = static_cast<SharedAAudio *>(user);
    size_t want = static_cast<size_t>(frames) * s->frameBytes;
    size_t got = 0;
    auto *out = static_cast<uint8_t *>(audio);
    if (s->lock.try_lock()) {
        if (s->playing) {
            got = (std::min(want, s->ringSize) / s->frameBytes) * s->frameBytes;
            size_t first = std::min(got, s->ring.size() - s->ringStart);
            memcpy(out, s->ring.data() + s->ringStart, first);
            memcpy(out + first, s->ring.data(), got - first);
            s->ringStart = (s->ringStart + got) % s->ring.size();
            s->ringSize -= got;
            s->played += got / s->frameBytes;
        }
        s->lock.unlock();
    }
    if (got > 0) {
        float vol = s->volume.load(std::memory_order_relaxed);
        if (s->isFloat) applyVolumeFloat(out, got, vol);
        else applyVolumeI16(out, got, vol);
    }
    if (want > got) memset(out + got, 0, want - got);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void onAAudioError(AAudioStream *, void *user, aaudio_result_t) {
    static_cast<SharedAAudio *>(user)->lost = true;
}

SharedAAudio *aaudioOf(jlong handle) { return reinterpret_cast<SharedAAudio *>(handle); }

// ============================================================================
// OpenSL ES
// ============================================================================

struct OpenSlApi {
    bool ready = false;
    SLresult (*slCreateEngine)(SLObjectItf *, SLuint32, const SLEngineOption *, SLuint32, const SLInterfaceID *, const SLboolean *) = nullptr;
    SLInterfaceID iidEngine = nullptr;
    SLInterfaceID iidPlay = nullptr;
    SLInterfaceID iidBufferQueue = nullptr;
};

OpenSlApi &openslApi() {
    static OpenSlApi o;
    static std::once_flag once;
    std::call_once(once, [] {
        void *lib = dlopen("libOpenSLES.so", RTLD_NOW);
        if (!lib) return;
        o.slCreateEngine = reinterpret_cast<decltype(o.slCreateEngine)>(dlsym(lib, "slCreateEngine"));
        auto *pEngine = reinterpret_cast<SLInterfaceID *>(dlsym(lib, "SL_IID_ENGINE"));
        auto *pPlay = reinterpret_cast<SLInterfaceID *>(dlsym(lib, "SL_IID_PLAY"));
        auto *pBq = reinterpret_cast<SLInterfaceID *>(dlsym(lib, "SL_IID_ANDROIDSIMPLEBUFFERQUEUE"));
        if (pEngine) o.iidEngine = *pEngine;
        if (pPlay) o.iidPlay = *pPlay;
        if (pBq) o.iidBufferQueue = *pBq;
        o.ready = o.slCreateEngine && o.iidEngine && o.iidPlay && o.iidBufferQueue;
    });
    return o;
}

struct OpenSlOutput {
    SLObjectItf engineObj = nullptr;
    SLEngineItf engine = nullptr;
    SLObjectItf outputMixObj = nullptr;
    SLObjectItf playerObj = nullptr;
    SLPlayItf play = nullptr;
    SLAndroidSimpleBufferQueueItf bq = nullptr;

    size_t frameBytes = 4;
    size_t periodBytes = 8192;
    std::vector<uint8_t> dmaBuf[2];
    int nextBuf = 0;
    bool primed = false;

    std::mutex lock;
    std::vector<uint8_t> ring;
    size_t ringStart = 0, ringSize = 0;
    uint64_t played = 0;
    bool playing = false;
    std::atomic<float> volume{1.0f};
};

void fillOpenSlPeriod(OpenSlOutput *o, uint8_t *out) {
    size_t want = o->periodBytes;
    size_t got = 0;
    {
        std::lock_guard<std::mutex> guard(o->lock);
        if (o->playing && o->ringSize > 0) {
            got = (std::min(want, o->ringSize) / o->frameBytes) * o->frameBytes;
            size_t first = std::min(got, o->ring.size() - o->ringStart);
            memcpy(out, o->ring.data() + o->ringStart, first);
            memcpy(out + first, o->ring.data(), got - first);
            o->ringStart = (o->ringStart + got) % o->ring.size();
            o->ringSize -= got;
            o->played += got / o->frameBytes;
        }
    }
    if (got > 0) {
        applyVolumeI16(out, got, o->volume.load(std::memory_order_relaxed));
    }
    if (want > got) memset(out + got, 0, want - got);
}

void openslCallback(SLAndroidSimpleBufferQueueItf bq, void *user) {
    auto *o = static_cast<OpenSlOutput *>(user);
    int idx = o->nextBuf;
    o->nextBuf = (o->nextBuf + 1) & 1;
    uint8_t *buf = o->dmaBuf[idx].data();
    fillOpenSlPeriod(o, buf);
    (*bq)->Enqueue(bq, buf, static_cast<SLuint32>(o->periodBytes));
}

OpenSlOutput *openslOf(jlong handle) { return reinterpret_cast<OpenSlOutput *>(handle); }

}  // namespace

extern "C" {

// ---- Shared AAudio JNI ----

JNIEXPORT jboolean JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioSupported(JNIEnv *, jobject) {
    return aaudioApi().ready ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioOpen(JNIEnv *env, jobject, jint rate, jint channels, jboolean isFloat) {
    AAudioApi &a = aaudioApi();
    if (!a.ready) {
        throwState(env, "aaudio not available");
        return 0;
    }
    auto *s = new SharedAAudio();
    s->isFloat = isFloat == JNI_TRUE;
    s->frameBytes = static_cast<size_t>(channels) * (s->isFloat ? 4 : 2);

    AAudioStreamBuilder *builder = nullptr;
    if (a.createBuilder(&builder) != AAUDIO_OK || !builder) {
        delete s;
        throwState(env, "aaudio builder failed");
        return 0;
    }
    a.setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    a.setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
    a.setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_NONE);
    a.setFormat(builder, s->isFloat ? AAUDIO_FORMAT_PCM_FLOAT : AAUDIO_FORMAT_PCM_I16);
    a.setSampleRate(builder, rate);
    a.setChannelCount(builder, channels);
    if (a.setUsage) a.setUsage(builder, AAUDIO_USAGE_MEDIA);
    if (a.setContentType) a.setContentType(builder, AAUDIO_CONTENT_TYPE_MUSIC);
    a.setDataCallback(builder, onAAudioData, s);
    if (a.setErrorCallback) a.setErrorCallback(builder, onAAudioError, s);

    aaudio_result_t res = a.openStream(builder, &s->stream);
    a.deleteBuilder(builder);
    if (res != AAUDIO_OK || !s->stream) {
        delete s;
        throwState(env, "aaudio openStream failed");
        return 0;
    }
    if (a.sampleRate(s->stream) != rate || a.channelCount(s->stream) != channels) {
        LOGW("aaudio rate/ch mismatch: asked %d/%d, got %d/%d", rate, channels, a.sampleRate(s->stream), a.channelCount(s->stream));
        a.close(s->stream);
        delete s;
        throwState(env, "aaudio stream rate/channel mismatch");
        return 0;
    }

    s->ring.resize(std::max<size_t>(static_cast<size_t>(rate), 4096) * s->frameBytes);
    if (a.start(s->stream) != AAUDIO_OK) {
        a.close(s->stream);
        delete s;
        throwState(env, "aaudio start failed");
        return 0;
    }
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT jint JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioWrite(JNIEnv *env, jobject, jlong handle, jobject buffer, jint offset, jint size, jfloat volume) {
    SharedAAudio *s = aaudioOf(handle);
    if (s->lost.load()) {
        throwState(env, "aaudio stream lost");
        return 0;
    }
    s->volume.store(volume, std::memory_order_relaxed);
    auto *bytes = static_cast<const uint8_t *>(env->GetDirectBufferAddress(buffer));
    if (!bytes) return 0;
    std::lock_guard<std::mutex> guard(s->lock);
    size_t freeSpace = s->ring.size() - s->ringSize;
    size_t put = (std::min(static_cast<size_t>(size), freeSpace) / s->frameBytes) * s->frameBytes;
    if (put == 0) return 0;
    size_t writePos = (s->ringStart + s->ringSize) % s->ring.size();
    size_t first = std::min(put, s->ring.size() - writePos);
    memcpy(s->ring.data() + writePos, bytes + offset, first);
    memcpy(s->ring.data(), bytes + offset + first, put - first);
    s->ringSize += put;
    return static_cast<jint>(put);
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioPlay(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    std::lock_guard<std::mutex> guard(s->lock);
    s->playing = true;
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioPause(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    std::lock_guard<std::mutex> guard(s->lock);
    s->playing = false;
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioFlush(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    std::lock_guard<std::mutex> guard(s->lock);
    s->ringStart = 0;
    s->ringSize = 0;
    s->played = 0;
}

JNIEXPORT jlong JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioPlayedFrames(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    std::lock_guard<std::mutex> guard(s->lock);
    return static_cast<jlong>(s->played);
}

JNIEXPORT jint JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioLatencyMs(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    if (!s || !s->stream) return 0;
    AAudioApi &a = aaudioApi();
    int32_t rate = a.sampleRate ? a.sampleRate(s->stream) : 0;
    int32_t bufFrames = a.bufferSizeFrames ? a.bufferSizeFrames(s->stream) : 0;
    if (rate <= 0 || bufFrames <= 0) return 0;
    return static_cast<jint>((static_cast<int64_t>(bufFrames) * 1000LL) / rate);
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_aaudioClose(JNIEnv *, jobject, jlong handle) {
    SharedAAudio *s = aaudioOf(handle);
    if (!s) return;
    AAudioApi &a = aaudioApi();
    if (s->stream) {
        a.stop(s->stream);
        a.close(s->stream);
    }
    delete s;
}

// ---- OpenSL ES JNI ----

JNIEXPORT jboolean JNICALL
Java_app_musiku_playback_audio_OutputNative_openslSupported(JNIEnv *, jobject) {
    return openslApi().ready ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_app_musiku_playback_audio_OutputNative_openslOpen(JNIEnv *env, jobject, jint rate, jint channels) {
    OpenSlApi &api = openslApi();
    if (!api.ready) {
        throwState(env, "opensl es not available");
        return 0;
    }
    auto *o = new OpenSlOutput();
    o->frameBytes = static_cast<size_t>(channels) * 2;
    o->periodBytes = 2048 * o->frameBytes;
    o->dmaBuf[0].resize(o->periodBytes, 0);
    o->dmaBuf[1].resize(o->periodBytes, 0);
    o->ring.resize(std::max<size_t>(static_cast<size_t>(rate), 4096) * o->frameBytes);

    if (api.slCreateEngine(&o->engineObj, 0, nullptr, 0, nullptr, nullptr) != SL_RESULT_SUCCESS ||
        (*o->engineObj)->Realize(o->engineObj, SL_BOOLEAN_FALSE) != SL_RESULT_SUCCESS ||
        (*o->engineObj)->GetInterface(o->engineObj, api.iidEngine, &o->engine) != SL_RESULT_SUCCESS) {
        if (o->engineObj) (*o->engineObj)->Destroy(o->engineObj);
        delete o;
        throwState(env, "opensl engine failed");
        return 0;
    }

    if ((*o->engine)->CreateOutputMix(o->engine, &o->outputMixObj, 0, nullptr, nullptr) != SL_RESULT_SUCCESS ||
        (*o->outputMixObj)->Realize(o->outputMixObj, SL_BOOLEAN_FALSE) != SL_RESULT_SUCCESS) {
        (*o->engineObj)->Destroy(o->engineObj);
        delete o;
        throwState(env, "opensl output mix failed");
        return 0;
    }

    SLDataLocator_AndroidSimpleBufferQueue locBufq{SL_DATALOCATOR_ANDROIDSIMPLEBUFFERQUEUE, 2};
    SLuint32 channelMask = channels == 1 ? SL_SPEAKER_FRONT_CENTER : (SL_SPEAKER_FRONT_LEFT | SL_SPEAKER_FRONT_RIGHT);
    SLDataFormat_PCM fmtPcm{
        SL_DATAFORMAT_PCM,
        static_cast<SLuint32>(channels),
        static_cast<SLuint32>(rate) * 1000,
        SL_PCMSAMPLEFORMAT_FIXED_16,
        SL_PCMSAMPLEFORMAT_FIXED_16,
        channelMask,
        SL_BYTEORDER_LITTLEENDIAN,
    };
    SLDataSource audioSrc{&locBufq, &fmtPcm};
    SLDataLocator_OutputMix locOutmix{SL_DATALOCATOR_OUTPUTMIX, o->outputMixObj};
    SLDataSink audioSnk{&locOutmix, nullptr};

    const SLInterfaceID ids[1] = {api.iidBufferQueue};
    const SLboolean req[1] = {SL_BOOLEAN_TRUE};

    if ((*o->engine)->CreateAudioPlayer(o->engine, &o->playerObj, &audioSrc, &audioSnk, 1, ids, req) != SL_RESULT_SUCCESS ||
        (*o->playerObj)->Realize(o->playerObj, SL_BOOLEAN_FALSE) != SL_RESULT_SUCCESS ||
        (*o->playerObj)->GetInterface(o->playerObj, api.iidPlay, &o->play) != SL_RESULT_SUCCESS ||
        (*o->playerObj)->GetInterface(o->playerObj, api.iidBufferQueue, &o->bq) != SL_RESULT_SUCCESS ||
        (*o->bq)->RegisterCallback(o->bq, openslCallback, o) != SL_RESULT_SUCCESS) {
        if (o->playerObj) (*o->playerObj)->Destroy(o->playerObj);
        (*o->outputMixObj)->Destroy(o->outputMixObj);
        (*o->engineObj)->Destroy(o->engineObj);
        delete o;
        throwState(env, "opensl player failed");
        return 0;
    }

    return reinterpret_cast<jlong>(o);
}

JNIEXPORT jint JNICALL
Java_app_musiku_playback_audio_OutputNative_openslWrite(JNIEnv *env, jobject, jlong handle, jobject buffer, jint offset, jint size, jfloat volume) {
    OpenSlOutput *o = openslOf(handle);
    o->volume.store(volume, std::memory_order_relaxed);
    auto *bytes = static_cast<const uint8_t *>(env->GetDirectBufferAddress(buffer));
    if (!bytes) return 0;
    std::lock_guard<std::mutex> guard(o->lock);
    size_t freeSpace = o->ring.size() - o->ringSize;
    size_t put = (std::min(static_cast<size_t>(size), freeSpace) / o->frameBytes) * o->frameBytes;
    if (put == 0) return 0;
    size_t writePos = (o->ringStart + o->ringSize) % o->ring.size();
    size_t first = std::min(put, o->ring.size() - writePos);
    memcpy(o->ring.data() + writePos, bytes + offset, first);
    memcpy(o->ring.data(), bytes + offset + first, put - first);
    o->ringSize += put;
    return static_cast<jint>(put);
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_openslPlay(JNIEnv *, jobject, jlong handle) {
    OpenSlOutput *o = openslOf(handle);
    {
        std::lock_guard<std::mutex> guard(o->lock);
        o->playing = true;
    }
    (*o->play)->SetPlayState(o->play, SL_PLAYSTATE_PLAYING);
    if (!o->primed) {
        o->primed = true;
        for (int i = 0; i < 2; ++i) {
            fillOpenSlPeriod(o, o->dmaBuf[i].data());
            (*o->bq)->Enqueue(o->bq, o->dmaBuf[i].data(), static_cast<SLuint32>(o->periodBytes));
        }
        o->nextBuf = 0;
    }
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_openslPause(JNIEnv *, jobject, jlong handle) {
    OpenSlOutput *o = openslOf(handle);
    {
        std::lock_guard<std::mutex> guard(o->lock);
        o->playing = false;
    }
    (*o->play)->SetPlayState(o->play, SL_PLAYSTATE_PAUSED);
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_openslFlush(JNIEnv *, jobject, jlong handle) {
    OpenSlOutput *o = openslOf(handle);
    (*o->play)->SetPlayState(o->play, SL_PLAYSTATE_PAUSED);
    (*o->bq)->Clear(o->bq);
    std::lock_guard<std::mutex> guard(o->lock);
    o->ringStart = 0;
    o->ringSize = 0;
    o->played = 0;
    o->primed = false;
}

JNIEXPORT jlong JNICALL
Java_app_musiku_playback_audio_OutputNative_openslPlayedFrames(JNIEnv *, jobject, jlong handle) {
    OpenSlOutput *o = openslOf(handle);
    std::lock_guard<std::mutex> guard(o->lock);
    return static_cast<jlong>(o->played);
}

JNIEXPORT void JNICALL
Java_app_musiku_playback_audio_OutputNative_openslClose(JNIEnv *, jobject, jlong handle) {
    OpenSlOutput *o = openslOf(handle);
    if (!o) return;
    if (o->play) (*o->play)->SetPlayState(o->play, SL_PLAYSTATE_STOPPED);
    if (o->bq) (*o->bq)->Clear(o->bq);
    if (o->playerObj) (*o->playerObj)->Destroy(o->playerObj);
    if (o->outputMixObj) (*o->outputMixObj)->Destroy(o->outputMixObj);
    if (o->engineObj) (*o->engineObj)->Destroy(o->engineObj);
    delete o;
}

}  // extern "C"
