package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.ratelimit.DynamoRateLimiterTester
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach

@TagProductArea(ProductArea.CART)
internal abstract class GetAbandonedBrandNudgeTestFixture(
    protected val useProducers: Boolean,
) {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    protected lateinit var clock: TestClock

    @Inject
    protected lateinit var transactor: Transactor

    @Inject
    protected lateinit var testSetupHelper: TestSetupHelper

    @Inject
    protected lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    protected lateinit var dynamoRateLimiterTester: DynamoRateLimiterTester

    @Inject
    protected lateinit var membershipUtils: MembershipTestUtils

    @Inject
    protected lateinit var insiderEligibilityService: CoreInsiderEligibilityService

    @Inject
    protected lateinit var stringTranslator: StringTranslator

    @Inject
    protected lateinit var settingsMutator: SettingsMutator

    protected lateinit var brand1: BrandEvent
    protected lateinit var brand1Product1: ProductEvent
    protected lateinit var brand1Product2: ProductEvent
    protected lateinit var brand1ProductOption1: ProductOptionEvent
    protected lateinit var brand1ProductOption2: ProductOptionEvent
    protected lateinit var brand2: BrandEvent
    protected lateinit var brand2Product: ProductEvent
    protected lateinit var brand2ProductOption: ProductOptionEvent
    protected lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102, useProducers)

        dynamoRateLimiterTester.createRateLimitTable()
        brand1 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand1.jpg"),
            firstOrderMinimumAmountCents = 99_00,
            reorderMinimumAmountCents = 66_00,
        )
        brand1Product1 = testSetupHelper.publishProduct(
            brandToken = brand1.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand1ProductOption1 = testSetupHelper.createProductOption(
            productToken = brand1Product1.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        brand1Product2 = testSetupHelper.publishProduct(
            brandToken = brand1.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand1ProductOption2 = testSetupHelper.createProductOption(
            productToken = brand1Product2.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),
        )
        brand2 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand2.jpg"),
            firstOrderMinimumAmountCents = 44_00,
            reorderMinimumAmountCents = 22_00,
        )
        brand2Product = testSetupHelper.publishProduct(
            brandToken = brand2.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand2ProductOption = testSetupHelper.createProductOption(
            productToken = brand2Product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        retailerUserTester = retailerUserTesterFactory.create()
    }

    protected fun assertPromotionDescriptionForHidingBrandFreeShipping(
        cartToken: Token<CART>,
        shouldIncludeFreeShipping: Boolean,
    ) {
        with(retailerUserTester.getAbandonedBrandCartNudge(cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(brandName).isEqualTo(brand1.name)
            if (shouldIncludeFreeShipping) {
                assertThat(promotionDescription).isEqualTo("12% off")
            } else {
                assertThat(promotionDescription).isEqualTo("12% off + free shipping")
            }
        }
    }

    protected fun generateImage(imageName: String): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = imageName,
        )
    }

    protected fun setupInsiderMembership(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken,
            brandToken,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP1_USA,
        )
        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
            )
        }
        insiderEligibilityService.invalidateCache(retailerToken)
    }
}
