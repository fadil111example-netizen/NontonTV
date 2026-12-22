// Warna dominan dari piksel RGBA 8888 (dipakai untuk menyesuaikan tema dengan logo channel).
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace nt {

// rgba: urutan byte R,G,B,A per piksel (format Bitmap ARGB_8888 Android, premultiplied).
// Mengembalikan warna 0xAARRGGBB (A=0xFF), atau 0 jika tidak ada piksel yang bisa dipakai.
inline uint32_t dominantColor(const uint8_t *rgba, int width, int height, int strideBytes) {
    if (rgba == nullptr || width <= 0 || height <= 0 || strideBytes < width * 4) return 0;

    const double area = static_cast<double>(width) * static_cast<double>(height);
    const int step = std::max(1, static_cast<int>(std::sqrt(area / 4096.0)));

    for (int pass = 0; pass < 2; ++pass) {  // pass 1: terima juga putih/hitam bila tak ada yang lain
        uint64_t weightSum[4096] = {0};
        uint64_t sumR[4096] = {0}, sumG[4096] = {0}, sumB[4096] = {0};
        bool any = false;

        for (int y = 0; y < height; y += step) {
            const uint8_t *row = rgba + static_cast<size_t>(y) * static_cast<size_t>(strideBytes);
            for (int x = 0; x < width; x += step) {
                const uint8_t *px = row + static_cast<size_t>(x) * 4;
                const int a = px[3];
                if (a < 128) continue;
                int r = px[0], g = px[1], b = px[2];
                if (a < 255) {  // buang efek premultiplied
                    r = std::min(255, r * 255 / a);
                    g = std::min(255, g * 255 / a);
                    b = std::min(255, b * 255 / a);
                }
                const int mx = std::max(r, std::max(g, b));
                const int mn = std::min(r, std::min(g, b));
                if (pass == 0 && (mn > 235 || mx < 28)) continue;  // abaikan putih & hitam
                const int weight = 4 + (mx - mn) * 12 / 255;       // warna jenuh lebih berat
                const int bucket = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
                weightSum[bucket] += static_cast<uint64_t>(weight);
                sumR[bucket] += static_cast<uint64_t>(r) * static_cast<uint64_t>(weight);
                sumG[bucket] += static_cast<uint64_t>(g) * static_cast<uint64_t>(weight);
                sumB[bucket] += static_cast<uint64_t>(b) * static_cast<uint64_t>(weight);
                any = true;
            }
        }
        if (!any) continue;

        int best = 0;
        for (int i = 1; i < 4096; ++i) {
            if (weightSum[i] > weightSum[best]) best = i;
        }
        const uint64_t w = weightSum[best];
        if (w == 0) continue;
        const uint32_t r = static_cast<uint32_t>(sumR[best] / w);
        const uint32_t g = static_cast<uint32_t>(sumG[best] / w);
        const uint32_t b = static_cast<uint32_t>(sumB[best] / w);
        return 0xFF000000u | (r << 16) | (g << 8) | b;
    }
    return 0;
}

}  // namespace nt
