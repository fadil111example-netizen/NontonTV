// Parser XMLTV bertahap (streaming) untuk panduan acara (EPG). Tanpa dependensi Android/JNI.
// Data dimasukkan potong demi potong (feed) sehingga file besar tidak perlu dimuat sekaligus.
#pragma once

#include <algorithm>
#include <cstdint>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>

#include "engine_core.h"

namespace nt {

struct EpgProgramme {
    int64_t start = 0;  // detik epoch (UTC)
    int64_t stop = 0;
    std::string title;
};

struct EpgHit {
    std::string channelId;
    EpgProgramme prog;
    bool airing = false;
};

struct EpgNowNext {
    bool hasNow = false;
    bool hasNext = false;
    EpgProgramme now;
    EpgProgramme next;
};

// Hari sejak 1970-01-01 untuk tanggal sipil (algoritma Howard Hinnant).
inline int64_t daysFromCivil(int64_t y, unsigned m, unsigned d) {
    y -= m <= 2 ? 1 : 0;
    const int64_t era = (y >= 0 ? y : y - 399) / 400;
    const unsigned yoe = static_cast<unsigned>(y - era * 400);
    const unsigned mp = m > 2 ? m - 3 : m + 9;
    const unsigned doy = (153 * mp + 2) / 5 + d - 1;
    const unsigned doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    return era * 146097 + static_cast<int64_t>(doe) - 719468;
}

// Format XMLTV: "YYYYMMDDHHMMSS [+-HHMM]" (detik dan zona waktu boleh tidak ada).
inline bool parseXmltvTime(const std::string &in, int64_t &out) {
    size_t i = 0;
    while (i < in.size() && in[i] == ' ') ++i;
    std::string digits;
    while (i < in.size() && in[i] >= '0' && in[i] <= '9') digits.push_back(in[i++]);
    if (digits.size() != 8 && digits.size() != 10 && digits.size() != 12 && digits.size() != 14)
        return false;
    auto num = [&digits](size_t pos, size_t len) {
        int v = 0;
        for (size_t k = 0; k < len; ++k) v = v * 10 + (digits[pos + k] - '0');
        return v;
    };
    const int year = num(0, 4), month = num(4, 2), day = num(6, 2);
    const int hour = digits.size() >= 10 ? num(8, 2) : 0;
    const int minute = digits.size() >= 12 ? num(10, 2) : 0;
    const int second = digits.size() >= 14 ? num(12, 2) : 0;
    if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 60)
        return false;

    int64_t offset = 0;
    while (i < in.size() && in[i] == ' ') ++i;
    if (i < in.size() && (in[i] == '+' || in[i] == '-')) {
        const int sign = in[i] == '-' ? -1 : 1;
        ++i;
        std::string tz;
        while (i < in.size() && in[i] >= '0' && in[i] <= '9' && tz.size() < 4) tz.push_back(in[i++]);
        if (tz.size() == 4) {
            const int hh = (tz[0] - '0') * 10 + (tz[1] - '0');
            const int mm = (tz[2] - '0') * 10 + (tz[3] - '0');
            offset = sign * (hh * 3600 + mm * 60);
        }
    }
    out = daysFromCivil(year, static_cast<unsigned>(month), static_cast<unsigned>(day)) * 86400 +
          hour * 3600 + minute * 60 + second - offset;
    return true;
}

// Ganti entitas XML (&amp; &lt; &gt; &quot; &apos; &#N; &#xH;) dan buang pembungkus CDATA.
inline std::string decodeXmlText(const std::string &src) {
    std::string out;
    out.reserve(src.size());
    for (size_t i = 0; i < src.size(); ++i) {
        // blok CDATA: isinya dipakai apa adanya
        if (src[i] == '<' && src.compare(i, 9, "<![CDATA[") == 0) {
            const size_t end = src.find("]]>", i + 9);
            if (end == std::string::npos) {
                out.append(src, i + 9, std::string::npos);
                break;
            }
            out.append(src, i + 9, end - (i + 9));
            i = end + 2;
            continue;
        }
        if (src[i] != '&') {
            out.push_back(src[i]);
            continue;
        }
        const size_t semi = src.find(';', i);
        if (semi == std::string::npos || semi - i > 10) {
            out.push_back('&');
            continue;
        }
        const std::string ent = src.substr(i + 1, semi - i - 1);
        if (ent == "amp") out.push_back('&');
        else if (ent == "lt") out.push_back('<');
        else if (ent == "gt") out.push_back('>');
        else if (ent == "quot") out.push_back('"');
        else if (ent == "apos") out.push_back('\'');
        else if (!ent.empty() && ent[0] == '#') {
            uint32_t cp = 0;
            bool ok = ent.size() > 1;
            if (ok && (ent[1] == 'x' || ent[1] == 'X')) {
                ok = ent.size() > 2;
                for (size_t k = 2; ok && k < ent.size(); ++k) {
                    const char c = ent[k];
                    int v;
                    if (c >= '0' && c <= '9') v = c - '0';
                    else if (c >= 'a' && c <= 'f') v = c - 'a' + 10;
                    else if (c >= 'A' && c <= 'F') v = c - 'A' + 10;
                    else { ok = false; break; }
                    cp = cp * 16 + static_cast<uint32_t>(v);
                }
            } else {
                for (size_t k = 1; ok && k < ent.size(); ++k) {
                    if (ent[k] < '0' || ent[k] > '9') { ok = false; break; }
                    cp = cp * 10 + static_cast<uint32_t>(ent[k] - '0');
                }
            }
            if (ok && cp > 0 && cp <= 0x10FFFF) appendUtf8(out, cp);
            else { out.push_back('&'); continue; }
        } else {
            out.push_back('&');
            continue;
        }
        i = semi;
    }
    return out;
}

// Ambil nilai atribut name="..." atau name='...' dari teks tag pembuka.
inline bool extractAttr(const std::string &tag, const char *name, std::string &out) {
    const std::string key = std::string(name);
    size_t pos = 0;
    while ((pos = tag.find(key, pos)) != std::string::npos) {
        const bool startOk = pos == 0 || tag[pos - 1] == ' ' || tag[pos - 1] == '\t' ||
                             tag[pos - 1] == '\n' || tag[pos - 1] == '\r';
        size_t p = pos + key.size();
        while (p < tag.size() && tag[p] == ' ') ++p;
        if (startOk && p < tag.size() && tag[p] == '=') {
            ++p;
            while (p < tag.size() && tag[p] == ' ') ++p;
            if (p < tag.size() && (tag[p] == '"' || tag[p] == '\'')) {
                const char q = tag[p];
                const size_t end = tag.find(q, p + 1);
                if (end != std::string::npos) {
                    out = decodeXmlText(tag.substr(p + 1, end - p - 1));
                    return true;
                }
            }
        }
        pos += key.size();
    }
    return false;
}

// Isi elemen pertama <name ...>isi</name> di dalam blok.
inline bool extractElement(const std::string &block, const char *name, size_t from,
                           std::string &out, size_t *endPos = nullptr) {
    const std::string open = std::string("<") + name;
    size_t p = from;
    while ((p = block.find(open, p)) != std::string::npos) {
        const size_t after = p + open.size();
        if (after < block.size() && (block[after] == ' ' || block[after] == '>' ||
                                     block[after] == '\t' || block[after] == '\n' ||
                                     block[after] == '\r' || block[after] == '/')) {
            const size_t gt = block.find('>', after);
            if (gt == std::string::npos) return false;
            if (block[gt - 1] == '/') {  // elemen kosong <title/>
                out.clear();
                if (endPos) *endPos = gt + 1;
                return true;
            }
            const std::string close = std::string("</") + name + ">";
            const size_t end = block.find(close, gt + 1);
            if (end == std::string::npos) return false;
            out = decodeXmlText(block.substr(gt + 1, end - gt - 1));
            if (endPos) *endPos = end + close.size();
            return true;
        }
        p = after;
    }
    return false;
}

class EpgStore {
public:
    void reset(const std::vector<std::string> &wantedIds, const std::vector<std::string> &wantedNames,
               int64_t nowSec) {
        wantedIds_.clear();
        wantedNames_.clear();
        nameToId_.clear();
        programmes_.clear();
        buffer_.clear();
        now_ = nowSec;
        count_ = 0;
        for (const std::string &id : wantedIds)
            if (!id.empty()) wantedIds_.insert(id);
        for (const std::string &n : wantedNames) {
            const std::string norm = normalize(n);
            if (!norm.empty()) wantedNames_.insert(norm);
        }
    }

    void feed(const char *data, size_t len) {
        if (len == 0) return;
        buffer_.append(data, len);
        process(false);
    }

    // Selesai: proses sisa buffer lalu urutkan jadwal tiap channel.
    size_t finish() {
        process(true);
        buffer_.clear();
        buffer_.shrink_to_fit();
        for (auto &kv : programmes_) {
            std::sort(kv.second.begin(), kv.second.end(),
                      [](const EpgProgramme &a, const EpgProgramme &b) { return a.start < b.start; });
        }
        return count_;
    }

    size_t programmeCount() const { return count_; }

    bool query(const std::string &id, const std::string &name, int64_t nowSec, EpgNowNext &out) const {
        const std::vector<EpgProgramme> *list = nullptr;
        if (!id.empty()) {
            auto it = programmes_.find(id);
            if (it != programmes_.end()) list = &it->second;
        }
        if (list == nullptr && !name.empty()) {
            auto n = nameToId_.find(normalize(name));
            if (n != nameToId_.end()) {
                auto it = programmes_.find(n->second);
                if (it != programmes_.end()) list = &it->second;
            }
        }
        if (list == nullptr) return false;

        out = EpgNowNext();
        for (size_t i = 0; i < list->size(); ++i) {
            const EpgProgramme &p = (*list)[i];
            if (p.start <= nowSec && nowSec < p.stop) {
                out.hasNow = true;
                out.now = p;
                // acara berikutnya: yang mulai paling awal setelah acara ini selesai
                for (size_t k = i + 1; k < list->size(); ++k) {
                    if ((*list)[k].start >= p.stop) {
                        out.hasNext = true;
                        out.next = (*list)[k];
                        break;
                    }
                }
                return true;
            }
            if (p.start > nowSec) {  // belum ada yang tayang; ini yang berikutnya
                out.hasNext = true;
                out.next = p;
                return true;
            }
        }
        return false;
    }

    // Jadwal sebuah channel: acara yang sedang tayang dan berikutnya (urut waktu mulai), maksimal limit.
    std::vector<EpgProgramme> schedule(const std::string &id, const std::string &name, int64_t nowSec,
                                       size_t limit) const {
        std::vector<EpgProgramme> out;
        const std::vector<EpgProgramme> *list = findList(id, name);
        if (list == nullptr) return out;
        for (const EpgProgramme &p : *list) {
            if (p.stop <= nowSec) continue;
            out.push_back(p);
            if (limit > 0 && out.size() >= limit) break;
        }
        return out;
    }

    // Cari acara berdasarkan judul. Hanya acara yang sedang tayang atau dimulai dalam horizonSec ke depan.
    // Urutan: yang sedang tayang dulu, lalu yang paling cepat mulai.
    std::vector<EpgHit> search(const std::string &queryNorm, int64_t nowSec, int64_t horizonSec,
                               size_t limit) const {
        std::vector<EpgHit> hits;
        const std::vector<std::string> tokens = splitTokens(queryNorm);
        if (tokens.empty()) return hits;
        for (const auto &kv : programmes_) {
            for (const EpgProgramme &p : kv.second) {
                if (p.stop <= nowSec || p.start >= nowSec + horizonSec) continue;
                const std::string title = normalize(p.title);
                bool all = true;
                for (const std::string &tok : tokens) {
                    if (title.find(tok) == std::string::npos) {
                        all = false;
                        break;
                    }
                }
                if (!all) continue;
                EpgHit h;
                h.channelId = kv.first;
                h.prog = p;
                h.airing = p.start <= nowSec;
                hits.push_back(std::move(h));
            }
        }
        std::sort(hits.begin(), hits.end(), [](const EpgHit &a, const EpgHit &b) {
            if (a.airing != b.airing) return a.airing;
            if (a.prog.start != b.prog.start) return a.prog.start < b.prog.start;
            if (a.prog.title != b.prog.title) return a.prog.title < b.prog.title;
            return a.channelId < b.channelId;
        });
        if (limit > 0 && hits.size() > limit) hits.resize(limit);
        return hits;
    }

private:
    const std::vector<EpgProgramme> *findList(const std::string &id, const std::string &name) const {
        if (!id.empty()) {
            auto it = programmes_.find(id);
            if (it != programmes_.end()) return &it->second;
        }
        if (!name.empty()) {
            auto n = nameToId_.find(normalize(name));
            if (n != nameToId_.end()) {
                auto it = programmes_.find(n->second);
                if (it != programmes_.end()) return &it->second;
            }
        }
        return nullptr;
    }

    static constexpr size_t kMaxBuffer = 8u * 1024u * 1024u;

    void process(bool last) {
        size_t pos = 0;
        while (true) {
            const size_t lt = buffer_.find('<', pos);
            if (lt == std::string::npos) {
                pos = buffer_.size();
                break;
            }
            // komentar / CDATA / instruksi proses
            if (buffer_.compare(lt, 4, "<!--") == 0) {
                const size_t end = buffer_.find("-->", lt + 4);
                if (end == std::string::npos) { pos = lt; break; }
                pos = end + 3;
                continue;
            }
            if (buffer_.compare(lt, 2, "<?") == 0 || buffer_.compare(lt, 2, "<!") == 0) {
                const size_t end = buffer_.find('>', lt + 2);
                if (end == std::string::npos) { pos = lt; break; }
                pos = end + 1;
                continue;
            }
            if (isTag(lt, "<programme")) {
                const size_t end = buffer_.find("</programme>", lt);
                if (end == std::string::npos) { pos = lt; break; }
                handleProgramme(buffer_.substr(lt, end - lt));
                pos = end + 12;
                continue;
            }
            if (isTag(lt, "<channel")) {
                const size_t end = buffer_.find("</channel>", lt);
                const size_t gt = buffer_.find('>', lt);
                if (gt == std::string::npos) { pos = lt; break; }
                if (buffer_[gt - 1] == '/') {  // <channel id="x"/>
                    pos = gt + 1;
                    continue;
                }
                if (end == std::string::npos) { pos = lt; break; }
                handleChannel(buffer_.substr(lt, end - lt));
                pos = end + 10;
                continue;
            }
            const size_t gt = buffer_.find('>', lt + 1);
            if (gt == std::string::npos) { pos = lt; break; }
            pos = gt + 1;
        }
        if (pos > 0) buffer_.erase(0, pos);
        // pengaman memori: potongan tanpa akhir yang terlalu besar dibuang
        if (!last && buffer_.size() > kMaxBuffer) buffer_.clear();
    }

    bool isTag(size_t at, const char *prefix) const {
        const size_t n = std::char_traits<char>::length(prefix);
        if (buffer_.compare(at, n, prefix) != 0) return false;
        if (at + n >= buffer_.size()) return false;
        const char c = buffer_[at + n];
        return c == ' ' || c == '>' || c == '\t' || c == '\n' || c == '\r' || c == '/';
    }

    void handleChannel(const std::string &block) {
        const size_t gt = block.find('>');
        if (gt == std::string::npos) return;
        std::string id;
        if (!extractAttr(block.substr(0, gt), "id", id) || id.empty()) return;
        size_t from = gt + 1;
        std::string name;
        size_t end = 0;
        while (extractElement(block, "display-name", from, name, &end)) {
            const std::string norm = normalize(name);
            if (!norm.empty() && wantedNames_.count(norm) != 0) {
                wantedIds_.insert(id);
                nameToId_.emplace(norm, id);
            }
            from = end;
        }
    }

    void handleProgramme(const std::string &block) {
        const size_t gt = block.find('>');
        if (gt == std::string::npos) return;
        const std::string head = block.substr(0, gt);
        std::string channel, startText, stopText;
        if (!extractAttr(head, "channel", channel)) return;
        if (wantedIds_.count(channel) == 0) return;
        if (!extractAttr(head, "start", startText) || !extractAttr(head, "stop", stopText)) return;
        EpgProgramme p;
        if (!parseXmltvTime(startText, p.start) || !parseXmltvTime(stopText, p.stop)) return;
        if (p.stop <= p.start) return;
        if (p.stop <= now_ - 1800 || p.start >= now_ + 2 * 86400) return;  // di luar jendela
        if (!extractElement(block, "title", gt + 1, p.title)) p.title.clear();
        if (p.title.empty()) return;
        programmes_[channel].push_back(std::move(p));
        ++count_;
    }

    std::unordered_set<std::string> wantedIds_;
    std::unordered_set<std::string> wantedNames_;
    std::unordered_map<std::string, std::string> nameToId_;
    std::unordered_map<std::string, std::vector<EpgProgramme>> programmes_;
    std::string buffer_;
    int64_t now_ = 0;
    size_t count_ = 0;
};

}  // namespace nt
