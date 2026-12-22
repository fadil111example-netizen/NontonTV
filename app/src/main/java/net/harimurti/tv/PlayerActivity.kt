package net.harimurti.tv

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import androidx.appcompat.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.*
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.*
import android.view.animation.AlphaAnimation
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import net.harimurti.tv.dialog.TrackSelectionDialog
import net.harimurti.tv.epg.EpgFormat
import net.harimurti.tv.epg.EpgManager
import net.harimurti.tv.nativelib.NativeEngine
import net.harimurti.tv.nativelib.StreamInfo
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.*
import net.harimurti.tv.model.Category
import net.harimurti.tv.model.Channel
import net.harimurti.tv.model.PlayData
import net.harimurti.tv.model.Playlist
import kotlin.math.ceil

class PlayerActivity : AppCompatActivity() {
    private var doubleBackToExitPressedOnce = false
    private var isTelevision = UiMode().isTelevision()
    private val preferences = Preferences()
    private val network = Network()
    private var category: Category? = null
    private var current: Channel? = null
    private var player: ExoPlayer? = null
    private var lastSeenTracks: Tracks? = null
    private var handlerInfo: Handler? = null
    private var errorCounter = 0
    private var isLocked = false
    private var controllerVisible = false
    private var sleepHandler: Handler? = null
    private var sleepTask: Runnable? = null
    private val zapBuffer = StringBuilder()
    private var zapHandler: Handler? = null
    private var zapTask: Runnable? = null

    // sumber media yang sedang diputar + urutan percobaan format bila gagal dikenali
    private var currentUrl: String = ""
    private var currentMime: String? = null
    private var fallbackStep = 0

    // diagnosis & pemulihan otomatis
    private var playToken = 0
    private var lastSniff: StreamInfo? = null
    private var sniffAttempted = false
    private var infoProbed = false
    private var sniffDepth = 0
    // pola header yang sedang dipakai (otomatis berganti jika server menolak)
    private var policyIndex = 0
    private val policyLog = ArrayList<String>()
    private var lastHttpCode = 0
    private var policySaved = false

    // statistik stream & mode audio (radio)
    private var statsVisible = false
    private val statsHandler = Handler(Looper.getMainLooper())
    private val statsTask = object : Runnable {
        override fun run() {
            updateStats()
            statsHandler.postDelayed(this, 1000L)
        }
    }
    private var ringAnimator: ValueAnimator? = null
    private var audioMode: View? = null
    private lateinit var statsText: TextView
    private lateinit var playerContainer: View
    private lateinit var detailCard: View
    private lateinit var buttonFullscreen: ImageButton
    private lateinit var buttonBoxChannels: View
    private lateinit var buttonBoxSchedule: View
    private lateinit var buttonExpand: View
    private lateinit var boxChannelName: TextView
    private lateinit var boxCategory: TextView
    private lateinit var boxEpg: TextView
    private lateinit var boxQuality: TextView
    private var isFullScreen = false
    // gaya asli kotak info saluran (dipakai lagi saat keluar masuk layar penuh)
    private var infoCategoryBg: android.graphics.drawable.Drawable? = null
    private var infoChannelBg: android.graphics.drawable.Drawable? = null
    private val fallbackMimes = listOf(
        MimeTypes.APPLICATION_M3U8,
        MimeTypes.APPLICATION_MPD,
        MimeTypes.APPLICATION_SS
    )

    // view
    private lateinit var playerView: PlayerView
    private lateinit var layoutInfo: View
    private lateinit var categoryName: TextView
    private lateinit var channelName: TextView
    private lateinit var seekBack: TextView
    private lateinit var seekForward: TextView
    private lateinit var streamInfo: TextView
    private lateinit var epgInfo: TextView
    private lateinit var buttonSchedule: ImageButton
    private var recentPushed = false
    private val epgListener = Runnable { updateEpgInfo() }
    private lateinit var textZap: TextView
    private lateinit var buttonChannels: ImageButton
    private lateinit var trackSelection: ImageButton
    private lateinit var buttonExit: ImageButton
    private lateinit var buttonPrevious: ImageButton
    private lateinit var buttonRewind: ImageButton
    private lateinit var buttonPlayPause: ImageButton
    private lateinit var buttonForward: ImageButton
    private lateinit var buttonNext: ImageButton
    private lateinit var screenMode: ImageButton
    private lateinit var buttonLock: ImageButton
    private lateinit var buttonVolume: ImageButton
    private lateinit var layoutControl: View
    private lateinit var layoutTools: View
    private lateinit var layoutSeekbar: View
    private lateinit var spacerControl: View
    private lateinit var volumeLayout: View
    private lateinit var volumeSeek: SeekBar

    private val broadcastReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent) {
            when(intent.getStringExtra(PLAYER_CALLBACK)) {
                RETRY_PLAYBACK -> retryPlayback(true)
                CLOSE_PLAYER -> finish()
            }
        }
    }

    companion object {
        var isFirst = true
        var isPipMode = false
        const val PLAYER_CALLBACK = "PLAYER_CALLBACK"
        const val RETRY_PLAYBACK = "RETRY_PLAYBACK"
        const val CLOSE_PLAYER = "CLOSE_PLAYER"
        private const val CHANNEL_NEXT = 0
        private const val CHANNEL_PREVIOUS = 1
        private const val CATEGORY_UP = 2
        private const val CATEGORY_DOWN = 3
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // pemutar dibuka dalam kotak (portrait); layar penuh dipicu tombol kotak
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        setContentView(R.layout.activity_player)
        window.setBackgroundDrawableResource(R.color.bg_main)
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        bindViews()
        applyBoxedMode()

        // set this is not first time
        isFirst = false

        // verify playlist
        if (Playlist.cached.isCategoriesEmpty()) {
            Log.e("PLAYER", getString(R.string.player_no_playlist))
            Toast.makeText(this, R.string.player_no_playlist, Toast.LENGTH_SHORT).show()
            this.finish()
            return
        }

        // get categories & channel to play
        try {
            val parcel: PlayData? = intent.getParcelableExtra(PlayData.VALUE)
            category = parcel.let { Playlist.cached.categories[it?.catId as Int] }
            current = parcel.let { category?.channels?.get(it?.chId as Int) }
        }
        catch (e: Exception) {
            Log.e("PLAYER", getString(R.string.player_playdata_error))
            Toast.makeText(this, R.string.player_playdata_error, Toast.LENGTH_SHORT).show()
            this.finish()
            return
        }

        // verify
        if (category == null || current == null) {
            Log.e("PLAYER", getString(R.string.player_no_channel))
            Toast.makeText(this, R.string.player_no_channel, Toast.LENGTH_SHORT).show()
            this.finish()
            return
        }

        // set listener
        bindingListener()
        EpgManager.addListener(epgListener)

        // play the channel
        playChannel()

        // local broadcast receiver to update playlist
        LocalBroadcastManager.getInstance(this)
            .registerReceiver(broadcastReceiver, IntentFilter(PLAYER_CALLBACK))
    }

    private fun bindViews() {
        playerView = findViewById(R.id.player_view)
        layoutInfo = findViewById(R.id.layout_info)
        categoryName = findViewById(R.id.category_name)
        channelName = findViewById(R.id.channel_name)
        seekBack = findViewById(R.id.seek_back)
        seekForward = findViewById(R.id.seek_forward)
        streamInfo = findViewById(R.id.stream_info)
        epgInfo = findViewById(R.id.epg_info)
        buttonSchedule = findViewById(R.id.button_schedule)
        textZap = findViewById(R.id.text_zap)
        buttonChannels = findViewById(R.id.button_channels)

        trackSelection = findViewById(R.id.track_selection)
        buttonExit = findViewById(R.id.button_exit)
        buttonPrevious = findViewById(R.id.button_previous)
        buttonRewind = findViewById(R.id.button_rewind)
        buttonPlayPause = findViewById(R.id.button_play_pause)
        buttonForward = findViewById(R.id.button_forward)
        buttonNext = findViewById(R.id.button_next)
        screenMode = findViewById(R.id.screen_mode)
        buttonLock = findViewById(R.id.button_lock)
        buttonVolume = findViewById(R.id.button_volume)
        layoutControl = findViewById(R.id.layout_control)
        layoutTools = findViewById(R.id.layout_tools)
        layoutSeekbar = findViewById(R.id.layout_seekbar)
        spacerControl = findViewById(R.id.spacer_control)
        volumeLayout = findViewById(R.id.volume_layout)
        volumeSeek = findViewById(R.id.volume_seek)
        statsText = findViewById(R.id.stats_text)

        // elemen tampilan pemutar kotak (mode potret)
        playerContainer = findViewById(R.id.player_container)
        detailCard = findViewById(R.id.detail_card)
        buttonFullscreen = findViewById(R.id.button_fullscreen)
        buttonBoxChannels = findViewById(R.id.button_box_channels)
        buttonBoxSchedule = findViewById(R.id.button_box_schedule)
        buttonExpand = findViewById(R.id.button_expand)
        boxChannelName = findViewById(R.id.box_channel_name)
        boxCategory = findViewById(R.id.box_category)
        boxEpg = findViewById(R.id.box_epg)
        boxQuality = findViewById(R.id.box_quality)

        // simpan gaya asli OSD supaya bisa dikembalikan setelah layar penuh
        infoCategoryBg = categoryName.background
        infoChannelBg = channelName.background

        // tampilan mode audio (radio): di atas video, di bawah tombol kontrol
        val overlay = layoutInflater.inflate(R.layout.layout_audio_mode, null)
        overlay.visibility = View.GONE
        playerView.overlayFrameLayout?.addView(
            overlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        audioMode = overlay
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindingListener() {
        playerView.apply {
            setOnTouchListener(object : OnSwipeTouchListener(this@apply) {
                override fun onSwipeDown() { switchChannel(CATEGORY_UP) }
                override fun onSwipeUp() { switchChannel(CATEGORY_DOWN) }
                override fun onSwipeLeft() { switchChannel(CHANNEL_NEXT) }
                override fun onSwipeRight() { switchChannel(CHANNEL_PREVIOUS) }
                override fun onTapDoubleLeft(click: Int) { doubleTapLeft(click) }
                override fun onTapDoubleRight(click: Int) { doubleTapRight(click) }
                override fun onTapDoubleFinish(click: Int,isLeft: Boolean) {
                    doubleTapFinish(click,isLeft)
                }
            })
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                controllerVisible = (visibility == View.VISIBLE)
                setChannelInformation(visibility == View.VISIBLE)
            })
        }
        trackSelection.setOnClickListener { showTrackSelector() }
        buttonExit.apply {
            visibility = if (isTelevision) View.GONE else View.VISIBLE
            setOnClickListener { finish() }
        }
        buttonPrevious.setOnClickListener { switchChannel(CHANNEL_PREVIOUS) }
        buttonRewind.setOnClickListener { player?.seekBack() }
        buttonForward.setOnClickListener { player?.seekForward() }
        buttonNext.setOnClickListener { switchChannel(CHANNEL_NEXT) }
        buttonChannels.setOnClickListener { showChannelList() }
        buttonSchedule.setOnClickListener { showSchedule() }
        findViewById<View>(R.id.button_box_share)?.setOnClickListener { shareCurrentChannel() }
        buttonPlayPause.setOnClickListener { togglePlayPause() }
        screenMode.setOnClickListener { showMenu(it) }
        buttonFullscreen.setOnClickListener { toggleFullScreen() }
        buttonBoxChannels.setOnClickListener { showChannelList() }
        buttonBoxSchedule.setOnClickListener { showSchedule() }
        buttonExpand.setOnClickListener { toggleFullScreen() }
        buttonLock.apply {
            visibility = if (isTelevision) View.GONE else View.VISIBLE
            setOnClickListener {
                if (!isLocked) {
                    (it as ImageButton).setImageResource(R.drawable.ic_lock)
                    lockControl(true)
                }
            }
            setOnLongClickListener {
                val resId = if (isLocked) R.drawable.ic_lock_open else R.drawable.ic_lock
                (it as ImageButton).setImageResource(resId)
                lockControl(!isLocked); true
            }
        }
        buttonVolume.setOnClickListener { showVolumeMenu() }
        isMute(buttonVolume)
    }

    /** Bagikan nama channel yang sedang ditonton ke aplikasi lain (WhatsApp, Telegram, dll). */
    private fun shareCurrentChannel() {
        val name = current?.name?.trim().orEmpty()
        if (name.isEmpty()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, name)
            putExtra(Intent.EXTRA_TEXT, getString(R.string.share_text, name))
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_channel)))
    }

    private fun togglePlayPause() {
        val p = player ?: return
        if (p.playWhenReady) p.pause() else p.play()
    }

    private fun updatePlayPauseIcon() {
        val playing = player?.playWhenReady == true
        buttonPlayPause.setImageResource(
            if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play)
    }

    @SuppressLint("SetTextI18n")
    private fun doubleTapLeft(clicks: Int) {
        if(player?.isCurrentMediaItemLive == false) {
            seekBack.text = "- ${timeToString((clicks * 10).toDouble())}"
            seekBack.alpha = 1f
            val seekAnimation = AlphaAnimation(0f, 1f)
            seekAnimation.fillAfter = true
            seekBack.startAnimation(seekAnimation)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun doubleTapRight(clicks: Int) {
        if(player?.isCurrentMediaItemLive == false) {
            seekForward.text = "+ ${timeToString((clicks * 10).toDouble())}"
            seekForward.alpha = 1f
            val seekAnimation = AlphaAnimation(0f, 1f)
            seekAnimation.fillAfter = true
            seekForward.startAnimation(seekAnimation)
        }
    }

    private fun doubleTapFinish(clicks: Int, isLeft:Boolean) {
        if(player?.isCurrentMediaItemLive == false) {
            val click = if (isLeft) clicks * -1 else clicks
            val seekAnimation = AlphaAnimation(1f, 0f)
            seekAnimation.duration = 1800
            seekAnimation.fillAfter = true
            if (isLeft) seekBack.startAnimation(seekAnimation)
            else seekForward.startAnimation(seekAnimation)
            seekTime((click * 10000).toLong())
        }
    }

    private fun seekTime(time: Long) {
        val p = player ?: return
        val duration = p.duration
        val max = if (duration == C.TIME_UNSET || duration < 0) Long.MAX_VALUE else duration
        val target = p.currentPosition + time
        p.seekTo(target.coerceIn(0L, max))
    }

    private fun timeToString(time: Double): String {
        val second = time.toInt()
        val rsec = second % 60
        val minute = ceil((second - rsec) / 60.0).toInt()
        val rmin = minute % 60
        val hour = ceil((minute - rmin) / 60.0).toInt()
        return (if (hour > 0) forceTwoDigit(hour) + ":" else "") +
                (if (rmin >= 0 || hour >= 0) forceTwoDigit(rmin) + ":" else "") +
                forceTwoDigit(rsec)
    }

    private fun forceTwoDigit(inp: Int, length: Int = 2): String {
        val added: Int = length - inp.toString().length
        return if (added > 0) {
            "0".repeat(added) + inp.toString()
        } else {
            inp.toString()
        }
    }

    private fun setChannelInformation(visible: Boolean) {
        if (isLocked) return
        // OSD teks (kategori / nama channel / CH • DASH • kualitas) sengaja TIDAK ditampilkan di atas video.
        // Info channel tersedia di kartu bawah video, sehingga layar pemutar bersih.
        layoutInfo.visibility = View.GONE
        volumeLayout.visibility =
            if (visible || isPipMode) View.INVISIBLE else View.VISIBLE

        if (isPipMode) return
        if (visible == controllerVisible) return
        if (visible) playerView.clearFocus()
        else return

        if (handlerInfo == null)
            handlerInfo = Handler(Looper.getMainLooper())

        handlerInfo?.removeCallbacksAndMessages(null)
        handlerInfo?.postDelayed({
                if (controllerVisible) return@postDelayed
                fadeView(layoutInfo, false, View.INVISIBLE)
            },
            playerView.controllerShowTimeoutMs.toLong()
        )
    }

    private fun lockControl(setLocked: Boolean) {
        isLocked = setLocked
        val visibility = if (setLocked) View.INVISIBLE else View.VISIBLE
        layoutInfo.visibility = View.GONE
        buttonExit.visibility = visibility
        buttonFullscreen.visibility = visibility
        layoutControl.visibility = visibility
        layoutTools.visibility = visibility
        screenMode.visibility = visibility
        trackSelection.visibility = visibility
        switchLiveOrVideo()
    }

    private fun switchLiveOrVideo() { switchLiveOrVideo(false) }
    private fun switchLiveOrVideo(reset: Boolean) {
        var visibility = when {
            reset -> View.GONE
            isLocked -> View.INVISIBLE
            player?.isCurrentMediaItemLive == true -> View.GONE
            else -> View.VISIBLE
        }
        layoutSeekbar.visibility = visibility
        spacerControl.visibility = visibility
        // override visibility if not seekable
        if (player?.isCurrentMediaItemSeekable == false) visibility = View.GONE
        buttonRewind.visibility = visibility
        buttonForward.visibility = visibility
    }

    // ================= mode kotak (potret) & layar penuh (landscape) =================

    /** Kembalikan pemutar ke mode kotak 16:9 di dalam layar potret. */
    private fun applyBoxedMode() {
        isFullScreen = false
        playerView.useController = true

        // kotak video 16:9 dengan sudut membulat
        playerContainer.background = getDrawable(R.drawable.bg_player_card)
        (playerContainer as? ViewGroup)?.clipToOutline = false
        val boxParams = playerContainer.layoutParams as ConstraintLayout.LayoutParams
        boxParams.dimensionRatio = "16:9"
        boxParams.width = ConstraintLayout.LayoutParams.MATCH_PARENT
        boxParams.height = 0
        boxParams.setMargins(0, 0, 0, 0)
        playerContainer.layoutParams = boxParams
        playerContainer.visibility = View.VISIBLE

        // kartu info di bawah kotak tampil kembali
        detailCard.visibility = View.VISIBLE

        // info OSD kembali ke ukuran kecil (pas untuk video kotak)
        layoutInfo.scaleX = 1f
        layoutInfo.scaleY = 1f
        layoutInfo.pivotX = 0f
        layoutInfo.pivotY = 0f

        buttonFullscreen.setImageResource(R.drawable.ic_aspect_ratio)
        buttonFullscreen.contentDescription = getString(R.string.watch_fullscreen)

        syncPlayerFrame()
    }

    /** Perbesar ke layar penuh (landscape), atau kembali ke kotak potret. */
    private fun toggleFullScreen() {
        if (isFullScreen) {
            // keluar layar penuh -> potret kotak
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            applyBoxedMode()
        } else {
            // masuk layar penuh -> video memenuhi layar, orientasi landscape
            isFullScreen = true
            playerView.useController = true

            playerContainer.background = getDrawable(R.drawable.bg_player_card_full)
            (playerContainer as? ViewGroup)?.clipToOutline = false
            val fullParams = playerContainer.layoutParams as ConstraintLayout.LayoutParams
            fullParams.dimensionRatio = null
            fullParams.width = ConstraintLayout.LayoutParams.MATCH_PARENT
            fullParams.height = ConstraintLayout.LayoutParams.MATCH_PARENT
            fullParams.setMargins(0, 0, 0, 0)
            playerContainer.layoutParams = fullParams
            playerContainer.visibility = View.VISIBLE

            // sembunyikan kartu info supaya video benar-benar penuh
            detailCard.visibility = View.GONE

            // perbesar info OSD agar tetap terbaca di layar penuh
            val scale = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 1.5f else 1.25f
            layoutInfo.scaleX = scale
            layoutInfo.scaleY = scale
            layoutInfo.pivotX = 0f
            layoutInfo.pivotY = 0f

            buttonFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
            buttonFullscreen.contentDescription = getString(R.string.exit_fullscreen)

            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            syncPlayerFrame()
        }
        playerView.showController()
    }

    /** Cara video diskalakan: selalu 'fit', baik mode kotak maupun layar penuh. */
    private fun syncPlayerFrame() {
        // FIT: rasio video asli dipertahankan (tidak gepeng), sisa layar jadi baris hitam
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    private fun dpToPx(value: Float): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun currentPolicy(): HeaderPolicy {
        return HeaderPolicy.ALL[policyIndex.coerceIn(0, HeaderPolicy.ALL.size - 1)]
    }

    private fun effectiveUserAgent(channel: Channel): String = currentPolicy().userAgent(channel)

    private fun requestHeaders(channel: Channel): HashMap<String, String> =
        currentPolicy().headers(channel, currentUrl)

    private fun mimeFor(kind: Int): String? {
        return when (kind) {
            StreamInfo.HLS -> MimeTypes.APPLICATION_M3U8
            StreamInfo.DASH -> MimeTypes.APPLICATION_MPD
            StreamInfo.SMOOTH -> MimeTypes.APPLICATION_SS
            else -> null
        }
    }

    /** Cari kesalahan status HTTP di rantai penyebab (kadang terbungkus pengecualian lain). */
    private fun findHttpError(error: Throwable): HttpDataSource.InvalidResponseCodeException? {
        var c: Throwable? = error
        var depth = 0
        while (c != null && depth < 8) {
            if (c is HttpDataSource.InvalidResponseCodeException) return c
            c = c.cause
            depth++
        }
        return null
    }

    private fun isFormatError(error: PlaybackException): Boolean {
        return error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
    }

    private fun handleGenericError(error: PlaybackException) {
        // if error more than 5 times, then show message dialog
        if (errorCounter < 5 && network.isConnected()) {
            errorCounter++
            Toast.makeText(applicationContext, error.errorCodeName, Toast.LENGTH_SHORT).show()
            retryPlayback(false)
        }
        else {
            var message = String.format(getString(R.string.player_error_message),
                error.errorCode, error.errorCodeName, error.message)
            if (policyLog.isNotEmpty()) {
                message += "\n\n" + getString(R.string.diag_policy_log) + "\n" +
                        policyLog.joinToString(", ") + "\n" + getString(R.string.diag_policy_hint)
            }
            showMessage(message, true)
        }
    }

    /** Buat ulang player (misalnya dengan User-Agent lain) lalu putar lagi channel yang sama. */
    private fun rebuildPlayer() {
        val channel = current ?: return
        player?.playWhenReady = false
        player?.release()
        player = null
        App.clearCookies()
        if (createPlayer(channel)) loadMedia()
    }

    /** Periksa isi stream yang gagal diputar, lalu perbaiki otomatis atau jelaskan penyebabnya. */
    private fun diagnoseAndRecover(error: PlaybackException) {
        val channel = current
        if (channel == null) {
            handleGenericError(error)
            return
        }
        val token = playToken
        val url = currentUrl
        val userAgent = effectiveUserAgent(channel)
        val headers = requestHeaders(channel)
        Thread {
            val result = StreamProbe.probe(url, userAgent, headers)
            runOnUiThread {
                if (isFinishing || isDestroyed || token != playToken) return@runOnUiThread
                applySniffAfterError(channel, result, error)
            }
        }.start()
    }

    private fun applySniffAfterError(channel: Channel, result: StreamProbe.Result, error: PlaybackException) {
        val info = result.info
        if (info != null) lastSniff = info
        if (info == null || result.httpCode !in 200..299) {
            if (isFormatError(error) && tryNextFormat()) return
            handleGenericError(error)
            return
        }

        // respons bukan stream (halaman web, JSON, XML, kosong)
        if (info.isNotAStream) {
            val resId = when (info.kind) {
                StreamInfo.HTML -> R.string.diag_html
                StreamInfo.JSON -> R.string.diag_json
                StreamInfo.XML -> R.string.diag_xml
                else -> R.string.diag_empty
            }
            showMessage(getString(resId), false, false)
            return
        }

        // link ternyata playlist kecil -> ambil stream pertama di dalamnya
        if (info.kind == StreamInfo.CHANNEL_PLAYLIST) {
            val next = StreamProbe.firstStreamUrl(result.text)
            if (next != null && sniffDepth < 2) {
                sniffDepth++
                currentUrl = next
                currentMime = guessMime(next)
                sniffAttempted = false
                loadMedia()
            } else {
                showMessage(getString(R.string.diag_playlist), false, false)
            }
            return
        }

        if (info.drmMask and StreamInfo.DRM_FAIRPLAY != 0) {
            showMessage(getString(R.string.diag_fairplay), false, false)
            return
        }

        val hasLicense = Playlist.cached.drmLicenses.any { channel.drmId?.equals(it.id) == true }
        if (info.needsLicense && !hasLicense) {
            showMessage(String.format(getString(R.string.diag_drm_missing), info.drmLabel()), false, false)
            return
        }

        // jenis stream berbeda dari dugaan -> ganti parser lalu coba lagi
        val isMedia = info.kind in intArrayOf(
            StreamInfo.HLS, StreamInfo.DASH, StreamInfo.SMOOTH, StreamInfo.MPEGTS, StreamInfo.MP4,
            StreamInfo.FLV, StreamInfo.MATROSKA, StreamInfo.OGG, StreamInfo.MP3, StreamInfo.AAC,
            StreamInfo.WAV, StreamInfo.ASF, StreamInfo.MPEGPS
        )
        if (isMedia) {
            val wanted = mimeFor(info.kind)
            if (wanted != currentMime) {
                currentMime = wanted
                loadMedia()
                return
            }
        }

        if (isFormatError(error) && tryNextFormat()) return
        handleGenericError(error)
    }

    /** Setelah stream HLS/DASH berjalan, ambil detail manifest (varian, resolusi maks, DRM). */
    private fun probeInfoInBackground() {
        if (infoProbed) return
        val mime = currentMime
        if (mime != MimeTypes.APPLICATION_M3U8 && mime != MimeTypes.APPLICATION_MPD) return
        if (!currentUrl.startsWith("http", true)) return
        val channel = current ?: return
        infoProbed = true
        val token = playToken
        val url = currentUrl
        val userAgent = effectiveUserAgent(channel)
        val headers = requestHeaders(channel)
        Thread {
            val result = StreamProbe.probe(url, userAgent, headers, 32 * 1024)
            runOnUiThread {
                if (isFinishing || isDestroyed || token != playToken) return@runOnUiThread
                val info = result.info
                if (info != null && (info.kind == StreamInfo.HLS || info.kind == StreamInfo.DASH)) {
                    lastSniff = info
                    updateStreamInfo()
                }
            }
        }.start()
    }

    private fun toggleStats() {
        statsVisible = !statsVisible
        statsHandler.removeCallbacks(statsTask)
        if (statsVisible) {
            statsText.visibility = View.VISIBLE
            updateStats()
            statsHandler.postDelayed(statsTask, 1000L)
        } else {
            statsText.visibility = View.GONE
        }
    }

    /** Statistik langsung: jenis stream, codec, resolusi, bitrate, buffer, frame terbuang, kecepatan jaringan. */
    private fun updateStats() {
        val p = player ?: return
        val info = lastSniff
        val sb = StringBuilder()
        val typeLabel: String = info?.kindLabel?.takeIf { it.isNotEmpty() } ?: when (currentMime) {
            MimeTypes.APPLICATION_M3U8 -> "HLS"
            MimeTypes.APPLICATION_MPD -> "DASH"
            MimeTypes.APPLICATION_SS -> "Smooth"
            else -> "Auto"
        }
        sb.append("Header: ").append(currentPolicy().name).append("\n")
        sb.append("Type: ").append(typeLabel)
        if (info != null) {
            if (info.variants > 0) sb.append(" • ").append(info.variants).append(" variants")
            if (info.maxHeight > 0) sb.append(" • max ").append(info.maxHeight).append("p")
            if (info.live == 1) sb.append(" • live") else if (info.live == 0) sb.append(" • vod")
            val drm = info.drmLabel()
            if (drm.isNotEmpty()) sb.append("\nDRM: ").append(drm)
        }

        val v = p.videoFormat
        if (v != null) {
            sb.append("\nVideo: ")
            if (v.width > 0 && v.height > 0) sb.append(v.width).append('x').append(v.height) else sb.append('-')
            if (v.frameRate > 0f) sb.append(' ').append(Math.round(v.frameRate)).append("fps")
            if (v.bitrate > 0) sb.append(" • ").append(v.bitrate / 1000).append(" kbps")
            sb.append("\n").append(v.sampleMimeType ?: "").append(' ').append(v.codecs ?: "")
        }
        val a = p.audioFormat
        if (a != null) {
            sb.append("\nAudio: ").append(a.sampleMimeType ?: "-")
            if (a.sampleRate > 0) sb.append(' ').append(a.sampleRate).append("Hz")
            if (a.channelCount > 0) sb.append(' ').append(a.channelCount).append("ch")
        }

        var dropped = 0
        val counters = p.videoDecoderCounters
        if (counters != null) {
            counters.ensureUpdated()
            dropped = counters.droppedBufferCount
        }
        val net = DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate
        sb.append("\nBuffer: ").append(String.format("%.1f", p.totalBufferedDuration / 1000.0)).append("s")
        sb.append(" • Dropped: ").append(dropped)
        if (net > 0) sb.append(" • Net: ").append(String.format("%.1f", net / 1000000.0)).append(" Mbps")
        statsText.text = sb.toString()
    }

    /** Layar khusus untuk stream tanpa video (radio): logo channel dengan cincin berdenyut. */
    private fun setAudioMode(show: Boolean) {
        val overlay = audioMode ?: return
        if (show) {
            overlay.findViewById<TextView>(R.id.audio_title).text = current?.name ?: ""
            LogoLoader.load(overlay.findViewById<ImageView>(R.id.audio_logo), current?.logoUrl, current?.name)
            val ring = overlay.findViewById<View>(R.id.audio_ring)
            if (ringAnimator == null) {
                ringAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1800
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { animator ->
                        val f = animator.animatedValue as Float
                        ring.scaleX = 1f + 0.55f * f
                        ring.scaleY = 1f + 0.55f * f
                        ring.alpha = 0.6f * (1f - f)
                    }
                    start()
                }
            }
            fadeView(overlay, true, View.GONE)
        } else {
            ringAnimator?.cancel()
            ringAnimator = null
            fadeView(overlay, false, View.GONE)
        }
    }

    /** Tampil/hilang dengan fade halus. hideState = View.INVISIBLE atau View.GONE. */
    private fun fadeView(view: View, show: Boolean, hideState: Int) {
        if (show) {
            if (view.visibility != View.VISIBLE) {
                view.alpha = 0f
                view.visibility = View.VISIBLE
            }
            view.animate().setListener(null).alpha(1f).setDuration(240).start()
        } else {
            if (view.visibility != View.VISIBLE) return
            view.animate().alpha(0f).setDuration(240).withEndAction {
                view.visibility = hideState
                view.alpha = 1f
            }.start()
        }
    }

    private fun applyQualityLimit(p: ExoPlayer) {
        val max = preferences.maxQuality
        val builder = p.trackSelectionParameters.buildUpon()
        if (max <= 0) builder.clearVideoSizeConstraints() else builder.setMaxVideoSize(Int.MAX_VALUE, max)
        p.trackSelectionParameters = builder.build()
    }

    private fun showQualityMenu(view: View) {
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        val popupMenu = PopupMenu(this, view).apply {
            inflate(R.menu.quality_mode)
            setOnMenuItemClickListener { m: MenuItem ->
                val value = when (m.itemId) {
                    R.id.quality_auto -> 0
                    R.id.quality_1080 -> 1080
                    R.id.quality_720 -> 720
                    R.id.quality_480 -> 480
                    R.id.quality_360 -> 360
                    else -> -1
                }
                if (m.itemId == R.id.quality_back) {
                    showMenu(view)
                } else if (value >= 0) {
                    preferences.maxQuality = value
                    player?.let { applyQualityLimit(it) }
                    val label = if (value == 0) getString(R.string.quality_auto) else "${value}p"
                    Toast.makeText(this@PlayerActivity,
                        String.format(getString(R.string.quality_set), label), Toast.LENGTH_SHORT).show()
                }
                true
            }
            when (preferences.maxQuality) {
                1080 -> menu.findItem(R.id.quality_1080).isChecked = true
                720 -> menu.findItem(R.id.quality_720).isChecked = true
                480 -> menu.findItem(R.id.quality_480).isChecked = true
                360 -> menu.findItem(R.id.quality_360).isChecked = true
                else -> menu.findItem(R.id.quality_auto).isChecked = true
            }
            setOnDismissListener {
                playerView.controllerShowTimeoutMs = timeout
            }
        }
        popupMenu.show()
    }

    private fun qualityLabel(height: Int): String {
        val tag = when {
            height >= 2160 -> "4K UHD"
            height >= 1440 -> "QHD"
            height >= 1080 -> "FHD"
            height >= 720 -> "HD"
            else -> "SD"
        }
        return "${height}p $tag"
    }

    /** Tampilkan resolusi dan label LIVE di info channel. */
    private fun updateStreamInfo() {
        val p = player
        val parts = ArrayList<String>()
        val chNumber = (category?.channels?.indexOf(current) ?: -1) + 1
        if (chNumber > 0) parts.add("CH $chNumber")
        val typeLabel: String? = lastSniff?.kindLabel?.takeIf { it.isNotEmpty() } ?: when (currentMime) {
            MimeTypes.APPLICATION_M3U8 -> "HLS"
            MimeTypes.APPLICATION_MPD -> "DASH"
            MimeTypes.APPLICATION_SS -> "Smooth"
            else -> null
        }
        if (!typeLabel.isNullOrEmpty()) parts.add(typeLabel)
        val height = p?.videoSize?.height ?: 0
        if (height > 0) parts.add(qualityLabel(height))
        if (p?.isCurrentMediaItemLive == true) parts.add("LIVE")
        streamInfo.text = parts.joinToString(" • ")
        streamInfo.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

        // lencana kualitas pada kartu info (mis. "1080p FHD")
        val qualityText = if (height > 0) qualityLabel(height) else typeLabel.orEmpty()
        boxQuality.text = qualityText
        boxQuality.visibility = if (qualityText.isEmpty()) View.GONE else View.VISIBLE
        updateBoxInfo()
    }

    /** Acara yang sedang tayang & berikutnya (jika panduan acara tersedia). */
    private fun updateEpgInfo() {
        val info = EpgManager.query(current?.tvgId, current?.name)
        buttonSchedule.visibility = if (info == null) View.GONE else View.VISIBLE
        if (info == null) {
            epgInfo.visibility = View.GONE
            boxEpg.visibility = View.GONE
            return
        }
        val lines = ArrayList<String>()
        if (info.hasNow) {
            lines.add(String.format(getString(R.string.epg_now_line), info.nowTitle,
                EpgFormat.time(info.nowStart), EpgFormat.time(info.nowStop)))
        }
        if (info.hasNext) {
            lines.add(String.format(getString(R.string.epg_next_line), info.nextTitle,
                EpgFormat.time(info.nextStart)))
        }
        epgInfo.text = lines.joinToString("\n")
        epgInfo.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE

        // ringkasan acara pada kartu info di bawah kotak video
        boxEpg.text = lines.joinToString("\n")
        boxEpg.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Sinkronkan nama channel & kategori pada kartu info di bawah kotak video. */
    @SuppressLint("SetTextI18n")
    private fun updateBoxInfo() {
        val name = current?.name?.trim().orEmpty()
        boxChannelName.text = name
        boxCategory.text = category?.name?.trim().orEmpty()
    }

    /** Cek keterjangkauan server di thread terpisah, lalu kirim penjelasan ke UI. */
    private fun diagnoseServer(onResult: (String) -> Unit) {
        val url = currentUrl
        if (url.isBlank()) return
        Thread {
            var text = ""
            try {
                val uri = Uri.parse(url)
                val host = uri.host
                if (!host.isNullOrBlank()) {
                    val port = if (uri.port > 0) uri.port else when (uri.scheme?.lowercase()) {
                        "https" -> 443
                        "rtsp", "rtsps" -> 554
                        "rtmp" -> 1935
                        else -> 80
                    }
                    val result = NativeEngine.probe(host, port, 4000)
                    text = when {
                        result >= 0 -> String.format(getString(R.string.diag_ok), result)
                        result == -1 -> getString(R.string.diag_timeout)
                        result == -2 -> getString(R.string.diag_dns)
                        result == -3 -> getString(R.string.diag_refused)
                        else -> ""
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            runOnUiThread { onResult(text) }
        }.start()
    }

    private fun setSleepTimer(minutes: Int) {
        sleepTask?.let { sleepHandler?.removeCallbacks(it) }
        sleepTask = null
        if (minutes <= 0) {
            Toast.makeText(this, R.string.sleep_timer_cancelled, Toast.LENGTH_SHORT).show()
            return
        }

        val handler = sleepHandler ?: Handler(Looper.getMainLooper()).also { sleepHandler = it }
        val task = Runnable {
            Toast.makeText(applicationContext, R.string.sleep_timer_finished, Toast.LENGTH_LONG).show()
            finish()
        }
        sleepTask = task
        handler.postDelayed(task, minutes * 60000L)
        Toast.makeText(this, String.format(getString(R.string.sleep_timer_set), minutes),
            Toast.LENGTH_SHORT).show()
    }

    private fun isDeviceSupportDrm(type: String): Boolean {
        val message = String.format(getString(R.string.device_not_support_drm), type.uppercase())
        if (FrameworkMediaDrm.isCryptoSchemeSupported(type.toUUID())) return true
        AlertDialog.Builder(this).apply {
            setTitle(R.string.player_playback_error)
            setMessage(message)
            setCancelable(false)
            setPositiveButton(getString(R.string.btn_next_channel)) { _,_ -> switchChannel(CHANNEL_NEXT) }
            setNegativeButton(R.string.btn_close) { _,_ -> finish() }
            create()
            show()
        }
        return false
    }

    /** Tebak jenis stream dari url. null = biarkan Media3 menentukan sendiri. */
    private fun guessMime(url: String): String? {
        val lower = url.lowercase()
        return when {
            lower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            lower.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            lower.contains(".ism/") || lower.contains(".isml/") ||
                    lower.substringBefore("?").endsWith(".ism") -> MimeTypes.APPLICATION_SS
            else -> null
        }
    }

    private fun buildMediaItem(): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(currentUrl))
        val mime = currentMime
        if (mime != null) builder.setMimeType(mime)
        return builder.build()
    }

    private fun playChannel() {
        // reset view
        switchLiveOrVideo(true)

        // info nomor channel (kualitas menyusul saat video siap)
        updateStreamInfo()
        updateEpgInfo()

        // set category & channel name
        categoryName.text = category?.name?.trim()
        channelName.text = current?.name?.trim()
        updateBoxInfo()

        val channel = current ?: return
        val streamUrl = channel.streamUrl?.decodeUrl()
        if (streamUrl.isNullOrBlank()) {
            Toast.makeText(this, R.string.player_no_channel, Toast.LENGTH_SHORT).show()
            return
        }
        currentUrl = streamUrl
        currentMime = guessMime(streamUrl)
        fallbackStep = 0
        policyIndex = PolicyStore.get(HealthScanner.hostKey(streamUrl))
        policyLog.clear()
        lastHttpCode = 0
        policySaved = false
        App.clearCookies()
        lastSniff = null
        sniffAttempted = false
        infoProbed = false
        sniffDepth = 0
        recentPushed = false
        playToken++

        if (!createPlayer(channel)) return
        loadMedia()
    }

    /** Membuat ExoPlayer (Media3) lengkap dengan header, DRM, load control, dan renderer. */
    private fun createPlayer(channel: Channel): Boolean {
        // user agent, referer, origin, cookie
        val userAgent = effectiveUserAgent(channel)
        val headers = requestHeaders(channel)

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
            .setUserAgent(userAgent)
        if (headers.isNotEmpty()) httpDataSourceFactory.setDefaultRequestProperties(headers)

        // sebagian pola header meminta kompresi gzip seperti browser
        val resolvedFactory: DataSource.Factory = if (currentPolicy().gzip) {
            ResolvingDataSource.Factory(
                httpDataSourceFactory,
                ResolvingDataSource.Resolver { spec ->
                    spec.buildUpon().setFlags(spec.flags or DataSpec.FLAG_ALLOW_GZIP).build()
                }
            )
        } else {
            httpDataSourceFactory
        }
        val dataSourceFactory = DefaultDataSource.Factory(this, resolvedFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        // drm (Widevine / ClearKey / PlayReady)
        val drmLicense = Playlist.cached.drmLicenses.firstOrNull {
            channel.drmId?.equals(it.id) == true
        }
        if (drmLicense != null) {
            val uuid = drmLicense.type.toUUID()
            if (uuid != C.UUID_NIL) {
                if (!isDeviceSupportDrm(drmLicense.type)) return false

                val drmCallback: MediaDrmCallback =
                    if (uuid == C.CLEARKEY_UUID && !drmLicense.key.isLinkUrl())
                        LocalMediaDrmCallback(drmLicense.key.toClearKey())
                    else
                        HttpMediaDrmCallback(drmLicense.key, httpDataSourceFactory)

                val drmSessionManager: DrmSessionManager = DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .setMultiSession(uuid != C.CLEARKEY_UUID)
                    .build(drmCallback)
                mediaSourceFactory.setDrmSessionManagerProvider { drmSessionManager }
            }
        }

        // optimize prebuffer
        val loadControl: LoadControl = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, 16))
            .setBufferDurationsMs(
                32 * 1024,
                64 * 1024,
                1024,
                1024)
            .setTargetBufferBytes(-1)
            .setPrioritizeTimeOverSizeThresholds(true).build()

        // decoder fallback supaya codec yang gagal otomatis diganti decoder lain
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val playerBuilder = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
        if (preferences.optimizePrebuffer)
            playerBuilder.setLoadControl(loadControl)

        // create player & set listener
        val newPlayer = playerBuilder.build()
        newPlayer.addListener(PlayerListener())
        player = newPlayer

        // set player view
        playerView.player = newPlayer
        syncPlayerFrame()
        playerView.requestFocus()

        newPlayer.playbackParameters = PlaybackParameters(preferences.speedMode)
        newPlayer.volume = preferences.volume
        applyQualityLimit(newPlayer)
        updatePlayPauseIcon()
        return true
    }

    private fun loadMedia() {
        val p = player ?: return
        p.playWhenReady = true
        p.setMediaItem(buildMediaItem())
        p.prepare()
    }

    private fun switchChannel(mode: Int): Boolean {
        if (isLocked) return true
        switchChannel(mode, false)
        playerView.hideController()
        return true
    }

    private fun switchChannel(mode: Int, lastCh: Boolean) {
        val catId = Playlist.cached.categories.indexOf(category)
        val chId = category?.channels?.indexOf(current) ?: 0
        when(mode) {
            CATEGORY_UP -> {
                val previous = catId - 1
                if (previous > -1) {
                    category = Playlist.cached.categories[previous]
                    current = if (lastCh) category?.channels?.get(category?.channels?.size?.minus(1) ?: 0)
                    else category?.channels?.get(0)
                }
                else {
                    Toast.makeText(this, R.string.top_category, Toast.LENGTH_SHORT).show()
                    return
                }
            }
            CATEGORY_DOWN -> {
                val next = catId + 1
                if (next < Playlist.cached.categories.size) {
                    category = Playlist.cached.categories[next]
                    current = category?.channels?.get(0)
                }
                else {
                    Toast.makeText(this, R.string.bottom_category, Toast.LENGTH_SHORT).show()
                    return
                }
            }
            CHANNEL_PREVIOUS -> {
                val previous = chId - 1
                if (previous > -1) {
                    current = category?.channels?.get(previous)
                }
                else {
                    switchChannel(CATEGORY_UP, true)
                    return
                }
            }
            CHANNEL_NEXT -> {
                val next = chId + 1
                if (next < (category?.channels?.size ?: 0)) {
                    current = category?.channels?.get(next)
                }
                else {
                    switchChannel(CATEGORY_DOWN)
                    return
                }
            }
        }

        // reset player & play
        restartPlayback()
    }

    private fun restartPlayback() {
        errorCounter = 0
        player?.playWhenReady = false
        player?.release()
        player = null
        playChannel()
    }

    /** Pindah ke channel nomor [index] (mulai dari 0) pada kategori yang sedang aktif. */
    private fun jumpToChannel(index: Int) {
        val channels = category?.channels
        if (channels == null || index < 0 || index >= channels.size) {
            Toast.makeText(this, R.string.player_no_channel, Toast.LENGTH_SHORT).show()
            return
        }
        if (channels[index] === current) return
        current = channels[index]
        restartPlayback()
    }

    /** Jadwal acara channel ini: yang sedang tayang dan berikutnya. */
    private fun showSchedule() {
        val items = EpgManager.schedule(current?.tvgId, current?.name, 15)
        if (items.isEmpty()) return
        val labels = Array(items.size) { i ->
            val item = items[i]
            (if (item.airing) "▶ " else "     ") + EpgFormat.time(item.start) + "–" +
                    EpgFormat.time(item.stop) + "   " + item.title
        }
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        AlertDialog.Builder(this).apply {
            setTitle(current?.name)
            setItems(labels) { _, _ -> }
            setNegativeButton(R.string.btn_close, null)
            setOnDismissListener { playerView.controllerShowTimeoutMs = timeout }
        }.show()
    }

    private fun showChannelList() {
        val channels = category?.channels ?: return
        if (channels.isEmpty()) return
        val names = Array(channels.size) { i -> "${i + 1}. ${channels[i].name ?: ""}" }
        val checked = channels.indexOf(current)
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        AlertDialog.Builder(this).apply {
            setTitle(category?.name)
            setSingleChoiceItems(names, checked) { di, which ->
                di.dismiss()
                jumpToChannel(which)
            }
            setNegativeButton(R.string.btn_close, null)
            setOnDismissListener { playerView.controllerShowTimeoutMs = timeout }
        }.show()
    }

    /** Ketik nomor channel lewat remote / keyboard (angka 0-9). */
    private fun handleDigit(digit: Int) {
        if (zapBuffer.length >= 4) zapBuffer.setLength(0)
        zapBuffer.append(digit)
        textZap.text = zapBuffer.toString()
        textZap.visibility = View.VISIBLE

        val handler = zapHandler ?: Handler(Looper.getMainLooper()).also { zapHandler = it }
        zapTask?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            val number = zapBuffer.toString().toIntOrNull() ?: 0
            zapBuffer.setLength(0)
            textZap.visibility = View.GONE
            if (number > 0) jumpToChannel(number - 1)
        }
        zapTask = task
        handler.postDelayed(task, 1800)
    }

    private fun retryPlayback(force: Boolean) {
        if (force) {
            loadMedia()
            return
        }

        AsyncSleep().task(object : AsyncSleep.Task {
            override fun onFinish() {
                retryPlayback(true)
            }
        }).start(1)
    }

    /** Coba format lain (HLS -> DASH -> SmoothStreaming) bila format tidak dikenali. Return true jika dicoba. */
    private fun tryNextFormat(): Boolean {
        while (fallbackStep < fallbackMimes.size) {
            val mime = fallbackMimes[fallbackStep]
            fallbackStep++
            if (mime == currentMime) continue
            currentMime = mime
            loadMedia()
            return true
        }
        return false
    }

    private inner class PlayerListener : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    errorCounter = 0
                    val catId = Playlist.cached.categories.indexOf(category)
                    val chId = category?.channels?.indexOf(current) ?: 0
                    preferences.watched = PlayData(catId, chId)
                    switchLiveOrVideo()
                    updateStreamInfo()
                    updateEpgInfo()
                    probeInfoInBackground()
                    // ingat pola header yang berhasil untuk server ini
                    if (policyIndex > 0 && !policySaved) {
                        policySaved = true
                        PolicyStore.save(HealthScanner.hostKey(currentUrl), policyIndex)
                    }
                    if (!recentPushed) {
                        recentPushed = true
                        current?.let { RecentStore.push(it) }
                    }
                }
                Player.STATE_ENDED -> retryPlayback(true)
                else -> { }
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            updateStreamInfo()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            updatePlayPauseIcon()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) setChannelInformation(true)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (player?.playWhenReady == false) return

            // siaran langsung tertinggal -> lompat ke posisi live
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player?.seekToDefaultPosition()
                player?.prepare()
                return
            }

            // server menolak (HTTP 4xx/5xx): coba pola header berikutnya (UA, Referer, Origin, Accept, gzip)
            val httpError = findHttpError(error)
            if (httpError != null) {
                lastHttpCode = httpError.responseCode
                policyLog.add(currentPolicy().name + ": " + httpError.responseCode)
                // 404/410 biasanya benar-benar tidak ada: coba sedikit saja
                val limit = if (httpError.responseCode == 404 || httpError.responseCode == 410) 3
                else HeaderPolicy.ALL.size
                if (policyIndex + 1 < limit) {
                    policyIndex++
                    rebuildPlayer()
                    return
                }
            }

            // pertama kali gagal: periksa isi stream (mesin C++) untuk tahu penyebab sebenarnya
            if (!sniffAttempted && currentUrl.startsWith("http", true)) {
                sniffAttempted = true
                diagnoseAndRecover(error)
                return
            }

            if (isFormatError(error) && tryNextFormat()) return
            handleGenericError(error)
        }

        override fun onTracksChanged(tracks: Tracks) {
            trackSelection.visibility =
                if (!isLocked && TrackSelectionDialog.hasContent(tracks)) View.VISIBLE else View.GONE

            // stream tanpa video (radio) -> tampilkan layar mode audio
            setAudioMode(tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.containsType(C.TRACK_TYPE_VIDEO))

            if (tracks == lastSeenTracks) return
            else lastSeenTracks = tracks

            val isVideoProblem = tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                    !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
            val isAudioProblem = tracks.containsType(C.TRACK_TYPE_AUDIO) &&
                    !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
            if (!isVideoProblem && !isAudioProblem) return

            val problem = when {
                isVideoProblem && isAudioProblem -> "video & audio"
                isVideoProblem -> "video"
                else -> "audio"
            }
            val message = String.format(getString(R.string.error_unsupported), problem)
            if (isVideoProblem) showMessage(message, false)
            else Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun showMessage(message: String, autoretry: Boolean, diagnose: Boolean = true) {
        if (isFinishing || isDestroyed) return
        val countdown = AsyncSleep()
        val waitInSecond = 30
        val btnRetryText = if (autoretry) String.format(getString(R.string.btn_retry_count), waitInSecond) else getString(R.string.btn_retry)
        val builder = AlertDialog.Builder(this).apply {
            setTitle(R.string.player_playback_error)
            setMessage(message)
            setCancelable(false)
            setNegativeButton(getString(R.string.btn_next_channel)) { di,_ ->
                switchChannel(CHANNEL_NEXT)
                di.dismiss()
            }
            setPositiveButton(btnRetryText) { di,_ ->
                retryPlayback(true)
                di.dismiss()
            }
            setNeutralButton(R.string.btn_close) { di,_ ->
                di.dismiss()
                finish()
            }
            setOnDismissListener { countdown.stop() }
            create()
        }
        val dialog = builder.show()

        // diagnosis singkat: apakah server channel ini bisa dijangkau?
        if (diagnose) {
            diagnoseServer { diagnosis ->
                if (!isFinishing && !isDestroyed && dialog.isShowing && diagnosis.isNotEmpty()) {
                    dialog.setMessage(message + "\n\n" + diagnosis)
                }
            }
        }

        if (!autoretry) return
        countdown.task(object : AsyncSleep.Task{
            override fun onCountDown(count: Int) {
                val text = if (count <= 0) getString(R.string.btn_retry)
                else String.format(getString(R.string.btn_retry_count), count)
                dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.text = text
            }

            override fun onFinish() {
                dialog.dismiss()
                retryPlayback(true)
            }
        }).start(waitInSecond)
    }

    private fun showTrackSelector(): Boolean {
        val p = player ?: return true
        TrackSelectionDialog.show(this, p)
        return true
    }

    private fun showMenu(view: View) {
        PopupMenu(this, view).apply {
            inflate(R.menu.setting_mode)
            setOnMenuItemClickListener { m: MenuItem ->
                when(m.itemId) {
                    R.id.speed_mode -> showSpeedMenu(view)
                    R.id.sleep_mode -> showSleepMenu(view)
                    R.id.quality_mode -> showQualityMenu(view)
                    R.id.stats_mode -> toggleStats()
                    else -> showScreenMenu(view)
                }
                true
            }
            show()
        }
    }

    private fun showScreenMenu(view: View) {
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        val popupMenu = PopupMenu(this, view).apply {
            inflate(R.menu.screen_resize_mode)
            setOnMenuItemClickListener { m: MenuItem ->
                val mode = when(m.itemId) {
                    R.id.mode_fit -> 0
                    R.id.mode_fixed_width -> 1
                    R.id.mode_fixed_height -> 2
                    R.id.mode_fill -> 3
                    R.id.mode_zoom -> 4
                    else -> 5
                }
                if (playerView.resizeMode != mode && mode != 5) {
                    playerView.resizeMode = mode
                    preferences.resizeMode = mode
                }
                if(m.itemId == R.id.mode_back) showMenu(view) else showScreenMenu(view)
                true
            }
            //set check preference
            when(preferences.resizeMode) {
                0 -> menu.findItem(R.id.mode_fit).isChecked = true
                1 -> menu.findItem(R.id.mode_fixed_width).isChecked = true
                2 -> menu.findItem(R.id.mode_fixed_height).isChecked = true
                3 -> menu.findItem(R.id.mode_fill).isChecked = true
                4 -> menu.findItem(R.id.mode_zoom).isChecked = true
            }
            setOnDismissListener {
                playerView.controllerShowTimeoutMs = timeout
            }
        }
        showPopupWithIcons(popupMenu)
    }

    private fun showSleepMenu(view: View) {
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        PopupMenu(this, view).apply {
            inflate(R.menu.sleep_timer_mode)
            setOnMenuItemClickListener { m: MenuItem ->
                when (m.itemId) {
                    R.id.sleep_back -> showMenu(view)
                    R.id.sleep_off -> setSleepTimer(0)
                    R.id.sleep_15 -> setSleepTimer(15)
                    R.id.sleep_30 -> setSleepTimer(30)
                    R.id.sleep_45 -> setSleepTimer(45)
                    R.id.sleep_60 -> setSleepTimer(60)
                    R.id.sleep_90 -> setSleepTimer(90)
                    R.id.sleep_120 -> setSleepTimer(120)
                }
                true
            }
            setOnDismissListener {
                playerView.controllerShowTimeoutMs = timeout
            }
            show()
        }
    }

    private fun showSpeedMenu(view: View) {
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        val popupMenu = PopupMenu(this, view).apply {
            inflate(R.menu.playback_speed_mode)
            setOnMenuItemClickListener { m: MenuItem ->
                val speed = when(m.itemId) {
                    R.id.speed_0_25 -> 0.25F
                    R.id.speed_0_50 -> 0.5F
                    R.id.speed_0_75 -> 0.75F
                    R.id.speed_1_00 -> 1F
                    R.id.speed_1_25 -> 1.25F
                    R.id.speed_1_50 -> 1.5F
                    R.id.speed_1_75 -> 1.75F
                    R.id.speed_2_00 -> 2F
                    else -> 0F
                }
                if(preferences.speedMode != speed && speed != 0F) {
                    player?.playbackParameters = PlaybackParameters(speed)
                    preferences.speedMode = speed
                    showSpeedMenu(view)
                }

                if(m.itemId == R.id.speed_back) showMenu(view)
                true
            }
            //set check preference
            when(preferences.speedMode) {
                0.25F -> menu.findItem(R.id.speed_0_25).isChecked = true
                0.5F -> menu.findItem(R.id.speed_0_50).isChecked = true
                0.75F -> menu.findItem(R.id.speed_0_75).isChecked = true
                1F -> menu.findItem(R.id.speed_1_00).isChecked = true
                1.25F -> menu.findItem(R.id.speed_1_25).isChecked = true
                1.5F -> menu.findItem(R.id.speed_1_50).isChecked = true
                1.75F -> menu.findItem(R.id.speed_1_75).isChecked = true
                2F -> menu.findItem(R.id.speed_2_00).isChecked = true
            }
            setOnDismissListener {
                playerView.controllerShowTimeoutMs = timeout
            }
        }
        showPopupWithIcons(popupMenu)
    }

    private fun showPopupWithIcons(popupMenu: PopupMenu) {
        //force show icon
        try {
            val popup = PopupMenu::class.java.getDeclaredField("mPopup")
            popup.isAccessible = true
            val menu = popup.get(popupMenu)
            menu.javaClass
                .getDeclaredMethod("setForceShowIcon", Boolean::class.java)
                .invoke(menu, true)
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            popupMenu.show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showVolumeMenu() {
        volumeLayout.visibility = View.VISIBLE
        volumeSeek.apply {
            progress = (preferences.volume * 100).toInt()
            setOnSeekBarChangeListener(object :
                OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, i: Int, b: Boolean) {
                    preferences.volume = i.toFloat() / 100
                    player?.volume = preferences.volume
                    isMute(buttonVolume)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            })
        }
    }

    private fun isMute(v: ImageButton){
        when (preferences.volume) {
            0F -> v.setImageResource(R.drawable.ic_volume_off)
            else -> v.setImageResource(R.drawable.ic_volume_on)
        }
    }

    override fun onResume() {
        super.onResume()
        player?.playWhenReady = true
    }

    override fun onPause() {
        super.onPause()
        player?.playWhenReady = false
    }

    @Suppress("DEPRECATION")
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == false) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val params = PictureInPictureParams.Builder().build()
                enterPictureInPictureMode(params)
            }
            else {
                enterPictureInPictureMode()
            }
        }
    }

    override fun onPictureInPictureModeChanged(pip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(pip, config)
        isPipMode = pip
        setChannelInformation(!pip)
        playerView.useController = !pip
        player?.playWhenReady = true
        // saat PIP, sembunyikan kartu info supaya hanya video yang tampil
        detailCard.visibility =
            if (pip) View.GONE
            else if (isFullScreen) View.GONE else View.VISIBLE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // samakan skala info OSD dengan orientasi terkini
        if (isFullScreen) {
            val scale = if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) 1.5f else 1.25f
            layoutInfo.scaleX = scale
            layoutInfo.scaleY = scale
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.setFullScreenFlags()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!controllerVisible && keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            playerView.showController()
            return true
        }
        if (isLocked) return true
        if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            handleDigit(keyCode - KeyEvent.KEYCODE_0)
            return true
        }
        if (keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) {
            handleDigit(keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            return true
        }
        when(keyCode) {
            KeyEvent.KEYCODE_MENU -> return showTrackSelector()
            KeyEvent.KEYCODE_PAGE_UP -> return switchChannel(CATEGORY_UP)
            KeyEvent.KEYCODE_PAGE_DOWN -> return switchChannel(CATEGORY_DOWN)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> return switchChannel(CHANNEL_PREVIOUS)
            KeyEvent.KEYCODE_MEDIA_NEXT -> return switchChannel(CHANNEL_NEXT)
            KeyEvent.KEYCODE_MEDIA_PLAY -> { player?.play(); return true; }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { player?.pause(); return true; }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                togglePlayPause()
                return true
            }
        }
        if (player?.isCurrentMediaItemLive == false) {
            when(keyCode) {
                KeyEvent.KEYCODE_MEDIA_REWIND -> { player?.seekBack(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { player?.seekForward(); return true }
            }
        }
        if (controllerVisible) return super.onKeyUp(keyCode, event)
        if (!preferences.reverseNavigation) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> return switchChannel(CATEGORY_UP)
                KeyEvent.KEYCODE_DPAD_DOWN -> return switchChannel(CATEGORY_DOWN)
                KeyEvent.KEYCODE_DPAD_LEFT -> return switchChannel(CHANNEL_PREVIOUS)
                KeyEvent.KEYCODE_DPAD_RIGHT -> return switchChannel(CHANNEL_NEXT)
            }
        } else {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> return switchChannel(CHANNEL_NEXT)
                KeyEvent.KEYCODE_DPAD_DOWN -> return switchChannel(CHANNEL_PREVIOUS)
                KeyEvent.KEYCODE_DPAD_LEFT -> return switchChannel(CATEGORY_UP)
                KeyEvent.KEYCODE_DPAD_RIGHT -> return switchChannel(CATEGORY_DOWN)
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onBackPressed() {
        if (isLocked) return
        if (isTelevision || doubleBackToExitPressedOnce) {
            super.onBackPressed()
            finish(); return
        }
        doubleBackToExitPressedOnce = true
        Toast.makeText(this, getString(R.string.press_back_twice_exit_player), Toast.LENGTH_SHORT).show()
        Handler(Looper.getMainLooper()).postDelayed({ doubleBackToExitPressedOnce = false }, 2000)
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
    }

    override fun onDestroy() {
        sleepTask?.let { sleepHandler?.removeCallbacks(it) }
        sleepTask = null
        EpgManager.removeListener(epgListener)
        statsHandler.removeCallbacks(statsTask)
        ringAnimator?.cancel()
        ringAnimator = null
        zapTask?.let { zapHandler?.removeCallbacks(it) }
        zapTask = null
        handlerInfo?.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        LocalBroadcastManager.getInstance(this)
            .unregisterReceiver(broadcastReceiver)
        super.onDestroy()
    }
}
