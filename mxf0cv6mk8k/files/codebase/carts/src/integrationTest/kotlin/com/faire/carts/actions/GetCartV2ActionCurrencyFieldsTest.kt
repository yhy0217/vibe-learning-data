package com.faire.carts.actions

import com.faire.address.Country.CAN
import com.faire.address.Country.DEU
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent.Customization
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.withOriginalAmount
import com.faire.core.time.TestClock
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType.TEXT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType.COLOR
import com.faire.proto.data.ProductVariationType.SIZE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartV2ActionCurrencyFieldsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create(country = DEU, currency = EUR)
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `getting cart items converts prices`() {
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 2)

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(price).isEqualTo(moneyOf(8_00, EUR).withOriginalAmount(moneyOf(10_00, USD)))
            assertThat(retailPrice)
                .isEqualTo(moneyOf(16_00, EUR).withOriginalAmount(moneyOf(20_00, USD)))
            assertThat(prepackUnitWholesalePrice).isNull()
            assertThat(prepackUnitRetailPrice).isNull()
            assertThat(totalPrice).isEqualTo(moneyOf(16_00, EUR))
            assertThat(itemsPerPrepack).isNull()
        }
    }

    @Test
    fun `getting prepack cart items converts prices`() {
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("color", "red", type = COLOR),
                ProductVariation("size", "small", type = SIZE),
                ProductVariation("size", "medium", type = SIZE),
                ProductVariation("size", "large", type = SIZE),
                ProductVariation("size", "xlarge", type = SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )

        val prepack = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            product,
            productOptions[0],
            productOptions[1],
            productOptions[2],
            productOptions[3],
        )

        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        val prepackTotalUnits = 6

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(price).isEqualTo(moneyOf(192_00, EUR).withOriginalAmount(moneyOf(240_00, USD)))
            assertThat(retailPrice).isEqualTo(moneyOf(384_00, EUR).withOriginalAmount(moneyOf(480_00, USD)))
            assertThat(prepackUnitWholesalePrice).isEqualTo(
                moneyOf(192_00L / prepackTotalUnits, EUR)
                    .withOriginalAmount(moneyOf(240_00L / prepackTotalUnits, USD)),
            )
            assertThat(prepackUnitRetailPrice).isEqualTo(
                moneyOf(384_00L / prepackTotalUnits, EUR)
                    .withOriginalAmount(moneyOf(480_00L / prepackTotalUnits, USD)),
            )
            assertThat(totalPrice).isEqualTo(moneyOf(384_00L, EUR).withOriginalAmount(moneyOf(480_00, USD)))
            assertThat(quantity).isEqualTo(2)
            assertThat(itemsPerPrepack).isEqualTo(6)
        }
    }

    @Test
    fun `item customizations from cart items are converted to retailer's currency`() {
        conversionRateRetriever.configureRate(USD, EUR, 10.0)

        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                Customization(
                    token = productCustomizationToken,
                    type = TEXT,
                    required = true,
                    minOrderQuantity = 1L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5_00, USD),
                        ),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(
            product,
            productOption,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomizationToken.id,
                    type = TEXT,
                    value_ = "Cats & Coffee",
                    additionalCharge = moneyOf(5_00L, USD),
                ),
            ),
        )

        val customization = retailerUser.getCart()
            .brandCarts.single()
            .cartItems.values.single()
            .customizations.single()

        assertThat(customization.additionalCharge)
            .isEqualTo(moneyOf(50_00L, EUR).withOriginalAmount(moneyOf(5_00, USD)))
    }

    @Test
    fun `item customizations from cart items will use customization with best currency available for retailer`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                Customization(
                    token = productCustomizationToken,
                    type = TEXT,
                    required = true,
                    minOrderQuantity = 1L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5_00, USD),
                        ),
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = EU_GEOCONSTRAINT,
                            additionalCharge = moneyOf(10_00L, EUR),
                        ),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(
            product,
            productOption,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomizationToken.id,
                    type = TEXT,
                    value_ = "Cats & Coffee",
                    additionalCharge = moneyOf(10_00L, EUR),
                ),
            ),
        )

        val customization = retailerUser.getCart()
            .brandCarts.single()
            .cartItems.values.single()
            .customizations.single()

        assertThat(customization.additionalCharge).isEqualTo(moneyOf(10_00L, EUR))
    }

    @Test
    // Adapted from `CAD canadian dollar add to cart and checkout flow` in CountrySpecificPricingTest
    fun `country-specific pricing`() {
        val caRetailer = retailerUserTesterFactory.create(country = CAN, currency = USD)

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(9_99L, USD),
                ),
                ProductOption.Price(
                    geoConstraint = CAN_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(3_50L, CAD),
                    retailPrice = moneyOf(6_99L, CAD),
                ),
            ),
        )

        caRetailer.addToCart(product, productOption, 60)

        with(caRetailer.getCart().brandCarts.single()) {
            // 3.50 CAD converted to USD at 1.3 rate
            assertThat(cartItems.values.single().price)
                .isEqualTo(moneyOf(2_69L, USD).withOriginalAmount(moneyOf(3_50L, CAD)))
            // $2.69 * 60
            assertThat(total).isEqualTo(moneyOf(161_40L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-61_40L, USD))
        }

        conversionRateRetriever.configureRate(USD, CAD, 1.35)
        conversionRateRetriever.configureRate(CAD, USD, 1 / 1.35)
        clock.advance(10, MINUTES) // Expire ReplicatedConversionRateRetriever cache

        with(caRetailer.getCart().brandCarts.single()) {
            // 3.50 CAD converted to USD at 1.35 rate
            assertThat(cartItems.values.single().price)
                .isEqualTo(moneyOf(2_59L, USD).withOriginalAmount(moneyOf(3_50L, CAD)))
            // $2.59 * 60
            assertThat(total).isEqualTo(moneyOf(155_40L, USD))
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(-55_40L, USD))
        }
    }
}
