package com.faire.search.stream

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates.Companion.fiveColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.fourColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.sixColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplateUtils
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.mobileBrandSearchHeaderTemplate
import com.faire.layout.page_template.utils.ProductSearchPageTemplateIrrelevanceUtils.irrelevantCarouselComponents
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.ProductSearchSduiResponseData
import com.faire.search.stream.SearchPageStreamProductUtils.FIRST_CHUNK_PRODUCT_COUNT
import com.faire.search.stream.SearchPageStreamProductUtils.chunkSearchPage
import com.faire.search.stream.SearchPageStreamProductUtils.shouldChunk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageStreamProductUtilsTest {
    @Test
    fun `chunks web when more than 12 main-grid products`() {
        val result = shouldChunk(
            isMobileApp = false,
            pageSize = 60,
            mainGridProductCount = 13,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `does not chunk when 12 or fewer main-grid products`() {
        val result = shouldChunk(
            isMobileApp = false,
            pageSize = 60,
            mainGridProductCount = FIRST_CHUNK_PRODUCT_COUNT,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `does not chunk mobile app when page size is 12 or less`() {
        val result = shouldChunk(
            isMobileApp = true,
            pageSize = 10,
            mainGridProductCount = 60,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `chunks mobile app when page size is greater than 12`() {
        val result = shouldChunk(
            isMobileApp = true,
            pageSize = 24,
            mainGridProductCount = 24,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `grid without a carousel keeps leading non-tile rows on event 1 and splits the straddling tile row`() {
        val rows = listOf(headerRow) + List(12) { fiveColumnRow }
        val chunks = chunkSearchPage(layout(rows), pageData(productCount = 60))

        with(chunks.event1) {
            assertThat(pageData.irrelevantProducts).isEmpty()
            assertAllViewports(
                template,
                listOf(headerRow, fiveColumnRow, fiveColumnRow, fiveColumnRowHeadOfTwo),
            )
        }
        with(chunks.event2) {
            assertThat(pageData.irrelevantProducts).isEmpty()
            assertAllViewports(
                template,
                listOf(fiveColumnRowTailOfThree) + List(9) { fiveColumnRow },
            )
        }
    }

    @Test
    fun `top picks tile rows do not count against the first chunk tile budget`() {
        val topPicksRows = ProductSearchPageTemplateUtils.topPicksRows(fiveColumnRow)
        val rows = topPicksRows + List(12) { fiveColumnRow }
        val chunks = chunkSearchPage(layout(rows), pageData(productCount = 60))

        assertAllViewports(
            chunks.event1.template,
            topPicksRows + listOf(fiveColumnRow, fiveColumnRow, fiveColumnRowHeadOfTwo),
        )
        assertAllViewports(
            chunks.event2.template,
            listOf(fiveColumnRowTailOfThree) + List(9) { fiveColumnRow },
        )
    }

    @Test
    fun `a straddling row spends the head budget only on primary tile slots`() {
        val nonPrimarySlot = RowComponent(
            component = TileWrapperComponent,
            componentNamePrefix = "TOP_PICKS",
            isPrimary = false,
        )
        val mixedRow = RowTemplate(
            rowVariant = FIVE_COLUMNS,
            components = listOf(nonPrimarySlot, nonPrimarySlot, tile, tile, tile),
        )
        val rows = List(2) { fiveColumnRow } + mixedRow
        val chunks = chunkSearchPage(layout(rows), pageData(productCount = 60))

        assertAllViewports(
            chunks.event1.template,
            listOf(
                fiveColumnRow,
                fiveColumnRow,
                mixedRow.copy(components = listOf(nonPrimarySlot, nonPrimarySlot, tile, tile, empty)),
            ),
        )
        assertAllViewports(
            chunks.event2.template,
            listOf(mixedRow.copy(components = listOf(empty, empty, empty, empty, tile))),
        )
    }

    @Test
    fun `top picks products stay on event 1 and are cleared on event 2`() {
        val rows = List(3) { fiveColumnRow }
        val chunks = chunkSearchPage(layout(rows), pageData(topPicks = topPicksProducts))

        assertThat(chunks.event1.pageData.topPicksProducts).isEqualTo(topPicksProducts)
        assertThat(chunks.event2.pageData.topPicksProducts).isEmpty()
    }

    @Test
    fun `carousel before the cut keeps leftover tiles after it on event 1`() {
        val rows = List(2) { fiveColumnRow } + irrelevantCarouselComponents + List(2) { fiveColumnRow }
        val chunks = chunkSearchPage(layout(rows), pageData())

        with(chunks.event1) {
            assertThat(pageData.gridProducts.map { it.token }).containsExactlyElementsOf((1..12).map { "p$it" })
            assertThat(pageData.irrelevantProducts).isEqualTo(irrelevantProducts)
            assertThat(pageData.brandRelatedProducts).isEqualTo(brandRelatedProducts)
            assertAllViewports(
                template,
                listOf(fiveColumnRow, fiveColumnRow) +
                    irrelevantCarouselComponents +
                    fiveColumnRowHeadOfTwo,
            )
        }
        with(chunks.event2) {
            assertThat(pageData.gridProducts.map { it.token }).containsExactly("p13", "p14", "p15")
            assertThat(pageData.irrelevantProducts).isEmpty()
            assertThat(pageData.brandRelatedProducts).isEmpty()
            assertAllViewports(template, listOf(fiveColumnRowTailOfThree, fiveColumnRow))
        }
    }

    @Test
    fun `carousel before the cut on any viewport keeps the products on event 1 but lays out each viewport at its own cut`() {
        val chunks = chunkSearchPage(
            LayoutTemplate(
                mobileAndAbove = List(2) { twoColumnRow } + irrelevantCarouselComponents + List(2) { twoColumnRow },
                tabletAndAbove = List(2) { fourColumnRow } + irrelevantCarouselComponents + List(2) { fourColumnRow },
                desktopAndAbove = List(4) { fiveColumnRow } + irrelevantCarouselComponents,
                xLargeAndAbove = List(2) { sixColumnRow } + irrelevantCarouselComponents + List(2) { sixColumnRow },
            ),
            pageData(productCount = 60),
        )

        assertThat(chunks.event1.pageData.irrelevantProducts).isEqualTo(irrelevantProducts)
        assertThat(chunks.event2.pageData.irrelevantProducts).isEmpty()

        with(chunks.event1.template) {
            assertThat(mobileAndAbove).containsExactlyElementsOf(
                List(2) { twoColumnRow } + irrelevantCarouselComponents + List(2) { twoColumnRow },
            )
            assertThat(tabletAndAbove).containsExactlyElementsOf(
                List(2) { fourColumnRow } + irrelevantCarouselComponents + listOf(fourColumnRow),
            )
            assertThat(desktopAndAbove).doesNotContainAnyElementsOf(irrelevantCarouselComponents)
            assertThat(desktopAndAbove).containsExactly(fiveColumnRow, fiveColumnRow, fiveColumnRowHeadOfTwo)
            assertThat(xLargeAndAbove).containsExactly(sixColumnRow, sixColumnRow)
        }
        with(chunks.event2.template) {
            assertThat(mobileAndAbove).isEmpty()
            assertThat(tabletAndAbove).containsExactly(fourColumnRow)
            assertThat(desktopAndAbove).containsExactlyElementsOf(
                listOf(fiveColumnRowTailOfThree, fiveColumnRow) + irrelevantCarouselComponents,
            )
            assertThat(xLargeAndAbove).containsExactlyElementsOf(
                irrelevantCarouselComponents + List(2) { sixColumnRow },
            )
        }
        val desktopRowsBeforeCarousel = (
            chunks.event1.template.desktopAndAbove.orEmpty() +
                chunks.event2.template.desktopAndAbove.orEmpty()
            ).takeWhile { row -> row !in irrelevantCarouselComponents }
        assertThat(desktopRowsBeforeCarousel).containsExactly(
            fiveColumnRow,
            fiveColumnRow,
            fiveColumnRowHeadOfTwo,
            fiveColumnRowTailOfThree,
            fiveColumnRow,
        )
        val desktopTileWidthsBeforeCarousel = desktopRowsBeforeCarousel.flatMap { row ->
            row.components.zip(row.rowVariant.columnWidths)
                .filter { (component, _) -> component.component == TileWrapperComponent }
                .map { (_, columnWidth) -> columnWidth.width }
        }
        assertThat(desktopTileWidthsBeforeCarousel).hasSize(20).containsOnly(20f)
    }

    @Test
    fun `carousel stays on event 2 when no viewport is before the cut`() {
        val chunks = chunkSearchPage(
            LayoutTemplate(
                mobileAndAbove = List(8) { twoColumnRow } + irrelevantCarouselComponents + List(2) { twoColumnRow },
                tabletAndAbove = List(4) { fourColumnRow } + irrelevantCarouselComponents,
                desktopAndAbove = List(3) { fiveColumnRow } + irrelevantCarouselComponents,
                xLargeAndAbove = List(2) { sixColumnRow } + irrelevantCarouselComponents + List(2) { sixColumnRow },
            ),
            pageData(productCount = 60),
        )

        with(chunks.event1) {
            assertThat(pageData.gridProducts).hasSize(12)
            assertThat(pageData.irrelevantProducts).isEmpty()
        }
        with(chunks.event2) {
            assertThat(pageData.gridProducts).hasSize(48)
            assertThat(pageData.irrelevantProducts).isEqualTo(irrelevantProducts)
        }

        with(chunks.event1.template) {
            assertThat(mobileAndAbove).containsExactlyElementsOf(List(6) { twoColumnRow })
            assertThat(tabletAndAbove).containsExactlyElementsOf(List(3) { fourColumnRow })
            assertThat(desktopAndAbove).containsExactly(
                fiveColumnRow,
                fiveColumnRow,
                fiveColumnRowHeadOfTwo,
            )
            assertThat(xLargeAndAbove).containsExactly(sixColumnRow, sixColumnRow)
        }
        with(chunks.event2.template) {
            assertThat(mobileAndAbove).containsExactlyElementsOf(
                List(2) { twoColumnRow } + irrelevantCarouselComponents + List(2) { twoColumnRow },
            )
            assertThat(tabletAndAbove).containsExactlyElementsOf(
                listOf(fourColumnRow) + irrelevantCarouselComponents,
            )
            assertThat(desktopAndAbove).containsExactlyElementsOf(
                listOf(fiveColumnRowTailOfThree) + irrelevantCarouselComponents,
            )
            assertThat(xLargeAndAbove).containsExactlyElementsOf(
                irrelevantCarouselComponents + List(2) { sixColumnRow },
            )
        }
    }

    @Test
    fun `remainder chunk keeps each product's original debug row instead of the first-chunk rows`() {
        val rows = List(4) { fiveColumnRow } + irrelevantCarouselComponents
        val chunks = chunkSearchPage(layout(rows), pageData(productCount = 15, includeDebugInfo = true))

        with(chunks.event1.pageData) {
            assertThat(gridProducts.map { it.token }).containsExactlyElementsOf((1..12).map { "p$it" })
            assertThat(debugNamedQueries()).containsExactlyElementsOf((1..12).map { "p$it" } + "brand-1")
            assertThat(debugRankingNames()).containsExactlyElementsOf((1..12).map { "p$it" } + "brand-1")
            assertThat(retrievalAndRankingDebugInfo!!.retrievalDebugInfo!!.queries)
                .containsExactly(RetrievalQuery(namedQuery = "qrp"))
        }
        with(chunks.event2.pageData) {
            assertThat(gridProducts.map { it.token }).containsExactly("p13", "p14", "p15")
            assertThat(debugNamedQueries()).containsExactly("p13", "p14", "p15", "irr-1")
            assertThat(debugRankingNames()).containsExactly("p13", "p14", "p15", "irr-1")
        }
    }

    @Test
    fun `carousel on event 1 remaps debug onto the first-chunk product sequence`() {
        val rows = List(2) { fiveColumnRow } + irrelevantCarouselComponents + List(2) { fiveColumnRow }
        val chunks = chunkSearchPage(layout(rows), pageData(includeDebugInfo = true))

        with(chunks.event1.pageData) {
            assertThat(debugNamedQueries()).containsExactlyElementsOf((1..12).map { "p$it" } + "irr-1" + "brand-1")
        }
        with(chunks.event2.pageData) {
            assertThat(debugNamedQueries()).containsExactly("p13", "p14", "p15")
        }
    }

    @Test
    fun `top picks debug rows stay on event 1 ahead of the main grid and are dropped from event 2`() {
        val rows = List(4) { fiveColumnRow } + irrelevantCarouselComponents
        val chunks = chunkSearchPage(
            layout(rows),
            pageData(includeDebugInfo = true, topPicks = topPicksProducts),
        )

        with(chunks.event1.pageData) {
            assertThat(debugNamedQueries())
                .containsExactlyElementsOf(listOf("top-1", "top-2") + (1..12).map { "p$it" } + "brand-1")
        }
        with(chunks.event2.pageData) {
            assertThat(debugNamedQueries()).containsExactly("p13", "p14", "p15", "irr-1")
        }
    }

    @Test
    fun `leading non-tile row does not move a late carousel onto event 1`() {
        val rows = mobileBrandSearchHeaderTemplate + List(4) { fiveColumnRow } + irrelevantCarouselComponents
        val chunks = chunkSearchPage(layout(rows), pageData())

        with(chunks.event1) {
            assertThat(pageData.irrelevantProducts).isEmpty()
            assertAllViewports(
                template,
                mobileBrandSearchHeaderTemplate +
                    listOf(fiveColumnRow, fiveColumnRow, fiveColumnRowHeadOfTwo),
            )
        }
        with(chunks.event2) {
            assertThat(pageData.irrelevantProducts).isEqualTo(irrelevantProducts)
            assertAllViewports(
                template,
                listOf(fiveColumnRowTailOfThree, fiveColumnRow) + irrelevantCarouselComponents,
            )
        }
    }

    private val irrelevantProducts = listOf(rpcProduct("irr-1"))
    private val brandRelatedProducts = listOf(rpcProduct("brand-1"))
    private val topPicksProducts = listOf(rpcProduct("top-1"), rpcProduct("top-2"))

    private val headerRow = RowTemplate(
        rowVariant = ONE_COLUMN,
        components = listOf(RowComponent(component = HeaderComponent)),
    )

    private val tile = RowComponent(TileWrapperComponent)
    private val empty = RowComponent(EmptyComponent)

    private val fiveColumnRowHeadOfTwo = RowTemplate(
        rowVariant = FIVE_COLUMNS,
        components = listOf(tile, tile, empty, empty, empty),
    )

    private val fiveColumnRowTailOfThree = RowTemplate(
        rowVariant = FIVE_COLUMNS,
        components = listOf(empty, empty, tile, tile, tile),
    )

    private fun assertAllViewports(template: LayoutTemplate, rows: List<RowTemplate>) {
        assertThat(template.mobileAndAbove).containsExactlyElementsOf(rows)
        assertThat(template.tabletAndAbove).containsExactlyElementsOf(rows)
        assertThat(template.desktopAndAbove).containsExactlyElementsOf(rows)
        assertThat(template.xLargeAndAbove).containsExactlyElementsOf(rows)
    }

    private fun layout(rows: List<RowTemplate>): LayoutTemplate = LayoutTemplate(
        mobileAndAbove = rows,
        tabletAndAbove = rows,
        desktopAndAbove = rows,
        xLargeAndAbove = rows,
    )

    private fun pageData(
        productCount: Int = 15,
        includeDebugInfo: Boolean = false,
        topPicks: List<RpcProduct> = listOf(),
    ): ProductSearchSduiResponseData {
        val gridProducts = (1..productCount).map { index -> rpcProduct("p$index") }
        val debugKeys = (topPicks + gridProducts + irrelevantProducts + brandRelatedProducts).map { it.token!! }
        return ProductSearchSduiResponseData(
            gridProducts = gridProducts,
            irrelevantProducts = irrelevantProducts,
            brandRelatedProducts = brandRelatedProducts,
            brandOffFaireQueryRewritingResponse = null,
            originatingDataFetchId = null,
            postSlottingCandidateSetId = null,
            cachedRequestId = null,
            settingsToAssignOnResultsView = listOf(),
            retrievalAndRankingDebugInfo = if (includeDebugInfo) debugInfo(debugKeys) else null,
            organicRelevanceClassification = null,
            paginationData = null,
            suggestedBrandToken = null,
            topPicksProducts = topPicks,
        )
    }

    private fun rpcProduct(token: String): RpcProduct = RpcProduct(
        token = token,
        productCandidateId = token,
    )

    private fun debugInfo(keys: List<String>): RetrievalAndRankingDebugInfo {
        return RetrievalAndRankingDebugInfo(
            retrievalDebugInfo = RetrievalDebugInfo(
                orderedSourcesInfo = keys.map { key ->
                    RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedQuery = key))
                },
                queries = listOf(RetrievalQuery(namedQuery = "qrp")),
            ),
            rankingDebugInfoForProducts = keys.map { key ->
                RankingCandidateDebugInfo(steps = listOf(RankingCandidateDebugStepInfo(name = key)))
            },
        )
    }

    private fun ProductSearchSduiResponseData.debugNamedQueries(): List<String> {
        return retrievalAndRankingDebugInfo!!.retrievalDebugInfo!!.orderedSourcesInfo.map {
            it.selectedSource!!.namedQuery!!
        }
    }

    private fun ProductSearchSduiResponseData.debugRankingNames(): List<String> {
        return retrievalAndRankingDebugInfo!!.rankingDebugInfoForProducts.map { it.steps.single().name!! }
    }
}
