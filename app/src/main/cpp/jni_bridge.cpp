// Jembatan JNI untuk kelas net.harimurti.tv.nativelib.NativeEngine
#include <jni.h>
#include <android/bitmap.h>

#include <mutex>
#include <string>
#include <vector>

#include "color_core.h"
#include "engine_core.h"
#include "epg_core.h"
#include "m3u_core.h"
#include "net_core.h"
#include "stream_sniff.h"

#define NT_ENGINE_VERSION "5.0"

#if defined(__aarch64__)
#define NT_ABI "arm64-v8a"
#elif defined(__arm__)
#define NT_ABI "armeabi-v7a"
#elif defined(__x86_64__)
#define NT_ABI "x86_64"
#elif defined(__i386__)
#define NT_ABI "x86"
#else
#define NT_ABI "unknown"
#endif

namespace {

std::mutex g_searchMutex;
std::vector<std::string> g_corpus;  // nama channel yang sudah dinormalisasi

std::mutex g_epgMutex;
nt::EpgStore g_epg;

// Salin Array<String> Java menjadi vector<string> (UTF-8). Elemen null/rusak menjadi string kosong.
std::vector<std::string> toStringVector(JNIEnv *env, jobjectArray array) {
    std::vector<std::string> out;
    if (array == nullptr) return out;
    const jsize count = env->GetArrayLength(array);
    out.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        jstring js = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (js == nullptr) {
            out.emplace_back();
            continue;
        }
        const char *chars = env->GetStringUTFChars(js, nullptr);
        if (chars != nullptr) {
            out.emplace_back(chars);
            env->ReleaseStringUTFChars(js, chars);
        } else {
            out.emplace_back();
        }
        env->DeleteLocalRef(js);
    }
    return out;
}

std::string toStdString(JNIEnv *env, jstring js) {
    std::string out;
    if (js == nullptr) return out;
    const char *chars = env->GetStringUTFChars(js, nullptr);
    if (chars != nullptr) {
        out.assign(chars);
        env->ReleaseStringUTFChars(js, chars);
    }
    return out;
}

jintArray toJIntArray(JNIEnv *env, const std::vector<int> &values) {
    static_assert(sizeof(jint) == sizeof(int), "jint harus 32-bit");
    const jsize size = static_cast<jsize>(values.size());
    jintArray array = env->NewIntArray(size);
    if (array == nullptr) return nullptr;
    if (size > 0) {
        env->SetIntArrayRegion(array, 0, size, reinterpret_cast<const jint *>(values.data()));
    }
    return array;
}

}  // namespace

extern "C" {

// ------------------------------------------------------------------------------------------
// Pencarian fuzzy
// ------------------------------------------------------------------------------------------
JNIEXPORT jint JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeSetCorpus(JNIEnv *env, jclass /*clazz*/,
                                                              jobjectArray names) {
    std::vector<std::string> raw = toStringVector(env, names);
    std::vector<std::string> local;
    local.reserve(raw.size());
    for (const std::string &n : raw) local.push_back(nt::normalize(n));
    std::lock_guard<std::mutex> lock(g_searchMutex);
    g_corpus.swap(local);
    return static_cast<jint>(g_corpus.size());
}

JNIEXPORT jintArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeSearch(JNIEnv *env, jclass /*clazz*/,
                                                           jstring query, jint limit) {
    const std::string queryNorm = nt::normalize(toStdString(env, query));
    std::vector<int> result;
    {
        std::lock_guard<std::mutex> lock(g_searchMutex);
        result = nt::rank(g_corpus, queryNorm);
    }
    if (limit > 0 && result.size() > static_cast<size_t>(limit)) {
        result.resize(static_cast<size_t>(limit));
    }
    return toJIntArray(env, result);
}

// ------------------------------------------------------------------------------------------
// Urutan alami (CH 2 sebelum CH 10)
// ------------------------------------------------------------------------------------------
JNIEXPORT jintArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeNaturalOrder(JNIEnv *env, jclass /*clazz*/,
                                                                 jobjectArray names) {
    const std::vector<std::string> list = toStringVector(env, names);
    return toJIntArray(env, nt::naturalOrder(list));
}

// ------------------------------------------------------------------------------------------
// EPG (XMLTV)
// ------------------------------------------------------------------------------------------
JNIEXPORT void JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgReset(JNIEnv *env, jclass /*clazz*/,
                                                             jobjectArray ids, jobjectArray names,
                                                             jlong nowSec) {
    const std::vector<std::string> wantedIds = toStringVector(env, ids);
    const std::vector<std::string> wantedNames = toStringVector(env, names);
    std::lock_guard<std::mutex> lock(g_epgMutex);
    g_epg.reset(wantedIds, wantedNames, static_cast<int64_t>(nowSec));
}

JNIEXPORT void JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgFeed(JNIEnv *env, jclass /*clazz*/,
                                                            jbyteArray data, jint length) {
    if (data == nullptr || length <= 0) return;
    const jsize total = env->GetArrayLength(data);
    const jsize use = length < total ? length : total;
    std::vector<char> chunk(static_cast<size_t>(use));
    env->GetByteArrayRegion(data, 0, use, reinterpret_cast<jbyte *>(chunk.data()));
    std::lock_guard<std::mutex> lock(g_epgMutex);
    g_epg.feed(chunk.data(), chunk.size());
}

JNIEXPORT jint JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgFinish(JNIEnv * /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_epgMutex);
    return static_cast<jint>(g_epg.finish());
}

// Hasil: 6 string [judulSekarang, mulai, selesai, judulBerikut, mulai, selesai] (detik epoch),
// kosong bila tidak ada. Bagian yang tidak ada diisi string kosong.
JNIEXPORT jobjectArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgQuery(JNIEnv *env, jclass /*clazz*/,
                                                             jstring id, jstring name, jlong nowSec) {
    nt::EpgNowNext r;
    bool found;
    {
        std::lock_guard<std::mutex> lock(g_epgMutex);
        found = g_epg.query(toStdString(env, id), toStdString(env, name),
                            static_cast<int64_t>(nowSec), r);
    }
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    const jsize size = found ? 6 : 0;
    jobjectArray array = env->NewObjectArray(size, stringClass, nullptr);
    if (array == nullptr || !found) return array;

    const std::string values[6] = {
        r.hasNow ? r.now.title : std::string(),
        r.hasNow ? std::to_string(r.now.start) : std::string(),
        r.hasNow ? std::to_string(r.now.stop) : std::string(),
        r.hasNext ? r.next.title : std::string(),
        r.hasNext ? std::to_string(r.next.start) : std::string(),
        r.hasNext ? std::to_string(r.next.stop) : std::string(),
    };
    for (jsize i = 0; i < 6; ++i) {
        jstring js = env->NewStringUTF(values[i].c_str());
        if (js == nullptr) break;
        env->SetObjectArrayElement(array, i, js);
        env->DeleteLocalRef(js);
    }
    return array;
}

// ------------------------------------------------------------------------------------------
// Warna dominan dari Bitmap (ARGB_8888, bukan HARDWARE)
// ------------------------------------------------------------------------------------------
JNIEXPORT jint JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeDominantColor(JNIEnv *env, jclass /*clazz*/,
                                                                  jobject bitmap) {
    if (bitmap == nullptr) return 0;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return 0;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return 0;

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
        pixels == nullptr) {
        return 0;
    }
    const uint32_t color = nt::dominantColor(static_cast<const uint8_t *>(pixels),
                                             static_cast<int>(info.width),
                                             static_cast<int>(info.height),
                                             static_cast<int>(info.stride));
    AndroidBitmap_unlockPixels(env, bitmap);
    return static_cast<jint>(color);
}

// ------------------------------------------------------------------------------------------
// Cek keterjangkauan server
// ------------------------------------------------------------------------------------------
JNIEXPORT jint JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeProbe(JNIEnv *env, jclass /*clazz*/,
                                                          jstring host, jint port, jint timeoutMs) {
    return static_cast<jint>(nt::tcpProbe(toStdString(env, host), static_cast<int>(port),
                                          static_cast<int>(timeoutMs)));
}

// ------------------------------------------------------------------------------------------
// Deteksi jenis stream dari byte awal respons.
// Hasil: [jenis, maskDRM, live(1/0/-1), tinggiMaks, bitrateMaksKbps, jumlahVarian]
// ------------------------------------------------------------------------------------------
JNIEXPORT jintArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeSniff(JNIEnv *env, jclass /*clazz*/,
                                                          jbyteArray data, jint length,
                                                          jboolean truncated) {
    std::vector<unsigned char> bytes;
    if (data != nullptr && length > 0) {
        const jsize total = env->GetArrayLength(data);
        const jsize use = length < total ? length : total;
        bytes.resize(static_cast<size_t>(use));
        env->GetByteArrayRegion(data, 0, use, reinterpret_cast<jbyte *>(bytes.data()));
    }
    const nt::SniffResult r = nt::sniffStream(bytes.data(), bytes.size(), truncated == JNI_TRUE);
    const std::vector<int> out = {r.kind, r.drmMask, r.live, r.maxHeight, r.maxBitrateKbps, r.variants};
    return toJIntArray(env, out);
}

// ------------------------------------------------------------------------------------------
// Parser playlist M3U berkecepatan tinggi. Masukan: byte UTF-8 isi playlist.
// Keluaran: byte UTF-8 (rekaman dipisah \x02, kolom dipisah \x01), atau null jika gagal.
// ------------------------------------------------------------------------------------------
JNIEXPORT jbyteArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeParseM3u(JNIEnv *env, jclass /*clazz*/,
                                                             jbyteArray data, jint length) {
    if (data == nullptr || length <= 0) return nullptr;
    const jsize total = env->GetArrayLength(data);
    const jsize use = length < total ? length : total;
    std::string content;
    try {
        content.resize(static_cast<size_t>(use));
    } catch (...) {
        return nullptr;
    }
    env->GetByteArrayRegion(data, 0, use, reinterpret_cast<jbyte *>(&content[0]));

    std::string out;
    try {
        out = nt::m3u::serialize(nt::m3u::parse(content));
    } catch (...) {
        return nullptr;
    }
    jbyteArray array = env->NewByteArray(static_cast<jsize>(out.size()));
    if (array == nullptr) return nullptr;
    env->SetByteArrayRegion(array, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return array;
}

// ------------------------------------------------------------------------------------------
// Pemeriksaan banyak server sekaligus (multi-thread)
// ------------------------------------------------------------------------------------------
JNIEXPORT jintArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeProbeMany(JNIEnv *env, jclass /*clazz*/,
                                                              jobjectArray hosts, jintArray ports,
                                                              jint timeoutMs, jint workers) {
    const std::vector<std::string> hostList = toStringVector(env, hosts);
    std::vector<int> portList;
    if (ports != nullptr) {
        const jsize n = env->GetArrayLength(ports);
        portList.resize(static_cast<size_t>(n));
        if (n > 0) env->GetIntArrayRegion(ports, 0, n, reinterpret_cast<jint *>(portList.data()));
    }
    return toJIntArray(env, nt::tcpProbeMany(hostList, portList, static_cast<int>(timeoutMs),
                                             static_cast<int>(workers)));
}

// ------------------------------------------------------------------------------------------
// Cari acara pada EPG. Hasil: 5 string per acara [idChannel, judul, mulai, selesai, "1" bila sedang tayang]
// ------------------------------------------------------------------------------------------
JNIEXPORT jobjectArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgSearch(JNIEnv *env, jclass /*clazz*/,
                                                              jstring query, jlong nowSec,
                                                              jlong horizonSec, jint limit) {
    const std::string queryNorm = nt::normalize(toStdString(env, query));
    std::vector<nt::EpgHit> hits;
    {
        std::lock_guard<std::mutex> lock(g_epgMutex);
        hits = g_epg.search(queryNorm, static_cast<int64_t>(nowSec), static_cast<int64_t>(horizonSec),
                            limit > 0 ? static_cast<size_t>(limit) : 0);
    }
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    const jsize size = static_cast<jsize>(hits.size() * 5);
    jobjectArray array = env->NewObjectArray(size, stringClass, nullptr);
    if (array == nullptr) return nullptr;
    jsize at = 0;
    for (const nt::EpgHit &h : hits) {
        const std::string values[5] = {h.channelId, h.prog.title, std::to_string(h.prog.start),
                                       std::to_string(h.prog.stop), h.airing ? "1" : "0"};
        for (int k = 0; k < 5; ++k, ++at) {
            jstring js = env->NewStringUTF(values[k].c_str());
            if (js == nullptr) return array;
            env->SetObjectArrayElement(array, at, js);
            env->DeleteLocalRef(js);
        }
    }
    return array;
}

// ------------------------------------------------------------------------------------------
// Jadwal acara satu channel. Hasil: 4 string per acara [judul, mulai, selesai, "1" bila sedang tayang]
// ------------------------------------------------------------------------------------------
JNIEXPORT jobjectArray JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeEpgSchedule(JNIEnv *env, jclass /*clazz*/,
                                                                jstring id, jstring name,
                                                                jlong nowSec, jint limit) {
    std::vector<nt::EpgProgramme> list;
    {
        std::lock_guard<std::mutex> lock(g_epgMutex);
        list = g_epg.schedule(toStdString(env, id), toStdString(env, name), static_cast<int64_t>(nowSec),
                              limit > 0 ? static_cast<size_t>(limit) : 0);
    }
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    jobjectArray array = env->NewObjectArray(static_cast<jsize>(list.size() * 4), stringClass, nullptr);
    if (array == nullptr) return nullptr;
    jsize at = 0;
    for (const nt::EpgProgramme &p : list) {
        const std::string values[4] = {p.title, std::to_string(p.start), std::to_string(p.stop),
                                       p.start <= static_cast<int64_t>(nowSec) ? "1" : "0"};
        for (int k = 0; k < 4; ++k, ++at) {
            jstring js = env->NewStringUTF(values[k].c_str());
            if (js == nullptr) return array;
            env->SetObjectArrayElement(array, at, js);
            env->DeleteLocalRef(js);
        }
    }
    return array;
}

JNIEXPORT jstring JNICALL
Java_net_harimurti_tv_nativelib_NativeEngine_nativeInfo(JNIEnv *env, jclass /*clazz*/) {
    return env->NewStringUTF("C++17 | engine v" NT_ENGINE_VERSION " | " NT_ABI);
}

}  // extern "C"
