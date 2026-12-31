package org.rhythmeta.rhymes

enum class ImportTarget(val game: Game? = null, val server: Server? = null) {
    ANY,
    ASTRO(Game.MAIMAI),
    ARCHIVE(Game.CHUNITHM),
    OTOGAME(server = Server.JP),
    SGWCMAID(Game.MAIMAI, Server.CN),
    SDGA(Game.MAIMAI, Server.INTL),
    WAHLAP(Game.CHUNITHM, Server.CN);

    fun accepts(profile: Profile) =
        profile.game != Game.ONGEKI && (game == null || game == profile.game) && (server == null || server == profile.server)
}
