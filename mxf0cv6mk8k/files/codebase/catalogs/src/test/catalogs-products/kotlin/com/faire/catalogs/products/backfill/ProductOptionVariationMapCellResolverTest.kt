package com.faire.catalogs.products.backfill

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionVariationMapCellResolverTest {
    @Test
    fun `classifies unique name then value as resolved to catalog-locale raw cells`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "Color",
            povValue = "BROWN",
            entries = GOLD_ENTRIES,
            values = GOLD_VALUES,
        )

        with(resolution) {
            assertThat(status).isEqualTo(CellResolutionStatus.RESOLVED)
            assertThat(newName).isEqualTo("Colore")
            assertThat(newValue).isEqualTo("MARRONE")
        }
    }

    @Test
    fun `classifies case-only mismatches as resolved`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "colore",
            povValue = "marrone",
            entries = GOLD_ENTRIES,
            values = GOLD_VALUES,
        )

        with(resolution) {
            assertThat(status).isEqualTo(CellResolutionStatus.RESOLVED)
            assertThat(newName).isEqualTo("Colore")
            assertThat(newValue).isEqualTo("MARRONE")
        }
    }

    @Test
    fun `holds value-only when the name misses and the value id is unique on the product`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "colour",
            povValue = "MARRONE",
            entries = GOLD_ENTRIES,
            values = GOLD_VALUES,
        )

        with(resolution) {
            assertThat(status).isEqualTo(CellResolutionStatus.RESOLVED_BY_VALUE_ONLY)
            assertThat(newName).isEqualTo("Colore")
            assertThat(newValue).isEqualTo("MARRONE")
        }
    }

    @Test
    fun `marks value-only collisions as ambiguous when two value ids share the text`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "colour",
            povValue = "red",
            entries = INNER_OUTER_COLOR_ENTRIES,
            values = INNER_OUTER_COLOR_VALUES,
        )

        assertThat(resolution.status).isEqualTo(CellResolutionStatus.AMBIGUOUS)
        assertThat(resolution.newName).isNull()
        assertThat(resolution.newValue).isNull()
    }

    @Test
    fun `marks duplicate entry-name hits as ambiguous`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "Color",
            povValue = "Navy",
            entries = listOf(
                entry("1", "Color", "Color", "Colour"),
                entry("2", "Colour", "Colour", "Color"),
            ),
            values = listOf(
                value("v1", "1", "Navy", "Navy"),
                value("v2", "2", "Navy", "Navy"),
            ),
        )

        assertThat(resolution.status).isEqualTo(CellResolutionStatus.AMBIGUOUS)
    }

    @Test
    fun `marks unique name without a value in that entry as unresolved`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "Color",
            povValue = "NAVY",
            entries = GOLD_ENTRIES,
            values = GOLD_VALUES,
        )

        assertThat(resolution.status).isEqualTo(CellResolutionStatus.UNRESOLVED)
        assertThat(resolution.newName).isNull()
        assertThat(resolution.newValue).isNull()
    }

    @Test
    fun `does not resolve a value that only exists on a different entry`() {
        val resolution = ProductOptionVariationMapCellResolver.classify(
            povName = "Color",
            povValue = "MATRIMONIAL - 260X260",
            entries = GOLD_ENTRIES,
            values = GOLD_VALUES,
        )

        assertThat(resolution.status).isEqualTo(CellResolutionStatus.UNRESOLVED)
    }

    @Test
    fun `isFullyResolved requires every stale row to be resolved`() {
        val resolved = CellResolution(
            status = CellResolutionStatus.RESOLVED,
            newName = "Colore",
            newValue = "MARRONE",
        )
        val valueOnly = CellResolution(
            status = CellResolutionStatus.RESOLVED_BY_VALUE_ONLY,
            newName = "Colore",
            newValue = "MARRONE",
        )

        assertThat(ProductOptionVariationMapCellResolver.isFullyResolved(listOf(resolved, resolved))).isTrue()
        assertThat(ProductOptionVariationMapCellResolver.isFullyResolved(listOf(resolved, valueOnly))).isFalse()
        assertThat(ProductOptionVariationMapCellResolver.isFullyResolved(listOf())).isFalse()
        assertThat(
            ProductOptionVariationMapCellResolver.isFullyResolved(
                listOf(CellResolution(status = CellResolutionStatus.AMBIGUOUS)),
            ),
        ).isFalse()
    }

    @Test
    fun `liveStaleBlocksProduct ignores empty live stale and deleted unresolved`() {
        val resolved = CellResolution(
            status = CellResolutionStatus.RESOLVED,
            newName = "Colore",
            newValue = "MARRONE",
        )
        val unresolved = CellResolution(status = CellResolutionStatus.UNRESOLVED)

        assertThat(ProductOptionVariationMapCellResolver.liveStaleBlocksProduct(listOf())).isFalse()
        assertThat(ProductOptionVariationMapCellResolver.liveStaleBlocksProduct(listOf(resolved))).isFalse()
        assertThat(ProductOptionVariationMapCellResolver.liveStaleBlocksProduct(listOf(resolved, unresolved))).isTrue()
        assertThat(
            ProductOptionVariationMapCellResolver.liveStaleBlocksProduct(
                listOf(CellResolution(status = CellResolutionStatus.RESOLVED_BY_VALUE_ONLY)),
            ),
        ).isTrue()
    }

    @Test
    fun `plannedEqualsCurrent is true only when name and value match in order`() {
        val current = listOf(
            CurrentOptionVariation(name = "Colore", value = "MARRONE"),
            CurrentOptionVariation(name = "Misura", value = "MATRIMONIALE - 260X260"),
        )
        val planned = listOf(
            PlannedOptionVariation(name = "Colore", value = "MARRONE"),
            PlannedOptionVariation(name = "Misura", value = "MATRIMONIALE - 260X260"),
        )

        assertThat(ProductOptionVariationMapCellResolver.plannedEqualsCurrent(current, planned)).isTrue()
        assertThat(
            ProductOptionVariationMapCellResolver.plannedEqualsCurrent(
                current,
                listOf(PlannedOptionVariation(name = "Colore", value = "MARRONE")),
            ),
        ).isFalse()
        assertThat(
            ProductOptionVariationMapCellResolver.plannedEqualsCurrent(
                listOf(
                    CurrentOptionVariation(
                        name = "Color",
                        value = "BROWN",
                        resolution = CellResolution(
                            status = CellResolutionStatus.RESOLVED,
                            newName = "Colore",
                            newValue = "MARRONE",
                        ),
                    ),
                ),
                listOf(PlannedOptionVariation(name = "Colore", value = "MARRONE")),
            ),
        ).isFalse()
    }

    @Test
    fun `normalizedVariationTuple matches occupancy at option grain ignoring case`() {
        val grayMatrimonial = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
            listOf("Color" to "GRAY", "Size" to "MATRIMONIAL - 260X260"),
        )
        val grigioMatrimoniale = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
            listOf("Colore" to "GRIGIO", "Misura" to "MATRIMONIALE - 260X260"),
        )
        val plannedGrigio = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
            listOf("colore" to "grigio", "misura" to "matrimoniale - 260x260"),
        )
        val marroneMatrimoniale = ProductOptionVariationMapCellResolver.normalizedVariationTuple(
            listOf("Colore" to "MARRONE", "Misura" to "MATRIMONIALE - 260X260"),
        )

        assertThat(plannedGrigio).isEqualTo(grigioMatrimoniale)
        assertThat(grayMatrimonial).isNotEqualTo(grigioMatrimoniale)
        assertThat(marroneMatrimoniale).isNotEqualTo(grigioMatrimoniale)
        assertThat(marroneMatrimoniale).isNotEqualTo(
            ProductOptionVariationMapCellResolver.normalizedVariationTuple(
                listOf("Colore" to "MARRONE"),
            ),
        )
    }

    @Test
    fun `planRepairs remaps stale rows to catalog-locale cells`() {
        val planned = ProductOptionVariationMapCellResolver.planRepairs(
            listOf(
                CurrentOptionVariation(
                    name = "Color",
                    value = "BROWN",
                    resolution = CellResolution(
                        status = CellResolutionStatus.RESOLVED,
                        newName = "Colore",
                        newValue = "MARRONE",
                    ),
                ),
                CurrentOptionVariation(
                    name = "Size",
                    value = "MATRIMONIAL - 260X260",
                    resolution = CellResolution(
                        status = CellResolutionStatus.RESOLVED,
                        newName = "Misura",
                        newValue = "MATRIMONIALE - 260X260",
                    ),
                ),
            ),
        )!!

        assertThat(planned).containsExactly(
            PlannedOptionVariation(name = "Colore", value = "MARRONE"),
            PlannedOptionVariation(name = "Misura", value = "MATRIMONIALE - 260X260"),
        )
    }

    @Test
    fun `planRepairs deletes a stale row whose target already exists`() {
        val planned = ProductOptionVariationMapCellResolver.planRepairs(
            listOf(
                CurrentOptionVariation(name = "Colore", value = "MARRONE"),
                CurrentOptionVariation(
                    name = "Color",
                    value = "BROWN",
                    resolution = CellResolution(
                        status = CellResolutionStatus.RESOLVED,
                        newName = "Colore",
                        newValue = "MARRONE",
                    ),
                ),
            ),
        )!!

        assertThat(planned).containsExactly(PlannedOptionVariation(name = "Colore", value = "MARRONE"))
    }

    @Test
    fun `planRepairs returns null when a remap would duplicate a variation name`() {
        val planned = ProductOptionVariationMapCellResolver.planRepairs(
            listOf(
                CurrentOptionVariation(name = "Colore", value = "GRIGIO"),
                CurrentOptionVariation(
                    name = "Color",
                    value = "BROWN",
                    resolution = CellResolution(
                        status = CellResolutionStatus.RESOLVED,
                        newName = "Colore",
                        newValue = "MARRONE",
                    ),
                ),
            ),
        )

        assertThat(planned).isNull()
    }

    @Test
    fun `describeCellChanges logs remaps from stale english cells to catalog-locale cells`() {
        val current = listOf(
            CurrentOptionVariation(
                name = "Color",
                value = "BROWN",
                resolution = CellResolution(
                    status = CellResolutionStatus.RESOLVED,
                    newName = "Colore",
                    newValue = "MARRONE",
                ),
            ),
            CurrentOptionVariation(
                name = "Size",
                value = "MATRIMONIAL - 260X260",
                resolution = CellResolution(
                    status = CellResolutionStatus.RESOLVED,
                    newName = "Misura",
                    newValue = "MATRIMONIALE - 260X260",
                ),
            ),
        )
        val planned = ProductOptionVariationMapCellResolver.planRepairs(current)!!

        assertThat(ProductOptionVariationMapCellResolver.describeCellChanges(current, planned)).containsExactly(
            PlannedCellChange(
                oldName = "Color",
                oldValue = "BROWN",
                newName = "Colore",
                newValue = "MARRONE",
                dropped = false,
            ),
            PlannedCellChange(
                oldName = "Size",
                oldValue = "MATRIMONIAL - 260X260",
                newName = "Misura",
                newValue = "MATRIMONIALE - 260X260",
                dropped = false,
            ),
        )
    }

    @Test
    fun `describeCellChanges marks a stale remap dropped when the target already exists`() {
        val current = listOf(
            CurrentOptionVariation(name = "Colore", value = "MARRONE"),
            CurrentOptionVariation(
                name = "Color",
                value = "BROWN",
                resolution = CellResolution(
                    status = CellResolutionStatus.RESOLVED,
                    newName = "Colore",
                    newValue = "MARRONE",
                ),
            ),
        )
        val planned = ProductOptionVariationMapCellResolver.planRepairs(current)!!

        assertThat(ProductOptionVariationMapCellResolver.describeCellChanges(current, planned)).containsExactly(
            PlannedCellChange(
                oldName = "Color",
                oldValue = "BROWN",
                newName = "Colore",
                newValue = "MARRONE",
                dropped = true,
            ),
        )
    }
}

private val GOLD_ENTRIES = listOf(
    entry("colore", "Colore", "Colore", "Color"),
    entry("misura", "Misura", "Misura", "Size"),
)

private val GOLD_VALUES = listOf(
    value("marrone", "colore", "MARRONE", "MARRONE", "BROWN"),
    value("matrimoniale", "misura", "MATRIMONIALE - 260X260", "MATRIMONIALE - 260X260", "MATRIMONIAL - 260X260"),
)

private val INNER_OUTER_COLOR_ENTRIES = listOf(
    entry("inner", "Inner color", "Inner color", "Color"),
    entry("outer", "Outer color", "Outer color", "Color"),
)

private val INNER_OUTER_COLOR_VALUES = listOf(
    value("inner-red", "inner", "rosso", "red"),
    value("outer-red", "outer", "rouge", "red"),
)

private fun entry(entryId: String, rawName: String, vararg texts: String): VariationMapEntryAliases {
    return VariationMapEntryAliases(
        entryId = entryId,
        rawName = rawName,
        texts = texts.mapToSet { ProductOptionVariationMapCellResolver.normalize(it) },
    )
}

private fun value(
    valueId: String,
    entryId: String,
    rawValue: String,
    vararg texts: String,
): VariationMapValueAliases {
    return VariationMapValueAliases(
        valueId = valueId,
        entryId = entryId,
        rawValue = rawValue,
        texts = texts.mapToSet { ProductOptionVariationMapCellResolver.normalize(it) },
    )
}
