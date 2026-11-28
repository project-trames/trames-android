// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <cstdint>
#include <cstddef>
#include <cstdio>

struct Probe { uint32_t schema; uint32_t flags; uint64_t instructions; uint64_t host_page_size; uint64_t guest_page_size; uint64_t native_instructions; };
static_assert(sizeof(Probe) == 40 && alignof(Probe) == 8);
static_assert(offsetof(Probe, instructions) == 8 && offsetof(Probe, native_instructions) == 32);
extern "C" int32_t trames_android_probe(Probe*);

extern "C" JNIEXPORT jstring JNICALL Java_org_trames_android_NativeBridge_cpuProbe(JNIEnv* env, jclass) {
    Probe probe{};
    const int status = trames_android_probe(&probe);
    char report[512];
    std::snprintf(report, sizeof(report), "{\"status\":%d,\"schema\":%u,\"flags\":%u,\"instructions\":%llu,\"host_page_size\":%llu,\"guest_page_size\":%llu,\"native_instructions\":%llu}", status, probe.schema, probe.flags, (unsigned long long)probe.instructions, (unsigned long long)probe.host_page_size, (unsigned long long)probe.guest_page_size, (unsigned long long)probe.native_instructions);
    return env->NewStringUTF(report);
}

#include <string>
#include <cstring>
#include <array>
#include <algorithm>
extern "C" char* trames_android_request(const char*);
extern "C" void trames_android_string_free(char*);
extern "C" size_t trames_android_input(const char*, uint64_t, const uint8_t*, size_t);
extern "C" size_t trames_android_read(const char*, uint64_t, uint8_t*, size_t);

extern "C" JNIEXPORT jbyteArray JNICALL Java_org_trames_android_NativeBridge_nativeRequest(JNIEnv* env, jclass, jbyteArray request) {
    const jsize size = env->GetArrayLength(request);
    std::string json(static_cast<size_t>(size), '\0');
    env->GetByteArrayRegion(request, 0, size, reinterpret_cast<jbyte*>(json.data()));
    if (env->ExceptionCheck()) return nullptr;
    char* reply = trames_android_request(json.c_str());
    const auto length = static_cast<jsize>(std::strlen(reply));
    jbyteArray result = env->NewByteArray(length);
    if (result) env->SetByteArrayRegion(result, 0, length, reinterpret_cast<const jbyte*>(reply));
    trames_android_string_free(reply);
    return result;
}
extern "C" JNIEXPORT jint JNICALL Java_org_trames_android_NativeBridge_terminalInput(JNIEnv* env, jclass, jstring identity, jlong terminal, jbyteArray data) {
    const char* id = env->GetStringUTFChars(identity, nullptr);
    if (!id) return 0;
    jbyte* bytes = env->GetByteArrayElements(data, nullptr);
    size_t count = 0;
    if (bytes) {
        count = trames_android_input(id, static_cast<uint64_t>(terminal), reinterpret_cast<uint8_t*>(bytes), static_cast<size_t>(env->GetArrayLength(data)));
        env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    }
    env->ReleaseStringUTFChars(identity, id);
    return static_cast<jint>(count);
}
extern "C" JNIEXPORT jint JNICALL Java_org_trames_android_NativeBridge_terminalRead(JNIEnv* env, jclass, jstring identity, jlong terminal, jbyteArray data) {
    const char* id = env->GetStringUTFChars(identity, nullptr);
    if (!id) return 0;
    std::array<uint8_t, 65536> buffer;
    const size_t capacity = std::min(buffer.size(), static_cast<size_t>(env->GetArrayLength(data)));
    const size_t count = trames_android_read(id, static_cast<uint64_t>(terminal), buffer.data(), capacity);
    if (count) env->SetByteArrayRegion(data, 0, static_cast<jsize>(count), reinterpret_cast<const jbyte*>(buffer.data()));
    env->ReleaseStringUTFChars(identity, id);
    return static_cast<jint>(count);
}
