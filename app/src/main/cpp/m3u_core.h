// Parser playlist M3U/M3U8 (IPTV) berkecepatan tinggi. Padanan dari M3uTool.kt (tahap pembacaan baris),
// tanpa dependensi Android/JNI sehingga bisa diuji di komputer biasa.
//
// Format keluaran (untuk JNI): satu string besar. Rekaman dipisah '\x02', kolom dipisah '\x01'.
//   rekaman pertama : daftar alamat EPG (url-tvg)
//   rekaman berikut : name, group, logo, tvgId, url, drmType, drmKey, userAgent, referer, origin, cookie
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <string>
#include <unordered_set>
#include <utility>
#include <vector>

namespace nt {
namespace m3u {

struct Channel {
    std::string name, group, logo, tvgId, url, drmType, drmKey, userAgent, referer, origin, cookie;
};

struct Result {
    std::vector<std::string> epgUrls;
    std::vector<Channel> channels;
};

// ------------------------------------------------------------------ utilitas teks
inline unsigned char uc(char c) { return static_cast<unsigned char>(c); }

// Panjang karakter spasi (Unicode) yang diawali pada s[i]; 0 jika bukan spasi.
inline size_t wsLenAt(const std::string &s, size_t i) {
    const unsigned char c = uc(s[i]);
    if (c == ' ' || c == '\t' || c == '\n' || c == '\v' || c == '\f' || c == '\r') return 1;
    if (c == 0xC2 && i + 1 < s.size() && uc(s[i + 1]) == 0xA0) return 2;  // NBSP
    if (c == 0xE3 && i + 2 < s.size() && uc(s[i + 1]) == 0x80 && uc(s[i + 2]) == 0x80) return 3;  // U+3000
    if (c == 0xE1 && i + 2 < s.size() && uc(s[i + 1]) == 0x9A && uc(s[i + 2]) == 0x80) return 3;  // U+1680
    if (c == 0xE2 && i + 2 < s.size()) {
        const unsigned char b1 = uc(s[i + 1]), b2 = uc(s[i + 2]);
        if (b1 == 0x80 && ((b2 >= 0x80 && b2 <= 0x8A) || b2 == 0xA8 || b2 == 0xA9 || b2 == 0xAF)) return 3;
        if (b1 == 0x81 && b2 == 0x9F) return 3;  // U+205F
    }
    return 0;
}

// Panjang karakter spasi yang berakhir tepat sebelum posisi end.
inline size_t wsLenBefore(const std::string &s, size_t end) {
    for (size_t len = 1; len <= 3 && len <= end; ++len) {
        const size_t start = end - len;
        if (wsLenAt(s, start) == len) return len;
    }
    return 0;
}

inline std::string trim(const std::string &s) {
    size_t b = 0, e = s.size();
    while (b < e) {
        const size_t n = wsLenAt(s, b);
        if (n == 0) break;
        b += n;
    }
    while (e > b) {
        const size_t n = wsLenBefore(s, e);
        if (n == 0) break;
        e -= n;
    }
    return s.substr(b, e - b);
}

inline bool isBlank(const std::string &s) { return trim(s).empty(); }

inline std::string lowerAscii(std::string s) {
    for (char &c : s) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c + 32);
    }
    return s;
}

inline bool startsWithIC(const std::string &s, const char *prefix) {
    size_t i = 0;
    for (; prefix[i] != 0; ++i) {
        if (i >= s.size()) return false;
        char a = s[i], b = prefix[i];
        if (a >= 'A' && a <= 'Z') a = static_cast<char>(a + 32);
        if (b >= 'A' && b <= 'Z') b = static_cast<char>(b + 32);
        if (a != b) return false;
    }
    return true;
}

inline bool startsWith(const std::string &s, const char *prefix) {
    return s.compare(0, std::char_traits<char>::length(prefix), prefix) == 0;
}

inline bool endsWith(const std::string &s, const char *suffix) {
    const size_t n = std::char_traits<char>::length(suffix);
    return s.size() >= n && s.compare(s.size() - n, n, suffix) == 0;
}

inline bool contains(const std::string &s, const char *needle) { return s.find(needle) != std::string::npos; }

// Kotlin: substringAfter(delimiter, missingDelimiterValue = "")
inline std::string afterFirst(const std::string &s, char d) {
    const size_t p = s.find(d);
    return p == std::string::npos ? std::string() : s.substr(p + 1);
}

// Kotlin: substringBefore(delimiter)  (jika tidak ada -> seluruh string)
inline std::string beforeFirst(const std::string &s, char d) {
    const size_t p = s.find(d);
    return p == std::string::npos ? s : s.substr(0, p);
}

inline bool isHex(char c) {
    return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
}

inline int hexVal(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    return c - 'A' + 10;
}

// Padanan URLDecoder.decode (tanda + -> spasi). Escape rusak -> kembalikan teks asli.
inline std::string decodeIfNeeded(const std::string &v) {
    if (v.find('%') == std::string::npos) return v;
    std::string out;
    out.reserve(v.size());
    for (size_t i = 0; i < v.size(); ++i) {
        if (v[i] == '%') {
            if (i + 2 >= v.size()) return v;
            if (!isHex(v[i + 1]) || !isHex(v[i + 2])) return v;
            out.push_back(static_cast<char>(hexVal(v[i + 1]) * 16 + hexVal(v[i + 2])));
            i += 2;
        } else if (v[i] == '+') {
            out.push_back(' ');
        } else {
            out.push_back(v[i]);
        }
    }
    return out;
}

// ------------------------------------------------------------------ validasi alamat stream
inline bool isWordCh(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
}
inline bool isDigit(char c) { return c >= '0' && c <= '9'; }
inline bool isAlpha(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'); }

inline bool isIpv4(const std::string &h) {
    int groups = 0;
    size_t i = 0;
    while (i < h.size()) {
        size_t j = i;
        while (j < h.size() && isDigit(h[j])) ++j;
        const size_t len = j - i;
        if (len < 1 || len > 3) return false;
        ++groups;
        if (j == h.size()) break;
        if (h[j] != '.') return false;
        i = j + 1;
        if (i >= h.size()) return false;
    }
    return groups == 4;
}

inline bool isDomainHost(const std::string &h) {
    const size_t d = h.rfind('.');
    if (d == std::string::npos || d == 0) return false;
    const size_t len = h.size() - d - 1;
    if (len < 2 || len > 6) return false;
    for (size_t i = d + 1; i < h.size(); ++i) {
        if (!isAlpha(h[i])) return false;
    }
    return true;
}

// Padanan isStreamUrl() pada String.kt:
//   ^(?:https?|rt[m|s]?p)://(?:[\w.-]+\.[a-zA-Z]{2,6}|IPv4)(?::\d+)?(?:/.*)?$     (huruf kecil saja)
//   ^(?:udp|rtp)://@?[\w.\-\[\]:]+(?::\d+)?(?:[/?].*)?$                           (tanpa peduli besar/kecil)
//   file:// dan content://                                                         (tanpa peduli besar/kecil)
inline bool isStreamUrl(const std::string &s) {
    if (startsWithIC(s, "udp://") || startsWithIC(s, "rtp://")) {
        size_t p = 6;
        if (p < s.size() && s[p] == '@') ++p;
        size_t q = p;
        while (q < s.size() && (isWordCh(s[q]) || s[q] == '.' || s[q] == '-' || s[q] == '[' || s[q] == ']' ||
                                s[q] == ':'))
            ++q;
        if (q > p && (q == s.size() || s[q] == '/' || s[q] == '?')) return true;
        // jatuh ke pengecekan umum di bawah (mis. rtp:// berdomain)
    }
    if (startsWithIC(s, "file://") || startsWithIC(s, "content://")) return true;

    static const char *const kSchemes[] = {"http://", "https://", "rtmp://", "rtsp://", "rtp://", "rt|p://"};
    size_t p = 0;
    bool schemeOk = false;
    for (const char *scheme : kSchemes) {
        if (startsWith(s, scheme)) {
            p = std::char_traits<char>::length(scheme);
            schemeOk = true;
            break;
        }
    }
    if (!schemeOk) return false;

    size_t q = p;
    while (q < s.size() && (isWordCh(s[q]) || s[q] == '.' || s[q] == '-')) ++q;
    const std::string host = s.substr(p, q - p);
    if (host.empty() || !(isDomainHost(host) || isIpv4(host))) return false;
    if (q < s.size() && s[q] == ':') {
        size_t r = q + 1;
        while (r < s.size() && isDigit(s[r])) ++r;
        if (r == q + 1) return false;  // ':' tanpa angka
        q = r;
    }
    return q == s.size() || s[q] == '/';
}

// ------------------------------------------------------------------ atribut #EXTINF
// Padanan Regex  ([\w-]+)\s*=\s*"([^"]*)"  (findAll). lastEnd = indeks karakter terakhir kecocokan terakhir.
inline void findAttrs(const std::string &line, std::vector<std::pair<std::string, std::string>> &out,
                      long &lastEnd) {
    size_t i = 0;
    const size_t n = line.size();
    while (i < n) {
        if (!(isWordCh(line[i]) || line[i] == '-')) {
            ++i;
            continue;
        }
        size_t e = i;
        while (e < n && (isWordCh(line[e]) || line[e] == '-')) ++e;
        size_t p = e;
        while (p < n && (line[p] == ' ' || line[p] == '\t' || line[p] == '\n' || line[p] == '\v' ||
                         line[p] == '\f' || line[p] == '\r'))
            ++p;
        bool matched = false;
        if (p < n && line[p] == '=') {
            ++p;
            while (p < n && (line[p] == ' ' || line[p] == '\t' || line[p] == '\n' || line[p] == '\v' ||
                             line[p] == '\f' || line[p] == '\r'))
                ++p;
            if (p < n && line[p] == '"') {
                const size_t close = line.find('"', p + 1);
                if (close != std::string::npos) {
                    out.emplace_back(lowerAscii(line.substr(i, e - i)), line.substr(p + 1, close - p - 1));
                    lastEnd = static_cast<long>(close);
                    i = close + 1;
                    matched = true;
                }
            }
        }
        if (!matched) i = e;
    }
}

inline const std::string *findAttr(const std::vector<std::pair<std::string, std::string>> &attrs,
                                   const char *key) {
    const std::string *found = nullptr;
    for (const auto &kv : attrs) {
        if (kv.first == key) found = &kv.second;  // nilai terakhir menang
    }
    return found;
}

// ------------------------------------------------------------------ state per channel
struct Raw {
    std::string name, group, logo, tvgId, drmType, drmKey, userAgent, referer, origin, cookie;
};

inline void applyHeader(const std::string &key, const std::string &value, Raw &raw, bool override) {
    const std::string k = lowerAscii(key);
    const std::string v = decodeIfNeeded(trim(value));
    if (v.empty()) return;
    if (contains(k, "user-agent")) {
        if (override || raw.userAgent.empty()) raw.userAgent = v;
    } else if (contains(k, "referrer") || contains(k, "referer")) {
        if (override || raw.referer.empty()) raw.referer = v;
    } else if (contains(k, "origin")) {
        if (override || raw.origin.empty()) raw.origin = v;
    } else if (contains(k, "cookie")) {
        if (override || raw.cookie.empty()) raw.cookie = v;
    }
}

// "User-Agent=xxx&Referer=yyy" atau dipisah "|"
inline void readHeaderString(const std::string &text, Raw &raw, bool override) {
    size_t start = 0;
    while (start <= text.size()) {
        size_t end = text.find_first_of("|&", start);
        if (end == std::string::npos) end = text.size();
        const std::string part = text.substr(start, end - start);
        const size_t eq = part.find('=');
        if (eq != std::string::npos) {
            const std::string key = lowerAscii(trim(part.substr(0, eq)));
            const std::string value = trim(part.substr(eq + 1));
            if (!value.empty()) applyHeader(key, value, raw, override);
        }
        if (end >= text.size()) break;
        start = end + 1;
    }
}

// ------------------------------------------------------------------ JSON datar untuk #EXTHTTP
struct JsonCursor {
    const std::string &s;
    size_t i = 0;
    explicit JsonCursor(const std::string &str) : s(str) {}
    void ws() {
        while (i < s.size() && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) ++i;
    }
    bool parseString(std::string &out) {
        if (i >= s.size() || s[i] != '"') return false;
        ++i;
        out.clear();
        while (i < s.size()) {
            const char c = s[i++];
            if (c == '"') return true;
            if (c == '\\') {
                if (i >= s.size()) return false;
                const char e = s[i++];
                switch (e) {
                    case '"': out.push_back('"'); break;
                    case '\\': out.push_back('\\'); break;
                    case '/': out.push_back('/'); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'u': {
                        if (i + 4 > s.size()) return false;
                        unsigned cp = 0;
                        for (int k = 0; k < 4; ++k) {
                            if (!isHex(s[i + k])) return false;
                            cp = cp * 16 + static_cast<unsigned>(hexVal(s[i + k]));
                        }
                        i += 4;
                        if (cp < 0x80) out.push_back(static_cast<char>(cp));
                        else if (cp < 0x800) {
                            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
                            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                        } else {
                            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
                            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
                            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                        }
                        break;
                    }
                    default: return false;
                }
            } else {
                out.push_back(c);
            }
        }
        return false;
    }
    // Lewati satu nilai JSON apa pun. primitive = true jika string/angka/true/false.
    bool skipValue(bool &primitive, std::string *text, int depth = 0) {
        ws();
        if (i >= s.size() || depth > 32) return false;
        const char c = s[i];
        primitive = false;
        if (c == '"') {
            std::string t;
            if (!parseString(t)) return false;
            primitive = true;
            if (text) *text = t;
            return true;
        }
        if (c == '{' || c == '[') {
            const char close = c == '{' ? '}' : ']';
            ++i;
            ws();
            if (i < s.size() && s[i] == close) { ++i; return true; }
            while (true) {
                if (c == '{') {
                    std::string k;
                    ws();
                    if (!parseString(k)) return false;
                    ws();
                    if (i >= s.size() || s[i] != ':') return false;
                    ++i;
                }
                bool p;
                if (!skipValue(p, nullptr, depth + 1)) return false;
                ws();
                if (i < s.size() && s[i] == ',') { ++i; continue; }
                if (i < s.size() && s[i] == close) { ++i; return true; }
                return false;
            }
        }
        // angka / true / false / null
        const size_t start = i;
        while (i < s.size() && s[i] != ',' && s[i] != '}' && s[i] != ']' && s[i] != ' ' && s[i] != '\t' &&
               s[i] != '\n' && s[i] != '\r')
            ++i;
        if (i == start) return false;
        const std::string tok = s.substr(start, i - start);
        if (tok == "null") return true;  // bukan primitif bagi asString
        if (tok == "true" || tok == "false") {
            primitive = true;
            if (text) *text = tok;
            return true;
        }
        for (char ch : tok) {
            if (!(isDigit(ch) || ch == '-' || ch == '+' || ch == '.' || ch == 'e' || ch == 'E')) return false;
        }
        primitive = true;
        if (text) *text = tok;
        return true;
    }
};

inline void readExtHttp(const std::string &line, Raw &raw) {
    const std::string body = afterFirst(line, ':');
    JsonCursor cur(body);
    cur.ws();
    if (cur.i >= body.size() || body[cur.i] != '{') return;
    ++cur.i;
    std::vector<std::pair<std::string, std::string>> entries;
    bool stopped = false;  // ketemu nilai non-primitif: sisanya tidak diterapkan
    cur.ws();
    if (cur.i < body.size() && body[cur.i] == '}') return;
    while (true) {
        std::string key;
        cur.ws();
        if (!cur.parseString(key)) return;  // JSON rusak -> tidak ada yang diterapkan
        cur.ws();
        if (cur.i >= body.size() || body[cur.i] != ':') return;
        ++cur.i;
        bool primitive = false;
        std::string text;
        if (!cur.skipValue(primitive, &text)) return;
        if (!stopped) {
            if (primitive) {
                bool replaced = false;
                for (auto &kv : entries) {
                    if (kv.first == key) { kv.second = text; replaced = true; }
                }
                if (!replaced) entries.emplace_back(key, text);
            } else {
                stopped = true;
            }
        }
        cur.ws();
        if (cur.i < body.size() && body[cur.i] == ',') { ++cur.i; continue; }
        if (cur.i < body.size() && body[cur.i] == '}') break;
        return;
    }
    for (const auto &kv : entries) applyHeader(kv.first, kv.second, raw, true);
}

// ------------------------------------------------------------------ baris direktif
inline void readHeader(const std::string &line, Result &result) {
    std::vector<std::pair<std::string, std::string>> attrs;
    long lastEnd = -1;
    findAttrs(line, attrs, lastEnd);
    for (const auto &kv : attrs) {
        if (kv.first == "url-tvg" || kv.first == "x-tvg-url" || kv.first == "tvg-url") {
            size_t start = 0;
            while (start <= kv.second.size()) {
                size_t end = kv.second.find(',', start);
                if (end == std::string::npos) end = kv.second.size();
                const std::string url = trim(kv.second.substr(start, end - start));
                if (!url.empty() &&
                    std::find(result.epgUrls.begin(), result.epgUrls.end(), url) == result.epgUrls.end())
                    result.epgUrls.push_back(url);
                if (end >= kv.second.size()) break;
                start = end + 1;
            }
        }
    }
}

inline void readInfo(const std::string &line, Raw &raw) {
    std::vector<std::pair<std::string, std::string>> attrs;
    const size_t colon = line.find(':');
    long lastAttrEnd = colon == std::string::npos ? -1L : static_cast<long>(colon);
    findAttrs(line, attrs, lastAttrEnd);

    const size_t from = lastAttrEnd < 0 ? 0 : static_cast<size_t>(lastAttrEnd) + 1;
    const size_t comma = from <= line.size() ? line.find(',', from) : std::string::npos;
    std::string name = comma != std::string::npos ? trim(line.substr(comma + 1)) : std::string();
    if (isBlank(name)) {
        const std::string *tn = findAttr(attrs, "tvg-name");
        name = tn ? trim(*tn) : std::string();
    }
    raw.name = isBlank(name) ? std::string("NO NAME") : name;

    if (const std::string *g = findAttr(attrs, "group-title")) {
        if (!isBlank(*g)) raw.group = trim(*g);
    }

    const std::string *logo = findAttr(attrs, "tvg-logo");
    if (!logo) logo = findAttr(attrs, "tvg-logo-small");
    if (!logo) logo = findAttr(attrs, "logo");
    raw.logo = logo ? *logo : std::string();

    const std::string *id = findAttr(attrs, "tvg-id");
    raw.tvgId = id ? *id : std::string();

    if (const std::string *ua = findAttr(attrs, "http-user-agent")) applyHeader("user-agent", *ua, raw, true);
    if (const std::string *rf = findAttr(attrs, "http-referrer")) applyHeader("referer", *rf, raw, true);
}

inline void readVlcOption(const std::string &line, Raw &raw) {
    const std::string body = afterFirst(line, ':');
    const std::string key = lowerAscii(trim(beforeFirst(body, '=')));
    const std::string value = trim(afterFirst(body, '='));
    if (value.empty()) return;
    applyHeader(key, value, raw, true);
}

inline void readKodiProp(const std::string &line, Raw &raw) {
    const std::string body = afterFirst(line, ':');
    const std::string key = lowerAscii(trim(beforeFirst(body, '=')));
    const std::string value = trim(afterFirst(body, '='));
    if (value.empty()) return;
    if (endsWith(key.c_str(), "license_type")) {
        raw.drmType = value;
    } else if (endsWith(key.c_str(), "license_key")) {
        raw.drmKey = startsWithIC(value, "http") ? trim(beforeFirst(value, '|')) : value;
    } else if (endsWith(key.c_str(), "stream_headers") || endsWith(key.c_str(), "manifest_headers")) {
        readHeaderString(value, raw, true);
    }
}

inline void emitChannel(Result &result, Raw &raw, const std::string &line) {
    Channel ch;
    // alamat dan opsi gaya Kodi:  url|User-Agent=xxx&Referer=yyy
    ch.url = trim(beforeFirst(line, '|'));
    const size_t bar = line.find('|');
    if (bar != std::string::npos) {
        const std::string options = line.substr(bar + 1);
        if (!options.empty()) readHeaderString(options, raw, false);
    }

    std::string drmType = raw.drmType;
    const std::string drmKey = trim(raw.drmKey);
    if (!drmKey.empty() && isBlank(drmType)) {
        drmType = startsWithIC(drmKey, "http") ? "widevine" : "clearkey";
    }
    ch.drmType = drmKey.empty() ? std::string() : drmType;
    ch.drmKey = drmKey;
    ch.name = raw.name;
    ch.group = raw.group;
    ch.logo = raw.logo;
    ch.tvgId = raw.tvgId;
    ch.userAgent = raw.userAgent;
    ch.referer = raw.referer;
    ch.origin = raw.origin;
    ch.cookie = raw.cookie;
    result.channels.push_back(std::move(ch));
}

// ------------------------------------------------------------------ parser utama
inline Result parse(const std::string &content) {
    Result result;
    Raw raw;
    size_t pos = 0;
    const size_t n = content.size();
    result.channels.reserve(n / 120 + 8);

    while (pos <= n) {
        // satu baris: berakhir di \n, \r\n, atau \r
        size_t end = pos;
        while (end < n && content[end] != '\n' && content[end] != '\r') ++end;
        std::string line = trim(content.substr(pos, end - pos));
        if (end < n && content[end] == '\r' && end + 1 < n && content[end + 1] == '\n') ++end;
        pos = end + 1;

        if (line.size() >= 3 && uc(line[0]) == 0xEF && uc(line[1]) == 0xBB && uc(line[2]) == 0xBF) {
            line.erase(0, 3);
        }
        if (!line.empty()) {
            if (startsWithIC(line, "#EXTM3U")) readHeader(line, result);
            else if (startsWithIC(line, "#EXTVLCOPT")) readVlcOption(line, raw);
            else if (startsWithIC(line, "#EXTGRP")) {
                const std::string group = trim(afterFirst(line, ':'));
                if (!group.empty()) raw.group = group;
            } else if (startsWithIC(line, "#KODIPROP")) readKodiProp(line, raw);
            else if (startsWithIC(line, "#EXTHTTP")) readExtHttp(line, raw);
            else if (startsWithIC(line, "#EXTINF")) readInfo(line, raw);
            else if (line[0] == '#') {
                // komentar / direktif lain
            } else if (isStreamUrl(line)) {
                emitChannel(result, raw, line);
                raw = Raw();
            }
        }
        if (pos > n) break;
    }
    return result;
}

inline void appendField(std::string &out, const std::string &f) {
    for (char c : f) out.push_back((c == '\x01' || c == '\x02') ? ' ' : c);
}

inline std::string serialize(const Result &r) {
    std::string out;
    out.reserve(r.channels.size() * 160 + 64);
    for (size_t i = 0; i < r.epgUrls.size(); ++i) {
        if (i > 0) out.push_back('\x01');
        appendField(out, r.epgUrls[i]);
    }
    out.push_back('\x02');
    for (const Channel &c : r.channels) {
        const std::string *fields[11] = {&c.name,   &c.group,     &c.logo,   &c.tvgId,   &c.url,    &c.drmType,
                                         &c.drmKey, &c.userAgent, &c.referer, &c.origin, &c.cookie};
        for (int i = 0; i < 11; ++i) {
            if (i > 0) out.push_back('\x01');
            appendField(out, *fields[i]);
        }
        out.push_back('\x02');
    }
    return out;
}

}  // namespace m3u
}  // namespace nt
