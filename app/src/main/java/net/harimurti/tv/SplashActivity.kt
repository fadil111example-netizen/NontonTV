package net.harimurti.tv

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import androidx.appcompat.app.AppCompatActivity
import android.util.Log
import android.view.View
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.gson.Gson
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.*
import net.harimurti.tv.model.GithubUser
import net.harimurti.tv.model.Playlist
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException

class SplashActivity : AppCompatActivity() {
    private lateinit var textUsers: TextView
    private lateinit var textStatus: TextView
    private val preferences = Preferences()
    private var pulse: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (PlayerActivity.isPipMode) {
            val intent = Intent(this, PlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            this.startActivity(intent)
            this.finish()
            return
        }

        // splash selalu tegak (portrait)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        setContentView(R.layout.activity_splash)
        textUsers = findViewById(R.id.textUsers)
        textStatus = findViewById(R.id.text_status)

        findViewById<TextView>(R.id.text_presents).setOnClickListener {
            openWebsite(getString(R.string.telegram_group))
        }
        findViewById<TextView>(R.id.text_title).setOnClickListener {
            openWebsite(getString(R.string.website))
        }
        textUsers.text = preferences.contributors

        // lencana logo berdenyut pelan
        findViewById<View>(R.id.splash_badge)?.let { badge ->
            pulse = ObjectAnimator.ofPropertyValuesHolder(
                badge,
                PropertyValuesHolder.ofFloat("scaleX", 1f, 1.08f),
                PropertyValuesHolder.ofFloat("scaleY", 1f, 1.08f)
            ).apply {
                duration = 900
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }

        // animasi muncul halus
        for (id in intArrayOf(R.id.text_presents, R.id.layout_banner)) {
            findViewById<View>(id)?.let { v ->
                v.alpha = 0f
                v.animate().alpha(1f).setDuration(800).start()
            }
        }

        // update constributors
        HttpClient(true)
            .create(getString(R.string.gh_contributors).toRequest())
            .enqueue(object: Callback {
                override fun onFailure(call: Call, e: IOException) {
                    Log.e("HttpClient", "Could not get contributors!", e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val content = response.content()
                        if (content.isNullOrBlank()) throw Exception("null content")
                        if (!response.isSuccessful) throw Exception(response.message())
                        val ghUsers = Gson().fromJson(content, Array<GithubUser>::class.java)
                        val users = ghUsers.toStringContributor()
                        preferences.contributors = users
                        setContributors(users)
                    } catch (e: Exception) {
                        Log.e("HttpClient", "Could not get contributors!", e)
                    }
                }
            })

        // first time alert
        if (preferences.isFirstTime) {
            AlertDialog.Builder(this).apply {
                setTitle(R.string.app_name)
                setMessage(R.string.alert_first_time)
                setCancelable(false)
                setPositiveButton(android.R.string.ok) { di,_ ->
                    preferences.isFirstTime = false
                    prepareWhatIsNeeded()
                    di.dismiss()
                }
                setNeutralButton(R.string.button_website) { _,_ ->
                    preferences.isFirstTime = false
                    openWebsite(getString(R.string.website))
                    finish()
                }
                create()
                show()
            }
        }
        else prepareWhatIsNeeded()
    }

    override fun onBackPressed() {
        super.onBackPressed()
        this.finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        // check new release
        lunchMainActivity()

        if (requestCode != 260621) return
        if (!grantResults.contains(PackageManager.PERMISSION_DENIED)) return
        Toast.makeText(this, getString(R.string.must_allow_permissions), Toast.LENGTH_LONG).show()
    }

    private fun prepareWhatIsNeeded() {
        // ask to grant all permissions
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            setStatus(R.string.status_checking_permission)
            val permissions = arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE
            )
            var passes = true
            for (perm in permissions) {
                if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(permissions, 260621)
                    passes = false
                    break
                }
            }
            if (!passes) return
        }

        // check new release
        lunchMainActivity()
    }

    private fun setContributors(users: String?) {
        runOnUiThread {
            textUsers.text = users
        }
    }

    private fun setStatus(resid: Int) {
        runOnUiThread {
            textStatus.setText(resid)
        }
    }

    private fun lunchMainActivity() {
        val playlistSet = Playlist()
        setStatus(R.string.status_preparing_playlist)
        SourcesReader().set(preferences.sources, object: SourcesReader.Result {
            override fun onError(source: String, error: String) {
                runOnUiThread {
                    val message = "Source: $source, Error: $error"
                    Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
                }
            }
            override fun onResponse(playlist: Playlist?) {
                if (playlist != null) playlistSet.mergeWith(playlist)
            }
            override fun onFinish() {
                Playlist.cached = playlistSet
                runOnUiThread { showLogoPreview(playlistSet) }
                val shortcut = this@SplashActivity.intent?.getStringExtra("shortcut")
                Handler(Looper.getMainLooper()).postDelayed({
                    val intent = Intent(applicationContext, MainActivity::class.java)
                    if (shortcut != null) intent.putExtra("shortcut", shortcut)
                    startActivity(intent)
                    finish()
                    overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
                }, 2600)
            }
        }).process(true)
    }

    override fun onDestroy() {
        pulse?.cancel()
        pulse = null
        super.onDestroy()
    }

    /** Tampilkan beberapa logo channel (dari tvg-logo) dengan animasi muncul halus berurutan. */
    private fun showLogoPreview(playlist: Playlist) {
        if (isFinishing || isDestroyed) return
        val strip = findViewById<View>(R.id.logo_strip) ?: return
        val frames = intArrayOf(
            R.id.logo_frame_1, R.id.logo_frame_2, R.id.logo_frame_3,
            R.id.logo_frame_4, R.id.logo_frame_5, R.id.logo_frame_6
        )
        val images = intArrayOf(
            R.id.logo_s1, R.id.logo_s2, R.id.logo_s3, R.id.logo_s4, R.id.logo_s5, R.id.logo_s6
        )

        // ambil channel yang punya logo, dari kategori terakhir yang dibuka (atau yang pertama)
        val categories = playlist.categories
        val last = preferences.lastCategory
        val ordered = ArrayList(categories)
        val lastIndex = ordered.indexOfFirst { it.name == last }
        if (lastIndex > 0) ordered.add(0, ordered.removeAt(lastIndex))

        val picked = ArrayList<net.harimurti.tv.model.Channel>()
        val seen = HashSet<String>()
        loop@ for (category in ordered) {
            for (ch in category.channels ?: continue) {
                val logo = ch.logoUrl
                if (!logo.isNullOrBlank() && seen.add(logo)) {
                    picked.add(ch)
                    if (picked.size >= frames.size) break@loop
                }
            }
        }
        if (picked.isEmpty()) return

        // unduh lebih banyak logo di latar belakang agar layar utama langsung penuh
        val prefetchUrls = ArrayList<String>()
        for (category in ordered.take(1)) {
            category.channels?.forEach { c -> c.logoUrl?.let { prefetchUrls.add(it) } }
        }
        LogoLoader.prefetch(applicationContext, prefetchUrls)

        strip.alpha = 0f
        strip.visibility = View.VISIBLE
        strip.animate().alpha(1f).setDuration(300).start()
        for (i in frames.indices) {
            val frame = findViewById<View>(frames[i])
            val image = findViewById<ImageView>(images[i])
            if (i < picked.size) {
                frame.visibility = View.VISIBLE
                LogoLoader.load(image, picked[i].logoUrl, picked[i].name, 120L + i * 140L)
            } else {
                frame.visibility = View.GONE
            }
        }
    }

    private fun openWebsite(link: String) {
        startActivity(Intent(Intent.ACTION_VIEW).setData(Uri.parse(link)))
    }
}
