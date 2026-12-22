package net.harimurti.tv.dialog

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import com.google.android.material.textfield.TextInputEditText
import net.harimurti.tv.R
import net.harimurti.tv.extra.HealthScanner
import net.harimurti.tv.model.Playlist

class SettingAppFragment : Fragment() {
    companion object {
        var launchAtBoot = false
        var playLastWatched = false
        var sortFavorite = false
        var sortCategory = false
        var sortChannel = true
        var optimizePrebuffer = true
        var reverseNavigation = false
        var epgEnabled = true
        var animatedBackground = true
        var epgUrl = ""
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.setting_app_fragment, container, false)

        root.findViewById<SwitchCompat>(R.id.launch_at_boot).apply {
            isChecked = launchAtBoot
            setOnClickListener {
                launchAtBoot = isChecked
            }
        }

        root.findViewById<SwitchCompat>(R.id.open_last_watched).apply {
            isChecked = playLastWatched
            setOnClickListener {
                playLastWatched = isChecked
            }
        }

        root.findViewById<SwitchCompat>(R.id.sort_favorite).apply {
            isChecked = sortFavorite
            setOnClickListener {
                sortFavorite = isChecked
                SettingDialog.isSourcesChanged = true
            }
        }

        root.findViewById<SwitchCompat>(R.id.sort_category).apply {
            isChecked = sortCategory
            setOnClickListener {
                sortCategory = isChecked
                SettingDialog.isSourcesChanged = true
            }
        }

        root.findViewById<SwitchCompat>(R.id.sort_channel).apply {
            isChecked = sortChannel
            setOnClickListener {
                sortChannel = isChecked
                SettingDialog.isSourcesChanged = true
            }
        }

        root.findViewById<SwitchCompat>(R.id.optimize_prebuffer).apply {
            isChecked = optimizePrebuffer
            setOnClickListener {
                optimizePrebuffer = isChecked
            }
        }

        root.findViewById<SwitchCompat>(R.id.reverse_navigation).apply {
            isChecked = reverseNavigation
            setOnClickListener {
                reverseNavigation = isChecked
            }
        }

        val scanButton = root.findViewById<Button>(R.id.button_scan_health)
        val scanStatus = root.findViewById<TextView>(R.id.text_scan_status)
        if (HealthScanner.scanning) scanButton.setText(R.string.scan_cancel)
        scanButton.setOnClickListener {
            if (HealthScanner.scanning) {
                HealthScanner.cancel()
                return@setOnClickListener
            }
            scanButton.setText(R.string.scan_cancel)
            scanStatus.text = String.format(getString(R.string.scan_progress), 0)
            HealthScanner.scan(Playlist.cached,
                onProgress = { percent ->
                    if (isAdded) scanStatus.text = String.format(getString(R.string.scan_progress), percent)
                },
                onDone = { alive, dead ->
                    if (isAdded) {
                        scanStatus.text = String.format(getString(R.string.scan_result), alive, dead)
                        scanButton.setText(R.string.scan_start)
                    }
                })
        }

        root.findViewById<SwitchCompat>(R.id.animated_background).apply {
            isChecked = animatedBackground
            setOnClickListener {
                animatedBackground = isChecked
            }
        }

        root.findViewById<SwitchCompat>(R.id.epg_enabled).apply {
            isChecked = epgEnabled
            setOnClickListener {
                epgEnabled = isChecked
            }
        }

        root.findViewById<TextInputEditText>(R.id.input_epg).apply {
            setText(epgUrl)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    epgUrl = s?.toString()?.trim() ?: ""
                }
            })
        }

        return root
    }
}
