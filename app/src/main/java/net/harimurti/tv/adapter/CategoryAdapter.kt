package net.harimurti.tv.adapter

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import net.harimurti.tv.R
import net.harimurti.tv.extension.*
import net.harimurti.tv.extra.Preferences
import net.harimurti.tv.model.Category
import net.harimurti.tv.model.Playlist

/** Daftar kategori vertikal di sisi kiri (gaya TiviMate). */
class CategoryAdapter(
    private val categories: ArrayList<Category>?,
    private val onSelected: (Int) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {

    var selected = 0
        private set

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.text_category)
        val count: TextView = view.findViewById(R.id.text_count)
        val icon: TextView = view.findViewById(R.id.text_icon)
    }

    companion object {
        /** Ikon emoji (yang sudah lama ada di Android) berdasarkan kata kunci nama kategori. */
        fun iconFor(name: String?, favorite: Boolean): String {
            if (favorite) return "⭐"
            val n = (name ?: "").lowercase()
            fun has(vararg keys: String) = keys.any { n.contains(it) }
            return when {
                has("news", "berita", "info") -> "📰"
                has("sport", "olahraga", "soccer", "football", "bola", "racing") -> "⚽"
                has("movie", "film", "cinema", "series", "drama") -> "🎬"
                has("kid", "anak", "cartoon", "animation", "child", "family") -> "👶"
                has("music", "musik", "radio", "concert") -> "🎵"
                has("doc", "knowledge", "education", "edukasi", "science", "history", "nature") -> "🎓"
                has("relig", "islam", "quran", "church", "christian", "hindu", "buddha") -> "🕌"
                has("entertain", "hiburan", "comedy", "variety", "lifestyle", "show") -> "🎭"
                has("business", "finance", "ekonomi", "bisnis", "shopping") -> "💼"
                has("travel", "wisata", "outdoor", "world") -> "🌍"
                else -> "📺"
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, position: Int) {
        val category = categories?.getOrNull(position)
        val isFav = position == 0 && category.isFavorite()
        val title = category?.name ?: ""
        viewHolder.name.text = title
        viewHolder.icon.text = iconFor(title, isFav)
        viewHolder.count.text = (category?.channels?.size ?: 0).toString()
        viewHolder.itemView.isSelected = position == selected
        viewHolder.itemView.setOnClickListener {
            val pos = viewHolder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) select(pos, true)
        }
    }

    override fun getItemCount(): Int {
        return categories?.size ?: 0
    }

    fun select(position: Int, notifyListener: Boolean) {
        if (position < 0 || position >= itemCount) return
        val old = selected
        selected = position
        if (old in 0 until itemCount) notifyItemChanged(old)
        notifyItemChanged(position)
        if (notifyListener) onSelected(position)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun clear() {
        categories?.clear()
        selected = 0
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun insertOrUpdateFavorite() {
        val list = categories ?: return
        val fav = Playlist.favorites
        if (Preferences().sortFavorite) fav.sort()
        if (list.isNotEmpty() && list[0].isFavorite()) {
            list[0].channels = fav.channels
        } else {
            list.addFavorite(fav.channels)
            selected += 1
        }
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun removeFavorite() {
        val list = categories ?: return
        if (list.isNotEmpty() && list[0].isFavorite()) {
            list.removeAt(0)
            selected = if (selected > 0) selected - 1 else 0
            if (selected >= list.size) selected = if (list.isEmpty()) 0 else list.size - 1
            notifyDataSetChanged()
        }
    }
}
