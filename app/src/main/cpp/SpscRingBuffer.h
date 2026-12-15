#pragma once

#include <atomic>
#include <cstddef>
#include <vector>

namespace hebigat {

/**
 * Lock-free single-producer / single-consumer ring buffer for interleaved PCM samples.
 * Capacity is rounded up to a power of two for fast bitmask indexing in Oboe audio callbacks.
 */
class SpscRingBuffer {
public:
    explicit SpscRingBuffer(size_t requestedCapacity = 131072) {
        size_t cap = 1;
        while (cap < requestedCapacity) {
            cap <<= 1;
        }
        buffer_.assign(cap, 0.0f);
        mask_ = cap - 1;
    }

    size_t write(const float* src, size_t count) {
        const size_t head = writeIdx_.load(std::memory_order_relaxed);
        const size_t tail = readIdx_.load(std::memory_order_acquire);
        const size_t freeSpace = capacity() - (head - tail);
        const size_t toWrite = (count < freeSpace) ? count : freeSpace;

        for (size_t i = 0; i < toWrite; ++i) {
            buffer_[(head + i) & mask_] = src[i];
        }
        writeIdx_.store(head + toWrite, std::memory_order_release);
        return toWrite;
    }

    size_t read(float* dst, size_t count) {
        const size_t tail = readIdx_.load(std::memory_order_relaxed);
        const size_t head = writeIdx_.load(std::memory_order_acquire);
        const size_t available = head - tail;
        const size_t toRead = (count < available) ? count : available;

        for (size_t i = 0; i < toRead; ++i) {
            dst[i] = buffer_[(tail + i) & mask_];
        }
        readIdx_.store(tail + toRead, std::memory_order_release);
        return toRead;
    }

    size_t availableToRead() const {
        const size_t head = writeIdx_.load(std::memory_order_acquire);
        const size_t tail = readIdx_.load(std::memory_order_acquire);
        return head - tail;
    }

    void clear() {
        readIdx_.store(0, std::memory_order_release);
        writeIdx_.store(0, std::memory_order_release);
    }

    size_t capacity() const {
        return buffer_.size();
    }

private:
    std::vector<float> buffer_;
    size_t mask_ = 0;
    std::atomic<size_t> readIdx_{0};
    std::atomic<size_t> writeIdx_{0};
};

}  // namespace hebigat
