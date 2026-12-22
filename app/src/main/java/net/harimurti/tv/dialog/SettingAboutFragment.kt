package net.harimurti.tv.dialog

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import net.harimurti.tv.BuildConfig
import net.harimurti.tv.R
import net.harimurti.tv.extra.Preferences
import net.harimurti.tv.nativelib.NativeEngine

class SettingAboutFragment: Fragment() {
    @SuppressLint("SetTextI18n")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.setting_about_fragment, container, false)
        root.findViewById<TextView>(R.id.textVersion).text =
            "NontonTV v${BuildConfig.VERSION_NAME} b${BuildConfig.VERSION_CODE}"
        root.findViewById<TextView>(R.id.textUsers).text = Preferences().contributors
        root.findViewById<TextView>(R.id.textNative).text = NativeEngine.info()
        root.findViewById<View>(R.id.button_website).setOnClickListener {
            openWebsite(getString(R.string.website))
        }
        root.findViewById<View>(R.id.button_telegram).setOnClickListener {
            openWebsite(getString(R.string.telegram_group))
        }

        return root
    }

    private fun openWebsite(link: String) {
        val uriLink = Uri.parse(link)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setData(uriLink)
        )
    }
}
