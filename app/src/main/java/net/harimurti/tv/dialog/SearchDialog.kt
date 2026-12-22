package net.harimurti.tv.dialog

import android.app.Dialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.fragment.app.DialogFragment
import androidx.recyclerview.widget.GridLayoutManager
import net.harimurti.tv.epg.EpgManager
import java.util.concurrent.Executors
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import net.harimurti.tv.R
import net.harimurti.tv.adapter.SearchAdapter
import net.harimurti.tv.extension.isFavorite
import net.harimurti.tv.model.Channel
import net.harimurti.tv.model.PlayData
import net.harimurti.tv.model.Playlist
import kotlin.math.min

class SearchDialog : DialogFragment() {
    lateinit var searchAdapter: SearchAdapter
    private var programMode = false
    private var inputRef: TextInputEditText? = null
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) inputRef?.setText(text)
        }
    }
    @Volatile private var programToken = 0
    private val programExecutor = Executors.newSingleThreadExecutor()

    override fun onStart() {
        super.onStart()
        val dialog = dialog ?: return
        val window = dialog.window ?: return

        // kotak kecil di tengah layar (bukan overlay penuh)
        val metrics = resources.displayMetrics
        val desiredWidth = (metrics.widthPixels * 0.92f).toInt()
        val maxWidth = (560 * metrics.density).toInt()
        val fixedHeight = (metrics.heightPixels * 0.72f).toInt()

        window.setLayout(min(desiredWidth, maxWidth), fixedHeight)
        window.setGravity(Gravity.CENTER)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        val params = window.attributes
        params.dimAmount = 0.6f
        window.attributes = params
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = AppCompatDialog(requireActivity(), R.style.SettingsDialogThemeOverlay)
        dialog.setCanceledOnTouchOutside(false)
        return dialog
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val dialogView = inflater.inflate(R.layout.search_dialog, container, false)
        val searchList = dialogView.findViewById<RecyclerView>(R.id.search_list)
        val searchInput = dialogView.findViewById<TextInputEditText>(R.id.search_input)
        val searchReset = dialogView.findViewById<ImageView>(R.id.search_reset)
        val searchClose = dialogView.findViewById<Button>(R.id.search_close)
        val searchCount = dialogView.findViewById<TextView>(R.id.search_count)
        val searchEmpty = dialogView.findViewById<TextView>(R.id.search_empty)
        val modeBar = dialogView.findViewById<View>(R.id.search_mode_bar)
        val searchVoice = dialogView.findViewById<ImageView>(R.id.search_voice)
        inputRef = searchInput
        val chipChannel = dialogView.findViewById<TextView>(R.id.chip_channel)
        val chipProgram = dialogView.findViewById<TextView>(R.id.chip_program)

        val channels = ArrayList<Channel>()
        val listdata = ArrayList<PlayData>()
        val playlist = Playlist.cached
        for (catId in playlist.categories.indices) {
            val cat = playlist.categories[catId]
            if (catId == 0 && cat.isFavorite()) continue
            val ch = cat.channels ?: continue
            for (chId in ch.indices) {
                channels.add(ch[chId])
                listdata.add(PlayData(catId, chId))
            }
        }

        // peta id EPG -> indeks channel (untuk pencarian acara)
        val idIndex = HashMap<String, ArrayList<Int>>()
        for (i in channels.indices) {
            val id = channels[i].tvgId
            if (!id.isNullOrEmpty()) idIndex.getOrPut(id) { ArrayList() }.add(i)
        }

        //recycler view
        searchAdapter = SearchAdapter(channels, listdata)
        searchList.adapter = searchAdapter
        searchList.layoutManager = GridLayoutManager(requireContext(), spanColumn())

        // status: petunjuk / jumlah hasil / tidak ditemukan
        searchAdapter.onResultCount = { count ->
            val hasQuery = (searchInput.text?.trim()?.isNotEmpty()) == true
            if (!hasQuery) {
                searchList.visibility = View.GONE
                searchCount.visibility = View.GONE
                searchEmpty.setText(if (programMode) R.string.search_type_hint_program else R.string.search_type_hint)
                searchEmpty.visibility = View.VISIBLE
            } else if (count == 0) {
                searchList.visibility = View.GONE
                searchCount.visibility = View.GONE
                searchEmpty.setText(R.string.search_no_result)
                searchEmpty.visibility = View.VISIBLE
            } else {
                searchList.visibility = View.VISIBLE
                searchEmpty.visibility = View.GONE
                searchCount.text = String.format(getString(R.string.search_result_count), count)
                searchCount.visibility = View.VISIBLE
                searchList.scrollToPosition(0)
            }
        }

        fun updateChips() {
            chipChannel.isSelected = !programMode
            chipProgram.isSelected = programMode
        }

        fun runQuery(text: String) {
            if (!programMode) {
                searchAdapter.clearProgramMode()
                searchAdapter.filter.filter(text)
                return
            }
            val query = text.trim()
            val token = ++programToken
            if (query.isEmpty()) {
                searchAdapter.showProgramHits(emptyList())
                return
            }
            programExecutor.execute {
                val hits = EpgManager.search(query)
                val mapped = ArrayList<SearchAdapter.ProgramHit>()
                for (h in hits) {
                    val list = idIndex[h.channelId] ?: continue
                    for (i in list) mapped.add(SearchAdapter.ProgramHit(i, h.title, h.start, h.stop, h.airing))
                }
                activity?.runOnUiThread {
                    if (isAdded && token == programToken && programMode) searchAdapter.showProgramHits(mapped)
                }
            }
        }

        // pencarian suara: hanya jika perangkat punya pengenal suara
        val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
        if (voiceIntent.resolveActivity(requireContext().packageManager) != null) {
            searchVoice.visibility = View.VISIBLE
            searchVoice.setOnClickListener {
                try {
                    voiceLauncher.launch(voiceIntent)
                } catch (e: ActivityNotFoundException) {
                    searchVoice.visibility = View.GONE
                }
            }
        }

        // pilihan mode hanya muncul bila panduan acara (EPG) tersedia
        if (EpgManager.ready) modeBar.visibility = View.VISIBLE
        updateChips()
        chipChannel.setOnClickListener {
            programMode = false
            updateChips()
            runQuery(searchInput.text?.toString() ?: "")
        }
        chipProgram.setOnClickListener {
            programMode = true
            updateChips()
            runQuery(searchInput.text?.toString() ?: "")
        }

        //edittext
        searchInput.apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    runQuery(s.toString())
                    searchReset.visibility = if(s.isNotEmpty()) View.VISIBLE else View.GONE
                }
            })
        }

        //button cleartext
        searchReset.setOnClickListener {
            searchInput.text?.clear()
        }

        //button close
        searchClose.setOnClickListener {
            dismiss()
        }
        return dialogView
    }

    override fun onDestroyView() {
        inputRef = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        programToken++
        programExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun spanColumn(): Int {
        val metrics = resources.displayMetrics
        val widthPx = min((metrics.widthPixels * 0.92f).toInt(), (560 * metrics.density).toInt())
        // kurangi padding kiri/kanan & list (20dp) lalu bagi lebar kartu minimum
        val usableDp = (widthPx / metrics.density) - 32f
        return (usableDp / 150f).toInt().coerceIn(2, 3)
    }
}
