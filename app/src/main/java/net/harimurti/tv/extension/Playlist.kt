package net.harimurti.tv.extension

import com.google.gson.Gson
import com.google.gson.JsonParseException
import net.harimurti.tv.extra.M3uTool
import net.harimurti.tv.nativelib.NativeEngine
import net.harimurti.tv.model.*

/** Urutkan secara "alami": CH 2 sebelum CH 10, huruf besar/kecil diabaikan (C++ jika tersedia). */
private fun <T> ArrayList<T>.sortNaturally(nameOf: (T) -> String?) {
    if (size < 2) return
    val order = NativeEngine.naturalOrder(map { nameOf(it) ?: "" })
    if (order.size != size) return
    val copy = ArrayList(this)
    for (i in order.indices) this[i] = copy[order[i]]
}

fun Playlist?.sortCategories() {
    this?.categories?.sortNaturally { category -> category.name }
}

fun Playlist?.sortChannels() {
    if (this == null) return
    for (catId in this.categories.indices) {
        this.categories[catId].channels?.sortNaturally { channel -> channel.name }
    }
}

fun Playlist?.trimChannelWithEmptyStreamUrl() {
    if (this == null) return
    for (catId in this.categories.indices) {
        this.categories[catId].channels?.removeAll { channel -> channel.streamUrl.isNullOrBlank() }
    }
    // buang kategori yang sudah kosong supaya tidak tampil sebagai daftar kosong
    this.categories.removeAll { category -> category.channels.isNullOrEmpty() }
}

fun Playlist?.mergeWith(playlist: Playlist?) {
    if (playlist == null) return
    playlist.categories.let { this?.categories?.addAll(it) }
    playlist.drmLicenses.let { this?.drmLicenses?.addAll(it) }
    for (url in playlist.epgUrls) {
        if (this != null && !this.epgUrls.contains(url)) this.epgUrls.add(url)
    }
}

fun Playlist?.insertFavorite(channels: ArrayList<Channel>) {
    if (this == null) return
    if (this.categories.isNotEmpty() && this.categories[0].isFavorite())
        this.categories[0].channels = channels
    else
        this.categories.addFavorite(channels)
}

fun Playlist?.removeFavorite() {
    if (this == null) return
    if (this.categories.isNotEmpty() && this.categories[0].isFavorite())
        this.categories.removeAt(0)
}

fun String?.toPlaylist(): Playlist? {
    // trying to parse json first
    try { return Gson().fromJson(this, Playlist::class.java) }
    catch (e: JsonParseException) { e.printStackTrace() }

    // if not json then m3u
    try { return M3uTool().parse(this) }
    catch (e: Exception) { e.printStackTrace() }

    // content cant be parsed
    return null
}

fun Playlist?.isCategoriesEmpty(): Boolean {
    if (this?.categories?.isEmpty() == true) return true
    return (this?.categories?.count() == 1) && (this.categories[0].channels?.count() == 0)
}