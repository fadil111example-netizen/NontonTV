// Mesin pencarian & normalisasi teks NontonTV (C++17, tanpa dependensi Android/JNI).
// Dipisah dari JNI supaya logikanya bisa diuji di komputer biasa.
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <string>
#include <thread>
#include <utility>
#include <vector>

namespace nt {

// Membaca satu code point UTF-8 pada posisi i. Toleran terhadap data rusak.
// Mengembalikan jumlah byte yang dipakai (minimal 1).
inline size_t decodeUtf8(const std::string &s, size_t i, uint32_t &cp) {
    const unsigned char c = static_cast<unsigned char>(s[i]);
    if (c < 0x80) {
        cp = c;
        return 1;
    }
    size_t len = 0;
    uint32_t v = 0;
    if ((c & 0xE0) == 0xC0) {
        len = 2;
        v = c & 0x1F;
    } else if ((c & 0xF0) == 0xE0) {
        len = 3;
        v = c & 0x0F;
    } else if ((c & 0xF8) == 0xF0) {
        len = 4;
        v = c & 0x07;
    } else {
        cp = 0xFFFD;
        return 1;
    }
    if (i + len > s.size()) {
        cp = 0xFFFD;
        return 1;
    }
    for (size_t k = 1; k < len; ++k) {
        const unsigned char cc = static_cast<unsigned char>(s[i + k]);
        if ((cc & 0xC0) != 0x80) {
            cp = 0xFFFD;
            return 1;
        }
        v = (v << 6) | (cc & 0x3F);
    }
    cp = v;
    return len;
}

inline void appendUtf8(std::string &out, uint32_t cp) {
    if (cp < 0x80) {
        out.push_back(static_cast<char>(cp));
    } else if (cp < 0x800) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp < 0x10000) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

// Huruf kecil + buang aksen Latin-1. Hasil 0 berarti "pemisah" (spasi / tanda baca).
inline uint32_t foldCodePoint(uint32_t cp) {
    if (cp < 0x80) {
        if (cp >= 'A' && cp <= 'Z') return cp + 32;
        if ((cp >= 'a' && cp <= 'z') || (cp >= '0' && cp <= '9')) return cp;
        return 0;
    }
    if (cp >= 0xC0 && cp <= 0xFF) {
        static const char kMap[] = "aaaaaaaceeeeiiiidnooooo ouuuuyts";
        const size_t idx = cp & 0x1F;  // 0xC0..0xDF dan 0xE0..0xFF memakai tabel yang sama
        if (idx >= 32) return 0;
        if (cp == 0xFF) return 'y';
        const char m = kMap[idx];
        return m == ' ' ? 0 : static_cast<uint32_t>(m);
    }
    // Cyrillic dasar -> huruf kecil
    if (cp >= 0x410 && cp <= 0x42F) return cp + 32;
    if (cp >= 0x400 && cp <= 0x40F) return cp + 80;
    // tanda baca umum, simbol CJK, variation selector, emoji -> pemisah
    if (cp == 0xFFFD || (cp >= 0x2000 && cp <= 0x206F) || (cp >= 0x3000 && cp <= 0x303F) ||
        (cp >= 0xFE00 && cp <= 0xFE0F) || cp >= 0x1F000 || (cp >= 0x2190 && cp <= 0x2BFF) ||
        (cp >= 0x80 && cp < 0xC0)) {
        return 0;
    }
    return cp;
}

// Normalisasi: huruf kecil, tanpa aksen, tanda baca -> satu spasi, tanpa spasi di tepi.
inline std::string normalize(const std::string &in) {
    std::string out;
    out.reserve(in.size());
    bool pendingSpace = false;
    size_t i = 0;
    while (i < in.size()) {
        uint32_t cp = 0;
        i += decodeUtf8(in, i, cp);
        const uint32_t f = foldCodePoint(cp);
        if (f == 0) {
            pendingSpace = !out.empty();
            continue;
        }
        if (pendingSpace) {
            out.push_back(' ');
            pendingSpace = false;
        }
        appendUtf8(out, f);
    }
    return out;
}

inline std::vector<std::string> splitTokens(const std::string &s) {
    std::vector<std::string> tokens;
    size_t i = 0;
    while (i < s.size()) {
        while (i < s.size() && s[i] == ' ') ++i;
        const size_t start = i;
        while (i < s.size() && s[i] != ' ') ++i;
        if (i > start) tokens.emplace_back(s.substr(start, i - start));
    }
    return tokens;
}

// True jika a dan b hanya berbeda satu edit: sisip, hapus, ganti, atau tukar dua huruf berdekatan.
inline bool withinOneEdit(const std::string &a, const std::string &b) {
    const size_t la = a.size(), lb = b.size();
    if (la == lb) {
        size_t i = 0;
        while (i < la && a[i] == b[i]) ++i;
        if (i == la) return true;  // identik
        // ganti satu huruf
        if (a.compare(i + 1, std::string::npos, b, i + 1, std::string::npos) == 0) return true;
        // tukar dua huruf berdekatan
        if (i + 1 < la && a[i] == b[i + 1] && a[i + 1] == b[i] &&
            a.compare(i + 2, std::string::npos, b, i + 2, std::string::npos) == 0)
            return true;
        return false;
    }
    const std::string &shorter = la < lb ? a : b;
    const std::string &longer = la < lb ? b : a;
    if (longer.size() - shorter.size() != 1) return false;
    size_t i = 0;
    while (i < shorter.size() && shorter[i] == longer[i]) ++i;
    return shorter.compare(i, std::string::npos, longer, i + 1, std::string::npos) == 0;
}

// Perbandingan "alami": angka dibandingkan sebagai angka (CH 2 < CH 10), huruf tanpa peduli
// besar/kecil (ASCII). Mengembalikan <0, 0, atau >0.
inline int naturalCompare(const std::string &a, const std::string &b) {
    size_t i = 0, j = 0;
    int tie = 0;  // pembeda sementara: jumlah nol di depan angka (dipakai bila semua yang lain sama)
    while (i < a.size() && j < b.size()) {
        const unsigned char ca = static_cast<unsigned char>(a[i]);
        const unsigned char cb = static_cast<unsigned char>(b[j]);
        const bool da = ca >= '0' && ca <= '9';
        const bool db = cb >= '0' && cb <= '9';
        if (da && db) {
            size_t ei = i, ej = j;
            while (ei < a.size() && a[ei] >= '0' && a[ei] <= '9') ++ei;
            while (ej < b.size() && b[ej] >= '0' && b[ej] <= '9') ++ej;
            size_t si = i, sj = j;  // lewati nol di depan
            while (si + 1 < ei && a[si] == '0') ++si;
            while (sj + 1 < ej && b[sj] == '0') ++sj;
            const size_t li = ei - si, lj = ej - sj;
            if (li != lj) return li < lj ? -1 : 1;
            const int c = a.compare(si, li, b, sj, lj);
            if (c != 0) return c < 0 ? -1 : 1;
            // angka sama: catat selisih nol di depan, putuskan hanya jika sisanya identik
            const size_t zi = si - i, zj = sj - j;
            if (tie == 0 && zi != zj) tie = zi < zj ? -1 : 1;
            i = ei;
            j = ej;
            continue;
        }
        unsigned char la = ca, lb = cb;
        if (la >= 'A' && la <= 'Z') la = static_cast<unsigned char>(la + 32);
        if (lb >= 'A' && lb <= 'Z') lb = static_cast<unsigned char>(lb + 32);
        if (la != lb) return la < lb ? -1 : 1;
        ++i;
        ++j;
    }
    const size_t ra = a.size() - i, rb = b.size() - j;
    if (ra != rb) return ra < rb ? -1 : 1;
    return tie;
}

// Urutan indeks (stabil) menurut naturalCompare.
inline std::vector<int> naturalOrder(const std::vector<std::string> &names) {
    std::vector<int> order(names.size());
    for (size_t i = 0; i < order.size(); ++i) order[i] = static_cast<int>(i);
    std::stable_sort(order.begin(), order.end(), [&names](int x, int y) {
        return naturalCompare(names[static_cast<size_t>(x)], names[static_cast<size_t>(y)]) < 0;
    });
    return order;
}

// Skor kecocokan. Query dan text SUDAH dinormalisasi. Mengembalikan -1 jika tidak cocok.
inline int scoreMatch(const std::string &q, const std::vector<std::string> &tokens,
                      const std::string &t) {
    if (q.empty()) return 0;
    if (t.empty()) return -1;
    if (t == q) return 1000;

    const size_t pos = t.find(q);
    if (pos != std::string::npos) {
        if (pos == 0) {
            const int diff = static_cast<int>(std::min<size_t>(t.size() - q.size(), 150));
            return 900 - diff;
        }
        const bool wordStart = t[pos - 1] == ' ';
        const int p = static_cast<int>(std::min<size_t>(pos, 150));
        return (wordStart ? 800 : 600) - p;
    }

    // semua kata pada query harus ada di nama channel (urutan bebas)
    if (tokens.size() > 1) {
        int bonus = 0;
        bool all = true;
        for (const std::string &tok : tokens) {
            const size_t p = t.find(tok);
            if (p == std::string::npos) {
                all = false;
                break;
            }
            if (p == 0 || t[p - 1] == ' ') bonus += 30;
        }
        if (all) {
            const int lenPenalty = static_cast<int>(std::min<size_t>(t.size() / 4, 100));
            return 400 + bonus - lenPenalty;
        }
    }

    // fuzzy: huruf query muncul berurutan di nama channel (toleran salah ketik / singkatan)
    std::string compact;
    for (char c : q) {
        if (c != ' ') compact.push_back(c);
    }
    if (compact.size() >= 3) {
        size_t ti = 0;
        int gaps = 0;
        bool ok = true;
        for (char c : compact) {
            const size_t found = t.find(c, ti);
            if (found == std::string::npos) {
                ok = false;
                break;
            }
            gaps += static_cast<int>(found - ti);
            ti = found + 1;
        }
        if (ok) return std::max(1, 250 - gaps * 4);
    }

    // toleransi salah ketik: tiap kata (>= 4 huruf) cocok persis atau berbeda satu huruf
    // dengan salah satu kata pada nama channel (juga dengan awalan kata yang panjangnya sama).
    {
        const std::vector<std::string> words = splitTokens(t);
        bool all = !tokens.empty();
        for (const std::string &tok : tokens) {
            if (tok.size() < 4) {
                if (t.find(tok) == std::string::npos) {
                    all = false;
                    break;
                }
                continue;
            }
            bool hit = t.find(tok) != std::string::npos;
            for (size_t w = 0; !hit && w < words.size(); ++w) {
                const std::string &word = words[w];
                if (withinOneEdit(tok, word)) {
                    hit = true;
                } else if (word.size() > tok.size() && withinOneEdit(tok, word.substr(0, tok.size()))) {
                    hit = true;
                }
            }
            if (!hit) {
                all = false;
                break;
            }
        }
        if (all) return 120;
    }
    return -1;
}

// Urutan indeks corpus (sudah dinormalisasi) dari yang paling cocok. Seri: urutan asli.
// Untuk korpus besar, penilaian dibagi ke beberapa thread.
inline std::vector<int> rank(const std::vector<std::string> &corpus, const std::string &queryNorm) {
    std::vector<int> result;
    if (queryNorm.empty()) {
        result.reserve(corpus.size());
        for (size_t i = 0; i < corpus.size(); ++i) result.push_back(static_cast<int>(i));
        return result;
    }
    const std::vector<std::string> tokens = splitTokens(queryNorm);
    std::vector<std::pair<int, int>> scored;  // (skor, indeks)

    const size_t total = corpus.size();
    size_t workers = 1;
    if (total >= 8000) {
        const unsigned hw = std::thread::hardware_concurrency();
        workers = hw == 0 ? 2 : std::min<size_t>(hw, 4);
    }

    if (workers <= 1) {
        for (size_t i = 0; i < total; ++i) {
            const int sc = scoreMatch(queryNorm, tokens, corpus[i]);
            if (sc >= 0) scored.emplace_back(sc, static_cast<int>(i));
        }
    } else {
        std::vector<std::vector<std::pair<int, int>>> parts(workers);
        std::vector<std::thread> threads;
        const size_t chunk = (total + workers - 1) / workers;
        for (size_t w = 0; w < workers; ++w) {
            const size_t from = w * chunk;
            const size_t to = std::min(total, from + chunk);
            if (from >= to) break;
            threads.emplace_back([&, w, from, to]() {
                for (size_t i = from; i < to; ++i) {
                    const int sc = scoreMatch(queryNorm, tokens, corpus[i]);
                    if (sc >= 0) parts[w].emplace_back(sc, static_cast<int>(i));
                }
            });
        }
        for (std::thread &th : threads) th.join();
        for (const auto &part : parts) scored.insert(scored.end(), part.begin(), part.end());
    }

    // indeks naik di dalam tiap bagian, dan bagian berurutan -> stable_sort menjaga urutan asli
    std::stable_sort(scored.begin(), scored.end(),
                     [](const std::pair<int, int> &a, const std::pair<int, int> &b) {
                         return a.first > b.first;
                     });
    result.reserve(scored.size());
    for (const auto &p : scored) result.push_back(p.second);
    return result;
}

}  // namespace nt
