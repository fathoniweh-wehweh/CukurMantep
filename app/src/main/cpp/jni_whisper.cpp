// Jembatan JNI tipis ke whisper.cpp. Tanpa logika bisnis: hanya memuat model,
// menjalankan satu potongan audio, dan membaca segmen hasilnya.
//
// Kotlin: dev.cukurmantep.transcribe.WhisperNative
#include <jni.h>

#include <atomic>
#include <cstdint>
#include <string>

#include "ggml-backend.h"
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

JNIEXPORT void JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeLoadBackends(JNIEnv *env, jclass, jstring dir) {
    const char *path = env->GetStringUTFChars(dir, nullptr);
    if (path == nullptr) return;
    ggml_backend_load_all_from_path(path);
    env->ReleaseStringUTFChars(dir, path);
}

JNIEXPORT jstring JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeSystemInfo(JNIEnv *env, jclass) {
    return env->NewStringUTF(whisper_print_system_info());
}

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
//
// initial_prompt: teks pembuka untuk decoder (boleh kosong atau null = tanpa prompt). Harus ASCII
//   karena dibaca sebagai UTF-8 termodifikasi JNI. Dipasang pada SETIAP jendela 30 detik
//   (carry_initial_prompt), bukan hanya jendela pertama, supaya gaya ejaan/tanda baca konsisten.
// beam_size: <= 1 berarti greedy; >= 2 berarti beam search dengan lebar itu.
JNIEXPORT jint JNICALL
Java_dev_cukurmantep_transcribe_WhisperNative_nativeTranscribe(
    JNIEnv *env, jclass, jlong handle, jfloatArray samples, jint n_samples,
    jstring language, jint n_threads, jstring initial_prompt, jint beam_size) {
    Handle *h = reinterpret_cast<Handle *>(handle);
    if (h == nullptr || h->ctx == nullptr || samples == nullptr || n_samples <= 0) return -1;
    if (env->GetArrayLength(samples) < n_samples) return -1;

    const char *lang = env->GetStringUTFChars(language, nullptr);
    if (lang == nullptr) return -1;
    std::string lang_copy(lang);
    env->ReleaseStringUTFChars(language, lang);

    // Disalin ke std::string: whisper_full membaca pointer ini selama berjalan.
    std::string prompt_copy;
    if (initial_prompt != nullptr) {
        const char *prompt = env->GetStringUTFChars(initial_prompt, nullptr);
        if (prompt == nullptr) return -1;
        prompt_copy.assign(prompt);
        env->ReleaseStringUTFChars(initial_prompt, prompt);
    }

    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    if (data == nullptr) return -1;

    h->abort.store(false, std::memory_order_relaxed);

    const bool use_beam = beam_size > 1;
    whisper_full_params params = whisper_full_default_params(
        use_beam ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    if (use_beam) params.beam_search.beam_size = beam_size;
    params.n_threads = n_threads;
    params.language = lang_copy.c_str();
    params.detect_language = false;
    params.translate = false;
    // no_context hanya mengosongkan konteks di awal panggilan ini (tiap potongan 120 dtk berdiri
    // sendiri). Di dalam satu panggilan, whisper tetap membawa teks jendela sebelumnya.
    params.no_context = true;
    if (!prompt_copy.empty()) {
        params.initial_prompt = prompt_copy.c_str();
        params.carry_initial_prompt = true;
    }
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    // Potongan pendek (kira-kira satu baris subtitle) dengan waktu dari tiap kata,
    // bukan satu kalimat panjang yang waktunya kasar.
    params.token_timestamps = true;
    params.max_len = 42;
    params.split_on_word = true;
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
