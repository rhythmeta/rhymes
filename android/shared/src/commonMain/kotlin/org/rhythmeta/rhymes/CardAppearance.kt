package org.rhythmeta.rhymes

// Persisted independently for original, standard and holographic cards.
// Keep existing bit assignments when adding labels.
enum class CardLabel(internal val bit: Int) {
    ATTRIBUTE(1), RARITY(2), EMBLEM(4), NAME(8), POWER(16), STARS(32), SKILL(64)
}

class CardAppearance(val value: Int) {
    companion object {
        private const val ARTWORK = 15 // Attribute, rarity, emblem and name.
        fun defaults(mode: Int) = CardAppearance(if (mode == 0) ARTWORK else 127 or (2 shl 7))
    }

    // Hidden, 解花 or 超解花. Hiding the mark alone keeps the maximum stats.
    val bloom get() = (value shr 7) and 3
    fun withBloom(index: Int) = CardAppearance((value and 127) or (index.coerceIn(0, 2) shl 7))
    fun shows(label: CardLabel) = value and label.bit != 0
    fun toggle(label: CardLabel) = CardAppearance(value xor label.bit)
    val original get() = value == ARTWORK
    val needsPatches get() = (value and ARTWORK) != ARTWORK
    val hasHeader get() = shows(CardLabel.RARITY) || shows(CardLabel.ATTRIBUTE) || shows(CardLabel.EMBLEM)

    // Keep the original artwork and its finish mask when no clean image exists.
    // Bulk actions on these cards must not change the other cards' artwork preferences.
    fun forArtwork(layered: Boolean) = if (layered || !needsPatches) this else CardAppearance(value or ARTWORK)

    fun preset(mode: Int, hideAll: Boolean, layered: Boolean): CardAppearance {
        val target = if (hideAll) 0 else defaults(mode).value
        return CardAppearance(if (layered) target else (target and ARTWORK.inv()) or (value and ARTWORK))
    }

    // Four regions in cards.pack, in the order written by pack_ongeki_cards.cjs.
    fun usesPatch(index: Int) = when (index) {
        0 -> !shows(CardLabel.RARITY)
        1 -> shows(CardLabel.RARITY) && !shows(CardLabel.ATTRIBUTE)
        2 -> !shows(CardLabel.EMBLEM)
        3 -> !shows(CardLabel.NAME)
        else -> false
    }

    fun power(card: OngekiCard) = if (bloom == 1) card.power.lastOrNull()?.toString() ?: "–" else card.maxPowerText
    fun skill(card: OngekiCard) = if (bloom == 1) card.skill else card.enhanced
}
