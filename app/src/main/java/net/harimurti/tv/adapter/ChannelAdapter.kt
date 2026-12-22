package net.harimurti.tv.adapter

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import net.harimurti.tv.epg.EpgManager
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.HealthScanner
import net.harimurti.tv.extra.LogoLoader
import net.harimurti.tv.extra.Preferences
import net.harimurti.tv.model.Channel
import net.harimurti.tv.model.PlayData
import net.harimurti.tv.model.Playlist

interface ChannelClickListener {
    fun onClicked(ch: Channel, catId: Int, chId: Int)
    fun onLongClicked(ch: Channel, catId: Int, chId: Int): Boolean
    fun onFocusChanged(v: View, hasFocus: Boolean)
}

/** Grid kartu channel: logo di atas, nama channel di bawah. */
class ChannelAdapter : RecyclerView.Adapter<ChannelAdapter.ViewHolder>(), ChannelClickListener {
    lateinit var context: Context
    private var channels: ArrayList<Channel>? = null
    private var catId = 0
    private var isFav = false
    private var logoHeightDp = 70
    private var nameSizeSp = 12f

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val logoBox: View = view.findViewById(R.id.logo_container)
        val logo: ImageView = view.findViewById(R.id.img_logo)
        val name: TextView = view.findViewById(R.id.text_name)
        val star: TextView = view.findViewById(R.id.text_fav)
        val now: TextView = view.findViewById(R.id.text_now)
        val epgBar: ProgressBar = view.findViewById(R.id.epg_progress)
        val health: View = view.findViewById(R.id.view_health)
        val lastBadge: View = view.findViewById(R.id.view_last)
    }

    companion object {
        private const val EPG_PAYLOAD = "epg"
    }

    /** Segarkan hanya info "sedang tayang" dan indikator server pada kartu yang terlihat. */
    fun notifyEpgChanged() {
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount, EPG_PAYLOAD)
    }

    private var lastCat = -1
    private var lastCh = -1

    /** Baca channel terakhir ditonton (untuk lencana ▶ pada kartu) lalu segarkan tampilan. */
    fun refreshLastWatched() {
        readLastWatched()
        notifyEpgChanged()
    }

    private fun readLastWatched() {
        val w = Preferences().watched
        lastCat = w.catId
        lastCh = w.chId
    }

    /** Titik status server (hijau/kuning/merah) dan peredupan channel yang servernya tidak terjangkau. */
    private fun bindHealth(holder: ViewHolder, channel: Channel) {
        val status = HealthScanner.statusOf(channel)
        if (status == null) {
            holder.health.visibility = View.GONE
            holder.itemView.alpha = 1f
            return
        }
        holder.health.setBackgroundResource(
            when {
                status < 0 -> R.drawable.dot_red
                status < 400 -> R.drawable.dot_green
                else -> R.drawable.dot_amber
            }
        )
        holder.health.visibility = View.VISIBLE
        holder.itemView.alpha = if (status < 0) 0.45f else 1f
    }

    private fun bindLast(holder: ViewHolder, position: Int) {
        holder.lastBadge.visibility =
            if (!isFav && catId == lastCat && position == lastCh) View.VISIBLE else View.GONE
    }

    private fun bindEpg(holder: ViewHolder, channel: Channel) {
        val info = if (EpgManager.ready) EpgManager.query(channel.tvgId, channel.name) else null
        if (info == null) {
            holder.now.visibility = View.GONE
            holder.epgBar.visibility = View.GONE
            return
        }
        if (info.hasNow) {
            val nowSec = System.currentTimeMillis() / 1000L
            holder.now.text = "▶ " + info.nowTitle
            holder.epgBar.progress = info.progress(nowSec)
            holder.epgBar.visibility = View.VISIBLE
        } else {
            holder.now.text = String.format(
                holder.itemView.context.getString(R.string.epg_next_at),
                EpgFormat.time(info.nextStart), info.nextTitle
            )
            holder.epgBar.visibility = View.GONE
        }
        holder.now.visibility = View.VISIBLE
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            channels?.getOrNull(position)?.let {
                bindEpg(viewHolder, it)
                bindHealth(viewHolder, it)
                bindLast(viewHolder, position)
            }
            return
        }
        super.onBindViewHolder(viewHolder, position, payloads)
    }

    /** 0 = kecil, 1 = sedang, 2 = besar */
    @SuppressLint("NotifyDataSetChanged")
    fun setDensity(level: Int) {
        when (level) {
            0 -> { logoHeightDp = 54; nameSizeSp = 11f }
            2 -> { logoHeightDp = 96; nameSizeSp = 14f }
            else -> { logoHeightDp = 70; nameSizeSp = 12f }
        }
        notifyDataSetChanged()
    }

    private fun isInFavorite(ch: Channel): Boolean {
        return Playlist.favorites.channels.any { c ->
            c.name == ch.name && c.streamUrl == ch.streamUrl && c.drmId == ch.drmId
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(channels: ArrayList<Channel>?, catId: Int, isFav: Boolean) {
        this.channels = channels
        this.catId = catId
        this.isFav = isFav
        readLastWatched()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        context = parent.context
        val view = LayoutInflater.from(context).inflate(R.layout.item_channel, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int) {
        val channel = channels?.getOrNull(position) ?: return
        viewHolder.name.text = channel.name
        viewHolder.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, nameSizeSp)
        LogoLoader.load(viewHolder.logo, channel.logoUrl, channel.name, minOf(position, 14) * 30L)

        // tinggi kotak logo mengikuti ukuran kartu
        val heightPx = (logoHeightDp * context.resources.displayMetrics.density).toInt()
        val lp = viewHolder.logoBox.layoutParams
        if (lp != null && lp.height != heightPx) {
            lp.height = heightPx
            viewHolder.logoBox.layoutParams = lp
        }

        // bintang untuk channel yang sudah masuk favorit
        viewHolder.star.visibility =
            if (!isFav && isInFavorite(channel)) View.VISIBLE else View.GONE

        // panduan acara (EPG), status server, dan lencana "terakhir ditonton"
        bindEpg(viewHolder, channel)
        bindHealth(viewHolder, channel)
        bindLast(viewHolder, position)

        viewHolder.itemView.setOnClickListener {
            val pos = viewHolder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClicked(channel, catId, pos)
        }
        viewHolder.itemView.setOnLongClickListener {
            val pos = viewHolder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onLongClicked(channel, catId, pos) else false
        }
        viewHolder.itemView.setOnFocusChangeListener { v, hasFocus ->
            onFocusChanged(v, hasFocus)
        }
    }

    override fun getItemCount(): Int {
        return channels?.size ?: 0
    }

    override fun onClicked(ch: Channel, catId: Int, chId: Int) {
        val intent = Intent(context, PlayerActivity::class.java)
        intent.putExtra(PlayData.VALUE, PlayData(catId, chId))
        context.startActivity(intent)
    }

    override fun onLongClicked(ch: Channel, catId: Int, chId: Int): Boolean {
        val fav = Playlist.favorites
        if (isFav) {
            channels?.remove(ch)
            fav.remove(ch)

            // notifyupdate
            if (itemCount != 0) {
                notifyItemRemoved(chId)
                notifyItemRangeChanged(0, itemCount)
            } else sendBroadcast(false)

            Toast.makeText(context,
                String.format(context.getString(R.string.removed_from_favorite), ch.name),
                Toast.LENGTH_SHORT).show()
        }
        else {
            val result = fav.insert(ch)

            // notifyupdate
            if (result) sendBroadcast(true)

            val message = if (result) String.format(context.getString(R.string.added_into_favorite), ch.name)
            else String.format(context.getString(R.string.already_in_favorite), ch.name)
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
        fav.save()
        return true
    }

    override fun onFocusChanged(v: View, hasFocus: Boolean) {
        v.startAnimation(hasFocus)
    }

    private fun sendBroadcast(isInserted: Boolean) {
        val callback = if (isInserted) MainActivity.INSERT_FAVORITE else MainActivity.REMOVE_FAVORITE
        LocalBroadcastManager.getInstance(context).sendBroadcast(
            Intent(MainActivity.MAIN_CALLBACK)
                .putExtra(MainActivity.MAIN_CALLBACK, callback))
    }
}
