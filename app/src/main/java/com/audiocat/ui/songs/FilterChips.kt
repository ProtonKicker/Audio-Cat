package com.audiocat.ui.songs

import com.audiocat.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup

/**
 * The filters that narrow the song list.
 *
 * "Listed" and "Unlisted" are one control split in two: exactly one of them
 * is on, because the user either looks at the songs that are visible or at
 * the ones they hid. The split line in the middle says so before the user
 * finds out by tapping.
 *
 * "Audio" and "Video" narrow the list further. They are a pair as well, but
 * an open one: neither has to be on, and a list with both off holds every
 * kind of file.
 */
class FilterChips(
    private val library: MaterialButtonToggleGroup,
    private val kinds: MaterialButtonToggleGroup,
) {

    /** True while the controls are being set up, so they stay quiet. */
    private var suppressEvents = false

    /**
     * True when the filters apply at all.
     *
     * A playlist is exactly what the user put together, so it is shown as it
     * is and the filters do not touch it.
     */
    private var applies = true

    /**
     * Builds the controls and starts on [initial].
     *
     * [initial] is [SongFilter.ALL] when the list is not filtered at all, and
     * then the controls keep out of the way. Otherwise the list starts on
     * [SongFilter.LISTED] or [SongFilter.UNLISTED].
     */
    fun build(initial: SongFilter, onChanged: () -> Unit) {
        applies = initial != SongFilter.ALL
        label(library, R.id.btnListed, SongFilter.LISTED)
        label(library, R.id.btnUnlisted, SongFilter.UNLISTED)
        label(kinds, R.id.btnAudio, SongFilter.AUDIO)
        label(kinds, R.id.btnVideo, SongFilter.VIDEO)
        library.addOnButtonCheckedListener { _, _, _ -> changed(onChanged) }
        kinds.addOnButtonCheckedListener { _, _, _ -> changed(onChanged) }
        suppressEvents = true
        try {
            when (initial) {
                SongFilter.LISTED -> library.check(R.id.btnListed)
                SongFilter.UNLISTED -> library.check(R.id.btnUnlisted)
                else -> Unit
            }
        } finally {
            suppressEvents = false
        }
        onChanged()
    }

    /** The filters that are currently on. */
    fun active(): Set<SongFilter> = buildSet {
        if (!applies) return@buildSet
        when (library.checkedButtonId) {
            R.id.btnListed -> add(SongFilter.LISTED)
            R.id.btnUnlisted -> add(SongFilter.UNLISTED)
        }
        when (kinds.checkedButtonId) {
            R.id.btnAudio -> add(SongFilter.AUDIO)
            R.id.btnVideo -> add(SongFilter.VIDEO)
        }
    }

    /** Names a button after the filter it stands for. */
    private fun label(group: MaterialButtonToggleGroup, id: Int, kind: SongFilter) {
        group.findViewById<MaterialButton>(id).text = kind.label
    }

    /** Reports a change, unless the controls are still being built. */
    private fun changed(onChanged: () -> Unit) {
        if (suppressEvents) return
        onChanged()
    }
}
