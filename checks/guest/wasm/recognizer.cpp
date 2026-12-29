// One instance and one model per dedicated guest worker. No files, threads,
// logging or network services. Terminating the worker releases the whole heap.
#include "whisper.h"
#include <algorithm>
#include <string>

namespace {
whisper_context * model = nullptr;
std::string transcript;
void quiet(ggml_log_level, const char *, void *) {}
}

extern "C" int load_model(void * bytes, size_t size) {
    if (!bytes || model || !size) return 0;
    whisper_log_set(quiet, nullptr);
    ggml_log_set(quiet, nullptr);
    auto options = whisper_context_default_params();
    options.use_gpu = false;
    options.flash_attn = true;
    model = whisper_init_from_buffer_with_params(bytes, size, options);
    return model != nullptr;
}

extern "C" const char * transcribe(const float * samples, int count, int first, int second, int traditional) {
    transcript.clear();
    if (!model || !samples || count < 1600 || count > 15 * WHISPER_SAMPLE_RATE ||
        first < 'a' || first > 'z' || second < 'a' || second > 'z') return nullptr;
    const char language[] = {char(first), char(second), 0};
    if (whisper_lang_id(language) < 0) return nullptr;
    auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = 1;
    p.language = language;
    // Both scripts share a language token. Give a fixed script hint only,
    // never previous speech or a message supplied by the other participant.
    if (first == 'z' && second == 'h') {
        p.initial_prompt = traditional ? "以下是普通話繁體中文。" : "以下是普通话简体中文。";
    }
    p.translate = false;
    p.no_context = true;
    // Let the decoder use the end timestamp to stop, even though the UI
    // only needs text. Tiny can otherwise loop on a short phrase.
    p.no_timestamps = false;
    p.single_segment = true;
    p.print_progress = p.print_realtime = p.print_timestamps = p.print_special = false;
    p.suppress_nst = true;
    p.greedy.best_of = 1;
    p.temperature_inc = 0;
    p.max_tokens = 112;
    // Each encoder position is 20 ms. Keep enough silence after the phrase
    // without paying for a full 30-second window for every short utterance.
    p.audio_ctx = std::max(320, ((count + 319) / 320 + 125 + 31) / 32 * 32);
    if (whisper_full(model, p, samples, count) != 0) return nullptr;
    for (int i = 0; i < whisper_full_n_segments(model); ++i) {
        if (whisper_full_get_segment_no_speech_prob(model, i) < 0.75f) {
            transcript += whisper_full_get_segment_text(model, i);
        }
    }
    return transcript.c_str();
}
