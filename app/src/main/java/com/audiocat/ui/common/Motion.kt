package com.audiocat.ui.common

import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.audiocat.R

/**
 * The motion rules of the app, in one place.
 *
 * Audio Cat has one window and no navigation between activities, so almost
 * nothing needs to move. What moves is what the user caused: a list that
 * opens, a row that is dragged, a value that changes. Everything else - a list
 * that updates itself, a screen that is rebuilt - stays where it is, because
 * motion nobody asked for reads as a glitch rather than as polish.
 *
 * The durations are deliberately short. A song app is used in the background,
 * in a pocket, one-handed: the interface has to answer the finger before the
 * finger asks where it went.
 */
object Motion {

    /** How long a screen takes to fade in. */
    const val SCREEN_IN_MS = 180L

    /** How long a screen takes to fade out. */
    const val SCREEN_OUT_MS = 140L

    /** How long a value takes to settle into its new place. */
    const val VALUE_MS = 160L

    /**
     * The curve a value uses when it settles into place: quick off the mark,
     * soft landing. The same shape the platform uses for its own transitions,
     * so the app does not feel like it moves differently from everything else
     * on the phone.
     */
    val SETTLE: DecelerateInterpolator = DecelerateInterpolator(SETTLE_FACTOR)

    /** How hard the curve brakes at the end. */
    private const val SETTLE_FACTOR = 1.5f
}

/**
 * Turns off the cross-fade RecyclerView plays when the content of a row
 * changes underneath it.
 *
 * The default animation fades the old row out while the new one fades in, so
 * a list of songs blinks whenever a track changes or a selection starts. The
 * rows are updated in place instead, which reads as the list staying put.
 */
fun RecyclerView.settleUpdates() {
    (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
}

/**
 * Moves the colour of the text to [color] instead of jumping there.
 *
 * A row that changes its role - the song that plays, the song that was
 * playing - should say so with a short move rather than with a flicker.
 */
fun TextView.tweenTextColor(color: Int) {
    val from = currentTextColor
    if (from == color) return
    (getTag(R.id.tag_color_animator) as? ValueAnimator)?.cancel()
    val animator = ValueAnimator.ofArgb(from, color)
    animator.duration = Motion.VALUE_MS
    animator.interpolator = Motion.SETTLE
    animator.addUpdateListener { setTextColor(it.animatedValue as Int) }
    setTag(R.id.tag_color_animator, animator)
    animator.start()
}
