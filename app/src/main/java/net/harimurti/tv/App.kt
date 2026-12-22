package net.harimurti.tv

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import net.harimurti.tv.extra.TLSSocketFactory

class App: Application() {
    companion object {
        private lateinit var current: Application

        val context: Context
            get() = current.applicationContext

        val sslSocketFactory: TLSSocketFactory
            get() = TLSSocketFactory().trustAllHttps()

        /** Hapus cookie sesi (dipanggil saat pindah channel / ganti pola header). */
        fun clearCookies() {
            try {
                (CookieHandler.getDefault() as? CookieManager)?.cookieStore?.removeAll()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        fun runOnUiThread(task: Runnable) {
            Handler(Looper.getMainLooper()).post(task)
        }
    }

    override fun onCreate() {
        super.onCreate()
        current = this

        // Banyak stream (token/sesi CDN) mewajibkan cookie dari manifest dikirim kembali saat mengunduh segmen.
        // Android tidak menyimpan cookie secara bawaan, jadi aktifkan penyimpan cookie.
        try {
            CookieHandler.setDefault(CookieManager(null, CookiePolicy.ACCEPT_ALL))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
