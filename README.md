<div align="center">

<img src="docs/icon.png" width="132" alt="Nonton TV" />

# Nonton TV

**Aplikasi TV live streaming modern untuk Android, Android TV & STB.**
Gratis · Tanpa iklan · Tanpa tracking · Halus di semua layar.

![Platform](https://img.shields.io/badge/Android-5.0%2B-7C6CF6?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Media3-35D0E8?style=for-the-badge&logo=kotlin&logoColor=white)
![Native](https://img.shields.io/badge/C%2B%2B-NDK%20Engine-FF5470?style=for-the-badge&logo=cplusplus&logoColor=white)

<img src="docs/banner.jpg" width="720" alt="Banner Nonton TV" />

</div>

---

## ✨ Sorotan

| | |
|---|---|
| 🎨 **Desain "Aurora"** | Tema gelap bernuansa ungu–cyan, kartu kaca, animasi halus, splash screen baru dengan latar aurora. |
| 📺 **Pemutar bersih** | Layar video **tanpa teks overlay** (nama channel / kategori / "CH • DASH • kualitas" sudah dihapus). Info channel ada di kartu di bawah video. |
| 🧭 **Kontrol rapi** | Tombol media di tengah, alat di bawah — tidak lagi saling menumpuk di layar potret. |
| 📡 **Banyak format** | HLS, DASH, Smooth Streaming, RTMP, DRM (ClearKey / Widevine / PlayReady). |
| 📋 **Playlist fleksibel** | JSON NontonTV & M3U biasa, dari tautan maupun berkas lokal. |
| 🎮 **Remote & sentuh** | D-Pad penuh untuk TV box, gestur geser untuk ponsel. |

## 🚀 Fitur

**Menonton**
- Putar ulang otomatis bila tayangan putus / error
- Pilih kualitas video, audio, dan subtitle
- Mode layar: fit, fill, zoom, fixed width, fixed height
- Picture-in-Picture
- Kecepatan putar & **timer tidur** (sleep timer)
- Kunci layar agar tidak tersentuh tanpa sengaja
- **Panduan acara (EPG)** — sedang tayang & berikutnya
- Putar terakhir ditonton otomatis saat aplikasi dibuka
- Jalankan aplikasi saat perangkat menyala (boot)
- 🆕 **Bagikan channel** ke WhatsApp / Telegram / dll dari kartu info pemutar

**Menemukan channel**
- Pencarian cepat (teks maupun suara)
- Kategori, favorit (tekan lama pada channel), dan riwayat terakhir
- Logo channel dengan cache & monogram otomatis jika logo gagal dimuat
- Pemindai kesehatan stream & deteksi format otomatis (mesin native C++ dengan cadangan Kotlin)

## 🎛️ Navigasi pemutar

| Aksi | Sentuh | Remote / Keyboard |
|---|---|---|
| Putar / jeda | Tombol tengah | `PLAY-PAUSE` |
| Channel berikutnya / sebelumnya | Geser kiri / kanan | `←` `→`, `MEDIA NEXT/PREVIOUS` |
| Kategori sebelumnya / berikutnya | Geser bawah / atas | `↑` `↓`, `PAGE UP/DOWN` |
| Maju / mundur (VOD) | Ketuk dua kali kiri / kanan | `REWIND` `FORWARD` |
| Pindah ke nomor channel | – | Tombol angka |
| Layar penuh | Ikon kotak kiri-atas / tombol *Tonton Layar Penuh* | `OK` pada tombol |

## 🛠️ Cara build

Kebutuhan: **JDK 17**, **Android SDK 34**. (Opsional: NDK 28 + CMake untuk mesin native — jika tidak ada, aplikasi otomatis memakai fallback Kotlin.)

```bash
git clone https://github.com/fadil111example-netizen/NontonTV.git
cd NontonTV

# APK debug
./gradlew assembleDebug

# APK rilis
./gradlew assembleRelease
```

Hasil: `app/build/outputs/apk/`. Workflow GitHub Actions di `.github/workflows/android-build.yml` juga membangun APK otomatis.

Matikan mesin native bila perlu: tambahkan `disableNative=true` di `gradle.properties`.

## 📁 Struktur proyek

```
app/src/main
├── java/net/harimurti/tv
│   ├── SplashActivity.kt      # splash animasi + muat playlist
│   ├── MainActivity.kt        # beranda: kategori, channel, pencarian
│   ├── PlayerActivity.kt      # pemutar Media3 (ExoPlayer)
│   ├── adapter/ dialog/ epg/  # daftar, dialog pengaturan, panduan acara
│   ├── extra/ extension/      # playlist, jaringan, header, utilitas
│   └── nativelib/             # jembatan ke mesin C++ (+ fallback Kotlin)
├── cpp/                       # mesin native: M3U, EPG, sniffer stream
└── res/                       # layout, drawable, tema, ikon, string (ID/EN)
```

## 🎨 Aset visual

- Ikon aplikasi (adaptive + legacy), banner Android TV, dan latar splash dibuat baru: `res/mipmap-*`, `res/drawable-nodpi/`.
- Palet warna: `#7C6CF6` ungu · `#35D0E8` cyan · `#FF5470` merah muda · latar `#070A18`.

## 🧩 Playlist kustom

Format JSON (lihat `json/sample.json`) atau M3U (`json/sample.m3u`). Tambahkan lewat **Pengaturan → Sumber** (tautan atau berkas).

## ⚠️ Catatan

Aplikasi ini hanyalah pemutar. Seluruh konten berasal dari playlist pihak ketiga; pengguna bertanggung jawab atas sumber yang ditambahkan.

## 🙏 Kredit

Dikembangkan dari proyek sumber terbuka **NontonTV** oleh *hariimurti* dan kontributornya — terima kasih atas fondasi yang luar biasa. Pustaka: AndroidX Media3, OkHttp, Gson, dan iptv-org.
