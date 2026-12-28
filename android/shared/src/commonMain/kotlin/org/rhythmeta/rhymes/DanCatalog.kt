package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

@Serializable
data class DanCatalog(val versions: List<DanVersion>, val pools: Map<String, DanPool> = emptyMap())

@Serializable
data class DanVersion(val name: String, val classes: List<DanClass>)

@Serializable
data class DanClass(val name: String, val courses: List<DanCourse>, val id: String = name)

@Serializable
data class DanCourse(
    val name: String,
    val life: Int? = null,
    val damage: String = "",
    val requirements: String? = null,
    val loss: Int? = null,
    val recovery: DanRecovery? = null,
    val note: String = "",
    val tracks: List<DanTrack>,
)

@Serializable
data class DanRecovery(val trigger: String, val amount: Int)

@Serializable
data class DanPool(
    val label: String,
    val status: String? = null,
    val rule: DanPoolRule? = null,
    // Legacy bundles contain snapshots. New bundles only carry rules.
    val charts: List<DanTrack> = emptyList(),
)

@Serializable
data class DanPoolRule(
    val levels: Set<String> = emptySet(),
    val difficulty: String? = null,
    val songIds: List<String> = emptyList(),
    val constants: Map<String, Double> = emptyMap(),
    val levelOverrides: Map<String, String> = emptyMap(),
)

@Serializable
data class ArchivedDanChart(
    val title: String,
    val difficulty: String,
    val danLevels: Map<String, String>,
)

@Serializable
data class DanTrack(
    val title: String = "",
    val difficulty: String = "",
    val level: String = "",
    val constant: Double? = null,
    val displayTitle: String? = null,
    val poolId: String? = null,
    val songId: String? = null,
    val type: String? = null,
    val description: String? = null,
) {
    val isWorldsEnd: Boolean get() = difficulty == "WE"
}

@Serializable
internal data class DanCategory(
    val title: String,
    val id: String,
    val sections: List<DanSection> = emptyList(),
)

@Serializable
internal data class DanSection(
    val title: String? = null,
    val description: String? = null,
    val sheets: List<String> = emptyList(),
    val sheetDescriptions: List<String>? = null,
)

internal fun List<DanCategory>.maimaiDan(versions: VersionIndex): DanCatalog {
    val order = versions.options(Game.MAIMAI)
    val candidates = order.sortedByDescending { it.length }
    val groups = groupBy { category ->
        candidates.firstOrNull { category.title.contains(it, true) || category.id.contains(it, true) }
            ?: category.id.substringBefore('_').ifBlank { SharedMessage.UnknownVersion() }
    }
    return DanCatalog(groups.keys.sortedWith(compareBy<String> {
        order.indexOf(it).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE
    }.thenByDescending { it }).map { version ->
        DanVersion(version, groups.getValue(version).sortedBy { rankOrder(it.title) }.map { category ->
            DanClass(category.title, category.sections.map { section ->
                DanCourse(name = section.title.orEmpty(), requirements = section.description,
                    tracks = section.sheets.mapIndexed { index, raw ->
                        val parts = raw.split('|').map { it.trim() }
                        DanTrack(title = parts.first(), type = parts.getOrNull(1),
                            difficulty = parts.getOrNull(2).orEmpty(), description = section.sheetDescriptions?.getOrNull(index))
                    })
            }, id = category.id)
        })
    })
}

val DanCourse.trueDan: Boolean get() = "真" in name || "裏皆伝" in name || "裏皆传" in name ||
    "里皆伝" in name || "里皆传" in name

// Keep each exam intact. Older releases with named courses use the bundle's progression.
fun List<DanCourse>.hardestFirst(): List<DanCourse> {
    val ranks = "初二三四五六七八九十"
    fun rank(course: DanCourse): Int {
        val name = course.name.replace('传', '伝').replace('里', '裏')
        if ("裏皆伝" in name) return 12
        if ("真皆伝" in name) return 11
        if ("皆伝" in name) return 10
        return ranks.indexOfFirst { "${it}段" in name }
    }
    return if (all { rank(it) >= 0 }) sortedByDescending(::rank) else asReversed()
}

private fun rankOrder(title: String): Int {
    val value = title.lowercase()
    if ("expert" in value) return -2
    if ("master" in value) return -1
    val ranks = "真超檄橙暁桃櫻紫菫白雪輝熊華爽煌舞霸初二三四五六七八九十"
    val normalized = value.replace('晓', '暁').replace('樱', '櫻').replace('辉', '輝').replace('华', '華')
    return ranks.indexOfFirst { it in normalized }.takeIf { it >= 0 } ?: Int.MAX_VALUE
}

fun DanCourse.damageLabel(): String {
    val condition = when (damage) {
        "attackOrWorse" -> SharedMessage.AttackOrWorse()
        "justiceOrWorse" -> SharedMessage.JusticeOrWorse()
        "exceptJustice" -> SharedMessage.ExceptJustice()
        "miss" -> "MISS"
        else -> damage
    }
    return if (loss == null) condition else "$condition −$loss"
}

fun DanCourse.recoveryLabel(): String? {
    val heal = recovery ?: return null
    val amount = "+${heal.amount}"
    return when (heal.trigger) {
        "betweenTracks" -> SharedMessage.BetweenSongs(amount)
        "combo1000" -> SharedMessage.Every1000Combos(amount)
        "attackOrBetter" -> SharedMessage.AttackOrBetter(amount)
        "justiceCritical" -> "JUSTICE CRITICAL $amount"
        "justice" -> "JUSTICE $amount"
        else -> "${heal.trigger} $amount"
    }
}

fun DanPool.poolTitle() = if (label.startsWith("Lv ")) SharedMessage.Random(label) else SharedMessage.RandomPool()

fun DanPool.poolSummary() = SharedMessage.Charts(charts.size) + when (status) {
    "estimated" -> SharedMessage.Estimated()
    "provisional" -> SharedMessage.Provisional()
    else -> ""
}
