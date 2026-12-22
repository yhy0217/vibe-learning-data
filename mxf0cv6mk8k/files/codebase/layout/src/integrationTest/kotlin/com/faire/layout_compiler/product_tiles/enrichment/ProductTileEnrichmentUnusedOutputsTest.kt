package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ShowLocationBadging
import com.faire.retailers.ProductSellThroughRatesProvider
import com.faire.test.Requirement
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val BRAND_CITY = "Portland"
private const val PRODUCT_NAME = "Mug"
private const val FIRST_ORDER_MINIMUM_CENTS = 150_00L
private const val REORDER_MINIMUM_CENTS = 75_00L
private const val PROMO_DISCOUNT_BPS = 15_00L
private const val HIGH_SELL_THROUGH_ROW_VALUES = "0.99,1"
private const val OPTION_BRAND_CODE = "MUG-BLUE-001"
private const val UNIT_MULTIPLIER = 4L
private const val MIN_ORDER_QUANTITY = 2L
private const val FIRST_PURCHASABLE_DAYS_AGO = 1

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentUnusedOutputsTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var productTileEnrichmentProducerGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var sellThroughRatesProvider: ProductSellThroughRatesProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val singleOptionProductToken = Token.generate<PRODUCT>()
    private val multiOptionProductToken = Token.generate<PRODUCT>()

    @Test
    @Requirement("TILEENRICH-4")
    fun `sets none of the unused outputs for a retailer`() {
        val promoToken = seedFixture()

        val result = retailerUserTesterFactory.create().inSession { enrich() }

        assertThat(result.brandsByToken.getValue(brandToken).catalogPromotions.map { it.token })
            .containsExactly(promoToken.id)
        assertNoUnusedOutputs(result)
    }

    @Test
    @Requirement("TILEENRICH-4")
    fun `sets none of the unused outputs for a logged-out shopper`() {
        seedFixture()

        val result = anonymousUserTesterFactory.create().inSession { enrich() }

        assertNoUnusedOutputs(result)
    }

    private fun assertNoUnusedOutputs(result: EnrichedProductTiles) {
        val tiles = result.productTilesByToken
        assertThat(tiles.keys).containsExactlyInAnyOrder(singleOptionProductToken, multiOptionProductToken)
        assertThat(tiles.values).allSatisfy { tile ->
            with(tile) {
                assertThat(product?.name).isEqualTo(PRODUCT_NAME)
                assertThat(unusedOutputs()).isEqualTo(UnusedOutputs())
            }
        }
        assertThat(tiles.getValue(singleOptionProductToken).product?.singleOptionUnitMultiplier)
            .isEqualTo(UNIT_MULTIPLIER)
    }

    private fun enrich(): EnrichedProductTiles {
        return productTileEnrichmentProducerGraph.produce(
            pageProducts = listOf(singleOptionProductToken, multiOptionProductToken).map {
                ProductForEnrichment(token = it)
            },
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )
    }

    private fun seedFixture(): Token<BRAND_PROMO_COLLECTION> {
        testSetupHelper.createBrand(
            token = brandToken,
            name = BRAND_NAME,
            basedInCity = BRAND_CITY,
            basedInCountry = Country.USA,
            shipsFromState = null,
            shipsFromCountry = Country.CAN,
            isCurrentlyTopShop = true,
            forbidsOnlineOnlyRetailers = true,
            forbidsBusinessUseBuyers = true,
            firstOrderMinimumAmountCents = FIRST_ORDER_MINIMUM_CENTS,
            reorderMinimumAmountCents = REORDER_MINIMUM_CENTS,
            initialProductCount = 0,
        )
        seedProduct(singleOptionProductToken, optionCount = 1)
        seedProduct(multiOptionProductToken, optionCount = 2)

        val productTokens = listOf(singleOptionProductToken, multiOptionProductToken)
        dataProviderTester.loadFromFileLines<ProductSellThroughRatesProvider>(
            productTokens.map { "${it.id},$HIGH_SELL_THROUGH_ROW_VALUES" },
        )
        assertThat(productTokens).allSatisfy {
            assertThat(sellThroughRatesProvider.get(it)?.isHighSellThrough).isTrue()
        }

        return testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            startAt = clock.currentDateTime().minusDays(1),
            endAt = clock.currentDateTime().plusDays(1),
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = PROMO_DISCOUNT_BPS)),
        ).token
    }

    private fun seedProduct(productToken: Token<PRODUCT>, optionCount: Int) {
        testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = productToken,
            name = PRODUCT_NAME,
            makerBestSeller = true,
            firstPurchasableAt = clock.currentDateTime().minusDays(FIRST_PURCHASABLE_DAYS_AGO),
            unitMultiplier = UNIT_MULTIPLIER,
            minOrderQuantity = MIN_ORDER_QUANTITY,
            allowSalesWhenOutOfStock = true,
            createProductOption = false,
        )
        repeat(optionCount) {
            testSetupHelper.createProductOption(
                productToken = productToken,
                brandToken = brandToken,
                brandCode = OPTION_BRAND_CODE,
            )
        }
    }
}

private data class UnusedOutputs(
    val isNew: Boolean? = null,
    val isHighSellThrough: Boolean? = null,
    val makerBestSeller: Boolean? = null,
    val hasActiveBrandPromo: Boolean? = null,
    val minOptionBrandCode: String? = null,
    val basedInCountry: String? = null,
    val showLocationBadging: ShowLocationBadging? = null,
    val quickAddDisplayType: LeanProductTile.QuickAddDisplayType? = null,
    val showQuickAddInsteadOfFavourite: Boolean? = null,
    val quickAddText: String? = null,
    val mobileQuickAddText: String? = null,
)

private fun ProductTileData.unusedOutputs(): UnusedOutputs {
    return UnusedOutputs(
        isNew = product?.isNew,
        isHighSellThrough = product?.isHighSellThrough,
        makerBestSeller = product?.makerBestSeller,
        hasActiveBrandPromo = hasActiveBrandPromo,
        minOptionBrandCode = minOptionBrandCode,
        basedInCountry = basedInCountry,
        showLocationBadging = showLocationBadging,
        quickAddDisplayType = quickAddDisplayType,
        showQuickAddInsteadOfFavourite = showQuickAddInsteadOfFavourite,
        quickAddText = quickAdd?.quickAddText,
        mobileQuickAddText = quickAdd?.mobileQuickAddText,
    )
}
