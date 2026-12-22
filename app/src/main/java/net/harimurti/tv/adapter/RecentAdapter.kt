package net.harimurti.tv.adapter

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import net.harimurti.tv.R
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.LogoLoader
import net.harimurti.tv.model.Channel

/** Deretan kecil channel yang baru ditonton (di samping banner "Lanjutkan"). */
class RecentAdapter(private val onClick: (Item) -> Unit) : RecyclerView.Adapter<RecentAdapter.ViewHolder>() {
    class Item(val channel: Channel, val catId: Int, val chId: Int)

    private var items: List<Item> = emptyList()

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val logo: ImageView = view.findViewById(R.id.img_logo)
        val name: TextView = view.findViewById(R.id.text_name)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Item>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_recent, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items.getOrNull(position) ?: return
        holder.name.text = item.channel.name
        LogoLoader.load(holder.logo, item.channel.logoUrl, item.channel.name, minOf(position, 6) * 40L)
        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) items.getOrNull(pos)?.let { onClick(it) }
        }
        holder.itemView.setOnFocusChangeListener { v, hasFocus -> v.startAnimation(hasFocus) }
    }

    override fun getItemCount(): Int = items.size
}
