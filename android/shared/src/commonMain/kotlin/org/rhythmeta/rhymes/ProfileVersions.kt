package org.rhythmeta.rhymes

internal data class MaiRelease(
    val name: String,
    val abbreviation: String,
    val firstIntl: String,
    val lastIntl: String,
)

class VersionIndex internal constructor(
    internal val maiReleases: List<MaiRelease> = org.rhythmeta.rhymes.maiReleases,
    cnRows: List<CnRelease> = emptyList(),
    cnDates: Map<String, String> = emptyMap(),
    private val ongekiVersions: List<String> = listOf(
        "Re:Fresh Act.2", "Re:Fresh", "bright MEMORY", "bright", "R.E.D. PLUS",
        "R.E.D.", "SUMMER PLUS", "SUMMER", "オンゲキ PLUS", "オンゲキ"),
    private val chuniVersions: List<String> = org.rhythmeta.rhymes.chuniVersions,
    private val chuniCurrent: Map<Server, String> = org.rhythmeta.rhymes.chuniCurrent,
) {
    companion object { val bundled = VersionIndex() }
    private val maiVersions = maiReleases.asReversed().map { it.name }

    internal val china by lazy { CnReleases(cnRows, maiReleases, cnDates) }

    fun serverOptions(game: Game, server: Server): List<String> =
        if (game == Game.MAIMAI && server == Server.CN && china.rows.isNotEmpty()) china.rows.asReversed().map(china::key)
        else options(game)

    fun serverBadge(game: Game, server: Server, version: String): String =
        if (game == Game.MAIMAI && server == Server.CN) if (version.isBlank()) "" else china.release(version)?.title ?: badge(game, version)
        else badge(game, version)

    fun options(game: Game): List<String> = when (game) {
        Game.MAIMAI -> maiVersions
        Game.CHUNITHM -> chuniVersions
        Game.ONGEKI -> ongekiVersions
    }

    // Older manual profiles used NEW and MATE PLUS instead of the catalog's raw names.
    fun canonical(game: Game, version: String): String {
        val options = options(game)
        return options.find { it.equals(version, ignoreCase = true) }
            ?: options.find { badge(game, it).equals(badge(game, version), ignoreCase = true) }
            ?: version
    }

    fun badge(game: Game, version: String): String = when (game) {
        Game.ONGEKI -> version
        Game.CHUNITHM -> ChuniVersionFormatter.badge(version)
        Game.MAIMAI -> {
            val match = maiReleases.firstOrNull { it.name == version }
                ?: maiReleases.filter { version.contains(it.name) || it.name.contains(version) }
                    .maxByOrNull { it.name.length }
            formatVersionName(match?.abbreviation?.takeIf(String::isNotBlank) ?: version)
        }
    }

    // ISO dates keep the legacy cutoff policy independent of the platform calendar.
    fun automatic(game: Game, server: Server, intlCutoff: String): String {
        if (game == Game.ONGEKI) return ongekiVersions.first()
        if (game == Game.CHUNITHM) return chuniCurrent.getValue(server)
        return when (server) {
            Server.JP -> maiReleases.last().name
            Server.CN -> china.rows.lastOrNull()?.let(china::key).orEmpty()
            Server.INTL -> {
                var latest = maiReleases.first()
                for (release in maiReleases) {
                    if (release.firstIntl > intlCutoff) break
                    latest = release
                    if (release.lastIntl > intlCutoff) break
                }
                latest.name
            }
        }
    }

    private val plusSuffix = Regex("\\s+PLUS$", RegexOption.IGNORE_CASE)
    private val dxVersion = Regex(
        pattern = "^(?:maimai\\s*)?(?:でらっくす|DX)(\\+)?\\s*(\\([^)]*\\))?$",
        option = RegexOption.IGNORE_CASE,
    )

    fun chartVersion(charts: List<CatalogChart>, fallback: String?): String? {
        val known = charts.filter { !it.version.isNullOrBlank() }
        val primary = known.filterNot { it.level() == "Re:M" }.ifEmpty { known }
        return primary.minByOrNull { chart ->
            china.release(chart.version)?.id ?: maiReleases.indexOfFirst { it.name == chart.version }.takeIf { it >= 0 } ?: Int.MAX_VALUE
        }?.version ?: fallback
    }

    fun formatVersionName(version: String): String {
        val trimmed = version.trim()
        if (trimmed.isEmpty()) return trimmed

        val hasPlusSuffix = plusSuffix.containsMatchIn(trimmed)
        val baseVersion = trimmed.replace(plusSuffix, "").trimEnd()
        val dxMatch = dxVersion.matchEntire(baseVersion)
        if (dxMatch != null) {
            val hasInlinePlus = dxMatch.groupValues[1].isNotEmpty()
            val kanjiName = dxMatch.groupValues[2]
            return buildString {
                append("DX")
                if (hasPlusSuffix || hasInlinePlus) append('+')
                if (kanjiName.isNotEmpty()) {
                    append(' ')
                    append(kanjiName)
                }
            }
        }
        return baseVersion + if (hasPlusSuffix) "+" else ""
    }

}
