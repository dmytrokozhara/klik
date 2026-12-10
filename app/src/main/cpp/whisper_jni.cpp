// Minimal JNI bridge to whisper.cpp for Klik's offline speech recognition.
#include <jni.h>
#include <string>
#include "whisper.h"
#include "ggml-backend.h"

extern "C" JNIEXPORT jlong JNICALL
Java_com_kozhara_klik_WhisperNative_init(JNIEnv *env, jobject, jstring modelPath, jboolean useGpu) {
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = useGpu;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(modelPath, path);
    return reinterpret_cast<jlong>(ctx);
}

// Returns UTF-8 bytes (not jstring): NewStringUTF can't take 4-byte UTF-8 such as emoji.
static jbyteArray toBytes(JNIEnv *env, const std::string &s) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(s.size()));
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return out;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kozhara_klik_WhisperNative_transcribe(JNIEnv *env, jobject, jlong handle,
                                              jfloatArray samples, jstring language, jint threads,
                                              jint audioCtx) {
    auto *ctx = reinterpret_cast<whisper_context *>(handle);
    if (ctx == nullptr) return toBytes(env, "");

    const char *lang = env->GetStringUTFChars(language, nullptr);
    std::string langCopy(lang);
    env->ReleaseStringUTFChars(language, lang);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = langCopy.c_str();
    params.translate = false;
    params.n_threads = threads;
    params.no_context = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    // 0 = the full 30 s window; smaller = only as much as the speech needs (much faster).
    params.audio_ctx = audioCtx;
    // Short pieces: a single segment avoids repeated lines at the cut.
    params.single_segment = false;

    jsize n = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    int rc = whisper_full(ctx, params, data, n);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    if (rc != 0) return toBytes(env, "");

    std::string text;
    int segments = whisper_full_n_segments(ctx);
    for (int i = 0; i < segments; ++i) {
        text += whisper_full_get_segment_text(ctx, i);
    }
    return toBytes(env, text);
}

extern "C" JNIEXPORT void JNICALL
Java_com_kozhara_klik_WhisperNative_free(JNIEnv *, jobject, jlong handle) {
    auto *ctx = reinterpret_cast<whisper_context *>(handle);
    if (ctx != nullptr) whisper_free(ctx);
}

// GPU devices ggml can see (empty when Whisper was built without Vulkan or there is no usable GPU).
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kozhara_klik_WhisperNative_gpus(JNIEnv *env, jobject) {
    std::string out;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (ggml_backend_dev_type(dev) != GGML_BACKEND_DEVICE_TYPE_GPU) continue;
        if (!out.empty()) out += ", ";
        out += ggml_backend_dev_name(dev);
        out += " (";
        out += ggml_backend_dev_description(dev);
        out += ")";
    }
    return toBytes(env, out);
}
