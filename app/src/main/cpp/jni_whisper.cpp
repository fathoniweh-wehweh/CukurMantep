// Jembatan JNI tipis ke whisper.cpp. Tanpa logika bisnis: hanya memuat model,
// menjalankan satu potongan audio, dan membaca segmen hasilnya.
//
// Kotlin: dev.cukurmantep.transcribe.WhisperNative
#include <jni.h>

#include <atomic>
#include <cstdint>
#include <string>

#include "whisper.h"

namespace {

struct Handle {
    whisper_context *ctx = nullptr;
    std::atomic<bool> abort{false};
};

bool abort_cb(void *user_data) {
    return static_cast<Handle *>(user_data)->abort.load(std::memory_order_relaxed);
}

}  // namespace

extern "C" {

// Mengembalikan 0 jika gagal memuat model.
JNIEXPORT jlong JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeInit(JNIEnv *env, jclass, jstring model_path) {
    const char *path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) return 0;

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(model_path, path);
    if (ctx == nullptr) return 0;

    Handle *h = new Handle();
    h->ctx = ctx;
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT void JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeFree(JNIEnv *, jclass, jlong handle) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    if (h == nullptr) return;
    if (h->ctx != nullptr) whisper_free(h->ctx);
    delete h;
}

// Boleh dipanggil dari thread lain saat nativeTranscribe sedang berjalan.
JNIEXPORT void JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeCancel(JNIEnv *, jclass, jlong handle) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    if (h != nullptr) h->abort.store(true, std::memory_order_relaxed);
}

// Mengembalikan jumlah segmen (>= 0), atau -1 jika gagal, -2 jika dibatalkan.
JNIEXPORT jint JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeTranscribe(
    JNIEnv *env, jclass, jlong handle, jfloatArray samples, jint n_samples,
    jstring language, jint n_threads) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    if (h == nullptr || h->ctx == nullptr || samples == nullptr || n_samples <= 0) return -1;
    if (env->GetArrayLength(samples) < n_samples) return -1;

    const char *lang = env->GetStringUTFChars(language, nullptr);
    if (lang == nullptr) return -1;
    std::string lang_copy(lang);
    env->ReleaseStringUTFChars(language, lang);

    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    if (data == nullptr) return -1;

    h->abort.store(false, std::memory_order_relaxed);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = n_threads;
    params.language = lang_copy.c_str();
    params.detect_language = false;
    params.translate = false;
    params.no_context = true;          // tiap potongan berdiri sendiri
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.abort_callback = abort_cb;
    params.abort_callback_user_data = h;

    int rc = whisper_full(h->ctx, params, data, n_samples);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);

    if (h->abort.load(std::memory_order_relaxed)) return -2;
    if (rc != 0) return -1;
    return whisper_full_n_segments(h->ctx);
}

// Satuan whisper: 10 ms. Dikonversi ke milidetik di sini supaya Kotlin tidak perlu tahu.
JNIEXPORT jlong JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeSegmentStartMs(JNIEnv *, jclass, jlong handle, jint i) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    return static_cast<jlong>(whisper_full_get_segment_t0(h->ctx, i)) * 10;
}

JNIEXPORT jlong JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeSegmentEndMs(JNIEnv *, jclass, jlong handle, jint i) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    return static_cast<jlong>(whisper_full_get_segment_t1(h->ctx, i)) * 10;
}

// Dikembalikan sebagai byte UTF-8 mentah, bukan jstring: Whisper kadang memotong karakter
// multibyte di batas segmen, dan NewStringUTF dengan UTF-8 tidak sah bisa membuat app crash.
// Kotlin yang mendekode (karakter rusak diganti U+FFFD).
JNIEXPORT jbyteArray JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeSegmentText(JNIEnv *env, jclass, jlong handle, jint i) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    const char *text = whisper_full_get_segment_text(h->ctx, i);
    jsize len = text == nullptr ? 0 : static_cast<jsize>(std::char_traits<char>::length(text));
    jbyteArray out = env->NewByteArray(len);
    if (out != nullptr && len > 0) {
        env->SetByteArrayRegion(out, 0, len, reinterpret_cast<const jbyte *>(text));
    }
    return out;
}

}  // extern "C"
