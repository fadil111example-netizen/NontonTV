package net.harimurti.tv

import android.annotation.SuppressLint
import android.content.*
import android.content.pm.ActivityInfo
import android.os.*
import android.view.KeyEvent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.facebook.shimmer.ShimmerFrameLayout
import com.google.android.material.snackbar.Snackbar
import net.harimurti.tv.adapter.CategoryAdapter
import net.harimurti.tv.adapter.ChannelAdapter
import net.harimurti.tv.dialog.SearchDialog
import net.harimurti.tv.adapter.RecentAdapter
import net.harimurti.tv.epg.EpgManager
import net.harimurti.tv.extra.RecentStore
import net.harimurti.tv.extra.HealthScanner
import net.harimurti.tv.nativelib.NativeEngine
import net.harimurti.tv.ui.AuroraView
import net.harimurti.tv.dialog.SettingDialog
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.*
import net.harimurti.tv.model.*

open class MainActivity : AppCompatActivity() {
    private var doubleBackToExitPressedOnce = false
    private var isTelevision = UiMode().isTelevision()
    private val preferences = Preferences()
    private val helper = PlaylistHelper()
    private lateinit var rvCategory: RecyclerView
    private lateinit var rvChannels: RecyclerView
    private lateinit var loading: ShimmerFrameLayout
    private lateinit var textEmpty: TextView
    private lateinit var textSubtitle: TextView
    private lateinit var heroCard: View
    private lateinit var heroRow: View
    private lateinit var rvRecent: RecyclerView
    private var heroChannel: Channel? = null
    private var heroCategoryName: String? = null
    private val recentAdapter = RecentAdapter { item ->
        val intent = Intent(this, PlayerActivity::class.java)
        intent.putExtra(PlayData.VALUE, PlayData(item.catId, item.chId))
        startActivity(intent)
    }
    private lateinit var aurora: AuroraView
    private lateinit var textSectionTitle: TextView
    private lateinit var textSectionCount: TextView
    private lateinit var heroLogo: ImageView
    private lateinit var heroTitle: TextView
    private lateinit var heroSubtitle: TextView
    private lateinit var gridManager: GridLayoutManager
    private val channelAdapter = ChannelAdapter()
    private var categoryAdapter: CategoryAdapter? = null
    private var heroTarget: CustomTarget<Bitmap>? = null
    private val epgHandler = Handler(Looper.getMainLooper())
    private val epgListener = Runnable {
        channelAdapter.notifyEpgChanged()
        refreshHeroSubtitle()
    }
    private val epgTick = object : Runnable {
        override fun run() {
            if (EpgManager.ready) channelAdapter.notifyEpgChanged()
            epgHandler.postDelayed(this, 60000L)
        }
    }

    private val broadcastReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent) {
            when(intent.getStringExtra(MAIN_CALLBACK)) {
                UPDATE_PLAYLIST -> updatePlaylist(false)
                INSERT_FAVORITE -> {
                    categoryAdapter?.insertOrUpdateFavorite()
                    showCategory(categoryAdapter?.selected ?: 0, false)
                }
                REMOVE_FAVORITE -> {
                    categoryAdapter?.removeFavorite()
                    showCategory(categoryAdapter?.selected ?: 0, true)
                }
            }
        }
    }

    companion object {
        const val MAIN_CALLBACK = "MAIN_CALLBACK"
        const val UPDATE_PLAYLIST = "UPDATE_PLAYLIST"
        const val INSERT_FAVORITE = "REFRESH_FAVORITE"
        const val REMOVE_FAVORITE = "REMOVE_FAVORITE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // halaman channel selalu tegak (portrait)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        setContentView(R.layout.activity_main)

        rvCategory = findViewById(R.id.rv_category)
        rvChannels = findViewById(R.id.rv_channels)
        loading = findViewById(R.id.loading)
        textEmpty = findViewById(R.id.text_empty)
        textSubtitle = findViewById(R.id.text_subtitle)
        heroCard = findViewById(R.id.hero_card)
        heroRow = findViewById(R.id.hero_row)
        rvRecent = findViewById(R.id.rv_recent)
        rvRecent.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvRecent.adapter = recentAdapter
        aurora = findViewById(R.id.aurora)
        aurora.setAnimating(preferences.animatedBackground)
        textSectionTitle = findViewById(R.id.text_section_title)
        textSectionCount = findViewById(R.id.text_section_count)

        // animasi masuk: bar atas turun, rel kategori naik pelan
        val density = resources.displayMetrics.density
        findViewById<View>(R.id.top_bar).apply {
            alpha = 0f
            translationY = -16f * density
            animate().alpha(1f).translationY(0f).setDuration(450)
                .setInterpolator(DecelerateInterpolator(1.5f)).start()
        }
        findViewById<View>(R.id.category_panel).apply {
            alpha = 0f
            translationY = 18f * density
            animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(500)
                .setInterpolator(DecelerateInterpolator(1.5f)).start()
        }
        heroLogo = findViewById(R.id.hero_logo)
        heroTitle = findViewById(R.id.hero_title)
        heroSubtitle = findViewById(R.id.hero_subtitle)

        // daftar kategori: rel chip horizontal di atas grid
        rvCategory.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        (rvCategory.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        // grid channel (kanan), jumlah kolom menyesuaikan lebar layar
        gridManager = GridLayoutManager(this, 4)
        rvChannels.layoutManager = gridManager
        rvChannels.adapter = channelAdapter
        channelAdapter.setDensity(preferences.gridSize)
        rvChannels.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            rvChannels.post { updateSpan() }
        }

        // set button click listner
        heroCard.setOnClickListener { resumeLastWatched() }
        EpgManager.addListener(epgListener)
        HealthScanner.addListener(epgListener)
        findViewById<View>(R.id.button_density).setOnClickListener { cycleDensity() }
        findViewById<View>(R.id.button_search).setOnClickListener { openSearch() }
        findViewById<View>(R.id.button_refresh).setOnClickListener { updatePlaylist(false) }
        findViewById<View>(R.id.button_settings).setOnClickListener { openSettings() }
        findViewById<View>(R.id.button_exit).setOnClickListener { finish() }

        // local broadcast receiver to update playlist
        LocalBroadcastManager.getInstance(this)
            .registerReceiver(broadcastReceiver, IntentFilter(MAIN_CALLBACK))

        // set playlist
        if (!Playlist.cached.isCategoriesEmpty()) setPlaylistToAdapter(Playlist.cached)
        else showAlertPlaylistError(getString(R.string.null_playlist))

        // pintasan dari ikon aplikasi (tekan lama): lanjutkan menonton / cari
        when (intent?.getStringExtra("shortcut")) {
            "search" -> rvChannels.post { openSearch() }
            "resume" -> rvChannels.post { resumeLastWatched() }
        }
        intent?.removeExtra("shortcut")
    }

    private fun cardMinWidthDp(): Float {
        return when (preferences.gridSize) {
            0 -> 92f
            2 -> 148f
            else -> 114f
        }
    }

    private fun updateSpan() {
        val width = rvChannels.width
        if (width <= 0) return
        val widthDp = width / resources.displayMetrics.density
        val span = (widthDp / cardMinWidthDp()).toInt().coerceAtLeast(1)
        if (span != gridManager.spanCount) gridManager.spanCount = span
    }

    private fun cycleDensity() {
        val next = (preferences.gridSize + 1) % 3
        preferences.gridSize = next
        channelAdapter.setDensity(next)
        updateSpan()
        val message = when (next) {
            0 -> R.string.density_small
            2 -> R.string.density_large
            else -> R.string.density_medium
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /** Banner "Lanjutkan menonton": tampil hanya jika channel terakhir masih ada di playlist. */
    private fun updateHero() {
        val watched = preferences.watched
        val category = Playlist.cached.categories.getOrNull(watched.catId)
        val channel = category?.channels?.getOrNull(watched.chId)
        if (category == null || channel == null) {
            heroCard.visibility = View.GONE
            heroRow.visibility = View.GONE
            heroChannel = null
            return
        }
        heroChannel = channel
        heroCategoryName = category.name
        heroTitle.text = channel.name
        refreshHeroSubtitle()
        heroRow.visibility = View.VISIBLE
        updateRecents(channel)
        LogoLoader.load(heroLogo, channel.logoUrl, channel.name)
        val wasHidden = heroCard.visibility != View.VISIBLE
        heroCard.visibility = View.VISIBLE
        if (wasHidden) {
            heroCard.alpha = 0f
            heroCard.animate().alpha(1f).setDuration(420).start()
        }
        tintHero(channel.logoUrl)
    }

    /** Subjudul banner: kategori + acara yang sedang tayang (jika panduan acara tersedia). */
    private fun refreshHeroSubtitle() {
        val ch = heroChannel ?: return
        val base = heroCategoryName ?: ""
        val info = EpgManager.query(ch.tvgId, ch.name)
        heroSubtitle.text = if (info != null && info.hasNow) base + " • ▶ " + info.nowTitle else base
    }

    /** Channel lain yang baru ditonton (selain yang ada di banner). */
    private fun updateRecents(hero: Channel) {
        val entries = RecentStore.list()
        if (entries.isEmpty()) {
            rvRecent.visibility = View.GONE
            return
        }
        val wanted = HashSet<String>()
        for (e in entries) wanted.add(e.url)
        val found = HashMap<String, RecentAdapter.Item>()
        val categories = Playlist.cached.categories
        for (catId in categories.indices) {
            val cat = categories[catId]
            if (catId == 0 && cat.isFavorite()) continue
            val channels = cat.channels ?: continue
            for (chId in channels.indices) {
                val url = channels[chId].streamUrl ?: continue
                if (wanted.contains(url) && !found.containsKey(url)) {
                    found[url] = RecentAdapter.Item(channels[chId], catId, chId)
                }
            }
            if (found.size == wanted.size) break
        }
        val items = ArrayList<RecentAdapter.Item>()
        for (e in entries) {
            val item = found[e.url] ?: continue
            if (item.channel.streamUrl == hero.streamUrl) continue
            items.add(item)
        }
        recentAdapter.submit(items)
        rvRecent.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Warna banner mengikuti warna dominan logo channel (dianalisis oleh mesin C++). */
    private fun tintHero(logoUrl: String?) {
        heroTarget?.let { LogoLoader.clear(applicationContext, it) }
        heroTarget = null
        if (logoUrl.isNullOrBlank()) {
            applyHeroTint(0)
            return
        }
        val target = object : CustomTarget<Bitmap>(96, 96) {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                applyHeroTint(NativeEngine.dominantColor(resource))
            }

            override fun onLoadCleared(placeholder: Drawable?) {}

            override fun onLoadFailed(errorDrawable: Drawable?) {
                applyHeroTint(0)
            }
        }
        heroTarget = target
        LogoLoader.loadBitmap(applicationContext, logoUrl, target)
    }

    private fun shade(color: Int, factor: Float): Int {
        return Color.rgb(
            (Color.red(color) * factor).toInt().coerceIn(0, 255),
            (Color.green(color) * factor).toInt().coerceIn(0, 255),
            (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        )
    }

    private fun applyHeroTint(color: Int) {
        if (color == 0) {
            heroCard.setBackgroundResource(R.drawable.bg_hero)
            return
        }
        val lum = (0.299f * Color.red(color) + 0.587f * Color.green(color) +
                0.114f * Color.blue(color)) / 255f
        val dark = shade(color, 0.4f)
        val mid = shade(color, if (lum > 0.6f) 0.5f else 0.8f)
        val density = resources.displayMetrics.density

        fun gradient(withStroke: Boolean): GradientDrawable {
            val d = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(dark, mid))
            d.cornerRadius = 20f * density
            if (withStroke) d.setStroke((2 * density).toInt(), 0xFFA99DFF.toInt())
            return d
        }

        val states = StateListDrawable()
        states.addState(intArrayOf(android.R.attr.state_focused), gradient(true))
        states.addState(intArrayOf(), gradient(false))
        heroCard.background = states
    }

    private fun showDate() {
        val format = java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault())
        textSubtitle.text = format.format(java.util.Date())
    }

    override fun onResume() {
        super.onResume()
        showDate()
        aurora.setAnimating(preferences.animatedBackground)
        channelAdapter.refreshLastWatched()
        updateHero()
        epgHandler.removeCallbacks(epgTick)
        epgHandler.postDelayed(epgTick, 60000L)
    }

    override fun onPause() {
        epgHandler.removeCallbacks(epgTick)
        aurora.stop()
        super.onPause()
    }

    private fun resumeLastWatched() {
        val watched = preferences.watched
        val channels = Playlist.cached.categories.getOrNull(watched.catId)?.channels
        if (channels == null || watched.chId !in channels.indices) {
            Toast.makeText(this, R.string.resume_none, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, PlayerActivity::class.java)
        intent.putExtra(PlayData.VALUE, watched)
        startActivity(intent)
    }

    private fun saveLastCategory(index: Int) {
        val name = Playlist.cached.categories.getOrNull(index)?.name
        if (name != null) preferences.lastCategory = name
    }

    private fun setLoadingPlaylist(show: Boolean) {
        if (show) {
            loading.visibility = View.VISIBLE
            loading.startShimmer()
        }
        else {
            loading.stopShimmer()
            loading.visibility = View.GONE
        }
    }

    private fun showCategory(index: Int, resetScroll: Boolean) {
        val category = Playlist.cached.categories.getOrNull(index)
        if (category == null) {
            channelAdapter.submit(null, 0, false)
            textEmpty.visibility = View.VISIBLE
            textSectionTitle.text = ""
            textSectionCount.visibility = View.GONE
            return
        }

        val isFav = index == 0 && category.isFavorite()
        channelAdapter.submit(category.channels, index, isFav)
        if (resetScroll) {
            rvChannels.scrollToPosition(0)
            // animasi masuk halus untuk kartu channel
            rvChannels.layoutAnimation = AnimationUtils.loadLayoutAnimation(this, R.anim.layout_fade_up)
            rvChannels.scheduleLayoutAnimation()
        }

        val count = category.channels?.size ?: 0
        textEmpty.visibility = if (count == 0) View.VISIBLE else View.GONE
        textSectionTitle.text = category.name
        textSectionCount.text = String.format(getString(R.string.channel_count), count)
        textSectionCount.visibility = View.VISIBLE
    }

    private fun setPlaylistToAdapter(playlistSet: Playlist) {
        // sort category by name
        if(preferences.sortCategory) playlistSet.sortCategories()
        // sort channels by name
        if(preferences.sortChannel) playlistSet.sortChannels()
        // remove channels with empty streamurl
        playlistSet.trimChannelWithEmptyStreamUrl()

        if (playlistSet.categories.isEmpty()) {
            setLoadingPlaylist(false)
            showAlertPlaylistError(getString(R.string.null_playlist))
            return
        }

        // favorites part
        val fav = helper.readFavorites()
            .trimNotExistFrom(playlistSet)
        if (preferences.sortFavorite) fav.sort()
        if (fav?.channels?.isNotEmpty() == true)
            playlistSet.insertFavorite(fav.channels)
        else playlistSet.removeFavorite()

        // write cache
        Playlist.cached = playlistSet
        helper.writeCache(playlistSet)

        // panduan acara (EPG) dimuat di latar belakang
        EpgManager.load(playlistSet)

        // set new playlist
        categoryAdapter = CategoryAdapter(playlistSet.categories) { index ->
            saveLastCategory(index)
            showCategory(index, true)
        }
        rvCategory.adapter = categoryAdapter

        // buka kembali kategori terakhir yang dipilih
        val lastName = preferences.lastCategory
        val lastIndex = playlistSet.categories.indexOfFirst { c -> c.name == lastName }
        val startIndex = if (lastIndex >= 0) lastIndex else 0
        categoryAdapter?.select(startIndex, false)
        rvCategory.scrollToPosition(startIndex)
        showCategory(startIndex, true)

        // unduh logo channel lebih dulu supaya muncul mulus saat digulir
        LogoLoader.prefetch(
            applicationContext,
            (playlistSet.categories.getOrNull(startIndex)?.channels ?: emptyList<Channel>())
                .mapNotNull { it.logoUrl }
        )

        // banner lanjutkan menonton
        updateHero()

        // hide loading
        setLoadingPlaylist(false)
        Toast.makeText(applicationContext, R.string.playlist_updated, Toast.LENGTH_SHORT).show()

        // launch player if playlastwatched is true
        if (preferences.playLastWatched && PlayerActivity.isFirst) {
            val intent = Intent(this, PlayerActivity::class.java)
            intent.putExtra(PlayData.VALUE, preferences.watched)
            this.startActivity(intent)
        }
    }

    private fun updatePlaylist(useCache: Boolean) {
        // show loading
        setLoadingPlaylist(true)

        // clearing adapter
        categoryAdapter?.clear()
        channelAdapter.submit(null, 0, false)
        val playlistSet = Playlist()

        SourcesReader().set(preferences.sources, object: SourcesReader.Result {
            override fun onError(source: String, error: String) {
                val snackbar = Snackbar.make(rvChannels, "[${error.uppercase()}] $source", Snackbar.LENGTH_INDEFINITE)
                snackbar.setAction(android.R.string.ok) { snackbar.dismiss() }
                snackbar.show()
            }

            override fun onResponse(playlist: Playlist?) {
                // merge into playlistset
                if (playlist != null) playlistSet.mergeWith(playlist)
                else Toast.makeText(applicationContext, R.string.playlist_cant_be_parsed, Toast.LENGTH_SHORT).show()
            }

            override fun onFinish() {
                if (!playlistSet.isCategoriesEmpty()) setPlaylistToAdapter(playlistSet)
                else {
                    setLoadingPlaylist(false)
                    showAlertPlaylistError(getString(R.string.null_playlist))
                }
            }
        }).process(useCache)
    }

    private fun showAlertPlaylistError(message: String?) {
        val alert = AlertDialog.Builder(this).apply {
            setTitle(R.string.alert_title_playlist_error)
            setMessage(message)
            setCancelable(false)
            setNeutralButton(R.string.settings) { _,_ -> openSettings() }
            setPositiveButton(R.string.dialog_retry) { _,_ -> updatePlaylist(true) }
        }
        val cache = helper.readCache()
        if (cache != null) {
            alert.setNegativeButton(R.string.dialog_cached) { _,_ -> setPlaylistToAdapter(cache) }
        }
        alert.create().show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.setFullScreenFlags()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when(keyCode) {
            KeyEvent.KEYCODE_MENU -> openSettings()
            else -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    override fun onBackPressed() {
        if (isTelevision || doubleBackToExitPressedOnce) {
            super.onBackPressed()
            finish()
            return
        }
        doubleBackToExitPressedOnce = true
        Toast.makeText(this, getString(R.string.press_back_twice_exit_app), Toast.LENGTH_SHORT).show()
        Handler(Looper.getMainLooper()).postDelayed({ doubleBackToExitPressedOnce = false }, 2000)
    }

    override fun onDestroy() {
        EpgManager.removeListener(epgListener)
        HealthScanner.removeListener(epgListener)
        heroTarget?.let { LogoLoader.clear(applicationContext, it) }
        heroTarget = null
        LocalBroadcastManager.getInstance(this)
            .unregisterReceiver(broadcastReceiver)
        super.onDestroy()
    }

    private fun openSettings(){
        SettingDialog().show(supportFragmentManager.beginTransaction(),null)
    }

    private fun openSearch() {
        SearchDialog().show(supportFragmentManager.beginTransaction(),null)
    }
}
