package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brand.promos.BrandPromoEvent
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.proto.data.FulfilledByFaireStatusType.NOT_ENROLLED
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val PROMO_DISCOUNT_BPS = 15_00L
private const val PROMO_MINIMUM_CENTS = 100_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var legacyGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var enrichmentGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var clock: Clock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = BRAND_NAME,
            firstActiveAt = clock.currentDateTime().minusDays(30),
            initialProductCount = 0,
        )
    }

    @Test
    fun `promotional event highlight matches the legacy graph for a logged-out shopper`() {
        createBrandPromo(productShipAvailability = ALL_PRODUCTS)
        val product = createProduct(listOf(IMMEDIATE))

        val result = anonymousUserTesterFactory.create().inSession { enrichWithBothGraphs(listOf(product)) }

        assertThat(result.legacyTile(product).isHighlightedProductForPromotionalEvent).isFalse()
        assertThat(result.enrichedTile(product).isHighlightedProductForPromotionalEvent).isFalse()
    }

    @Test
    fun `promotional event highlight matches the legacy graph when the market promo excludes preorders`() {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusDays(5),
        )
        testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(promo()),
            productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
        )
        val readyToShip = createProduct(listOf(IMMEDIATE))
        val preorder = createProduct(listOf(PREORDER))

        val result = retailerUserTesterFactory.create().inSession {
            enrichWithBothGraphs(listOf(readyToShip, preorder))
        }

        assertThat(listOf(readyToShip, preorder)).allSatisfy { productToken ->
            assertThat(result.enrichedTile(productToken).isHighlightedProductForPromotionalEvent)
                .isEqualTo(result.legacyTile(productToken).isHighlightedProductForPromotionalEvent)
        }
        assertThat(result.enrichedTile(readyToShip).isHighlightedProductForPromotionalEvent).isTrue()
        assertThat(result.enrichedTile(preorder).isHighlightedProductForPromotionalEvent).isFalse()
    }

    @Test
    fun `fulfilment status comes from the brand`() {
        val faireSourceBrand = createFaireSourceBrand()
        val product = createProduct(listOf(IMMEDIATE))
        val faireSourceProduct = createProduct(listOf(IMMEDIATE), brandToken = faireSourceBrand.token)

        val result = retailerUserTesterFactory.create().inSession {
            enrichWithBothGraphs(listOf(product, faireSourceProduct))
        }

        assertThat(result.enriched.brandsByToken.getValue(brand.token).fulfilledByFaireStatus).isEqualTo(NOT_ENROLLED)
        assertThat(result.enriched.brandsByToken.getValue(faireSourceBrand.token).fulfilledByFaireStatus)
            .isEqualTo(ENROLLED_WITH_BENEFITS_US)
    }

    private fun enrichWithBothGraphs(productTokens: List<Token<PRODUCT>>): ParityResult {
        val pageProducts = productTokens.map { ProductForEnrichment(token = it) }
        val legacy = legacyGraph.produce(
            productTokens = productTokens,
            productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to productTokens),
            retrievalAndRankingDebugInfo = null,
            products = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        val enriched = enrichmentGraph.produce(
            pageProducts = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        return ParityResult(productTokens = productTokens, legacy = legacy, enriched = enriched)
    }

    private fun createProduct(
        orderabilityTypes: List<OrderabilityType>,
        brandToken: Token<BRAND> = brand.token,
    ): Token<PRODUCT> {
        val isOnlyPreorder = orderabilityTypes.all { it == PREORDER }
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            preorderable = isOnlyPreorder,
            createProductOption = false,
        )
        for (orderabilityType in orderabilityTypes) {
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandToken = brandToken,
                orderabilityType = orderabilityType,
                expectedShipDate = clock.currentDateTime().plusDays(60).takeIf { orderabilityType == PREORDER },
                expectedShipWindowDays = 30.takeIf { orderabilityType == PREORDER },
            )
        }
        return product.token
    }

    private fun createBrandPromo(productShipAvailability: ProductShipAvailability) {
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(promo()),
            productShipAvailability = productShipAvailability,
        )
    }

    private fun promo(): BrandPromoEvent = testSetupHelper.createBrandPromo(
        minimumAmount = moneyOf(PROMO_MINIMUM_CENTS, USD),
        discountBps = PROMO_DISCOUNT_BPS,
    )

    private fun createFaireSourceBrand(): BrandEvent {
        return testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().minusDays(30),
            initialProductCount = 0,
            fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US,
        )
    }

    private class ParityResult(
        val productTokens: List<Token<PRODUCT>>,
        val legacy: ProductTileDataWithBrands,
        val enriched: EnrichedProductTiles,
    ) {
        fun legacyTile(productToken: Token<PRODUCT>): ProductTileData {
            return legacy.products.values.single().single { it.product!!.token == productToken.id }
        }

        fun enrichedTile(productToken: Token<PRODUCT>): ProductTileData {
            return enriched.productTilesByToken.getValue(productToken)
        }
    }
}
