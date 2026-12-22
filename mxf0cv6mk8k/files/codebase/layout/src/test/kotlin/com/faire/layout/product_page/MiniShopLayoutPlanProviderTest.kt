package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeActionScopedCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val TEST_RECOMMENDER = "bestsellers"
private const val TEST_CTA_LINK = ""
private val BUY_MODE_NEW_TO_BRAND = BuyModePdpTreatment.Treatment(BuyModeJourney.NewToBrand)
private val BUY_MODE_RETURNING = BuyModePdpTreatment.Treatment(BuyModeJourney.Returning(DateTime.parse("2026-01-01T00:00:00Z")))
private val BUY_MODE_UNKNOWN = BuyModePdpTreatment.Treatment(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED))

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class MiniShopLayoutPlanProviderTest {
    private val mockSettings = mockk<Settings>(relaxed = true)

    private fun newProvider(
        gridTarget: MiniShopGridTarget = testMiniShopGridTarget(settings = mockSettings),
        cache: FakeActionScopedCacheProvider = FakeActionScopedCacheProvider(),
    ): MiniShopLayoutPlanProvider = MiniShopLayoutPlanProvider(
        settings = mockSettings,
        gridTarget = gridTarget,
        actionScopedCacheProvider = cache,
    )

    private fun stubPrioritizeGrid(enabled: Boolean) {
        every {
            mockSettings.get(any<RetailerSessionData>(), PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
        } returns enabled
    }

    private fun stubPdpRedesign(enabled: Boolean) {
        every {
            mockSettings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810)
        } returns enabled
    }

    @ParameterizedTest
    @ValueSource(ints = [5, 6, 35])
    fun `Buy Mode visible CYS reserves only its first row of adjusted displayed products`(count: Int) {
        val (context, provider) = newBuyModeFixture(gridSize = 40)
        val products = makeProducts(count + 2)
        val cys = MiniShopTestData.cysData(products)
        val displayed = products.drop(2).reversed()
        context.setModifiedRecoveryKeys(cys, displayed)
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)

        val plan = provider.get(context, listOf(cys, grid))

        with(plan) {
            assertThat(productsFor(MiniShopSlot.CONTINUE_YOUR_SEARCH))
                .containsExactlyElementsOf(displayed.take(30).map { it.token })
            assertThat(productsFor(MiniShopSlot.GRID))
                .containsExactlyElementsOf(products.filterNot { it in displayed.take(6) }.map { it.token })
            assertThat(hasGrid).isTrue()
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `Buy Mode unknown journey routes to the control plan`() {
        val products = makeProducts(6)
        val context = makeContext(platformId = "web")

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_UNKNOWN),
                collectionData(products, treatment = BUY_MODE_UNKNOWN),
            ),
        )

        with(plan) {
            assertThat(hasGrid).isFalse()
            assertThat(productsFor(MiniShopSlot.GRID)).isNull()
            assertThat(productsFor(MiniShopSlot.COLLECTION))
                .containsExactlyInAnyOrderElementsOf(products.map { it.token })
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `Buy Mode hidden CYS does not claim products`() {
        val products = makeProducts(6)

        assertBuyModeCysDoesNotClaim(
            cys = MiniShopTestData.cysData(products).copy(isHiddenForExperiment = true),
            products = products,
        )
    }

    @Test
    fun `Buy Mode CYS below the minimum does not claim products`() {
        val products = makeProducts(6)

        assertBuyModeCysDoesNotClaim(
            cys = MiniShopTestData.cysData(products.take(4)),
            products = products,
        )
    }

    @Test
    fun `Buy Mode CYS collection journey and full grid share no initial row claims`() {
        val (context, provider) = newBuyModeFixture(gridSize = 6)
        val products = makeProducts(24)
        val cys = MiniShopTestData.cysData(products)
        val collection = collectionData(products, treatment = BUY_MODE_NEW_TO_BRAND)
        val journey = bestsellersData(products, treatment = BUY_MODE_NEW_TO_BRAND)
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)

        val plan = provider.get(context, listOf(cys, collection, journey, grid))

        with(plan) {
            assertThat(productsFor(MiniShopSlot.CONTINUE_YOUR_SEARCH))
                .containsExactlyElementsOf(products.map { it.token })
            assertThat(productsFor(MiniShopSlot.COLLECTION))
                .containsExactlyElementsOf(products.drop(6).map { it.token })
            assertThat(productsFor(MiniShopSlot.JOURNEY))
                .containsExactlyElementsOf(products.drop(12).map { it.token })
            assertThat(productsFor(MiniShopSlot.GRID))
                .containsExactlyElementsOf(products.drop(18).map { it.token })
            assertThat(hasGrid).isTrue()
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `Buy Mode returning journey allocates new-since carousel as journey slot`() {
        val (context, provider) = newBuyModeFixture(gridSize = 6)
        val products = makeProducts(12)
        val newSince = ProductPageMiniShopNewSinceLastOrderSduiData(
            anchor = DateTime.parse("2026-01-01T00:00:00Z"),
            buyModeTreatment = BUY_MODE_RETURNING,
            recommenderClassName = TEST_RECOMMENDER,
            recoveryKeys = products,
        )
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_RETURNING)

        val plan = provider.get(context, listOf(newSince, grid))

        with(plan) {
            assertThat(productsFor(MiniShopSlot.JOURNEY)).containsExactlyElementsOf(products.map { it.token })
            assertThat(productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(products.drop(6).map { it.token })
        }
    }

    @Test
    fun `Buy Mode hides brand header when CYS empties the grid and keeps it without CYS`() {
        val (context, provider) = newBuyModeFixture(gridSize = 6)
        val products = makeProducts(6)
        val cys = MiniShopTestData.cysData(products)
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)

        with(provider.get(context, listOf(cys, grid))) {
            assertThat(hasGrid).isFalse()
            assertThat(productsFor(MiniShopSlot.GRID)).isNull()
            assertThat(showBrandHeader).isFalse()
        }

        with(
            provider.get(
                context,
                listOf(MiniShopTestData.gridData(listOf()).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)),
            ),
        ) {
            assertThat(hasGrid).isFalse()
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `Buy Mode plan and dropped metrics are computed once per action from typed data`() {
        val cache = FakeActionScopedCacheProvider()
        val (context, provider) = newBuyModeFixture(gridSize = 6, cache = cache)
        val products = makeProducts(6)
        val journey = bestsellersData(products, treatment = BUY_MODE_NEW_TO_BRAND)
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)
        val data = listOf(journey, grid)

        val plan = provider.get(context, data)
        assertThat(provider.get(context, data)).isSameAs(plan)
        with(plan) {
            assertThat(productsFor(MiniShopSlot.JOURNEY)).isNull()
            assertThat(productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(products.map { it.token })
        }
        assertJourneyDroppedCount(expected = 1)

        cache.startNewAction()
        assertThat(provider.get(context, data)).isNotSameAs(plan)
        assertJourneyDroppedCount(expected = 2)
    }

    @Test
    fun `control plan is cached once per action`() {
        val context = makeContext(platformId = "web")
        val cache = FakeActionScopedCacheProvider()
        val provider = newProvider(cache = cache)
        val data = listOf(MiniShopTestData.gridData(makeProducts(12)))

        val plan = provider.get(context, data)
        assertThat(provider.get(context, data)).isSameAs(plan)

        cache.startNewAction()
        assertThat(provider.get(context, data)).isNotSameAs(plan)
    }

    @Test
    fun `control grid tokens are limited to maxResultsForGrid`() {
        val products = makeProducts(20)
        val context = makeContext(platformId = "web", maxResultsForGrid = 10)

        val plan = newProvider().get(context, listOf(MiniShopTestData.gridData(products)))

        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(10)
        }
    }

    @Test
    fun `control grid uses default max results when request has no limit`() {
        val products = makeProducts(20)
        val context = makeContext(platformId = "web", maxResultsForGrid = null)

        val plan = newProvider().get(context, listOf(MiniShopTestData.gridData(products)))

        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control grid is removed when all tokens overlap with collection`() {
        val products = makeProducts(5)
        val context = makeContext(platformId = "web")

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(products), collectionData(products)),
        )

        with(plan) {
            assertThat(hasGrid).isFalse()
            assertThat(productsFor(MiniShopSlot.GRID)).isNull()
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `control grid deduplicates against collection tokens`() {
        val shared = makeProducts(5)
        val unique = makeProducts(5)
        val context = makeContext(platformId = "web", maxResultsForGrid = 20)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(shared + unique), collectionData(shared)),
        )

        val expectedAllowedRepeats = (unique.size * 0.25).toInt()
        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(unique.size + expectedAllowedRepeats)
        }
    }

    @Test
    fun `control grid in PDP redesign fills two rows of six with redesign limit`() {
        stubPdpRedesign(enabled = true)
        stubPrioritizeGrid(enabled = false)
        val products = makeProducts(20)
        val context = makeContext(hasRetailerSession = true)

        val plan = newProvider().get(context, listOf(MiniShopTestData.gridData(products)))

        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS)
        }
    }

    @Test
    fun `control grid in PDP redesign keeps the default limit on the app`() {
        stubPdpRedesign(enabled = true)
        stubPrioritizeGrid(enabled = false)
        val products = makeProducts(20)
        val context = makeContext(platformId = "ios", hasRetailerSession = true)

        val plan = newProvider().get(context, listOf(MiniShopTestData.gridData(products)))

        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control grid request maxResultsForGrid overrides redesign limit`() {
        stubPdpRedesign(enabled = true)
        stubPrioritizeGrid(enabled = false)
        val products = makeProducts(20)
        val context = makeContext(maxResultsForGrid = 10, hasRetailerSession = true)

        val plan = newProvider().get(context, listOf(MiniShopTestData.gridData(products)))

        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(10)
        }
    }

    @Test
    fun `control grid deduplicates against online bestsellers carousel`() {
        val shared = makeProducts(5)
        val unique = makeProducts(5)
        val context = makeContext(platformId = "web", maxResultsForGrid = 20)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(shared + unique), bestsellersData(shared)),
        )

        val expectedAllowedRepeats = (unique.size * 0.25).toInt()
        with(plan) {
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(unique.size + expectedAllowedRepeats)
        }
    }

    @Test
    fun `control prioritize flag drops online bestsellers carousel when dedup leaves grid incomplete`() {
        val gridProducts = makeProducts(15)
        val context = controlContext(prioritizeGrid = true)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(gridProducts), bestsellersData(gridProducts.take(12))),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.JOURNEY)).isNull()
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control prioritize flag drops collection carousel and keeps full grid when dedup leaves grid incomplete`() {
        val gridProducts = makeProducts(15)
        val context = controlContext(prioritizeGrid = true)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(gridProducts), collectionData(gridProducts.take(12))),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.COLLECTION)).isNull()
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control prioritize flag keeps collection carousel when grid stays full after dedup`() {
        val gridProducts = makeProducts(20)
        val context = controlContext(prioritizeGrid = true)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(gridProducts), collectionData(gridProducts.take(5))),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.COLLECTION)).isNotNull()
            assertThat(hasGrid).isTrue()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control grid fills from products continue your search does not show first`() {
        val gridProducts = makeProducts(20)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(gridProducts), MiniShopTestData.cysData(gridProducts.take(6))),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(
                gridProducts.slice(6 until 6 + PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS).map { it.token },
            )
            assertThat(hasGrid).isTrue()
            assertThat(showBrandHeader).isTrue()
        }
    }

    @Test
    fun `control grid keeps continue your search products up to a quarter of its other products`() {
        val gridProducts = makeProducts(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                MiniShopTestData.cysData(gridProducts.take(3) + makeProducts(2)),
            ),
        )

        assertThat(plan.productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(
            (gridProducts.drop(3) + gridProducts.take(1)).map { it.token },
        )
    }

    @Test
    fun `control same-brand carousel keeps continue your search products up to a quarter of its other products`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(8)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(carouselProducts.take(3) + makeProducts(2)),
            ),
        )

        assertThat(plan.productsFor(MiniShopSlot.COLLECTION))
            .containsExactlyInAnyOrderElementsOf((carouselProducts.drop(3) + carouselProducts.take(1)).map { it.token })
    }

    @Test
    fun `control grid and brand header are removed when continue your search shows all grid products`() {
        val gridProducts = makeProducts(6)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(MiniShopTestData.gridData(gridProducts), MiniShopTestData.cysData(gridProducts)),
        )

        with(plan) {
            assertThat(hasGrid).isFalse()
            assertThat(productsFor(MiniShopSlot.GRID)).isNull()
            assertThat(showBrandHeader).isFalse()
        }
    }

    @Test
    fun `control same-brand carousel left below minimum by continue your search is dropped`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(5)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(carouselProducts.take(2) + makeProducts(3)),
            ),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.COLLECTION)).isNull()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control same-brand carousel already below minimum is kept when it shares nothing with continue your search`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(4)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(makeProducts(5)),
            ),
        )

        assertThat(plan.productsFor(MiniShopSlot.COLLECTION))
            .containsExactlyInAnyOrderElementsOf(carouselProducts.map { it.token })
    }

    @Test
    fun `control same-brand carousel keeping its minimum after continue your search dedupe is kept`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(8)
        val context = controlContext(prioritizeGrid = false)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(carouselProducts.take(2) + makeProducts(3)),
            ),
        )

        assertThat(plan.productsFor(MiniShopSlot.COLLECTION)).isNotNull()
    }

    @Test
    fun `control with grid prioritized drops continue your search products from grid and keeps carousel`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(8)
        val context = controlContext(prioritizeGrid = true)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(gridProducts.take(6)),
            ),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(
                gridProducts.slice(6 until 6 + PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS).map { it.token },
            )
            assertThat(productsFor(MiniShopSlot.COLLECTION)).isNotNull()
        }
    }

    @Test
    fun `control with grid prioritized drops carousel left below minimum by continue your search`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(5)
        val context = controlContext(prioritizeGrid = true)

        val plan = newProvider().get(
            context,
            listOf(
                MiniShopTestData.gridData(gridProducts),
                collectionData(carouselProducts),
                MiniShopTestData.cysData(carouselProducts.take(2) + makeProducts(3)),
            ),
        )

        with(plan) {
            assertThat(productsFor(MiniShopSlot.COLLECTION)).isNull()
            assertThat(productsFor(MiniShopSlot.GRID)).hasSize(PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS)
        }
    }

    @Test
    fun `control mini shop is unchanged when continue your search falls below its own minimum`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(6)
        val context = controlContext(prioritizeGrid = false)
        val miniShopData = listOf(MiniShopTestData.gridData(gridProducts), collectionData(carouselProducts))
        val provider = newProvider()

        val withoutCys = provider.get(context, miniShopData)
        val withSmallCys = provider.get(
            context,
            miniShopData + MiniShopTestData.cysData(gridProducts.take(2) + carouselProducts.take(2)),
        )

        assertThat(withSmallCys).isEqualTo(withoutCys)
        assertThat(withoutCys.productsFor(MiniShopSlot.COLLECTION))
            .containsExactlyInAnyOrderElementsOf(carouselProducts.map { it.token })
    }

    @Test
    fun `control mini shop is unchanged by continue your search data hidden for experiment`() {
        val gridProducts = makeProducts(20)
        val carouselProducts = makeProducts(6)
        val context = controlContext(prioritizeGrid = false)
        val miniShopData = listOf(MiniShopTestData.gridData(gridProducts), collectionData(carouselProducts))
        val hidden = MiniShopTestData.cysData(gridProducts.take(5) + carouselProducts.take(5))
            .copy(isHiddenForExperiment = true)
        val provider = newProvider()

        val withHidden = provider.get(context, miniShopData + hidden)

        assertThat(withHidden).isEqualTo(provider.get(context, miniShopData))
    }

    private fun controlContext(prioritizeGrid: Boolean): LayoutCompilerContext {
        stubPdpRedesign(enabled = false)
        stubPrioritizeGrid(enabled = prioritizeGrid)
        return makeContext(platformId = "web", hasRetailerSession = true)
    }

    private fun newBuyModeFixture(
        gridSize: Int,
        cache: FakeActionScopedCacheProvider = FakeActionScopedCacheProvider(),
    ): Pair<UnimplementedLayoutCompilerContext, MiniShopLayoutPlanProvider> {
        val context = object : UnimplementedLayoutCompilerContext() {}
        val target = mockk<MiniShopGridTarget> { every { size(context) } returns gridSize }
        return context to newProvider(gridTarget = target, cache = cache)
    }

    private fun assertBuyModeCysDoesNotClaim(
        cys: ProductPageContinueYourBrandPageSearchSduiData,
        products: List<ProductForEnrichment>,
    ) {
        val (context, provider) = newBuyModeFixture(gridSize = 6)
        val grid = MiniShopTestData.gridData(products).copy(buyModeTreatment = BUY_MODE_NEW_TO_BRAND)

        with(provider.get(context, listOf(cys, grid))) {
            assertThat(productsFor(MiniShopSlot.CONTINUE_YOUR_SEARCH)).isNull()
            assertThat(productsFor(MiniShopSlot.GRID)).containsExactlyElementsOf(products.map { it.token })
        }
    }

    private fun assertJourneyDroppedCount(expected: Int) {
        MetricAssert.assertThatMetric(MiniShopAllocatorDroppedMetric).withLabels(
            MiniShopAllocatorDroppedMetric.Labels.SLOT withValue MiniShopSlot.JOURNEY,
            MiniShopAllocatorDroppedMetric.Labels.REASON withValue MiniShopDropReason.DROPPED_FOR_GRID,
        ).hasCountOf(expected)
    }

    private fun makeContext(
        platformId: String = "web",
        maxResultsForGrid: Int? = null,
        hasRetailerSession: Boolean = false,
    ): LayoutCompilerContext = mockk {
        every { requestInformation.platformId } returns platformId
        every { requestInformation.isIosApp } returns (platformId == "ios")
        every { requestInformation.isAndroidApp } returns (platformId == "android")
        every { request } returns ProductPageLayoutRequest(maxResultsForGrid = maxResultsForGrid)
        every { brand } returns null
        every { sessionData } returns if (hasRetailerSession) {
            mockk(relaxed = true) {
                every { retailerToken } returns Token.generate<RETAILER>()
            }
        } else {
            mockk(relaxed = true) {
                every { retailerToken } returns null
            }
        }
        every { identifier } returns "p_product"
        every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
    }

    private fun makeProducts(count: Int): List<ProductForEnrichment> {
        return List(count) { ProductForEnrichment(token = Token.generate<PRODUCT>()) }
    }

    private fun bestsellersData(
        products: List<ProductForEnrichment>,
        treatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): BrandBestsellersUpdatedData = BrandBestsellersUpdatedData(
        buyModeTreatment = treatment,
        recommenderClassName = TEST_RECOMMENDER,
        recoveryKeys = products,
        ctaLink = TEST_CTA_LINK,
    )

    private fun collectionData(
        products: List<ProductForEnrichment>,
        treatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    ): ProductPageMiniShopCollectionCarouselSduiData = ProductPageMiniShopCollectionCarouselSduiData(
        buyModeTreatment = treatment,
        recommenderClassName = TEST_RECOMMENDER,
        recoveryKeys = products,
        collectionToken = Token.generate<PRODUCT_BASED_COLLECTION>(),
        collectionName = TEST_RECOMMENDER,
        showVerticalImagery = null,
    )
}
