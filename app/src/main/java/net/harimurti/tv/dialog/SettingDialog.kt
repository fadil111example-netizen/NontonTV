package net.harimurti.tv.dialog

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatDialog
import androidx.fragment.app.*
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import net.harimurti.tv.MainActivity
import net.harimurti.tv.R
import net.harimurti.tv.epg.EpgManager
import net.harimurti.tv.extension.setFullScreenFlags
import net.harimurti.tv.extra.Preferences
import net.harimurti.tv.model.Playlist

class SettingDialog : DialogFragment() {
    val preferences = Preferences()
    private val tabFragment = arrayOf(SettingSourcesFragment(), SettingAppFragment(), SettingAboutFragment())
    private val tabTitle = arrayOf(R.string.tab_sources, R.string.tab_app, R.string.tab_about)
    private var revertCountryId = ""
    private var isCancelled = true
    private var epgChanged = false

    companion object {
        var isSourcesChanged = false
    }

    @Suppress("DEPRECATION")
    inner class FragmentAdapter(fragmentManager: FragmentManager) :
        FragmentPagerAdapter(fragmentManager, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT) {

        override fun getItem(position: Int): Fragment {
            return tabFragment[position]
        }

        override fun getCount(): Int {
            return tabFragment.size
        }

        override fun getPageTitle(position: Int): CharSequence {
            return getString(tabTitle[position])
        }
    }

    override fun onStart() {
        super.onStart()
        val window = dialog?.window ?: return
        val dm = resources.displayMetrics
        val maxWidth = (760 * dm.density).toInt()
        val width = (dm.widthPixels * 0.92f).toInt().coerceAtMost(maxWidth)
        val height = (dm.heightPixels * 0.92f).toInt()
        window.setLayout(width, height)
        window.setBackgroundDrawableResource(R.drawable.bg_dialog)
        window.setDimAmount(0.7f)
        window.setFullScreenFlags()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return AppCompatDialog(requireActivity(), R.style.SettingsDialogThemeOverlay).apply {
            setTitle(R.string.settings)
            setCanceledOnTouchOutside(false)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.setting_dialog, container, false)

        // init
        isSourcesChanged = false
        SettingAppFragment.launchAtBoot = preferences.launchAtBoot
        SettingAppFragment.playLastWatched = preferences.playLastWatched
        SettingAppFragment.sortFavorite = preferences.sortFavorite
        SettingAppFragment.sortCategory = preferences.sortCategory
        SettingAppFragment.sortChannel = preferences.sortChannel
        SettingAppFragment.optimizePrebuffer = preferences.optimizePrebuffer
        SettingAppFragment.reverseNavigation = preferences.reverseNavigation
        SettingAppFragment.epgEnabled = preferences.epgEnabled
        SettingAppFragment.animatedBackground = preferences.animatedBackground
        SettingAppFragment.epgUrl = preferences.epgUrl
        SettingSourcesFragment.sources = preferences.sources
        revertCountryId = preferences.countryId

        val viewPager = root.findViewById<ViewPager>(R.id.setting_view_pager)
        val tabLayout = root.findViewById<TabLayout>(R.id.setting_tab_layout)

        // view pager
        viewPager.adapter = FragmentAdapter(childFragmentManager)
        // tab layout
        tabLayout.setupWithViewPager(viewPager)
        // button cancel
        root.findViewById<Button>(R.id.setting_cancel_button).setOnClickListener { dismiss() }
        // button ok
        root.findViewById<Button>(R.id.setting_ok_button).setOnClickListener {
            isCancelled = false
            epgChanged = preferences.epgEnabled != SettingAppFragment.epgEnabled ||
                    preferences.epgUrl != SettingAppFragment.epgUrl
            preferences.epgEnabled = SettingAppFragment.epgEnabled
            preferences.animatedBackground = SettingAppFragment.animatedBackground
            preferences.epgUrl = SettingAppFragment.epgUrl
            // setting app
            preferences.launchAtBoot = SettingAppFragment.launchAtBoot
            preferences.playLastWatched = SettingAppFragment.playLastWatched
            preferences.sortFavorite = SettingAppFragment.sortFavorite
            preferences.sortCategory = SettingAppFragment.sortCategory
            preferences.sortChannel = SettingAppFragment.sortChannel
            preferences.optimizePrebuffer = SettingAppFragment.optimizePrebuffer
            preferences.reverseNavigation = SettingAppFragment.reverseNavigation
            // playlist sources
            val sources = SettingSourcesFragment.sources
            if (sources?.filter { s -> s.active }?.size == 0) {
                sources[0].active = true
                Toast.makeText(context, R.string.warning_none_source_active, Toast.LENGTH_SHORT).show()
            }
            preferences.sources = sources
            dismiss()
        }

        return root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (isCancelled) preferences.countryId = revertCountryId
        else if (isSourcesChanged) sendUpdatePlaylist(requireContext())
        else if (epgChanged) EpgManager.load(Playlist.cached)
    }

    private fun sendUpdatePlaylist(context: Context) {
        LocalBroadcastManager.getInstance(context).sendBroadcast(
            Intent(MainActivity.MAIN_CALLBACK)
                .putExtra(MainActivity.MAIN_CALLBACK, MainActivity.UPDATE_PLAYLIST))
    }
}
