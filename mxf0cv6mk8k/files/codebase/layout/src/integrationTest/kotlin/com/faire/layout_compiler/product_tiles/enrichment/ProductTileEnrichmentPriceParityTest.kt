package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.proto.currency.CurrencyUnit.CAD
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val IMPRESSION_ID = "impression-id"
private const val PROMO_DISCOUNT_BPS = 40_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentPriceParityTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTileEnrichmentProducerGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    private lateinit var brand: BrandEvent

    private data class TilePrices(
        val minOptionWholesalePrice: FaireMoney?,
        val minOptionRetailPrice: FaireMoney?,
        val minOptionWholesalePromoPrice: ProductTileData.PromoPrice?,
    )

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(name = BRAND_NAME, initialProductCount = 0)
    }

    @Test
    fun `logged-in shoppers get the lowest wholesale and retail prices across options`() {
        val product = createProduct()
        createOption(product, prices = listOf(usd(wholesale = 10_00L, retail = 25_00L)))
        createOption(product, prices = listOf(usd(wholesale = 15_00L, retail = 20_00L)))

        val (prices, legacyPrices) = retailerUserTesterFactory.create().inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        with(prices) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(10_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(20_00L)
            assertThat(minOptionWholesalePromoPrice).isNull()
        }
    }

    @Test
    fun `logged-out shoppers get the retail price only`() {
        val product = createProduct()
        createOption(product, prices = listOf(usd(wholesale = 10_00L, retail = 25_00L)))
        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = PROMO_DISCOUNT_BPS,
        )

        val (prices, legacyPrices) = anonymousUserTesterFactory.create().inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        with(prices) {
            assertThat(minOptionWholesalePrice).isNull()
            assertThat(minOptionRetailPrice).isEqualToUSD(25_00L)
            assertThat(minOptionWholesalePromoPrice).isNull()
        }
    }

    @Test
    fun `logged-in shoppers get the brand promo price on the lowest wholesale price`() {
        val product = createProduct()
        createOption(product, prices = listOf(usd(wholesale = 50_00L, retail = 100_00L)))
        createOption(product, prices = listOf(usd(wholesale = 10_00L, retail = 100_00L)))
        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = PROMO_DISCOUNT_BPS,
        )

        val (prices, legacyPrices) = retailerUserTesterFactory.create().inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        assertThat(prices.minOptionWholesalePrice).isEqualToUSD(10_00L)
        with(prices.minOptionWholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(PROMO_DISCOUNT_BPS)
            assertThat(originalItemPrice).isEqualToUSD(10_00L)
            assertThat(discountedItemPrice).isEqualToUSD(6_00L)
            assertThat(discountAmount).isEqualToUSD(4_00L)
        }
    }

    @Test
    fun `prices are for the shopper's country and in the shopper's currency`() {
        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            currency = CAD.toJodaCurrencyUnit(),
        )
        val product = createProduct()
        createOption(
            product,
            prices = listOf(usd(wholesale = 10_00L, retail = 25_00L), cad(wholesale = 15_00L, retail = 30_00L)),
        )
        createOption(product, prices = listOf(usd(wholesale = 10_00L, retail = 25_00L)))

        val (prices, legacyPrices) = canadianRetailer.inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        with(prices) {
            assertThat(minOptionWholesalePrice).isEqualToCAD(13_00L)
            assertThat(minOptionRetailPrice).isEqualToCAD(30_00L)
        }
    }

    @Test
    fun `prices ignore options that are not purchasable when a purchasable option exists`() {
        val product = createProduct()
        createOption(product, state = SALES_PAUSED, prices = listOf(usd(wholesale = 5_00L, retail = 10_00L)))
        createOption(product, prices = listOf(usd(wholesale = 20_00L, retail = 40_00L)))

        val (prices, legacyPrices) = retailerUserTesterFactory.create().inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        with(prices) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(20_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(40_00L)
        }
    }

    @Test
    fun `prepack prices are per unit`() {
        val product = createProduct()
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            ProductVariationMapEvent.Entry(
                name = "size",
                type = ProductVariationType.SIZE,
                values = listOf(
                    ProductVariationMapEvent.Value(value = "S", orderIndex = 0, images = listOf()),
                    ProductVariationMapEvent.Value(value = "M", orderIndex = 1, images = listOf()),
                ),
            ),
        )
        testSetupHelper.createPrepack(
            productToken = product.token,
            brandToken = brand.token,
            quantities = listOf(1L, 2L, 2L, 1L),
            usdWholesalePriceCents = 12_00L,
        )

        val (prices, legacyPrices) = retailerUserTesterFactory.create().inSession {
            enrichedTilePrices(product.token) to legacyTilePrices(product.token)
        }

        assertThat(prices).isEqualTo(legacyPrices)
        with(prices) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(12_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(24_00L)
        }
    }

    private fun enrichedTilePrices(productToken: Token<PRODUCT>): TilePrices {
        val enrichedTiles = productTileEnrichmentProducerGraph.produce(
            pageProducts = listOf(ProductForEnrichment(token = productToken, impressionId = IMPRESSION_ID)),
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )
        return enrichedTiles.productTilesByToken.getValue(productToken).toTilePrices()
    }

    private fun legacyTilePrices(productToken: Token<PRODUCT>): TilePrices {
        val legacyTiles = layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productTokens = listOf(productToken),
            productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to listOf(productToken)),
            products = listOf(ProductForEnrichment(token = productToken, impressionId = IMPRESSION_ID)),
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )
        return legacyTiles.products.values.single().single().toTilePrices()
    }

    private fun ProductTileData.toTilePrices(): TilePrices {
        return TilePrices(
            minOptionWholesalePrice = minOptionWholesalePrice,
            minOptionRetailPrice = minOptionRetailPrice,
            minOptionWholesalePromoPrice = minOptionWholesalePromoPrice,
        )
    }

    private fun createProduct(): ProductEvent {
        return testSetupHelper.createProductForBrand(brand.token, createProductOption = false)
    }

    private fun createOption(
        product: ProductEvent,
        prices: List<Price>,
        state: State = FOR_SALE,
    ) {
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            state = state,
            prices = prices,
        )
    }

    private fun usd(wholesale: Long, retail: Long): Price {
        return Price(
            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
            wholesalePrice = moneyOf(wholesale, USD),
            retailPrice = moneyOf(retail, USD),
        )
    }

    private fun cad(wholesale: Long, retail: Long): Price {
        return Price(
            geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
            wholesalePrice = moneyOf(wholesale, CAD),
            retailPrice = moneyOf(retail, CAD),
        )
    }
}
