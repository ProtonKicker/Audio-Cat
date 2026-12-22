package com.audiocat.ui.songs

import android.view.View
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * The chip row that narrows the song list.
 *
 * The chips are the single source of truth for the filter: the group keeps
 * them consistent (one chip of a pair at a time) and reports the active set.
 */
class FilterChips(private val group: ChipGroup) {

    private var suppressEvents = false
    private var all: Chip? = null
    private var listed: Chip? = null
    private var unlisted: Chip? = null
    private var audio: Chip? = null
    private var video: Chip? = null

    /** Builds the chips; [onChanged] fires whenever the filter changes. */
    fun build(onChanged: () -> Unit) {
        all = add(SongFilter.ALL, onChanged).also { it.isChecked = true }
        listed = add(SongFilter.LISTED, onChanged)
        unlisted = add(SongFilter.UNLISTED, onChanged)
        audio = add(SongFilter.AUDIO, onChanged)
        video = add(SongFilter.VIDEO, onChanged)
    }

    /** The filters that are currently on. */
    fun active(): Set<SongFilter> = buildSet {
        if (listed?.isChecked == true) add(SongFilter.LISTED)
        if (unlisted?.isChecked == true) add(SongFilter.UNLISTED)
        if (audio?.isChecked == true) add(SongFilter.AUDIO)
        if (video?.isChecked == true) add(SongFilter.VIDEO)
    }

    private fun add(kind: SongFilter, onChanged: () -> Unit): Chip =
        Chip(group.context).apply {
            id = View.generateViewId()
            text = kind.label
            isCheckable = true
            setOnCheckedChangeListener { _, checked -> onChipChanged(kind, checked, onChanged) }
            group.addView(this)
        }

    /** Keeps the valid combinations: one chip per pair, All when nothing is on. */
    private fun onChipChanged(kind: SongFilter, checked: Boolean, onChanged: () -> Unit) {
        if (suppressEvents) return
        suppressEvents = true
        try {
            applyExclusive(kind, checked)
            if (all?.isChecked != true && active().isEmpty()) {
                all?.isChecked = true
            }
        } finally {
            suppressEvents = false
        }
        onChanged()
    }

    /** The chip that was turned on rules out the other one of its pair. */
    private fun applyExclusive(kind: SongFilter, checked: Boolean) {
        if (kind == SongFilter.ALL) {
            if (checked) clearSpecifics()
            return
        }
        all?.isChecked = false
        if (!checked) return
        when (kind) {
            SongFilter.LISTED -> unlisted?.isChecked = false
            SongFilter.UNLISTED -> listed?.isChecked = false
            SongFilter.AUDIO -> video?.isChecked = false
            SongFilter.VIDEO -> audio?.isChecked = false
            SongFilter.ALL -> Unit
        }
    }

    /** Turns every specific chip off. */
    private fun clearSpecifics() {
        listed?.isChecked = false
        unlisted?.isChecked = false
        audio?.isChecked = false
        video?.isChecked = false
    }
}
