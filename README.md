# NontonTV

Nonton siaran televisi dimana aja dan kapan aja, asalkan kuota banyak & internet kenceng. Cocok untuk dipasang ke android stb/box. Aplikasi bisa diunduh [disini](https://github.com/hariimurti/NontonTV/releases).


# PERINGATAN & LARANGAN
# DILARANG MEMPERJUAL-BELIKAN SOURCE-CODE/APLIKASI INI!!!
# HARAP MENCANTUMKAN CREDIT, BILA MANA ANDA MAU MENGEDIT/MEMPUBLISH APLIKASI INI DENGAN NAMA LAIN!!!


## Fitur
- tidak perlu langganan
- bebas iklan, bebas dari tracking, apk relatif kecil
- tampilan simpel, tdk butuh banyak interaksi
- otomatis mencoba putar kembali jika tayangan putus/error
- pin/unpin saluran favorit (pencet saluran agak lama)
- bisa pilih kualitas video, audio, maupun subtitle (bila tayangan mendukung)
- support screen mode : fit, fill, zoom, fixed witdh, fixed height
- support picture-to-picture
- support remote dpad
- support playlist json (nontontv) & m3u biasa
- support playlist kustom (lokal, maupun tautan)
- support protocol rtmp
- jalankan aplikasi saat booting
- otomatis putar terakhir dilihat saat menjalankan aplikasi
- dan lain-lain


## Navigasi Player
- DPAD PLAY-PAUSE = play / pause channel
- DPAD REWIND-FORWARD = seek back / forward
- DPAD LEFF, MEDIA PREVIOUS, SWIPE RIGHT = channel sebelumnya
- DPAD RIGHT, MEDIA NEXT, SWIPE LEFT = channel selanjutnya
- DPAD UP, PAGE UP, SWIPE DOWN = kategori sebelumnya
- DPAD DOWN, PAGE DOWN, SWIPE UP = kategori selanjutnya
- DPAD MENU = buka pengaturan
- DPAD CENTER = tampilkan kontrol player


## Screenshots
<img src="./screenshot/main_landscape.png" width=320><img src="./screenshot/player_live.jpg" width=320><img src="./screenshot/player_vod.jpg" width=320><img src="./screenshot/player_track.png" width=320>

<img src="./screenshot/main_portrait.jpg" height=180><img src="./screenshot/player_pip.jpg" height=180><img src="./screenshot/setting_source.jpg" height=180><img src="./screenshot/setting_app.jpg" height=180>


## Thanks to
- [iptv.org](https://github.com/iptv-org/iptv)
- [contributors](../../graphs/contributors)
- [user grup](https://t.me/paijemdev)
- dan lain-lain


## Build di GitHub Actions

Workflow ada di `.github/workflows/android-build.yml`. Push ke `main`/`master`, push tag `v*`, atau jalankan
manual dari tab **Actions -> Build Android APK -> Run workflow**. Hasil APK ada di bagian *Artifacts*
(dan di *Releases* jika memakai tag). Untuk tanda tangan sendiri, isi Secrets `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (opsional; tanpa itu CI memakai keystore sementara).


## Mesin native C++ (NDK 28 + CMake)

Kode ada di `app/src/main/cpp/` (`engine_core.h`, `epg_core.h`, `color_core.h`, `net_core.h`, `jni_bridge.cpp`).
Fitur: pencarian fuzzy paralel (toleran salah ketik), pengurutan alami (CH 2 sebelum CH 10), parser XMLTV
bertahap untuk panduan acara (EPG), warna dominan logo, dan cek keterjangkauan server. Jika NDK 28/CMake tidak
terpasang, build tetap jalan dan semua fitur memakai fallback Kotlin. Matikan paksa: `disableNative=true` di `gradle.properties`.

### Pemutar tangguh (Kotlin + C++)

`stream_sniff.h` membaca byte awal stream dan mengenali HLS, DASH, Smooth, MPEG-TS, MP4, FLV, MKV/WebM, Ogg, MP3, AAC,
WAV, ASF, MPEG-PS, playlist M3U, serta respons salah (HTML/JSON/XML/kosong), lengkap dengan deteksi DRM
(Widevine, PlayReady, ClearKey, FairPlay, AES-128), live/VOD, resolusi dan bitrate maksimum. Dipakai pemutar untuk
memperbaiki diri sendiri saat gagal (ganti parser, ambil stream dari playlist kecil, ganti User-Agent) dan memberi
penjelasan yang jelas. Tersedia juga info stream langsung, batas kualitas, mode audio untuk radio, dan latar aurora animasi.

### Mesin native 4.0

- `m3u_core.h` - parser playlist M3U berkecepatan tinggi (200 ribu channel / 26 MB sekitar 0,25 detik pada uji lokal).
  Dipakai otomatis untuk playlist besar; validator URL-nya diuji identik dengan aturan Kotlin. Playlist kecil dan
  semua kegagalan tetap memakai parser Kotlin.
- `net_core.h` - `tcpProbeMany`: pemeriksaan banyak server sekaligus (multi-thread) untuk fitur "Periksa server channel"
  (Pengaturan -> Alat). Kartu channel diberi titik hijau/kuning/merah.
- `epg_core.h` - pencarian acara EPG ("Cari acara" di dialog pencarian, mode Acara).

### Jika build di GitHub Actions gagal

Buka run yang gagal -> **Summary**: ada bagian "Build gagal" berisi penyebab utama dan 60 baris terakhir log, plus anotasi merah
untuk tiap error Kotlin/Java (nama file dan nomor baris). Log lengkap ada di artifact **build-logs** (sdk-setup.log, native-setup.log,
environment.log, build.log). Jika toolchain native (NDK/CMake) yang gagal, workflow otomatis mengulang build tanpa native.

### Catatan build-tools

`app/build.gradle` memilih build-tools yang ada di SDK: `34.0.4` (SDK buatan sendiri di Termux/Android IDE) atau `34.0.0`
(SDK resmi Google, dipakai GitHub Actions dan Android Studio). Versi 34.0.4 tidak ada di repository resmi Google.

### Fitur terbaru

- Jadwal acara per channel di pemutar (tombol jam): acara yang sedang tayang dan berikutnya (mesin C++ 5.0).
- Deretan "baru ditonton" di samping banner Lanjutkan, dan subjudul banner menampilkan acara yang sedang tayang.
- Pencarian suara (ikon mikrofon) di dialog pencarian.
- Pintasan ikon aplikasi (tekan lama): Lanjutkan menonton dan Cari channel.

### Channel ditolak server (HTTP 4xx/5xx)

Pemutar menyimpan cookie sesi (banyak CDN memakainya untuk token segmen) dan, jika server menolak, mencoba 7 pola header
secara otomatis: Default, Browser, Chrome, Tanpa-Referer, Referer-Sendiri, VLC, Android. Pola yang berhasil diingat per server.
Jika semua gagal, dialog error menampilkan pola yang sudah dicoba beserta kode HTTP-nya. Menu Info stream menampilkan pola aktif.
