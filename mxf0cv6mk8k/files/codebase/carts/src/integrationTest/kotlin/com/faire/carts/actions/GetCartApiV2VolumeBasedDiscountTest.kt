package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.badges.FakeBadgeModule
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.ProductOption
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.settings.SettingsMutator
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2VolumeBasedDiscountTest {
    @MiskTestModule
    val module = ReusableModules.combine(TestCartsAppModule(), FakeBadgeModule)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        retailerUserTester = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        product = testSetupHelper.publishProduct(unitMultiplier = 1L, brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        cartToken = retailerUserTester.cartToken
    }

    @Test
    fun `promo label is populated when retailer has volume based discount`() {
        retailerUserTester.addToCart(product, productOption, 30L)
        val brandCartWithoutDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithoutDiscount) {
            assertThat(promoLabel).isNull()
        }

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount) {
            assertThat(promoLabel?.text).isEqualTo("3% off with volume pricing")
            assertThat(promoLabel?.icon?.type).isEqualTo(FaireIcon.Type.VOLUME_BASED_DISCOUNT)
        }
    }

    @Test
    fun `brand cart indicates when retailer has volume based discount with brand`() {
        retailerUserTester.addToCart(product, productOption, 30L)
        val brandCartWithoutDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithoutDiscount) {
            assertThat(hasVolumePricing).isFalse()
        }

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount) {
            assertThat(hasVolumePricing).isTrue()
        }
    }

    @Test
    fun `promo label does not consider the current cart total when getting the volume based discount tier`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        // $10,000 would result in a gold tier discount if it was considered in the promo label
        retailerUserTester.addToCart(product, productOption, 1000L)

        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount) {
            assertThat(promoLabel?.text).isEqualTo("3% off with volume pricing")
            assertThat(promoLabel?.icon?.type).isEqualTo(FaireIcon.Type.VOLUME_BASED_DISCOUNT)
        }
    }

    @Test
    fun `cart has a volume based promo message when close to a new volume based discount tier`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 248L)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        var brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount.volumePricingInformationMessage!!) {
            assertThat(text).isEqualTo("<b>Add $20 more to unlock 5% off</b> this order with volume pricing.")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLinkUri).isEqualTo("https://www.faire.com/volume-pricing")
        }

        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, true)
        brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart does not show volume discount info message if setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_VOLUME_BASED_DISCOUNTS_250207, false)

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 248L)
        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart does not show volume discount info message if experience is disabled`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, true)

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 248L)
        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart has a volume based promo message when attaining a new tier via this order`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 250L)

        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        var brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount.volumePricingInformationMessage!!) {
            assertThat(text).isEqualTo("<b>You'll unlock 5% off</b> this order with volume pricing!")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLinkUri).isEqualTo("https://www.faire.com/volume-pricing")
        }

        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, true)
        brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart does not have a volume based promo message when attaining a new tier that is lower than an old tier`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year - 1,
            tier = VolumeBasedDiscountTierEnum.PLATINUM,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 250L)
        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart does not have a volume based promo message when attaining a new tier that is equal to an old tier`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year - 1,
            tier = VolumeBasedDiscountTierEnum.SILVER,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 250L)
        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `cart does not have a volume based promo message when too far from attaining a new tier`() {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, productOption, 10L)
        val brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }

    @Test
    fun `volume based upsell shows 1 dollar remaining when less than a dollar remains to the discount`() {
        val cheapProductOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            retailerGrossItemsMinor = VolumeBasedDiscountTierEnum.BRONZE.threshold().amountCents!!,
        )

        retailerUserTester.addToCart(product, cheapProductOption, 4999L)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        var brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        with(brandCartWithDiscount.volumePricingInformationMessage!!) {
            assertThat(text).isEqualTo("<b>Add $1 more to unlock 5% off</b> this order with volume pricing.")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(helpLinkUri).isEqualTo("https://www.faire.com/volume-pricing")
        }

        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, true)
        brandCartWithDiscount = retailerUserTester.getCart(cartToken).brandCarts.single()
        assertThat(brandCartWithDiscount.volumePricingInformationMessage).isNull()
    }
}
