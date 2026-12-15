#include "AudioDecoder.h"

#include <android/log.h>
#include <algorithm>
#include <cstring>
#include <fstream>
#include <vector>

#ifdef HEBIGAT_HAS_FFMPEG
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libswresample/swresample.h>
}
#endif

namespace hebigat {

namespace {
constexpr const char* kTag = "HebigatFFmpegDecoder";
}

struct FFmpegDecoder::Impl {
#ifdef HEBIGAT_HAS_FFMPEG
    AVFormatContext* formatCtx = nullptr;
    AVCodecContext* codecCtx = nullptr;
    SwrContext* swrCtx = nullptr;
    AVPacket* packet = nullptr;
    AVFrame* frame = nullptr;
    int audioStreamIndex = -1;
#endif
    // Lightweight native WAV PCM fallback when prebuilt FFmpeg is not bundled
    std::ifstream wavFile;
    int32_t sampleRate = 44100;
    int32_t channels = 2;
    int32_t bitsPerSample = 16;
    std::streampos dataStartOffset = 0;
    bool isOpen = false;
};

FFmpegDecoder::FFmpegDecoder() : impl_(new Impl()) {}

FFmpegDecoder::~FFmpegDecoder() {
    close();
    delete impl_;
    impl_ = nullptr;
}

bool FFmpegDecoder::open(const std::string& uriOrPath, AudioFormatInfo& outFormat) {
    close();
#ifdef HEBIGAT_HAS_FFMPEG
    if (avformat_open_input(&impl_->formatCtx, uriOrPath.c_str(), nullptr, nullptr) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Failed to open input: %s", uriOrPath.c_str());
        return false;
    }
    if (avformat_find_stream_info(impl_->formatCtx, nullptr) < 0) {
        close();
        return false;
    }
    impl_->audioStreamIndex = av_find_best_stream(
        impl_->formatCtx, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0
    );
    if (impl_->audioStreamIndex < 0) {
        close();
        return false;
    }
    AVStream* stream = impl_->formatCtx->streams[impl_->audioStreamIndex];
    const AVCodec* codec = avcodec_find_decoder(stream->codecpar->codec_id);
    if (!codec) {
        close();
        return false;
    }
    impl_->codecCtx = avcodec_alloc_context3(codec);
    avcodec_parameters_to_context(impl_->codecCtx, stream->codecpar);
    if (avcodec_open2(impl_->codecCtx, codec, nullptr) < 0) {
        close();
        return false;
    }
    impl_->packet = av_packet_alloc();
    impl_->frame = av_frame_alloc();

    outFormat.sampleRateHz = impl_->codecCtx->sample_rate;
    outFormat.channelCount = impl_->codecCtx->ch_layout.nb_channels;
    outFormat.bitDepth = std::max(16, impl_->codecCtx->bits_per_raw_sample);
    outFormat.durationMs = (impl_->formatCtx->duration > 0)
        ? (impl_->formatCtx->duration / 1000)
        : 0;
    outFormat.codecName = codec->name ? codec->name : "FFmpeg";

    impl_->sampleRate = outFormat.sampleRateHz;
    impl_->channels = outFormat.channelCount;
    impl_->isOpen = true;
    return true;
#else
    // Native WAV header parser fallback so C++ engine builds & plays PCM WAV without external FFmpeg binaries
    impl_->wavFile.open(uriOrPath, std::ios::binary);
    if (!impl_->wavFile.is_open()) {
        return false;
    }
    char header[44] = {};
    impl_->wavFile.read(header, 44);
    if (impl_->wavFile.gcount() < 44 || std::memcmp(header, "RIFF", 4) != 0 ||
        std::memcmp(header + 8, "WAVE", 4) != 0) {
        impl_->wavFile.close();
        return false;
    }
    uint16_t numChannels = 0;
    uint32_t sampleRate = 0;
    uint16_t bitsPerSample = 0;
    std::memcpy(&numChannels, header + 22, sizeof(numChannels));
    std::memcpy(&sampleRate, header + 24, sizeof(sampleRate));
    std::memcpy(&bitsPerSample, header + 34, sizeof(bitsPerSample));

    impl_->channels = numChannels > 0 ? numChannels : 2;
    impl_->sampleRate = sampleRate > 0 ? static_cast<int32_t>(sampleRate) : 44100;
    impl_->bitsPerSample = bitsPerSample > 0 ? bitsPerSample : 16;
    impl_->dataStartOffset = 44;
    impl_->isOpen = true;

    outFormat.sampleRateHz = impl_->sampleRate;
    outFormat.channelCount = impl_->channels;
    outFormat.bitDepth = impl_->bitsPerSample;
    outFormat.codecName = "Native WAV";
    return true;
#endif
}

int32_t FFmpegDecoder::readInterleavedFloat(float* outBuffer, int32_t maxFrames) {
    if (!impl_->isOpen || !outBuffer || maxFrames <= 0) return 0;
#ifdef HEBIGAT_HAS_FFMPEG
    int32_t totalFramesRead = 0;
    while (totalFramesRead < maxFrames) {
        int recv = avcodec_receive_frame(impl_->codecCtx, impl_->frame);
        if (recv == 0) {
            const int32_t frames = std::min(maxFrames - totalFramesRead, impl_->frame->nb_samples);
            const int32_t channels = std::max(1, impl_->channels);
            for (int32_t f = 0; f < frames; ++f) {
                for (int32_t ch = 0; ch < channels; ++ch) {
                    const float sample = (impl_->frame->format == AV_SAMPLE_FMT_FLTP)
                        ? reinterpret_cast<float*>(impl_->frame->data[ch])[f]
                        : 0.0f;
                    outBuffer[(totalFramesRead + f) * channels + ch] = sample;
                }
            }
            totalFramesRead += frames;
            av_frame_unref(impl_->frame);
            continue;
        }
        if (av_read_frame(impl_->formatCtx, impl_->packet) < 0) {
            break;
        }
        if (impl_->packet->stream_index == impl_->audioStreamIndex) {
            avcodec_send_packet(impl_->codecCtx, impl_->packet);
        }
        av_packet_unref(impl_->packet);
    }
    return totalFramesRead;
#else
    if (impl_->bitsPerSample != 16) return 0;
    const size_t samplesRequested = static_cast<size_t>(maxFrames) * impl_->channels;
    std::vector<int16_t> pcm16(samplesRequested);
    impl_->wavFile.read(
        reinterpret_cast<char*>(pcm16.data()),
        static_cast<std::streamsize>(samplesRequested * sizeof(int16_t))
    );
    const std::streamsize bytesRead = impl_->wavFile.gcount();
    const size_t samplesRead = static_cast<size_t>(bytesRead) / sizeof(int16_t);
    for (size_t i = 0; i < samplesRead; ++i) {
        outBuffer[i] = static_cast<float>(pcm16[i]) / 32768.0f;
    }
    return static_cast<int32_t>(samplesRead / std::max(1, impl_->channels));
#endif
}

bool FFmpegDecoder::seekToMs(int64_t positionMs) {
    if (!impl_->isOpen) return false;
#ifdef HEBIGAT_HAS_FFMPEG
    const int64_t ts = positionMs * 1000;
    if (av_seek_frame(impl_->formatCtx, -1, ts, AVSEEK_FLAG_BACKWARD) >= 0) {
        avcodec_flush_buffers(impl_->codecCtx);
        return true;
    }
    return false;
#else
    const int64_t bytesPerFrame = (impl_->bitsPerSample / 8) * impl_->channels;
    const int64_t targetFrame = (positionMs * impl_->sampleRate) / 1000;
    impl_->wavFile.clear();
    impl_->wavFile.seekg(
        impl_->dataStartOffset + static_cast<std::streamoff>(targetFrame * bytesPerFrame)
    );
    return impl_->wavFile.good();
#endif
}

void FFmpegDecoder::close() {
#ifdef HEBIGAT_HAS_FFMPEG
    if (impl_->swrCtx) {
        swr_free(&impl_->swrCtx);
    }
    if (impl_->frame) {
        av_frame_free(&impl_->frame);
    }
    if (impl_->packet) {
        av_packet_free(&impl_->packet);
    }
    if (impl_->codecCtx) {
        avcodec_free_context(&impl_->codecCtx);
    }
    if (impl_->formatCtx) {
        avformat_close_input(&impl_->formatCtx);
    }
    impl_->audioStreamIndex = -1;
#endif
    if (impl_->wavFile.is_open()) {
        impl_->wavFile.close();
    }
    impl_->isOpen = false;
}

std::string FFmpegDecoder::decoderName() const {
#ifdef HEBIGAT_HAS_FFMPEG
    return "FFmpeg Native";
#else
    return "Native PCM/Oboe";
#endif
}

}  // namespace hebigat
