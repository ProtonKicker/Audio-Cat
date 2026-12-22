package com.audiocat.ui.common

import androidx.recyclerview.widget.DiffUtil

/**
 * Compares two lists of rows.
 *
 * The platform diff works on positions, so the lists are handed to it as they
 * are and it asks two questions about every pair: is this the same row, and
 * is this row the same. The first decides whether a row moved, the second
 * whether it has to be repainted.
 */
class RowDiff<T>(
    private val old: List<T>,
    private val new: List<T>,
    private val sameRow: (T, T) -> Boolean,
    private val sameContent: (T, T) -> Boolean,
) : DiffUtil.Callback() {

    override fun getOldListSize(): Int = old.size

    override fun getNewListSize(): Int = new.size

    override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
        sameRow(old[oldItemPosition], new[newItemPosition])

    override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
        sameContent(old[oldItemPosition], new[newItemPosition])
}

/**
 * Works out how [new] differs from [old].
 *
 * The rows that did not change are left alone: rebinding them is what made
 * the lists of the app twitch whenever something behind them moved.
 */
fun <T> diffRows(
    old: List<T>,
    new: List<T>,
    sameRow: (T, T) -> Boolean,
    sameContent: (T, T) -> Boolean = { a, b -> a == b },
): DiffUtil.DiffResult =
    DiffUtil.calculateDiff(RowDiff(old, new, sameRow, sameContent))
