package com.faire.search.stream

import com.faire.enrichment.products.RetrievalAndRankingDebugInfoAligner
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.PageTemplates.RowComponent.Type.TILE_WRAPPER
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.countPrimaryPageComponentType
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.search.ProductSearchSduiResponseData

internal object SearchPageStreamProductUtils {
    const val FIRST_CHUNK_PRODUCT_COUNT = 12

    enum class ComponentChunk {
        PRIMARY,
        REMAINDER,
    }

    data class SearchStreamLayoutChunk(
        val template: LayoutTemplate,
        val pageData: ProductSearchSduiResponseData,
    )

    data class SearchStreamLayoutChunks(
        val event1: SearchStreamLayoutChunk,
        val event2: SearchStreamLayoutChunk,
    )

    fun shouldChunk(
        isMobileApp: Boolean,
        pageSize: Int,
        mainGridProductCount: Int,
    ): Boolean {
        if (mainGridProductCount <= FIRST_CHUNK_PRODUCT_COUNT) {
            return false
        }
        return !isMobileApp || pageSize > FIRST_CHUNK_PRODUCT_COUNT
    }

    fun chunkSearchPage(
        layoutTemplate: LayoutTemplate,
        pageData: ProductSearchSduiResponseData,
        maxTiles: Int = FIRST_CHUNK_PRODUCT_COUNT,
    ): SearchStreamLayoutChunks {
        val templates = splitLayout(layoutTemplate, maxTiles)
        val gridProducts = pageData.gridProducts
        val event1HasIrrelevance = templates.event1.hasIrrelevanceCarousel()
        val originalDebugKeys = pageData.debugProductKeys()
        return SearchStreamLayoutChunks(
            event1 = SearchStreamLayoutChunk(
                template = templates.event1,
                pageData = pageData.copy(
                    gridProducts = gridProducts.take(maxTiles),
                    irrelevantProducts = if (event1HasIrrelevance) pageData.irrelevantProducts else listOf(),
                ).alignDebugToProducts(originalDebugKeys),
            ),
            event2 = SearchStreamLayoutChunk(
                template = templates.event2,
                pageData = pageData.copy(
                    gridProducts = gridProducts.drop(maxTiles),
                    irrelevantProducts = if (!event1HasIrrelevance && templates.event2.hasIrrelevanceCarousel()) {
                        pageData.irrelevantProducts
                    } else {
                        listOf()
                    },
                    brandRelatedProducts = listOf(),
                    topPicksProducts = listOf(),
                ).alignDebugToProducts(originalDebugKeys),
            ),
        )
    }

    private fun ProductSearchSduiResponseData.alignDebugToProducts(
        originalDebugKeys: List<String>,
    ): ProductSearchSduiResponseData {
        return copy(
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfoAligner.alignedTo(
                debugInfo = retrievalAndRankingDebugInfo,
                originalKeys = originalDebugKeys,
                targetKeys = debugProductKeys(),
            ),
        )
    }

    private fun LayoutTemplate.hasIrrelevanceCarousel(): Boolean =
        containsRowComponent { component ->
            component.namePrefixes().contains(
                ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name,
            )
        }

    private fun LayoutTemplate.containsRowComponent(predicate: (RowComponent) -> Boolean): Boolean =
        rowComponents().any(predicate)

    private fun LayoutTemplate.rowComponents(): List<RowComponent> =
        listOf(
            mobileAndAbove,
            tabletAndAbove,
            desktopAndAbove,
            xLargeAndAbove,
        ).flatMap { rows -> rows.orEmpty() }.flatMap { row -> row.components }

    private fun splitLayout(
        layoutTemplate: LayoutTemplate,
        maxTiles: Int,
    ): SplitTemplates {
        val mobile = splitRows(layoutTemplate.mobileAndAbove, maxTiles)
        val tablet = splitRows(layoutTemplate.tabletAndAbove, maxTiles)
        val desktop = splitRows(layoutTemplate.desktopAndAbove, maxTiles)
        val xLarge = splitRows(layoutTemplate.xLargeAndAbove, maxTiles)
        return SplitTemplates(
            event1 = LayoutTemplate(
                mobileAndAbove = mobile.event1,
                tabletAndAbove = tablet.event1,
                desktopAndAbove = desktop.event1,
                xLargeAndAbove = xLarge.event1,
            ),
            event2 = LayoutTemplate(
                mobileAndAbove = mobile.event2,
                tabletAndAbove = tablet.event2,
                desktopAndAbove = desktop.event2,
                xLargeAndAbove = xLarge.event2,
            ),
        )
    }

    private fun splitRows(
        rows: List<RowTemplate>?,
        maxTiles: Int,
    ): ViewportSplit {
        if (rows == null) {
            return ViewportSplit(event1 = null, event2 = null)
        }
        val irrelevanceRange = irrelevanceBlockRange(rows) ?: return splitAtTileBudget(rows, maxTiles)
        val before = rows.subList(0, irrelevanceRange.first)
        val irrelevance = rows.subList(irrelevanceRange.first, irrelevanceRange.last + 1)
        val after = rows.subList(irrelevanceRange.last + 1, rows.size)
        val beforeSplit = splitAtTileBudget(before, maxTiles)
        val tilesBeforeIrrelevance = before.sumOf { row -> row.countPrimaryPageComponentType(TILE_WRAPPER) }
        if (tilesBeforeIrrelevance >= maxTiles) {
            return ViewportSplit(
                event1 = beforeSplit.event1,
                event2 = beforeSplit.event2.orEmpty() + irrelevance + after,
            )
        }
        val event1TileCount = beforeSplit.event1.orEmpty().sumOf { row ->
            row.countPrimaryPageComponentType(TILE_WRAPPER)
        }
        val afterSplit = splitAtTileBudget(after, maxTiles - event1TileCount)
        return ViewportSplit(
            event1 = beforeSplit.event1.orEmpty() + irrelevance + afterSplit.event1.orEmpty(),
            event2 = beforeSplit.event2.orEmpty() + afterSplit.event2.orEmpty(),
        )
    }

    private fun irrelevanceBlockRange(rows: List<RowTemplate>): IntRange? {
        val start = rows.indexOfFirst { it.isIrrelevanceRow() }
        if (start < 0) {
            return null
        }
        var end = start
        while (end + 1 < rows.size && rows[end + 1].isIrrelevanceRow()) {
            end++
        }
        return start..end
    }

    private fun RowTemplate.isIrrelevanceRow(): Boolean =
        components.any { component ->
            component.namePrefixes().any { prefix -> prefix in IRRELEVANCE_ROW_PREFIXES }
        }

    private fun RowComponent.namePrefixes(): Collection<String> =
        componentNamePrefixes ?: listOfNotNull(componentNamePrefix)

    private fun splitAtTileBudget(
        rows: List<RowTemplate>,
        maxTiles: Int,
    ): ViewportSplit {
        val event1 = mutableListOf<RowTemplate>()
        val event2 = mutableListOf<RowTemplate>()
        var tilesBefore = 0
        val remaining = rows.iterator()
        while (remaining.hasNext()) {
            val row = remaining.next()
            val tileCount = row.countPrimaryPageComponentType(TILE_WRAPPER)
            val tilesLeft = maxTiles - tilesBefore
            when {
                tilesLeft == 0 -> {
                    event2.add(row)
                    for (remainingRow in remaining) { event2.add(remainingRow) }
                }
                tileCount <= tilesLeft -> {
                    event1.add(row)
                    tilesBefore += tileCount
                }
                else -> {
                    val split = splitRow(row, tilesLeft)
                    event1.add(split.head)
                    event2.add(split.tail)
                    for (remainingRow in remaining) { event2.add(remainingRow) }
                }
            }
        }
        return ViewportSplit(event1 = event1, event2 = event2)
    }

    private fun splitRow(
        row: RowTemplate,
        headTileCount: Int,
    ): SplitRow {
        var headTilesRemaining = headTileCount
        val head = mutableListOf<RowComponent>()
        val tail = mutableListOf<RowComponent>()
        for (component in row.components) {
            val isTile = component.isPrimarySlot(TILE_WRAPPER)
            if (isTile && headTilesRemaining == 0) {
                head.add(emptyRowComponent)
                tail.add(component)
            } else {
                if (isTile) {
                    headTilesRemaining--
                }
                head.add(component)
                tail.add(emptyRowComponent)
            }
        }
        return SplitRow(
            head = RowTemplate(rowVariant = row.rowVariant, components = head),
            tail = RowTemplate(rowVariant = row.rowVariant, components = tail),
        )
    }

    private val emptyRowComponent = RowComponent(EmptyComponent)

    private val IRRELEVANCE_ROW_PREFIXES = setOf(
        ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name,
        SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP,
        SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM,
        SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT,
    )

    private data class SplitRow(
        val head: RowTemplate,
        val tail: RowTemplate,
    )

    private data class SplitTemplates(
        val event1: LayoutTemplate,
        val event2: LayoutTemplate,
    )

    private data class ViewportSplit(
        val event1: List<RowTemplate>?,
        val event2: List<RowTemplate>?,
    )
}
