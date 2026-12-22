package com.faire.layout.top_reordered

import com.faire.address.Country
import com.faire.api.NotFoundException
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_MIN_PRODUCTS
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PAGE_SIZE
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PAGE_XP_260924
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PUBLIC_ENABLED_260924
import com.faire.badges.top_reordered.TopReorderedCategorySnapshot
import com.faire.badges.top_reordered.TopReorderedCategorySnapshotProvider
import com.faire.badges.top_reordered.TopReorderedRankedProduct
import com.faire.badges.top_reordered.TopReorderedRankedProductsProvider
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.toToken
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionLocation
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorder.RecordedImpressionRequest
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.tiles.TileService
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.PageState
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.UnavailableReason
import com.faire.layout.top_reordered.TopReorderedRichText.richText
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Category
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PaginationData
import com.faire.proto.data.TextStyleType.LABEL
import com.faire.proto.layout.shared.RichText
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BATH_BODY = "home_living|bath_body"
private const val IMPRESSION_PATH = "layout-top-reordered-products"
private const val CURRENT_RUN = "scheduled__2026-09-01T00:00:00+00:00"
private const val BRAND_TOKEN = "b_soapco"
private val MINIMUM = FaireMoney(amountCents = 10_000, currency = "USD")
private val REQUEST = GetTopReorderedProductsRequest(categoryUrlPath = "home-decor/bath-body")
private val C1 = Category(name = "Home Decor", pathIdentifier = "home_living", urlId = "home-decor")
private val C2 = Category(name = "Bath & body", pathIdentifier = BATH_BODY, urlId = "bath-body")
private val SNAPSHOT = TopReorderedCategorySnapshot(
    runId = CURRENT_RUN,
    dataAsOf = "2026-10-01",
    countTop20 = 2481,
)

@TagProductArea(ProductArea.BADGES)
internal class TopReorderedProductsFetcherTest {
    private val categoryTree = mockk<CategoryTree>()
    private val categoryTreeService = mockk<CategoryTreeService>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val settings = mockk<Settings>()
    private val topReorderedCategorySnapshotProvider = mockk<TopReorderedCategorySnapshotProvider>()
    private val topReorderedRankedProductsProvider = mockk<TopReorderedRankedProductsProvider>()
    private val tileService = mockk<TileService>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val userSessionLocationProvider = mockk<ActionScoped<UserSessionLocation>>()

    private val topReorderedProductsFetcher = TopReorderedProductsFetcher(
        categoryTreeService = categoryTreeService,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        topReorderedCategorySnapshotProvider = topReorderedCategorySnapshotProvider,
        topReorderedRankedProductsProvider = topReorderedRankedProductsProvider,
        topReorderedCategoryHeaderResolver = TopReorderedCategoryHeaderResolver(FakeEnglishStringTranslator()),
        tileService = tileService,
        impressionsRecorder = impressionsRecorder,
        stringTranslator = FakeEnglishStringTranslator(),
        userSessionLocationProvider = userSessionLocationProvider,
    )

    @BeforeEach
    fun setUp() {
        every { categoryTreeService.getTree(any(), any(), any(), any(), any()) } returns categoryTree
        every { userSessionLocationProvider.getIfInScope() } returns UserSessionLocation(country = Country.USA)
        every { categoryTree.findGeneralCategoryByUrlIds(listOf("home-decor", "bath-body")) } returns C2
        every { categoryTree.findGeneralCategoryByUrlIds(listOf("home-decor", "not-a-c2")) } returns null
        every { categoryTree.generalSecondLevelPathIdentifiers() } returns setOf(BATH_BODY)
        every { categoryTree.findParentGeneralCategory(C2) } returns C1

        every { sessionDataProvider.get() } returns retailerSessionData
        every { settings.get(retailerSessionData, TOP_REORDERED_LIST_PAGE_XP_260924) } returns true
        every { settings.get(TOP_REORDERED_LIST_PUBLIC_ENABLED_260924) } returns false
        every { settings.get(TOP_REORDERED_LIST_MIN_PRODUCTS) } returns 10L
        every { settings.get(TOP_REORDERED_LIST_PAGE_SIZE) } returns 50L

        every { topReorderedCategorySnapshotProvider.getSnapshots(listOf(BATH_BODY)) } returns mapOf(BATH_BODY to SNAPSHOT)
    }

    @Test
    fun `resolves the category in the session country's tree, so geo-restricted categories resolve`() {
        val treeWithoutTheCategory = mockk<CategoryTree>()
        every { treeWithoutTheCategory.findGeneralCategoryByUrlIds(any()) } returns null
        every { categoryTreeService.getTree(any(), any(), any(), any(), any()) } returns treeWithoutTheCategory
        every { categoryTreeService.getTree(any(), any(), any(), any(), Country.USA) } returns categoryTree
        givenRanks(1L..50L)

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).pageState).isEqualTo(PageState.AVAILABLE)
    }

    @Test
    fun `unknown category is not found`() {
        assertThatThrownBy { topReorderedProductsFetcher.fetch(REQUEST, query(c2UrlId = "not-a-c2")) }
            .isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `control retailer is not enabled and gets no header`() {
        every { settings.get(retailerSessionData, TOP_REORDERED_LIST_PAGE_XP_260924) } returns false
        every { topReorderedCategorySnapshotProvider.getSnapshots(any()) } throws AssertionError("not read for control")

        val response = topReorderedProductsFetcher.fetch(REQUEST, query())

        with(response) {
            assertThat(pageState).isEqualTo(PageState.UNAVAILABLE)
            assertThat(unavailableReason).isEqualTo(UnavailableReason.NOT_ENABLED)
            assertThat(header_).isNull()
        }
    }

    @Test
    fun `logged-out session is not enabled while the public toggle is off`() {
        every { sessionDataProvider.get() } returns null

        val response = topReorderedProductsFetcher.fetch(REQUEST, query())

        with(response) {
            assertThat(unavailableReason).isEqualTo(UnavailableReason.NOT_ENABLED)
            assertThat(header_).isNull()
        }
    }

    @Test
    fun `logged-out session is served when the public toggle is on`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(TOP_REORDERED_LIST_PUBLIC_ENABLED_260924) } returns true
        givenRanks(1L..50L)

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).pageState).isEqualTo(PageState.AVAILABLE)
    }

    @Test
    fun `category without a snapshot has no data but keeps its header`() {
        every { topReorderedCategorySnapshotProvider.getSnapshots(listOf(BATH_BODY)) } returns mapOf()

        val response = topReorderedProductsFetcher.fetch(REQUEST, query())

        with(response) {
            assertThat(unavailableReason).isEqualTo(UnavailableReason.NO_DATA)
            assertThat(header_?.title.text()).isEqualTo("Bath & body")
            assertThat(products).isEmpty()
        }
    }

    @Test
    fun `category whose snapshot is empty has no data`() {
        every { topReorderedCategorySnapshotProvider.getSnapshots(listOf(BATH_BODY)) } returns mapOf(
            BATH_BODY to SNAPSHOT.copy(countTop20 = 0),
        )

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).unavailableReason)
            .isEqualTo(UnavailableReason.NO_DATA)
    }

    @Test
    fun `category below the minimum size is unavailable with its header`() {
        every { topReorderedCategorySnapshotProvider.getSnapshots(listOf(BATH_BODY)) } returns mapOf(
            BATH_BODY to SNAPSHOT.copy(countTop20 = 6),
        )

        val response = topReorderedProductsFetcher.fetch(REQUEST, query())

        with(response) {
            assertThat(unavailableReason).isEqualTo(UnavailableReason.BELOW_MINIMUM_SIZE)
            assertThat(header_?.title.text()).isEqualTo("Bath & body")
            assertThat(products).isEmpty()
        }
    }

    @Test
    fun `serves the requested page of the top 20 percent`() {
        givenRanks(1201L..1250L)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = 25))

        with(response) {
            assertThat(pageState).isEqualTo(PageState.AVAILABLE)
            assertThat(pagination)
                .isEqualTo(PaginationData(pageNumber = 25, pageSize = 50, pageCount = 50, totalResults = 2481))
            assertThat(products.map { it.rank }).isEqualTo((1201L..1250L).toList())
            assertThat(products.first().rankLabel).isEqualTo(richText("#1,201", LABEL))
            assertThat(dataAsOf).isEqualTo("2026-10-01")
        }
    }

    @Test
    fun `uses the default page size when the request has none`() {
        givenRanks(1L..50L)

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).pagination?.pageSize).isEqualTo(50L)
    }

    @Test
    fun `default page size setting is clamped to the API's page size range`() {
        every { settings.get(TOP_REORDERED_LIST_PAGE_SIZE) } returns 500L
        givenRanks(1L..100L)

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).pagination?.pageSize).isEqualTo(100L)

        every { settings.get(TOP_REORDERED_LIST_PAGE_SIZE) } returns 0L
        givenRanks(1L..1L)

        assertThat(topReorderedProductsFetcher.fetch(REQUEST, query()).pagination?.pageSize).isEqualTo(1L)
    }

    @Test
    fun `a product that does not hydrate is left out without renumbering`() {
        givenRanks(1L..50L, missingRanks = setOf(3L))

        val response = topReorderedProductsFetcher.fetch(REQUEST, query())

        with(response) {
            assertThat(products.map { it.rank }).isEqualTo((1L..50L).filterNot { it == 3L })
            assertThat(pagination?.totalResults).isEqualTo(2481L)
        }
    }

    @Test
    fun `impressions record the page's hydrated tiles under the response's request id`() {
        givenRanks(51L..100L, missingRanks = setOf(52L))
        val recordedImpressionRequest = RecordedImpressionRequest(
            path = IMPRESSION_PATH,
            requestId = "stored",
            cachedRequestId = null,
        )
        var storedRequestId: String? = null
        every {
            impressionsRecorder.storeImpressionRequest(
                request = REQUEST,
                path = IMPRESSION_PATH,
                requestId = any(),
                componentContainerData = any(),
            )
        } answers {
            storedRequestId = arg(2)
            recordedImpressionRequest
        }
        var recordedProductTokens = listOf<String?>()
        every {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recordedImpressionRequest,
                containerName = null,
                tiles = any(),
                brandsByToken = any(),
                overridePositionsByImpressionId = any(),
                productSurfaceContainer = ProductSurfaceContainer.TOP_PRODUCTS_REORDERED_LIST,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                originatingDataFetchIdByImpressionId = any(),
            )
        } answers { recordedProductTokens = arg<List<LeanProductTile>>(2).map { it.product?.token } }

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = 2))

        assertThat(storedRequestId).isEqualTo(response.requestId)
        assertThat(recordedProductTokens).isEqualTo((51L..100L).filterNot { it == 52L }.map(::productToken))
    }

    @Test
    fun `impressions are positioned at each product's rank in the list`() {
        givenRanks(51L..100L, missingRanks = setOf(52L))
        var positions = mapOf<String, Int>()
        every {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = any(),
                containerName = any(),
                tiles = any(),
                brandsByToken = any(),
                overridePositionsByImpressionId = any(),
                productSurfaceContainer = ProductSurfaceContainer.TOP_PRODUCTS_REORDERED_LIST,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                originatingDataFetchIdByImpressionId = any(),
            )
        } answers { positions = arg(4) }

        topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = 2))

        assertThat(positions).containsExactlyInAnyOrderEntriesOf(
            (51L..100L).filterNot { it == 52L }.associate { impressionId(productToken(it)) to it.toInt() },
        )
    }

    @Test
    fun `page beyond the last page is available and empty`() {
        givenRanks(LongRange.EMPTY)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = 51))

        with(response) {
            assertThat(pageState).isEqualTo(PageState.AVAILABLE)
            assertThat(products).isEmpty()
            assertThat(pagination)
                .isEqualTo(PaginationData(pageNumber = 51, pageSize = 50, pageCount = 50, totalResults = 2481))
        }
    }

    @Test
    fun `page number large enough to overflow rank math is available and empty`() {
        givenRanks(LongRange.EMPTY)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = Long.MAX_VALUE))

        with(response) {
            assertThat(pageState).isEqualTo(PageState.AVAILABLE)
            assertThat(products).isEmpty()
            assertThat(pagination?.pageNumber).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun `last page is served`() {
        givenRanks(2451L..2481L)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageNumber = 50))

        with(response) {
            assertThat(products.map { it.rank }).isEqualTo((2451L..2481L).toList())
            assertThat(pagination)
                .isEqualTo(PaginationData(pageNumber = 50, pageSize = 50, pageCount = 50, totalResults = 2481))
        }
    }

    @Test
    fun `each row carries its narrowest tier, its labels and the tile hydrated in the list's guidepost scope`() {
        givenRanks(1L..2L)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageSize = 2))

        with(response) {
            assertThat(products.map { it.tier }).containsExactly(ReorderTier.TOP_1, ReorderTier.TOP_1)
            assertThat(products.map { it.tierLabel }).containsExactly(
                richText("Top 1% Reordered", LABEL),
                richText("Top 1% Reordered", LABEL),
            )
            assertThat(products.map { it.shortTierLabel }).containsExactly(
                richText("Top 1%", LABEL),
                richText("Top 1%", LABEL),
            )
            assertThat(products.map { it.tile?.product?.token }).containsExactly(productToken(1), productToken(2))
        }
    }

    @Test
    fun `rows carry no availability guidepost such as out of stock`() {
        givenRanks(1L..2L)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageSize = 2))

        assertThat(response.products.map { it.tile?.availabilityInfo }).containsOnlyNulls()
    }

    @Test
    fun `brands carry only token, name and minimum`() {
        givenRanks(1L..2L)

        val response = topReorderedProductsFetcher.fetch(REQUEST, query(pageSize = 2))

        assertThat(response.brandsByToken).containsExactlyEntriesOf(
            mapOf(
                BRAND_TOKEN to LeanProductTile.Brand(token = BRAND_TOKEN, name = "Soap Co", minimumOrderAmount = MINIMUM),
            ),
        )
    }

    private fun givenRanks(ranks: LongRange, missingRanks: Set<Long> = setOf()) {
        val rankedProducts = ranks.map { rank ->
            TopReorderedRankedProduct(
                productToken = productToken(rank).toToken(),
                rank = rank,
                reorderRatePercentile = rank / 124_000.0,
            )
        }
        every { topReorderedRankedProductsProvider.getRankedProducts(BATH_BODY, CURRENT_RUN, ranks) } returns rankedProducts
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = rankedProducts.map { it.productToken.id },
                displayPage = ComponentDisplayPage.CATEGORY_PAGE,
                renderingConfig = LegacyRenderingConfig.TOP_REORDERED_LIST,
                filterRestrictedProducts = true,
                renderingConfigContext = null,
            )
        } returns ProductTileServiceResults(
            productTiles = rankedProducts.filterNot { it.rank in missingRanks }.map { tile(it.productToken.id) },
            brands = mapOf(
                BRAND_TOKEN to LeanProductTile.Brand(
                    token = BRAND_TOKEN,
                    name = "Soap Co",
                    minimumOrderAmount = MINIMUM,
                    isTopShop = true,
                    activeProductsCount = 40,
                ),
            ),
        )
    }

    private fun tile(productToken: String): LeanProductTile = LeanProductTile(
        product = LeanProductTile.LeanProduct(
            token = productToken,
            brandToken = BRAND_TOKEN,
            impressionId = impressionId(productToken),
        ),
        badgeList = BadgeList(badges = listOf(Badge(type = Badge.BadgeType.TRENDING_V2))),
        availabilityInfo = "Out of stock",
    )

    private fun productToken(rank: Long): String = "p_rank$rank"

    private fun impressionId(productToken: String): String = "impression_$productToken"

    private fun RichText?.text(): String? = this?.segments?.single()?.content

    private fun query(
        c2UrlId: String = "bath-body",
        pageNumber: Long = 1,
        pageSize: Long? = null,
    ): TopReorderedProductsQuery = TopReorderedProductsQuery(
        c1UrlId = "home-decor",
        c2UrlId = c2UrlId,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )
}
