cmake_minimum_required(VERSION 3.22.1)
project("hebigat_audio" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)
FetchContent_Declare(
    oboe
    URL https://github.com/google/oboe/archive/refs/tags/1.9.3.tar.gz
)
FetchContent_MakeAvailable(oboe)

find_library(log-lib log)
find_library(android-lib android)

add_library(hebigat_audio SHARED
    native_audio_engine.cpp
    NativeAudioEngine.cpp
    OboeAudioSink.cpp
    FFmpegDecoder.cpp
    UsbDacSink.cpp
    PeqFilterBank.cpp
)

target_include_directories(hebigat_audio PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# Optional prebuilt FFmpeg detection under app/src/main/cpp/third_party/ffmpeg/${ANDROID_ABI}
set(FFMPEG_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/ffmpeg/${ANDROID_ABI}")
if(EXISTS "${FFMPEG_ROOT}/include/libavformat/avformat.h" AND EXISTS "${FFMPEG_ROOT}/lib/libavformat.so")
    message(STATUS "Hebigat Audio: Linking prebuilt FFmpeg from ${FFMPEG_ROOT}")
    target_compile_definitions(hebigat_audio PRIVATE HEBIGAT_HAS_FFMPEG=1)
    target_include_directories(hebigat_audio PRIVATE "${FFMPEG_ROOT}/include")
    target_link_libraries(hebigat_audio
        "${FFMPEG_ROOT}/lib/libavformat.so"
        "${FFMPEG_ROOT}/lib/libavcodec.so"
        "${FFMPEG_ROOT}/lib/libavutil.so"
        "${FFMPEG_ROOT}/lib/libswresample.so"
    )
endif()

# Optional prebuilt libusb detection under app/src/main/cpp/third_party/libusb/${ANDROID_ABI}
set(LIBUSB_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/libusb/${ANDROID_ABI}")
if(EXISTS "${LIBUSB_ROOT}/include/libusb-1.0/libusb.h" AND EXISTS "${LIBUSB_ROOT}/lib/libusb1.0.so")
    message(STATUS "Hebigat Audio: Linking prebuilt libusb from ${LIBUSB_ROOT}")
    target_compile_definitions(hebigat_audio PRIVATE HEBIGAT_HAS_LIBUSB=1)
    target_include_directories(hebigat_audio PRIVATE "${LIBUSB_ROOT}/include")
    target_link_libraries(hebigat_audio "${LIBUSB_ROOT}/lib/libusb1.0.so")
endif()

target_link_libraries(hebigat_audio
    oboe
    ${android-lib}
    ${log-lib}
)
