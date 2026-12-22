package net.harimurti.tv.dialog

import android.content.Context
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.ui.TrackSelectionDialogBuilder
import net.harimurti.tv.R

/** Pemilih trek (video / audio / subtitle) berbasis dialog bawaan Media3. */
object TrackSelectionDialog {
    private val SELECTABLE_TYPES = intArrayOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)

    fun availableTypes(tracks: Tracks): List<Int> {
        val result = ArrayList<Int>()
        for (type in SELECTABLE_TYPES) {
            if (tracks.containsType(type)) result.add(type)
        }
        return result
    }

    fun hasContent(tracks: Tracks): Boolean {
        return availableTypes(tracks).isNotEmpty()
    }

    private fun typeTitle(context: Context, type: Int): String {
        return when (type) {
            C.TRACK_TYPE_VIDEO -> context.getString(R.string.track_video)
            C.TRACK_TYPE_AUDIO -> context.getString(R.string.track_audio)
            else -> context.getString(R.string.track_text)
        }
    }

    fun show(context: Context, player: Player) {
        val types = availableTypes(player.currentTracks)
        if (types.isEmpty()) return
        if (types.size == 1) {
            showFor(context, player, types[0])
            return
        }

        val labels = types.map { typeTitle(context, it) }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.track_selection_title)
            .setItems(labels) { _, which -> showFor(context, player, types[which]) }
            .show()
    }

    private fun showFor(context: Context, player: Player, type: Int) {
        TrackSelectionDialogBuilder(context, typeTitle(context, type), player, type)
            .setAllowAdaptiveSelections(true)
            .setShowDisableOption(type == C.TRACK_TYPE_TEXT)
            .build()
            .show()
    }
}
