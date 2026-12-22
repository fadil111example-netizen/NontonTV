// Pendeteksi jenis stream dari byte awal respons (header container / isi manifest).
// Dipakai pemutar untuk memilih parser yang tepat, mengenali DRM, dan memberi diagnosis yang jelas.
// Tanpa dependensi Android/JNI sehingga bisa diuji di komputer biasa.
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <string>

namespace nt {

enum StreamKind {
    KIND_UNKNOWN = 0,
    KIND_HLS = 1,
    KIND_DASH = 2,
    KIND_SMOOTH = 3,
    KIND_MPEGTS = 4,
    KIND_MP4 = 5,
    KIND_FLV = 6,
    KIND_MATROSKA = 7,
    KIND_OGG = 8,
    KIND_MP3 = 9,
    KIND_AAC = 10,
    KIND_WAV = 11,
    KIND_ASF = 12,
    KIND_MPEGPS = 13,
    KIND_CHANNEL_PLAYLIST = 14,
    KIND_HTML = 15,
    KIND_JSON = 16,
    KIND_XML = 17,
    KIND_EMPTY = 18
};

enum DrmBits {
    DRM_WIDEVINE = 1,
    DRM_PLAYREADY = 2,
    DRM_CLEARKEY = 4,
    DRM_FAIRPLAY = 8,    // tidak didukung Android
    DRM_AES128 = 16,     // enkripsi HLS AES-128 (didukung, tanpa lisensi)
    DRM_CENC_OTHER = 32  // terenkripsi CENC tetapi sistemnya tidak dikenali
};

struct SniffResult {
    int kind = KIND_UNKNOWN;
    int drmMask = 0;
    int live = -1;  // 1 = siaran langsung, 0 = VOD, -1 = tidak diketahui
    int maxHeight = 0;
    int maxBitrateKbps = 0;
    int variants = 0;
};

namespace sniff_detail {

inline std::string lowerCopy(const std::string &s) {
    std::string out(s);
    for (char &c : out) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c + 32);
    }
    return out;
}

inline bool startsWith(const std::string &s, const char *prefix) {
    return s.compare(0, std::char_traits<char>::length(prefix), prefix) == 0;
}

inline bool contains(const std::string &s, const char *needle) {
    return s.find(needle) != std::string::npos;
}

// Angka (desimal) yang mengikuti "key" pada posisi from. Mengembalikan -1 jika tidak ada.
inline long parseNumberAfter(const std::string &s, const std::string &key, size_t from, size_t *endPos = nullptr) {
    const size_t p = s.find(key, from);
    if (p == std::string::npos) return -1;
    size_t i = p + key.size();
    long v = 0;
    bool any = false;
    while (i < s.size() && s[i] >= '0' && s[i] <= '9' && v < 100000000L) {
        v = v * 10 + (s[i] - '0');
        any = true;
        ++i;
    }
    if (endPos) *endPos = i;
    return any ? v : -1;
}

// Nilai atribut gaya HLS:  NAME=value  atau  NAME="value"  (nama harus didahului ':' atau ',').
inline bool hlsAttr(const std::string &line, const char *name, std::string &out) {
    const std::string key = std::string(name) + "=";
    size_t pos = 0;
    while ((pos = line.find(key, pos)) != std::string::npos) {
        if (pos > 0 && line[pos - 1] != ':' && line[pos - 1] != ',') {
            pos += key.size();
            continue;
        }
        size_t i = pos + key.size();
        if (i < line.size() && line[i] == '"') {
            const size_t end = line.find('"', i + 1);
            out = line.substr(i + 1, end == std::string::npos ? std::string::npos : end - i - 1);
        } else {
            const size_t end = line.find(',', i);
            out = line.substr(i, end == std::string::npos ? std::string::npos : end - i);
        }
        return true;
    }
    return false;
}

inline int classifyDrmScheme(const std::string &lowerScheme) {
    if (contains(lowerScheme, "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed") || contains(lowerScheme, "widevine"))
        return DRM_WIDEVINE;
    if (contains(lowerScheme, "9a04f079-9840-4286-ab92-e65be0885f95") ||
        contains(lowerScheme, "playready") || contains(lowerScheme, "mspr"))
        return DRM_PLAYREADY;
    if (contains(lowerScheme, "e2719d58-a985-b3c9-781a-b030af78d30e") ||
        contains(lowerScheme, "1077efec-c0b2-4d02-ace3-3c1e52e2fb4b") || contains(lowerScheme, "clearkey"))
        return DRM_CLEARKEY;
    if (contains(lowerScheme, "94ce86fb-07ff-4f43-adb8-93d2fa968ca2") ||
        contains(lowerScheme, "streamingkeydelivery") || contains(lowerScheme, "fairplay"))
        return DRM_FAIRPLAY;
    return 0;
}

inline void analyzeHls(const std::string &text, bool truncated, SniffResult &r) {
    r.kind = KIND_HLS;
    bool hasEnd = false, vod = false, event = false;
    size_t pos = 0;
    while (pos < text.size()) {
        size_t eol = text.find('\n', pos);
        if (eol == std::string::npos) eol = text.size();
        std::string line = text.substr(pos, eol - pos);
        pos = eol + 1;
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty() || line[0] != '#') continue;

        if (startsWith(line, "#EXT-X-STREAM-INF")) {
            ++r.variants;
            const long bw = parseNumberAfter(line, ",BANDWIDTH=", 0);
            const long bw2 = bw >= 0 ? bw : parseNumberAfter(line, ":BANDWIDTH=", 0);
            if (bw2 > 0) r.maxBitrateKbps = std::max<int>(r.maxBitrateKbps, static_cast<int>(bw2 / 1000));
            std::string res;
            if (hlsAttr(line, "RESOLUTION", res)) {
                const size_t x = res.find('x');
                if (x != std::string::npos) {
                    const long h = parseNumberAfter(res, "x", x);
                    if (h > 0) r.maxHeight = std::max<int>(r.maxHeight, static_cast<int>(h));
                }
            }
        } else if (startsWith(line, "#EXT-X-KEY") || startsWith(line, "#EXT-X-SESSION-KEY")) {
            std::string method, keyFormat;
            hlsAttr(line, "METHOD", method);
            hlsAttr(line, "KEYFORMAT", keyFormat);
            const std::string m = lowerCopy(method);
            const int scheme = classifyDrmScheme(lowerCopy(keyFormat));
            if (m == "none") {
                // tanpa enkripsi
            } else if (scheme != 0) {
                r.drmMask |= scheme;
            } else if (m == "aes-128") {
                r.drmMask |= DRM_AES128;
            } else if (!m.empty()) {
                r.drmMask |= DRM_CENC_OTHER;  // SAMPLE-AES / SAMPLE-AES-CTR dengan format tidak dikenali
            }
        } else if (startsWith(line, "#EXT-X-ENDLIST")) {
            hasEnd = true;
        } else if (startsWith(line, "#EXT-X-PLAYLIST-TYPE")) {
            if (contains(line, "VOD")) vod = true;
            if (contains(line, "EVENT")) event = true;
        }
    }
    if (r.variants > 0) r.live = -1;  // master playlist: ditentukan oleh playlist media di dalamnya
    else if (hasEnd || vod) r.live = 0;
    else if (event || !truncated) r.live = 1;
    else r.live = -1;
}

inline void analyzeDash(const std::string &lower, SniffResult &r) {
    r.kind = KIND_DASH;
    if (contains(lower.c_str(), "type=\"dynamic\"")) r.live = 1;
    else if (contains(lower.c_str(), "type=\"static\"")) r.live = 0;

    bool generic = false;
    size_t pos = 0;
    while ((pos = lower.find("<contentprotection", pos)) != std::string::npos) {
        const size_t end = lower.find('>', pos);
        const std::string tag = lower.substr(pos, end == std::string::npos ? std::string::npos : end - pos);
        const size_t s = tag.find("schemeiduri=\"");
        if (s != std::string::npos) {
            const size_t from = s + 13;
            const size_t q = tag.find('"', from);
            const std::string scheme = tag.substr(from, q == std::string::npos ? std::string::npos : q - from);
            const int bit = classifyDrmScheme(scheme);
            if (bit != 0) r.drmMask |= bit;
            else if (contains(scheme, "mp4protection")) generic = true;
            else r.drmMask |= DRM_CENC_OTHER;
        }
        pos += 18;
    }
    if (generic && r.drmMask == 0) r.drmMask |= DRM_CENC_OTHER;

    size_t at = 0;
    while ((at = lower.find(" height=\"", at)) != std::string::npos) {
        const long h = parseNumberAfter(lower, " height=\"", at);
        if (h > 0) r.maxHeight = std::max<int>(r.maxHeight, static_cast<int>(h));
        at += 9;
    }
    at = 0;
    while ((at = lower.find(" bandwidth=\"", at)) != std::string::npos) {
        const long b = parseNumberAfter(lower, " bandwidth=\"", at);
        if (b > 0) r.maxBitrateKbps = std::max<int>(r.maxBitrateKbps, static_cast<int>(b / 1000));
        at += 12;
    }
    at = 0;
    while ((at = lower.find("<representation", at)) != std::string::npos) {
        ++r.variants;
        at += 15;
    }
}

inline void analyzeSmooth(const std::string &lower, SniffResult &r) {
    r.kind = KIND_SMOOTH;
    r.live = contains(lower.c_str(), "islive=\"true\"") ? 1 : 0;
    if (contains(lower.c_str(), "protectionheader")) r.drmMask |= DRM_PLAYREADY;
    size_t at = 0;
    while ((at = lower.find("<qualitylevel", at)) != std::string::npos) {
        ++r.variants;
        at += 13;
    }
    const long h = parseNumberAfter(lower, "maxheight=\"", 0);
    if (h > 0) r.maxHeight = static_cast<int>(h);
}

// Sinkronisasi MPEG-TS: byte 0x47 berulang tiap 188 byte (atau 192 pada M2TS).
inline bool looksLikeTs(const uint8_t *d, size_t n) {
    static const size_t kSizes[2] = {188, 192};
    for (size_t sz : kSizes) {
        const size_t maxOffset = std::min<size_t>(sz - 1, n > sz ? n - 1 : 0);
        for (size_t off = 0; off <= maxOffset; ++off) {
            if (d[off] != 0x47) continue;
            size_t hits = 1;
            for (size_t k = 1; k <= 5; ++k) {
                const size_t idx = off + k * sz;
                if (idx >= n) break;
                if (d[idx] == 0x47) ++hits;
                else { hits = 0; break; }
            }
            if (hits >= 3) return true;
            if (hits == 2 && n < off + 3 * sz) return true;  // data pendek: dua sinkron cukup
        }
    }
    return false;
}

inline bool isMpegAudioFrame(const uint8_t *d, size_t n) {
    if (n < 4 || d[0] != 0xFF || (d[1] & 0xE0) != 0xE0) return false;
    const int version = (d[1] >> 3) & 3;
    const int layer = (d[1] >> 1) & 3;
    const int bitrate = (d[2] >> 4) & 15;
    const int rate = (d[2] >> 2) & 3;
    return version != 1 && layer != 0 && bitrate != 15 && bitrate != 0 && rate != 3;
}

inline bool isAdts(const uint8_t *d, size_t n) {
    return n >= 7 && d[0] == 0xFF && (d[1] & 0xF6) == 0xF0 && ((d[2] >> 2) & 15) < 13;
}

}  // namespace sniff_detail

// data: byte awal respons (idealnya 4-64 KB). truncated: true bila respons lebih panjang dari data.
inline SniffResult sniffStream(const uint8_t *data, size_t len, bool truncated) {
    using namespace sniff_detail;
    SniffResult r;
    if (data == nullptr || len == 0) {
        r.kind = KIND_EMPTY;
        return r;
    }

    // ---- tanda tangan biner ----
    if (len >= 4 && data[0] == 'F' && data[1] == 'L' && data[2] == 'V' && data[3] == 0x01) {
        r.kind = KIND_FLV; return r;
    }
    if (len >= 4 && data[0] == 0x1A && data[1] == 0x45 && data[2] == 0xDF && data[3] == 0xA3) {
        r.kind = KIND_MATROSKA; return r;
    }
    if (len >= 4 && data[0] == 'O' && data[1] == 'g' && data[2] == 'g' && data[3] == 'S') {
        r.kind = KIND_OGG; return r;
    }
    if (len >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F' &&
        data[8] == 'W' && data[9] == 'A' && data[10] == 'V' && data[11] == 'E') {
        r.kind = KIND_WAV; return r;
    }
    if (len >= 8 && data[0] == 0x30 && data[1] == 0x26 && data[2] == 0xB2 && data[3] == 0x75 &&
        data[4] == 0x8E && data[5] == 0x66 && data[6] == 0xCF && data[7] == 0x11) {
        r.kind = KIND_ASF; return r;
    }
    if (len >= 4 && data[0] == 0x00 && data[1] == 0x00 && data[2] == 0x01 && data[3] == 0xBA) {
        r.kind = KIND_MPEGPS; return r;
    }
    if (len >= 8) {
        const char *t = reinterpret_cast<const char *>(data + 4);
        if (std::char_traits<char>::compare(t, "ftyp", 4) == 0 || std::char_traits<char>::compare(t, "styp", 4) == 0 ||
            std::char_traits<char>::compare(t, "moov", 4) == 0 || std::char_traits<char>::compare(t, "moof", 4) == 0 ||
            std::char_traits<char>::compare(t, "mdat", 4) == 0 || std::char_traits<char>::compare(t, "free", 4) == 0 ||
            std::char_traits<char>::compare(t, "wide", 4) == 0) {
            r.kind = KIND_MP4; return r;
        }
    }
    if (len >= 3 && data[0] == 'I' && data[1] == 'D' && data[2] == '3') {
        r.kind = KIND_MP3; return r;
    }
    if (isAdts(data, len)) { r.kind = KIND_AAC; return r; }
    if (isMpegAudioFrame(data, len)) { r.kind = KIND_MP3; return r; }
    if (looksLikeTs(data, len)) { r.kind = KIND_MPEGTS; return r; }

    // ---- teks ----
    size_t start = 0;
    if (len >= 3 && data[0] == 0xEF && data[1] == 0xBB && data[2] == 0xBF) start = 3;
    while (start < len && (data[start] == ' ' || data[start] == '\t' || data[start] == '\r' || data[start] == '\n'))
        ++start;
    if (start >= len) {
        r.kind = KIND_EMPTY;
        return r;
    }

    const size_t textLen = std::min<size_t>(len - start, 64 * 1024);
    const std::string text(reinterpret_cast<const char *>(data + start), textLen);
    const char c = text[0];

    if (c == '#') {
        if (startsWith(text, "#EXTM3U")) {
            if (contains(text, "#EXT-X-")) {
                analyzeHls(text, truncated || (len - start) > textLen, r);
            } else {
                r.kind = KIND_CHANNEL_PLAYLIST;
            }
        }
        return r;
    }
    if (c == '<') {
        const std::string lower = lowerCopy(text);
        if (contains(lower.c_str(), "<mpd")) analyzeDash(lower, r);
        else if (contains(lower.c_str(), "<smoothstreamingmedia")) analyzeSmooth(lower, r);
        else if (contains(lower.substr(0, 2048).c_str(), "<html") ||
                 contains(lower.substr(0, 2048).c_str(), "<!doctype html") ||
                 contains(lower.substr(0, 2048).c_str(), "<body") || contains(lower.substr(0, 2048).c_str(), "<head"))
            r.kind = KIND_HTML;
        else r.kind = KIND_XML;
        return r;
    }
    if (c == '{' || c == '[') {
        r.kind = KIND_JSON;
        return r;
    }
    return r;  // KIND_UNKNOWN
}

}  // namespace nt
