#include "NativeAudioEngine.h"

#include <jni.h>
#include <cstdint>
#include <string>
#include <vector>

namespace {

hebigat::NativeAudioEngine* fromHandle(jlong handle) {
    return reinterpret_cast<hebigat::NativeAudioEngine*>(handle);
}

std::string jstringToStdString(JNIEnv* env, jstring value) {
    if (!value) return "";
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeGetEngineVersion(
    JNIEnv* env,
    jobject /* this */
) {
    hebigat::NativeAudioEngine probe;
    return env->NewStringUTF(probe.versionString().c_str());
}

JNIEXPORT jlong JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeCreate(
    JNIEnv* /* env */,
    jobject /* this */
) {
    auto* engine = new hebigat::NativeAudioEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeDestroy(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle
) {
    delete fromHandle(handle);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeConfigureOutput(
    JNIEnv* env,
    jobject /* this */,
    jlong handle,
    jboolean exclusiveBitPerfect,
    jboolean allowEqInBitPerfect,
    jint preferredDeviceId,
    jstring outputDeviceName
) {
    auto* engine = fromHandle(handle);
    if (!engine) return;
    hebigat::NativeEngineConfig cfg;
    cfg.exclusiveBitPerfect = (exclusiveBitPerfect == JNI_TRUE);
    cfg.allowEqInBitPerfect = (allowEqInBitPerfect == JNI_TRUE);
    cfg.preferredDeviceId = preferredDeviceId;
    cfg.outputDeviceName = jstringToStdString(env, outputDeviceName);
    engine->configure(cfg);
}

JNIEXPORT jboolean JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativePrepareSampleRate(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle,
    jint sampleRateHz,
    jint channelCount,
    jint bitDepth
) {
    auto* engine = fromHandle(handle);
    if (!engine) return JNI_FALSE;
    return engine->prepareOutputForSampleRate(sampleRateHz, channelCount, bitDepth)
        ? JNI_TRUE
        : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeAttachUsbDacFd(
    JNIEnv* env,
    jobject /* this */,
    jlong handle,
    jint fd,
    jstring deviceName
) {
    auto* engine = fromHandle(handle);
    if (!engine) return JNI_FALSE;
    return engine->attachUsbDacFd(fd, jstringToStdString(env, deviceName))
        ? JNI_TRUE
        : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeDetachUsbDac(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (engine) engine->detachUsbDac();
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeConfigurePeq(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle,
    jboolean enabled,
    jdouble preampDb,
    jdouble replayGainDb
) {
    auto* engine = fromHandle(handle);
    if (!engine) return;
    engine->configurePeq(enabled == JNI_TRUE, preampDb, replayGainDb);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeSetPeqBands(
    JNIEnv* env,
    jobject /* this */,
    jlong handle,
    jbooleanArray enabledArr,
    jintArray typeArr,
    jdoubleArray freqArr,
    jdoubleArray gainArr,
    jdoubleArray qArr
) {
    auto* engine = fromHandle(handle);
    if (!engine || !enabledArr || !typeArr || !freqArr || !gainArr || !qArr) return;

    const jsize count = env->GetArrayLength(freqArr);
    std::vector<hebigat::PeqBandSpec> bands;
    bands.reserve(static_cast<size_t>(count));

    jboolean* enPtr = env->GetBooleanArrayElements(enabledArr, nullptr);
    jint* tyPtr = env->GetIntArrayElements(typeArr, nullptr);
    jdouble* frPtr = env->GetDoubleArrayElements(freqArr, nullptr);
    jdouble* gaPtr = env->GetDoubleArrayElements(gainArr, nullptr);
    jdouble* qPtr = env->GetDoubleArrayElements(qArr, nullptr);

    for (jsize i = 0; i < count; ++i) {
        hebigat::PeqBandSpec spec;
        spec.enabled = (enPtr[i] == JNI_TRUE);
        switch (tyPtr[i]) {
            case 1:
                spec.type = hebigat::BiquadType::LOW_SHELF;
                break;
            case 2:
                spec.type = hebigat::BiquadType::HIGH_SHELF;
                break;
            default:
                spec.type = hebigat::BiquadType::PEAKING;
                break;
        }
        spec.frequencyHz = frPtr[i];
        spec.gainDb = gaPtr[i];
        spec.q = qPtr[i];
        bands.push_back(spec);
    }

    env->ReleaseBooleanArrayElements(enabledArr, enPtr, JNI_ABORT);
    env->ReleaseIntArrayElements(typeArr, tyPtr, JNI_ABORT);
    env->ReleaseDoubleArrayElements(freqArr, frPtr, JNI_ABORT);
    env->ReleaseDoubleArrayElements(gainArr, gaPtr, JNI_ABORT);
    env->ReleaseDoubleArrayElements(qArr, qPtr, JNI_ABORT);

    engine->setPeqBands(bands);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeResetPeqState(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (engine) engine->resetPeqState();
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeSetExternalPcmFormat(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle,
    jint sampleRateHz
) {
    auto* engine = fromHandle(handle);
    if (engine) engine->setExternalPcmFormat(sampleRateHz);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeProcessDirectPcm16(
    JNIEnv* env,
    jobject /* this */,
    jlong handle,
    jobject directBuffer,
    jint byteOffset,
    jint frameCount,
    jint channelCount
) {
    auto* engine = fromHandle(handle);
    if (!engine || !directBuffer || frameCount <= 0 || channelCount <= 0) return;
    auto* basePtr = static_cast<uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    if (!basePtr) return;
    auto* samples = reinterpret_cast<int16_t*>(basePtr + byteOffset);
    engine->processExternalPcm16(samples, frameCount, channelCount);
}

JNIEXPORT void JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeProcessDirectFloat(
    JNIEnv* env,
    jobject /* this */,
    jlong handle,
    jobject directBuffer,
    jint byteOffset,
    jint frameCount,
    jint channelCount
) {
    auto* engine = fromHandle(handle);
    if (!engine || !directBuffer || frameCount <= 0 || channelCount <= 0) return;
    auto* basePtr = static_cast<uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    if (!basePtr) return;
    auto* samples = reinterpret_cast<float*>(basePtr + byteOffset);
    engine->processExternalFloat(samples, frameCount, channelCount);
}

JNIEXPORT jint JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeGetHardwareSampleRate(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return engine ? engine->hardwareSampleRateHz() : 0;
}

JNIEXPORT jboolean JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeIsBitPerfectActive(
    JNIEnv* /* env */,
    jobject /* this */,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    return (engine && engine->isBitPerfectActive()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_hebigat_radio_nativeaudio_NativeAudioEngineBridge_nativeGetPipelineSummary(
    JNIEnv* env,
    jobject /* this */,
    jlong handle
) {
    auto* engine = fromHandle(handle);
    if (!engine) return env->NewStringUTF("");
    return env->NewStringUTF(engine->pipelineSummary().c_str());
}

}  // extern "C"
