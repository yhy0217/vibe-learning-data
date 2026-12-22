@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

internal object ProductOptionVariationMapCellResolver {
    fun normalize(text: String): String = text.trim().lowercase()

    fun classify(
        povName: String,
        povValue: String,
        entries: Collection<VariationMapEntryAliases>,
        values: Collection<VariationMapValueAliases>,
    ): CellResolution {
        val normalizedName = normalize(povName)
        val normalizedValue = normalize(povValue)

        val nameMatches = entries.filter { normalizedName in it.texts }
        val nameMatchIds = nameMatches.mapTo(mutableSetOf()) { it.entryId }
        val entriesByName = nameMatchIds.size

        val namedEntryId = nameMatchIds.singleOrNull()
        val valuesInNamedEntry = if (namedEntryId == null) {
            listOf()
        } else {
            values.filter { value ->
                value.entryId == namedEntryId && normalizedValue in value.texts
            }
        }
        val valuesInNamedEntryIds = valuesInNamedEntry.mapTo(mutableSetOf()) { it.valueId }
        val valuesInNamedEntryCount = valuesInNamedEntryIds.size

        val valueAnywhereMatches = values.filter { normalizedValue in it.texts }
        val entriesByValueOnly = valueAnywhereMatches.mapTo(mutableSetOf()) { it.entryId }.size
        val valuesByValueOnly = valueAnywhereMatches.mapTo(mutableSetOf()) { it.valueId }.size

        return when {
            entriesByName == 1 && valuesInNamedEntryCount == 1 -> {
                CellResolution(
                    status = CellResolutionStatus.RESOLVED,
                    newName = nameMatches.single().rawName,
                    newValue = valuesInNamedEntry.single().rawValue,
                )
            }
            entriesByName == 0 && entriesByValueOnly == 1 && valuesByValueOnly == 1 -> {
                val matchedValue = valueAnywhereMatches.single()
                val matchedEntry = entries.single { it.entryId == matchedValue.entryId }
                CellResolution(
                    status = CellResolutionStatus.RESOLVED_BY_VALUE_ONLY,
                    newName = matchedEntry.rawName,
                    newValue = matchedValue.rawValue,
                )
            }
            entriesByName > 1 ||
                valuesInNamedEntryCount > 1 ||
                (entriesByName == 0 && entriesByValueOnly > 1) -> {
                CellResolution(status = CellResolutionStatus.AMBIGUOUS)
            }
            else -> CellResolution(status = CellResolutionStatus.UNRESOLVED)
        }
    }

    fun isFullyResolved(resolutions: Collection<CellResolution>): Boolean =
        resolutions.isNotEmpty() && resolutions.all { it.status == CellResolutionStatus.RESOLVED }

    fun liveStaleBlocksProduct(liveStaleResolutions: Collection<CellResolution>): Boolean =
        liveStaleResolutions.any { it.status != CellResolutionStatus.RESOLVED }

    fun plannedEqualsCurrent(
        current: List<CurrentOptionVariation>,
        planned: List<PlannedOptionVariation>,
    ): Boolean {
        if (current.size != planned.size) {
            return false
        }
        return current.asSequence()
            .zip(planned.asSequence())
            .all { (currentVariation, plannedVariation) ->
                currentVariation.name == plannedVariation.name && currentVariation.value == plannedVariation.value
            }
    }

    fun normalizedVariationTuple(cells: Collection<Pair<String, String>>): List<Pair<String, String>> {
        return cells.asSequence()
            .map { normalize(it.first) to normalize(it.second) }
            .sortedBy { it.first }
            .toList()
    }

    fun planRepairs(current: List<CurrentOptionVariation>): List<PlannedOptionVariation>? {
        val linkedCells = current.asSequence()
            .filter { it.resolution == null }
            .mapTo(mutableSetOf()) { Cell(it.name, it.value) }

        val planned = mutableListOf<PlannedOptionVariation>()
        val usedNames = mutableSetOf<String>()

        for (variation in current) {
            val cell = if (variation.resolution == null) {
                Cell(variation.name, variation.value)
            } else {
                val newName = variation.resolution.newName ?: return null
                val newValue = variation.resolution.newValue ?: return null
                val remapped = Cell(newName, newValue)
                if (remapped in linkedCells || planned.any { it.name == remapped.name && it.value == remapped.value }) {
                    continue
                }
                remapped
            }

            val normalizedName = normalize(cell.name)
            if (!usedNames.add(normalizedName)) {
                return null
            }
            planned.add(PlannedOptionVariation(name = cell.name, value = cell.value))
        }

        return planned
    }

    fun describeCellChanges(
        current: List<CurrentOptionVariation>,
        planned: List<PlannedOptionVariation>,
    ): List<PlannedCellChange> {
        val changes = mutableListOf<PlannedCellChange>()
        for (variation in current) {
            val resolution = variation.resolution ?: continue
            val newName = resolution.newName ?: continue
            val newValue = resolution.newValue ?: continue
            val alreadyLinked = current.any { existing ->
                existing.resolution == null && existing.name == newName && existing.value == newValue
            }
            val dropped = alreadyLinked || planned.none { it.name == newName && it.value == newValue }
            if (!dropped && variation.name == newName && variation.value == newValue) {
                continue
            }
            changes.add(
                PlannedCellChange(
                    oldName = variation.name,
                    oldValue = variation.value,
                    newName = newName,
                    newValue = newValue,
                    dropped = dropped,
                ),
            )
        }
        return changes
    }

    private data class Cell(
        val name: String,
        val value: String,
    )
}

internal data class VariationMapEntryAliases(
    val entryId: String,
    val rawName: String,
    val texts: Set<String>,
)

internal data class VariationMapValueAliases(
    val valueId: String,
    val entryId: String,
    val rawValue: String,
    val texts: Set<String>,
)

internal data class VariationMapAliasIndex(
    val entries: List<VariationMapEntryAliases>,
    val values: List<VariationMapValueAliases>,
)

internal enum class CellResolutionStatus {
    RESOLVED,
    RESOLVED_BY_VALUE_ONLY,
    AMBIGUOUS,
    UNRESOLVED,
}

internal data class CellResolution(
    val status: CellResolutionStatus,
    val newName: String? = null,
    val newValue: String? = null,
)

internal data class CurrentOptionVariation(
    val name: String,
    val value: String,
    val resolution: CellResolution? = null,
)

internal data class PlannedOptionVariation(
    val name: String,
    val value: String,
)

internal data class PlannedCellChange(
    val oldName: String,
    val oldValue: String,
    val newName: String,
    val newValue: String,
    val dropped: Boolean,
)
