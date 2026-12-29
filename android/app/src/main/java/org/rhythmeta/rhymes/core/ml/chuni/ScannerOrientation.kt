package org.rhythmeta.rhymes.core.ml.chuni

import android.view.Surface

/** Keep the last orientation near diagonals or while lying flat, matching the iOS gravity dead band. */
internal fun scannerTargetRotation(orientation: Int, previous: Int): Int = when (orientation) {
    in 0..29, in 330..359 -> Surface.ROTATION_0
    in 60..119 -> Surface.ROTATION_270
    in 150..209 -> Surface.ROTATION_180
    in 240..299 -> Surface.ROTATION_90
    else -> previous
}
