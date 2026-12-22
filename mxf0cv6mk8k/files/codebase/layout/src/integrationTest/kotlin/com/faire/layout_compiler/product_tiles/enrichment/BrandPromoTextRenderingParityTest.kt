package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brand.promos.BrandPromoEvent
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.enrichment.products.BrandPromoTextCalculator
import com.faire.enrichment.products.producers.DedupeFreeShippingForTileProducer
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.TestSetupHelper.Companion.SIMPLE_MEMBERSHIP
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.ProductTileData.PreorderStatus
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.layout_compiler.product_tiles.adapters.BrandPromoDescriptionsRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.retailers.insider.MembershipEligibility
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
internal class BrandPromoTextRenderingParityTest {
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

    @Inject
    private lateinit var brandPromoTextCalculator: BrandPromoTextCalculator

    @Inject
    private lateinit var layoutRetailerProducer: LayoutRetailerProducer

    @Inject
    private lateinit var freeShippingServiceRetailerProducer: FreeShippingServiceRetailerProducer

    @Inject
    private lateinit var brandPromoDescriptionsRetailerProducer: BrandPromoDescriptionsRetailerProducer

    @Inject
    private lateinit var dedupeFreeShippingForTileProducer: DedupeFreeShippingForTileProducer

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
    fun `promo text matches the legacy graph for ready-to-ship, mixed and preorder products`() {
        createBrandPromo(productShipAvailability = ONLY_IMMEDIATE_PRODUCTS)
        val readyToShip = createProduct(listOf(IMMEDIATE))
        val mixed = createProduct(listOf(IMMEDIATE, PREORDER))
        val preorder = createProduct(listOf(PREORDER))

        val result = retailerUserTesterFactory.create().inSession {
            enrichAndRenderWithBothGraphs(listOf(readyToShip, mixed, preorder))
        }

        assertThat(listOf(readyToShip, mixed, preorder)).allSatisfy { productToken ->
            assertThat(result.renderedBrandPromoText(productToken))
                .isEqualTo(result.legacyTile(productToken).brandPromoText)
        }
        assertThat(result.renderedBrandPromoText(readyToShip)).isNotBlank()
        assertThat(result.enrichedTile(readyToShip).product!!.preorderStatus).isEqualTo(PreorderStatus.NOT_PREORDERABLE)
        assertThat(result.enrichedTile(mixed).product!!.preorderStatus).isEqualTo(PreorderStatus.MIXED)
        assertThat(result.enrichedTile(preorder).product!!.preorderStatus).isEqualTo(PreorderStatus.PREORDER_ONLY)
    }

    @Test
    fun `promo text matches the legacy graph for an Insider member`() {
        createBrandPromo(productShipAvailability = ALL_PRODUCTS)
        val product = createProduct(listOf(IMMEDIATE))
        val retailerUser = retailerUserTesterFactory.create()
        setUpInsiderMembership(retailerUser.token)

        val result = retailerUser.inSession { enrichAndRenderWithBothGraphs(listOf(product)) }

        assertThat(result.renderedBrandPromoText(product))
            .isNotBlank()
            .isEqualTo(result.legacyTile(product).brandPromoText)
    }

    @Test
    fun `promo text matches the legacy graph for a logged-out shopper`() {
        createBrandPromo(productShipAvailability = ALL_PRODUCTS)
        val product = createProduct(listOf(IMMEDIATE))

        val result = anonymousUserTesterFactory.create().inSession { enrichAndRenderWithBothGraphs(listOf(product)) }

        assertThat(result.legacyTile(product).brandPromoText).isNull()
        assertThat(result.renderedBrandPromoText(product)).isNull()
    }

    @Test
    fun `promo text matches the legacy graph when the market promo excludes preorders`() {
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
            enrichAndRenderWithBothGraphs(listOf(readyToShip, preorder))
        }

        assertThat(listOf(readyToShip, preorder)).allSatisfy { productToken ->
            assertThat(result.renderedBrandPromoText(productToken))
                .isEqualTo(result.legacyTile(productToken).brandPromoText)
        }
        assertThat(result.renderedBrandPromoText(readyToShip)).isNotBlank()
    }

    private fun enrichAndRenderWithBothGraphs(productTokens: List<Token<PRODUCT>>): ParityResult {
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
        return ParityResult(
            legacy = legacy,
            enriched = enriched,
            renderedBrandPromoTexts = renderBrandPromoTexts(enriched),
        )
    }

    private fun renderBrandPromoTexts(enriched: EnrichedProductTiles): Map<Token<PRODUCT>, String> {
        val tiles = enriched.productTilesByToken.values
        val brandsByToken = enriched.brandsByToken
        val layoutRetailer = layoutRetailerProducer.produces()
        return brandPromoTextCalculator.calculate(
            products = tiles.map { tile ->
                BrandPromoTextCalculator.Product(
                    token = tile.product!!.token!!.toToken(),
                    brandToken = tile.product!!.brandToken!!.toToken(),
                    preorderStatus = tile.product!!.preorderStatus!!,
                )
            },
            insiderBenefitsByBrandToken = brandsByToken.mapNotNullValues { (_, brand) -> brand.insiderBenefits },
            catalogPromotionsByBrandToken = brandsByToken.mapValues { (_, brand) -> brand.catalogPromotions },
            faireFundedPromosAndEuropeanLocalDiscounts = brandsByToken.mapValues { (_, brand) ->
                FaireFundedPromoAndEuropeanLocalDiscount(
                    faireFundedPromo = brand.faireFundedPromo,
                    europeanLocalDiscount = brand.europeanLocalDiscount,
                )
            },
            freeShippingReasonsByBrandToken = brandsByToken.mapNotNullValues { (_, brand) -> brand.freeShippingReason },
            brandPromoRetailer = brandPromoDescriptionsRetailerProducer.produce(layoutRetailer),
            dedupFreeShipping = dedupeFreeShippingForTileProducer.produce(
                freeShippingServiceRetailerProducer.produce(layoutRetailer),
            ),
        )
    }

    private fun createProduct(orderabilityTypes: List<OrderabilityType>): Token<PRODUCT> {
        val isOnlyPreorder = orderabilityTypes.all { it == PREORDER }
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = isOnlyPreorder,
            createProductOption = false,
        )
        for (orderabilityType in orderabilityTypes) {
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandToken = brand.token,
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

    private fun setUpInsiderMembership(retailerToken: Token<RETAILER>) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerToken,
            brandToken = brand.token,
            freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )
        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
                latestMembership = SIMPLE_MEMBERSHIP.copy(active = true, state = Membership.State.ACTIVE),
            )
        }
    }

    private class ParityResult(
        val legacy: ProductTileDataWithBrands,
        val enriched: EnrichedProductTiles,
        val renderedBrandPromoTexts: Map<Token<PRODUCT>, String>,
    ) {
        fun legacyTile(productToken: Token<PRODUCT>): ProductTileData {
            return legacy.products.values.single().single { it.product!!.token == productToken.id }
        }

        fun enrichedTile(productToken: Token<PRODUCT>): ProductTileData {
            return enriched.productTilesByToken.getValue(productToken)
        }

        fun renderedBrandPromoText(productToken: Token<PRODUCT>): String? {
            return renderedBrandPromoTexts[productToken]
        }
    }
}
