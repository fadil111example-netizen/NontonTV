package net.harimurti.tv.extra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import com.bumptech.glide.GenericTransitionOptions
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.request.transition.ViewPropertyTransition

/**
 * Memuat logo channel (tvg-logo):
 *  - cache disk, placeholder inisial samar saat memuat, inisial penuh bila gagal/tanpa logo
 *  - saat logo selesai dimuat: muncul halus (fade + zoom lembut). Logo yang sudah ada di memori
 *    tampil langsung tanpa animasi supaya scroll tetap ringan.
 */
object LogoLoader {
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    private fun glideUrl(url: String): GlideUrl {
        return GlideUrl(url, LazyHeaders.Builder().addHeader("User-Agent", USER_AGENT).build())
    }

    /** Muat logo sebagai Bitmap (bukan HARDWARE) untuk dianalisis warnanya. */
    fun loadBitmap(context: Context, url: String, target: Target<Bitmap>) {
        Glide.with(context)
            .asBitmap()
            .disallowHardwareConfig()
            .load(glideUrl(url))
            .into(target)
    }

    fun clear(context: Context, target: Target<*>) {
        Glide.with(context).clear(target)
    }

    /** Unduh logo lebih dulu ke cache disk (panggil dari thread utama). */
    fun prefetch(context: Context, urls: List<String>, limit: Int = 48) {
        val app = context.applicationContext
        var count = 0
        for (u in urls) {
            if (count >= limit) break
            if (u.isBlank()) continue
            try {
                Glide.with(app).downloadOnly().load(glideUrl(u)).preload()
            } catch (e: Exception) {
                e.printStackTrace()
            }
            count++
        }
    }

    fun load(view: ImageView, url: String?, name: String? = null, revealDelayMs: Long = 0L) {
        val context = view.context.applicationContext

        // view hasil daur ulang: hentikan animasi lama & kembalikan ke kondisi normal
        view.animate().cancel()
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f

        if (url.isNullOrBlank()) {
            Glide.with(context).clear(view)
            view.setImageDrawable(MonogramDrawable(name, 255))
            return
        }

        val reveal = ViewPropertyTransition.Animator { v ->
            v.alpha = 0f
            v.scaleX = 0.82f
            v.scaleY = 0.82f
            v.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(revealDelayMs)
                .setDuration(420)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        }

        Glide.with(context)
            .load(glideUrl(url))
            .placeholder(MonogramDrawable(name, 90))
            .error(MonogramDrawable(name, 255))
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .transition(GenericTransitionOptions.with<Drawable>(reveal))
            .into(view)
    }
}
