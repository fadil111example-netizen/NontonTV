package net.harimurti.tv.adapter

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Filter
import android.widget.Filterable
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.recyclerview.widget.RecyclerView
import net.harimurti.tv.MainActivity
import net.harimurti.tv.PlayerActivity
import net.harimurti.tv.R
import net.harimurti.tv.epg.EpgFormat
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.LogoLoader
import net.harimurti.tv.nativelib.NativeEngine
import net.harimurti.tv.model.Channel
import net.harimurti.tv.model.PlayData
import net.harimurti.tv.model.Playlist

class SearchAdapter (val channels: ArrayList<Channel>, private val listdata: ArrayList<PlayData>) :
    RecyclerView.Adapter<SearchAdapter.ViewHolder>(), Filterable, ChannelClickListener {
    lateinit var context: Context
    var listChannel = ArrayList<Channel>()
    var listPlayData = ArrayList<PlayData>()
    var onResultCount: ((Int) -> Unit)? = null

    /** Hasil pencarian acara: indeks channel pada daftar `channels` + info acaranya. */
    class ProgramHit(val index: Int, val title: String, val start: Long, val stop: Long, val airing: Boolean)

    private var programTexts: ArrayList<String>? = null
    private var programProgress: ArrayList<Int>? = null

    fun clearProgramMode() {
        programTexts = null
        programProgress = null
    }

    @SuppressLint("NotifyDataSetChanged")
    fun showProgramHits(hits: List<ProgramHit>) {
        val ch = ArrayList<Channel>(hits.size)
        val dt = ArrayList<PlayData>(hits.size)
        val texts = ArrayList<String>(hits.size)
        val progress = ArrayList<Int>(hits.size)
        val nowSec = System.currentTimeMillis() / 1000L
        for (h in hits) {
            if (h.index < 0 || h.index >= channels.size) continue
            ch.add(channels[h.index])
            dt.add(listdata[h.index])
            if (h.airing) {
                texts.add("▶ " + h.title)
                val len = h.stop - h.start
                progress.add(if (len > 0) (((nowSec - h.start) * 100) / len).toInt().coerceIn(0, 100) else 0)
            } else {
                texts.add(EpgFormat.time(h.start) + "  " + h.title)
                progress.add(-1)
            }
        }
        listChannel = ch
        listPlayData = dt
        programTexts = texts
        programProgress = progress
        notifyDataSetChanged()
        onResultCount?.invoke(ch.size)
    }

    init {
        NativeEngine.setCorpus(channels.map { c -> c.name ?: "" })
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val logo: ImageView = view.findViewById(R.id.img_logo)
        val name: TextView = view.findViewById(R.id.text_name)
        val now: TextView = view.findViewById(R.id.text_now)
        val epgBar: ProgressBar = view.findViewById(R.id.epg_progress)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        context = parent.context
        val view = LayoutInflater.from(context).inflate(R.layout.item_channel, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int) {
        val channel = listChannel.getOrNull(position) ?: return
        val playdata = listPlayData.getOrNull(position) ?: return

        viewHolder.name.text = channel.name
        LogoLoader.load(viewHolder.logo, channel.logoUrl, channel.name, minOf(position, 14) * 30L)

        // mode acara: tampilkan judul acara pada kartu
        val texts = programTexts
        val progress = programProgress
        if (texts != null && progress != null && position < texts.size) {
            viewHolder.now.text = texts[position]
            viewHolder.now.visibility = View.VISIBLE
            val p = progress[position]
            if (p >= 0) {
                viewHolder.epgBar.progress = p
                viewHolder.epgBar.visibility = View.VISIBLE
            } else {
                viewHolder.epgBar.visibility = View.GONE
            }
        } else {
            viewHolder.now.visibility = View.GONE
            viewHolder.epgBar.visibility = View.GONE
        }

        viewHolder.itemView.setOnClickListener { onClicked(channel, playdata.catId, playdata.chId) }
        viewHolder.itemView.setOnLongClickListener { onLongClicked(channel, playdata.catId, playdata.chId) }
        viewHolder.itemView.setOnFocusChangeListener { v, hasFocus -> onFocusChanged(v, hasFocus) }
    }

    override fun getItemCount(): Int {
        return listChannel.size
    }

    override fun getFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val text = constraint?.toString()?.trim() ?: ""
                if (text.isEmpty()) {
                    listChannel = channels
                    listPlayData = listdata
                } else {
                    // pencarian fuzzy (C++ bila tersedia, jika tidak Kotlin)
                    val order = NativeEngine.search(text)
                    val listCh = ArrayList<Channel>(order.size)
                    val listDt = ArrayList<PlayData>(order.size)
                    for (id in order) {
                        if (id < 0 || id >= channels.size) continue
                        listCh.add(channels[id])
                        listDt.add(listdata[id])
                    }
                    listChannel = listCh
                    listPlayData = listDt
                }
                return FilterResults().apply {
                    values = listChannel
                    count = listChannel.size
                }
            }

            @SuppressLint("NotifyDataSetChanged")
            override fun publishResults(charSequence: CharSequence, filterResults: FilterResults) {
                listChannel = objToArrayList(filterResults.values)
                notifyDataSetChanged()
                onResultCount?.invoke(listChannel.size)
            }

            private fun objToArrayList(obj: Any?): ArrayList<Channel> {
                return if (obj is ArrayList<*>) ArrayList(obj.filterIsInstance<Channel>())
                    else ArrayList()
            }
        }
    }

    override fun onClicked(ch: Channel, catId: Int, chId: Int) {
        val intent = Intent(context, PlayerActivity::class.java)
        intent.putExtra(PlayData.VALUE, PlayData(catId, chId))
        context.startActivity(intent)
    }

    override fun onLongClicked(ch: Channel, catId: Int, chId: Int): Boolean {
        val fav = Playlist.favorites
        val result = fav.insert(ch)
        if (result) {
            LocalBroadcastManager.getInstance(context).sendBroadcast(
                Intent(MainActivity.MAIN_CALLBACK)
                    .putExtra(MainActivity.MAIN_CALLBACK, MainActivity.INSERT_FAVORITE))
            fav.save()
        }

        val message = if (result) String.format(context.getString(R.string.added_into_favorite), ch.name)
        else String.format(context.getString(R.string.already_in_favorite), ch.name)
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

        return true
    }

    override fun onFocusChanged(v: View, hasFocus: Boolean) {
        v.startAnimation(hasFocus)
    }
}
