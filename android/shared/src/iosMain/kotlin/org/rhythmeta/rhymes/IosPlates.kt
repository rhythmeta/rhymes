package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosPlateLevel(
    val level: String, val completed: Int, val total: Int, val charts: List<PlateChart>,
)

class IosPlateProgress(
    val plate: Collectible?, val completed: Int, val total: Int, val levels: List<IosPlateLevel>, val hasCharts: Boolean,
)

object IosPlates {
    @Throws(Exception::class)
    suspend fun load(catalog: InstalledCatalog, profile: Profile, library: Library) =
        withContext(Dispatchers.Default) { catalog.plateGroups(profile, library.playsFor(profile.id)) }

    @Throws(Exception::class)
    suspend fun progress(catalog: InstalledCatalog, group: PlateGroup, goal: PlateGoal, difficulty: String, remaining: Boolean) =
        withContext(Dispatchers.Default) {
            val scope = group.scope(goal, difficulty)
            val completed = scope.filterTo(mutableSetOf()) { goal.marker(it.best) != null }
            // Forever keeps the global scope even when the visible difficulty is narrowed.
            val byLevel = scope.filter { difficulty.isEmpty() || it.difficulty == difficulty }.groupBy { it.level }
            val levels = byLevel.entries.sortedByDescending { it.key.replace("+", ".5").toDoubleOrNull() ?: 0.0 }
                .mapNotNull { (level, charts) ->
                    val visible = if (remaining) charts.filterNot { it in completed } else charts
                    if (visible.isEmpty()) null
                    else IosPlateLevel(level, charts.count { it in completed }, charts.size, visible)
                }
            val name = group.prefix + if (goal == PlateGoal.KIWAMI) "極" else goal.label
            val plate = catalog.plateImages[name]?.let { url ->
                catalog.collectibles.lastOrNull { it.kind == "plate" && it.name == name && it.imageUrl == url }
            }
            IosPlateProgress(plate, scope.count { it in completed }, scope.size, levels, byLevel.isNotEmpty())
        }
}
