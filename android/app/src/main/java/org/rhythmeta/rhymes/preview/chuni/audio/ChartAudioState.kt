package org.rhythmeta.rhymes.preview.chuni.audio

/** State of the preview's music track as seen by the UI. */
sealed interface ChartAudioState {
    data object Idle : ChartAudioState
    data object Preparing : ChartAudioState
    data class Ready(val durationMillis: Int) : ChartAudioState
    data class Failed(val message: String) : ChartAudioState
}
