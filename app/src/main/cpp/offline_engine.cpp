#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <memory>
#include <new>
#include <map>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

#include "c-api.h"
#include "whisper.h"

namespace {
struct InferenceSession {
    std::unique_ptr<const SherpaOnnxVoiceActivityDetector, decltype(&SherpaOnnxDestroyVoiceActivityDetector)> vad{nullptr, SherpaOnnxDestroyVoiceActivityDetector};
    std::unique_ptr<whisper_context, decltype(&whisper_free)> whisper{nullptr, whisper_free};
    std::unique_ptr<const SherpaOnnxOnlineRecognizer, decltype(&SherpaOnnxDestroyOnlineRecognizer)>
        online{nullptr, SherpaOnnxDestroyOnlineRecognizer};
    std::unique_ptr<const SherpaOnnxOfflineRecognizer, decltype(&SherpaOnnxDestroyOfflineRecognizer)>
        offline{nullptr, SherpaOnnxDestroyOfflineRecognizer};
    std::unique_ptr<const SherpaOnnxOfflineSpeakerDiarization, decltype(&SherpaOnnxDestroyOfflineSpeakerDiarization)> diarizer{nullptr, SherpaOnnxDestroyOfflineSpeakerDiarization};
    std::unique_ptr<const SherpaOnnxSpeakerEmbeddingExtractor, decltype(&SherpaOnnxDestroySpeakerEmbeddingExtractor)> embedder{nullptr, SherpaOnnxDestroySpeakerEmbeddingExtractor};
};

std::string voice_activity(InferenceSession& session, const char* model, const std::vector<float>& audio) {
    if (!session.vad) {
        SherpaOnnxVadModelConfig config{};
        config.sample_rate = 16000;
        config.provider = "cpu";
        config.num_threads = 1;
        config.silero_vad.model = model;
        config.silero_vad.window_size = 512;
        config.silero_vad.threshold = 0.35f;
        config.silero_vad.min_speech_duration = 0.16f;
        config.silero_vad.min_silence_duration = 0.45f;
        config.silero_vad.max_speech_duration = 30.0f;
        session.vad.reset(SherpaOnnxCreateVoiceActivityDetector(&config, 32.0f));
        if (!session.vad) throw std::runtime_error("Cannot load voice activity model");
    }
    auto* vad = session.vad.get();
    SherpaOnnxVoiceActivityDetectorReset(vad);
    for (size_t start = 0; start < audio.size(); start += 512) {
        const size_t n = std::min<size_t>(512, audio.size() - start);
        if (n == 512) SherpaOnnxVoiceActivityDetectorAcceptWaveform(vad, audio.data() + start, 512);
        else {
            float tail[512]{};
            std::copy_n(audio.data() + start, n, tail);
            SherpaOnnxVoiceActivityDetectorAcceptWaveform(vad, tail, 512);
        }
    }
    SherpaOnnxVoiceActivityDetectorFlush(vad);
    std::ostringstream output;
    while (!SherpaOnnxVoiceActivityDetectorEmpty(vad)) {
        std::unique_ptr<const SherpaOnnxSpeechSegment, decltype(&SherpaOnnxDestroySpeechSegment)> segment(
            SherpaOnnxVoiceActivityDetectorFront(vad), SherpaOnnxDestroySpeechSegment);
        if (!segment) throw std::runtime_error("Cannot read voice activity result");
        output << segment->start << '\t' << (segment->start + segment->n) << '\n';
        SherpaOnnxVoiceActivityDetectorPop(vad);
    }
    return output.str();
}

std::string transcribe(const char* model, const std::vector<float>& audio, int threads, const char* language = "zh",
                       bool (*abort_callback)(void*) = nullptr, void* abort_data = nullptr, InferenceSession* session = nullptr) {
    auto options = whisper_context_default_params();
    options.use_gpu = false;
    InferenceSession temporary;
    auto& context = session ? session->whisper : temporary.whisper;
    if (!context) context.reset(whisper_init_from_file_with_params(model, options));
    if (!context) throw std::runtime_error("Cannot load Whisper model");
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = language;
    params.no_context = true;
    params.n_threads = threads;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.abort_callback = abort_callback;
    params.abort_callback_user_data = abort_data;
    if (whisper_full(context.get(), params, audio.data(), static_cast<int>(audio.size())) != 0) {
        throw std::runtime_error("Whisper inference failed");
    }
    std::ostringstream output;
    for (int index = 0; index < whisper_full_n_segments(context.get()); ++index) {
        std::string text = whisper_full_get_segment_text(context.get(), index);
        for (char& c : text) if (c == '\n' || c == '\r' || c == '\t') c = ' ';
        output << whisper_full_get_segment_t0(context.get(), index) * 10 << '\t'
               << whisper_full_get_segment_t1(context.get(), index) * 10 << '\t' << text << '\n';
    }
    return output.str();
}

// Sherpa token times are local to this input range, not the original recording.
std::string sherpa_segment(const char* text, const float* times, const float* durations,
                           int count, int64_t duration_ms) {
    if (!text || !*text || duration_ms <= 0) return {};
    int64_t start = duration_ms, end = 0;
    for (int i = 0; times && i < count; ++i) {
        const float time = times[i];
        if (!std::isfinite(time) || time < 0 || time * 1000.0 >= duration_ms) continue;
        float length = durations ? durations[i] : 0.16f;
        if (!std::isfinite(length) || length <= 0) length = 0.16f;
        start = std::min(start, static_cast<int64_t>(time * 1000.0));
        end = std::max(end, static_cast<int64_t>(
            std::min<double>((static_cast<double>(time) + length) * 1000.0, duration_ms)));
    }
    if (start >= end) { start = 0; end = duration_ms; }
    std::string clean(text);
    for (char& c : clean) if (c == '\n' || c == '\r' || c == '\t') c = ' ';
    return std::to_string(start) + "\t" + std::to_string(end) + "\t" + clean + "\n";
}

std::string sherpa_transcribe(InferenceSession& session, const std::string& kind,
                              const char* model, const char* tokens, const char* decoder,
                              const char* joiner, const char* language, const std::vector<float>& audio,
                              int threads, bool (*cancelled)(void*) = nullptr, void* cancel_data = nullptr) {
    const auto check_cancelled = [&] {
        if (cancelled && cancelled(cancel_data)) throw std::runtime_error("Transcription cancelled");
    };
    check_cancelled();
    const int64_t duration_ms = audio.size() * 1000 / 16000;
    if (kind == "zipformer") {
        if (!session.online) {
            SherpaOnnxOnlineRecognizerConfig config{};
            config.feat_config.sample_rate = 16000;
            config.feat_config.feature_dim = 80;
            config.model_config.transducer.encoder = model;
            config.model_config.transducer.decoder = decoder;
            config.model_config.transducer.joiner = joiner;
            config.model_config.tokens = tokens;
            config.model_config.num_threads = threads;
            config.model_config.provider = "cpu";
            config.decoding_method = "greedy_search";
            session.online.reset(SherpaOnnxCreateOnlineRecognizer(&config));
        }
        if (!session.online) throw std::runtime_error("Cannot load Zipformer model");
        const auto* recognizer = session.online.get();
        std::unique_ptr<const SherpaOnnxOnlineStream, decltype(&SherpaOnnxDestroyOnlineStream)> stream(
            SherpaOnnxCreateOnlineStream(recognizer), SherpaOnnxDestroyOnlineStream);
        if (!stream) throw std::runtime_error("Cannot create Zipformer stream");
        // Finish the last encoder chunk with the upstream example's tail padding.
        std::vector<float> tail(4800, 0.0f);
        SherpaOnnxOnlineStreamAcceptWaveform(stream.get(), 16000, audio.data(), audio.size());
        SherpaOnnxOnlineStreamAcceptWaveform(stream.get(), 16000, tail.data(), tail.size());
        SherpaOnnxOnlineStreamInputFinished(stream.get());
        while (SherpaOnnxIsOnlineStreamReady(recognizer, stream.get())) {
            check_cancelled();
            SherpaOnnxDecodeOnlineStream(recognizer, stream.get());
        }
        check_cancelled();
        std::unique_ptr<const SherpaOnnxOnlineRecognizerResult, decltype(&SherpaOnnxDestroyOnlineRecognizerResult)>
            result(SherpaOnnxGetOnlineStreamResult(recognizer, stream.get()), SherpaOnnxDestroyOnlineRecognizerResult);
        if (!result) throw std::runtime_error("Cannot read Zipformer result");
        return sherpa_segment(result->text, result->timestamps, nullptr, result->count, duration_ms);
    }
    if (!session.offline) {
        SherpaOnnxOfflineRecognizerConfig config{};
        config.feat_config.sample_rate = 16000;
        config.feat_config.feature_dim = 80;
        config.model_config.tokens = tokens;
        config.model_config.num_threads = threads;
        config.model_config.provider = "cpu";
        config.decoding_method = "greedy_search";
        if (kind == "fire_red_ctc") {
            config.model_config.fire_red_asr_ctc.model = model;
        } else if (kind == "sense_voice") {
            config.model_config.sense_voice.model = model;
            config.model_config.sense_voice.language = language;
            config.model_config.sense_voice.use_itn = 1;
        } else {
            throw std::runtime_error("Unknown sherpa-onnx recognition engine");
        }
        session.offline.reset(SherpaOnnxCreateOfflineRecognizer(&config));
    }
    if (!session.offline) throw std::runtime_error("Cannot load sherpa-onnx model");
    const auto* recognizer = session.offline.get();
    std::unique_ptr<const SherpaOnnxOfflineStream, decltype(&SherpaOnnxDestroyOfflineStream)> stream(
        SherpaOnnxCreateOfflineStream(recognizer), SherpaOnnxDestroyOfflineStream);
    if (!stream) throw std::runtime_error("Cannot create sherpa-onnx stream");
    SherpaOnnxAcceptWaveformOffline(stream.get(), 16000, audio.data(), audio.size());
    check_cancelled();
    SherpaOnnxDecodeOfflineStream(recognizer, stream.get());
    check_cancelled();
    std::unique_ptr<const SherpaOnnxOfflineRecognizerResult, decltype(&SherpaOnnxDestroyOfflineRecognizerResult)>
        result(SherpaOnnxGetOfflineStreamResult(stream.get()), SherpaOnnxDestroyOfflineRecognizerResult);
    if (!result) throw std::runtime_error("Cannot read sherpa-onnx result");
    return sherpa_segment(result->text, result->timestamps, result->durations, result->count, duration_ms);
}

std::string diarize(const char* segmentation, const char* embedding,
                    const std::vector<float>& audio, int threads, int speakers, bool include_voices = false,
                    InferenceSession* session = nullptr) {
    SherpaOnnxOfflineSpeakerDiarizationConfig config{};
    config.segmentation.pyannote.model = segmentation;
    config.segmentation.provider = "cpu";
    config.segmentation.num_threads = threads;
    config.embedding.model = embedding;
    config.embedding.provider = "cpu";
    config.embedding.num_threads = threads;
    config.clustering.num_clusters = speakers;
    config.clustering.threshold = 0.5f;
    config.min_duration_on = 0.25f;
    config.min_duration_off = 0.5f;
    InferenceSession temporary;
    auto& engine = session ? session->diarizer : temporary.diarizer;
    if (!engine) engine.reset(SherpaOnnxCreateOfflineSpeakerDiarization(&config));
    if (!engine) throw std::runtime_error("Cannot load speaker models");
    std::unique_ptr<const SherpaOnnxOfflineSpeakerDiarizationResult, decltype(&SherpaOnnxOfflineSpeakerDiarizationDestroyResult)> result(
        SherpaOnnxOfflineSpeakerDiarizationProcess(engine.get(), audio.data(), static_cast<int>(audio.size())),
        SherpaOnnxOfflineSpeakerDiarizationDestroyResult);
    if (!result) throw std::runtime_error("Speaker diarization failed");
    std::unique_ptr<const SherpaOnnxOfflineSpeakerDiarizationSegment, decltype(&SherpaOnnxOfflineSpeakerDiarizationDestroySegment)> segments(
        SherpaOnnxOfflineSpeakerDiarizationResultSortByStartTime(result.get()), SherpaOnnxOfflineSpeakerDiarizationDestroySegment);
    std::ostringstream output;
    if (!segments) return output.str();
    const int count = SherpaOnnxOfflineSpeakerDiarizationResultGetNumSegments(result.get());
    std::map<int, SherpaOnnxOfflineSpeakerDiarizationSegment> representative;
    for (int i = 0; i < count; ++i) {
        const auto& segment = segments.get()[i];
        output << std::lround(segment.start * 1000) << '\t' << std::lround(segment.end * 1000)
               << '\t' << segment.speaker << '\n';
        if (include_voices && segment.end - segment.start >= 1.0f) {
            auto previous = representative.find(segment.speaker);
            if (previous == representative.end() || segment.end - segment.start > previous->second.end - previous->second.start) {
                representative[segment.speaker] = segment;
            }
        }
    }
    if (!representative.empty()) {
        auto& extractor = session ? session->embedder : temporary.embedder;
        if (!extractor) extractor.reset(SherpaOnnxCreateSpeakerEmbeddingExtractor(&config.embedding));
        if (!extractor) throw std::runtime_error("Cannot load speaker embedding extractor");
        const auto dimension = SherpaOnnxSpeakerEmbeddingExtractorDim(extractor.get());
        for (const auto& entry : representative) {
            const auto& segment = entry.second;
            const int start = std::clamp(static_cast<int>(segment.start * 16000), 0, static_cast<int>(audio.size()));
            const int end = std::clamp(static_cast<int>(segment.end * 16000), start, static_cast<int>(audio.size()));
            const int length = std::min(end - start, 6 * 16000);
            if (length < 16000) continue;
            std::unique_ptr<const SherpaOnnxOnlineStream, decltype(&SherpaOnnxDestroyOnlineStream)> stream(
                SherpaOnnxSpeakerEmbeddingExtractorCreateStream(extractor.get()), SherpaOnnxDestroyOnlineStream);
            if (!stream) continue;
            const int offset = start + (end - start - length) / 2;
            SherpaOnnxOnlineStreamAcceptWaveform(stream.get(), 16000, audio.data() + offset, length);
            SherpaOnnxOnlineStreamInputFinished(stream.get());
            if (!SherpaOnnxSpeakerEmbeddingExtractorIsReady(extractor.get(), stream.get())) continue;
            std::unique_ptr<const float, decltype(&SherpaOnnxSpeakerEmbeddingExtractorDestroyEmbedding)> vector(
                SherpaOnnxSpeakerEmbeddingExtractorComputeEmbedding(extractor.get(), stream.get()),
                SherpaOnnxSpeakerEmbeddingExtractorDestroyEmbedding);
            if (!vector) continue;
            output << "voice\t" << entry.first;
            for (int i = 0; i < dimension; ++i) output << '\t' << vector.get()[i];
            output << '\n';
        }
    }
    return output.str();
}

class JavaPath {
public:
    JavaPath(JNIEnv* env, jstring value) : env_(env), value_(value), bytes_(env->GetStringUTFChars(value, nullptr)) {}
    ~JavaPath() { if (bytes_) env_->ReleaseStringUTFChars(value_, bytes_); }
    const char* get() const { if (!bytes_) throw std::runtime_error("Cannot read model path"); return bytes_; }
private:
    JNIEnv* env_;
    jstring value_;
    const char* bytes_;
};

class CancellationProbe {
public:
    CancellationProbe(JNIEnv* env, jobject supplier) : owner_(env), supplier_(env->NewGlobalRef(supplier)) {
        env->GetJavaVM(&vm_);
        const auto type = env->GetObjectClass(supplier);
        method_ = env->GetMethodID(type, "getAsBoolean", "()Z");
        env->DeleteLocalRef(type);
    }
    ~CancellationProbe() { if (supplier_) owner_->DeleteGlobalRef(supplier_); }

    static bool cancelled(void* data) {
        auto& probe = *static_cast<CancellationProbe*>(data);
        if (!probe.supplier_ || !probe.vm_ || !probe.method_) return true;
        JNIEnv* env = nullptr;
        const auto state = probe.vm_->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
        if (state != JNI_OK && state != JNI_EDETACHED) return true;
        if (state == JNI_EDETACHED && probe.vm_->AttachCurrentThread(&env, nullptr) != JNI_OK) return true;
        const auto result = env->CallBooleanMethod(probe.supplier_, probe.method_);
        const auto failed = env->ExceptionCheck();
        if (state == JNI_EDETACHED) probe.vm_->DetachCurrentThread();
        return result == JNI_TRUE || failed;
    }
private:
    JNIEnv* owner_;
    jobject supplier_;
    JavaVM* vm_ = nullptr;
    jmethodID method_ = nullptr;
};

std::vector<float> read_samples(JNIEnv* env, jfloatArray input) {
    const auto count = env->GetArrayLength(input);
    if (count <= 0 || count > 16000 * 120) throw std::runtime_error("Expected up to 120 seconds of 16 kHz mono audio");
    std::vector<float> audio(count);
    env->GetFloatArrayRegion(input, 0, count, audio.data());
    if (env->ExceptionCheck()) throw std::runtime_error("Cannot read samples");
    return audio;
}

template <typename Run>
jbyteArray result_bytes(JNIEnv* env, Run run) {
    try {
        const auto result = run();
        const auto size = static_cast<jsize>(result.size());
        auto output = env->NewByteArray(size);
        if (output) env->SetByteArrayRegion(output, 0, size, reinterpret_cast<const jbyte*>(result.data()));
        return output;
    } catch (const std::exception& error) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/io/IOException"), error.what());
        return nullptr;
    }
}
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_hushtape_offline_OfflineInference_transcribeNative(
    JNIEnv* env, jobject, jstring model, jfloatArray audio, jint threads, jstring language, jobject cancelled, jlong session) {
    return result_bytes(env, [&] {
        CancellationProbe probe(env, cancelled);
        return transcribe(JavaPath(env, model).get(), read_samples(env, audio), threads, JavaPath(env, language).get(),
                          CancellationProbe::cancelled, &probe, reinterpret_cast<InferenceSession*>(session));
    });
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_hushtape_offline_OfflineInference_sherpaNative(
    JNIEnv* env, jobject, jstring kind, jstring model, jstring tokens, jstring decoder, jstring joiner,
    jstring language, jfloatArray audio, jint threads, jobject cancelled, jlong session) {
    return result_bytes(env, [&] {
        if (!session) throw std::runtime_error("Expected an active inference session");
        CancellationProbe probe(env, cancelled);
        return sherpa_transcribe(*reinterpret_cast<InferenceSession*>(session), JavaPath(env, kind).get(),
            JavaPath(env, model).get(), JavaPath(env, tokens).get(), JavaPath(env, decoder).get(),
            JavaPath(env, joiner).get(), JavaPath(env, language).get(), read_samples(env, audio), threads,
            CancellationProbe::cancelled, &probe);
    });
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_hushtape_offline_OfflineInference_diarizeNative(
    JNIEnv* env, jobject, jstring segmentation, jstring embedding, jfloatArray audio, jint threads, jint speakers) {
    return result_bytes(env, [&] {
        return diarize(JavaPath(env, segmentation).get(), JavaPath(env, embedding).get(), read_samples(env, audio), threads, speakers);
    });
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_hushtape_offline_OfflineInference_diarizeWindowNative(
    JNIEnv* env, jobject, jstring segmentation, jstring embedding, jfloatArray audio, jint threads, jlong session) {
    return result_bytes(env, [&] {
        auto samples = read_samples(env, audio);
        if (samples.size() > 16000 * 10) throw std::runtime_error("Speaker window exceeds Pyannote model window");
        return diarize(JavaPath(env, segmentation).get(), JavaPath(env, embedding).get(), samples, threads, -1, true,
                       reinterpret_cast<InferenceSession*>(session));
    });
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_hushtape_offline_OfflineInference_createSessionNative(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new (std::nothrow) InferenceSession());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_hushtape_offline_OfflineInference_destroySessionNative(JNIEnv*, jobject, jlong session) {
    delete reinterpret_cast<InferenceSession*>(session);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_hushtape_offline_OfflineInference_voiceActivityNative(
    JNIEnv* env, jobject, jstring model, jfloatArray pcm, jlong session) {
    return result_bytes(env, [&] {
        return voice_activity(*reinterpret_cast<InferenceSession*>(session), JavaPath(env, model).get(), read_samples(env, pcm));
    });
}

#ifdef HUSHTAPE_MODEL_PROBE
#include <chrono>
#include <fstream>
#include <iostream>

int main(int argc, char** argv) {
    try {
        if (argc < 5) throw std::runtime_error("Usage: probe transcribe|diarize|zipformer|fire_red_ctc|sense_voice audio.pcm threads model [embedding|tokens] [decoder joiner]");
        std::ifstream input(argv[2], std::ios::binary);
        std::vector<float> audio;
        int16_t sample;
        while (input.read(reinterpret_cast<char*>(&sample), sizeof(sample))) audio.push_back(sample / 32768.0f);
        if (audio.empty()) throw std::runtime_error("Empty audio file");
        const int threads = std::stoi(argv[3]);
        const auto start = std::chrono::steady_clock::now();
        const bool is_diarization = std::strcmp(argv[1], "diarize") == 0;
        if (is_diarization && argc != 6) throw std::runtime_error("Missing embedding model");
        const std::string kind = argv[1];
        if (is_diarization) std::cout << diarize(argv[4], argv[5], audio, threads, -1);
        else if (kind == "transcribe") std::cout << transcribe(argv[4], audio, threads);
        else {
            if (argc != (kind == "zipformer" ? 8 : 6)) throw std::runtime_error("Missing recognizer files");
            InferenceSession session;
            std::cout << sherpa_transcribe(session, kind, argv[4], argv[5],
                argc == 8 ? argv[6] : "", argc == 8 ? argv[7] : "", "auto", audio, threads);
        }
        const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start);
        std::cerr << "ElapsedMs: " << elapsed.count() << '\n';
        std::ifstream status("/proc/self/status");
        for (std::string line; std::getline(status, line);) if (line.rfind("VmHWM:", 0) == 0) std::cerr << line << '\n';
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
#endif
