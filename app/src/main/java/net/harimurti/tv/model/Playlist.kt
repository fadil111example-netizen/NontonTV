package net.harimurti.tv.model

import com.google.gson.annotations.SerializedName

class Playlist {
    var categories: ArrayList<Category> = ArrayList()
    @SerializedName("drm_licenses")
    var drmLicenses: ArrayList<DrmLicense> = ArrayList()
    @SerializedName("epg_urls")
    var epgUrls: ArrayList<String> = ArrayList()

    companion object {
        var cached = Playlist()
        var favorites = Favorites()
    }
}