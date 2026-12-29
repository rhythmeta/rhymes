package org.rhythmeta.rhymes.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.shape.MochiRoundedRectangle

internal fun Modifier.sharedJacket(source: String?, radius: Dp): Modifier =
    if (source.isNullOrEmpty()) this
    else mochiNavSharedElement("jacket:$source", shape = MochiRoundedRectangle(radius))
