package com.faire.carts.actions

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.UserAddedCartItemEvent
import com.faire.carts.api.isCartsException
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.getAllCartItemIssues
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.AdminUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.PrePackProductBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.findPrice
import com.faire.carts.test.toCartItemForUpdate
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toCurrencyUnit
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.cartItemToken
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.money.FakeConversionRateRetriever
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.badges.BadgeList
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.Address
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.recommendations.activity.UserInteractionEvent
import com.faire.retailers.RetailerEvent
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.MINUTES
import java.util.concurrent.TimeUnit.SECONDS

private val ONTARIO_ADDRESS: Address = Address(
    address1 = "200 Billings Crescent",
    city = "Newmarket",
    state = "Ontario",
    postalCode = "L3Y 7Y3",
    country = "CAN",
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartApiTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Test
    fun `contains estimatedGetByDateFormatted and estimatedShipDateFormatted`() {
        val brand = brandBuilderProvider.get()
            .setName("Brunt")
            .setLeadTimeDays(5L)
            .build()
        val retailerUserTester = retailerUserTesterFactory.create()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isNotEmpty()

        val cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption.token.id,
                        quantity = product.unitMultiplier,
                    ),
                ),
            ),
        )
        with(cartResponse.brandCarts.single()) {
            assertThat(estimatedShipDateFormatted).contains("Est. delivery")
            assertThat(estimatedGetByDateRangeFormatted).contains("Est. delivery")
            assertThat(freeNudgeState).isEqualTo(BrandCartV2.FreeNudgeState.RETAILER_FIRST_ORDER_NUDGE)
        }
    }

    @Test
    fun `add single item to cart`() {
        conversionRateRetriever.configureRate(USD, CAD, 1.25)

        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isNotEmpty()

        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                ),
            ),
        )

        // Cart should NOT have changed!
        assertThat(emptyCart.token).isEqualTo(cartResponse.token)

        assertThat(cartResponse.token).isNotEmpty()
        assertThat(cartResponse.brandCarts.single().cartItems).hasSize(1)

        with(cartResponse.getSingleCartItem()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(price).isEqualTo(
                product.options.single().findPrice(ISO3166Alpha3.USA)?.wholesalePrice,
            )
            assertThat(retailPrice).isEqualTo(
                product.options.single().findPrice(ISO3166Alpha3.USA)?.retailPrice,
            )
            assertThat(prepackUnitRetailPrice).isNull()
            assertThat(prepackUnitWholesalePrice).isNull()
            assertThat(quantity).isEqualTo(product.unitMultiplier)
        }

        with(cartResponse.brandCarts.single()) {
            assertThat(brandName).isEqualTo(brand.name)
        }
    }

    @Test
    fun `cannot add draft item to cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val unitMultiplier = 6L
        val draftProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.DRAFT,
            unitMultiplier = unitMultiplier,
        )
        val draftProductOption = testSetupHelper.createProductOption(
            productToken = draftProduct.token,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        assertThatThrownBy {
            retailerUserTester.updateCart(
                listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = draftProductOption.token.id,
                        quantity = unitMultiplier,
                    ),
                ),
            )
        }.isNotFound()

        assertThat(retailerUserTester.getCart().brandCarts).isEmpty()
    }

    @Test
    fun `blank product option token is rejected with a bad request`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUserTester.updateCart(
                listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = "",
                        quantity = 1L,
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `make sure cart interactions are recorded`() {
        conversionRateRetriever.configureRate(USD, CAD, 1.25)

        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isNotEmpty()

        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                ),
            ),
        )

        // Cart should NOT have changed!
        assertThat(emptyCart.token).isEqualTo(cartResponse.token)

        val expectedCartToken = emptyCart.token
        // We expect only 1 interaction because the user only viewed the cart once (despite the fact that an item was added)
        assertThat(eventBus.takeEvents<UserInteractionEvent>().single().userInteraction.cartInteraction!!.cartToken)
            .isEqualTo(expectedCartToken)
    }

    @Test
    fun `employees cannot update cart`() {
        val adminUserTester = adminUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartToken = retailerUserTester.cartToken

        assertThatThrownBy {
            adminUserTester.updateCart(
                cartToken,
                UpdateCartRequestV2(items = listOf(product.toCartItemForUpdate(10))),
            )
        }.isUnauthorized()
    }

    @Test
    fun `impersonating retailer and update cart`() {
        val adminUserTester = adminUserTesterFactory.create()
        val retailerUserTester = retailerUserTesterFactory.create()
        adminUserTester.impersonate(retailerUserTester)

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        assertThat(
            adminUserTester.updateCart(
                retailerUserTester.cartToken,
                UpdateCartRequestV2(items = listOf(product.toCartItemForUpdate(10))),
            ).getSingleCartItem().productToken,
        )
            .isEqualTo(product.token.id)
    }

    @Test
    @RunJobs
    fun `update cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val blue = product.options[1]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = red.token.id,
                        quantity = 3L,
                    ),
                ),
            ),
        )

        val response1 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = green.token.id,
                        quantity = 6L,
                    ),
                ),
            ),
        )

        assertThat(eventBus.takeEvents<UserAddedCartItemEvent>()).hasSize(2).allSatisfy {
            assertThat(it.retailerToken).isEqualTo(retailerUserTester.retailerToken)
        }

        with(response1.brandCarts.single()) {
            assertThat(total).isEqualToUSD(9 * 15_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(200_00 - 9 * 15_00L)
        }

        val cartItems1 = response1.brandCarts.single().cartItems.values.toList().sortedBy { it.quantity }
        assertThat(cartItems1).isNotEmpty()
        assertThat(cartItems1).hasSize(2)

        with(cartItems1[0]) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(red.token.id)
            assertThat(price!!.amountCents).isEqualTo(red.findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents!!)
            assertThat(quantity).isEqualTo(3L)
        }

        with(cartItems1[1]) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(green.token.id)
            assertThat(price).isEqualTo(green.findPrice(ISO3166Alpha3.USA)?.wholesalePrice)
            assertThat(quantity).isEqualTo(6L)
        }

        val response2 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = red.token.id,
                        quantity = 12L, // Update red
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = blue.token.id,
                        quantity = 9L, // Add blue
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = green.token.id,
                        quantity = 0L, // Remove green
                    ),
                ),
            ),
        )

        assertThat(eventBus.takeEvents<UserAddedCartItemEvent>().single().retailerToken)
            .isEqualTo(retailerUserTester.retailerToken)

        with(response2.brandCarts.single()) {
            assertThat(total).isEqualToUSD(21 * 15_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(200_00 - 21 * 15_00L)
        }

        val cartItems2 = response2.brandCarts.single().cartItems.values.toList().sortedBy { it.quantity }
        assertThat(cartItems2).hasSize(2)

        with(cartItems2[0]) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(blue.token.id)
            assertThat(price).isEqualTo(blue.findPrice(ISO3166Alpha3.USA)?.wholesalePrice)
            assertThat(retailPrice).isEqualTo(blue.findPrice(ISO3166Alpha3.USA)?.retailPrice)
            assertThat(prepackUnitRetailPrice).isNull()
            assertThat(prepackUnitWholesalePrice).isNull()
            assertThat(quantity).isEqualTo(9L)
        }

        with(cartItems2[1]) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(red.token.id)
            assertThat(price).isEqualTo(red.findPrice(ISO3166Alpha3.USA)?.wholesalePrice)
            assertThat(retailPrice).isEqualTo(red.findPrice(ISO3166Alpha3.USA)?.retailPrice)
            assertThat(prepackUnitRetailPrice).isNull()
            assertThat(prepackUnitWholesalePrice).isNull()
            assertThat(quantity).isEqualTo(12L)
        }
    }

    @Test
    fun `add multiple items to cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()
        val product11 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red") {
                wholesalePriceCents(111_11L)
                retailPriceCents(222_22L)
            }
            .addProductOptionVariant("color", "blue") {
                wholesalePriceCents(112_22L)
                retailPriceCents(224_44L)
            }
            .build(brand1)
        val productOption111 = product11.options.single { it.name == "red" }
        val productOption112 = product11.options.single { it.name == "blue" }

        val product12 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("default", "green") {
                wholesalePriceCents(121_33L)
                retailPriceCents(242_66L)
            }
            .build(brand1)
        val productOption121 = product12.options.single()

        val brand2 = brandBuilderProvider.get().build()
        val product21 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .setPricesByWholesale(211_44L)
            .build(brand2)
        val productOption211 = product21.options.single()

        val cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption111.token.id,
                        quantity = 1L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption112.token.id,
                        quantity = 2L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption121.token.id,
                        quantity = 3L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption211.token.id,
                        quantity = 4L,
                    ),
                ),
            ),
        )

        val cartItems = cartResponse.getAllCartItems().toList()

        assertThat(cartResponse.token).isEqualTo(retailerUserTester.cartToken.id)

        val returnedItemsWithoutToken = clearUnneededComparisonFields(cartItems)
        assertThat(returnedItemsWithoutToken).containsExactlyInAnyOrder(
            CartItemV2(
                brandToken = brand1.token.id,
                productToken = product11.token.id,
                productOptionToken = productOption111.token.id,
                name = product11.name,
                price = moneyOf(111_11L, USD),
                retailPrice = productOption111.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                quantity = 1L,
                totalPrice = moneyOf(111_11L, USD),
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 1,
                styleName = "red",
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
            CartItemV2(
                brandToken = brand1.token.id,
                productToken = product11.token.id,
                productOptionToken = productOption112.token.id,
                name = product11.name,
                price = moneyOf(112_22L, USD),
                retailPrice = productOption112.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                quantity = 2L,
                totalPrice = moneyOf(224_44L, USD), // 224_44L * 2
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 2,
                styleName = "blue",
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
            CartItemV2(
                brandToken = brand1.token.id,
                productToken = product12.token.id,
                productOptionToken = productOption121.token.id,
                name = product12.name,
                price = moneyOf(121_33L, USD),
                retailPrice = productOption121.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                quantity = 3L,
                totalPrice = moneyOf(363_99L, USD), // 121_33L * 3
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 3,
                styleName = "green",
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
            CartItemV2(
                brandToken = brand2.token.id,
                productToken = product21.token.id,
                productOptionToken = productOption211.token.id,
                name = product21.name,
                price = moneyOf(211_44L, USD),
                retailPrice = productOption211.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                quantity = 4L,
                totalPrice = moneyOf(845_76L, USD),
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 4,
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
        )

        with(cartResponse) {
            assertThat(brandCarts).hasSize(2)
            assertThat(brandCarts.single { it.brandToken == brand1.token.id }.brandName).isEqualTo(brand1.name)
            assertThat(brandCarts.single { it.brandToken == brand2.token.id }.brandName).isEqualTo(brand2.name)
        }
    }

    @Test
    fun `brands display order is consistent for update and get cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brandA = brandBuilderProvider.get().build()
        val productA = productBuilderProvider.get().build(brandA)
        val productOptionA = productA.options.first()

        val brandB = brandBuilderProvider.get().build()
        val productB = productBuilderProvider.get().build(brandB)
        val productOptionB = productB.options.first()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionA.token.id,
                    quantity = 1L,
                ),
            ),
        )

        var getCartResponse = retailerUserTester.getCart()
        assertThat(getCartResponse.brandCarts.map { it.brandToken }).containsExactly(brandA.token.id)

        clock.advance(1, MINUTES)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionB.token.id,
                    quantity = 1L,
                ),
            ),
        )

        getCartResponse = retailerUserTester.getCart()
        assertThat(getCartResponse.brandCarts.map { it.brandToken }).containsExactly(brandB.token.id, brandA.token.id)
    }

    @Test
    fun `update cart with mix of above and below brand minimum totals`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brandA = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(250_00L)
            .build()
        val productA = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red") {
                wholesalePriceCents(100_00L)
                retailPriceCents(200_00L)
            }
            .addProductOptionVariant("color", "blue") {
                wholesalePriceCents(149_99L)
                retailPriceCents(300_00L)
            }
            .build(brandA)
        val productOptionA1 = productA.options.single { it.name == "red" }
        val productOptionA2 = productA.options.single { it.name == "blue" }

        val brandB = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(500_00L)
            .build()
        val productB = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "pink") {
                wholesalePriceCents(125_00L)
                retailPriceCents(250_00L)
            }
            .addProductOptionVariant("color", "purple") {
                wholesalePriceCents(125_00L)
                retailPriceCents(250_00L)
            }
            .build(brandB)
        val productOptionB1 = productB.options.single { it.name == "pink" }
        val productOptionB2 = productB.options.single { it.name == "purple" }

        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionA1.token.id,
                    quantity = 1L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionA2.token.id,
                    quantity = 1L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionB1.token.id,
                    quantity = 2L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOptionB2.token.id,
                    quantity = 2L,
                ),
            ),
        )

        with(cartResponse.brandCarts.single { it.brandToken == brandA.token.id }) {
            assertThat(total).isEqualToUSD(100_00L + 149_99L)
            assertThat(amountBelowMinimum).isEqualToUSD(250_00L - 100_00L - 149_99L)
        }

        with(cartResponse.brandCarts.single { it.brandToken == brandB.token.id }) {
            assertThat(total).isEqualToUSD(4 * 125_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(500_00L - 4 * 125_00L)
        }
    }

    @Test
    fun `remove items from cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()
        val product11 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red") {
                wholesalePriceCents(111_11L)
                retailPriceCents(222_22L)
            }
            .addProductOptionVariant("color", "blue") {
                wholesalePriceCents(112_22L)
                retailPriceCents(224_44L)
            }
            .build(brand1)
        val productOption111 = product11.options.single { it.name == "red" }
        val productOption112 = product11.options.single { it.name == "blue" }

        val product12 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("default", "green") {
                wholesalePriceCents(121_33L)
                retailPriceCents(242_66L)
            }
            .build(brand1)
        val productOption121 = product12.options.single { it.name == "green" }

        val brand2 = brandBuilderProvider.get().build()
        val product21 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .setPricesByWholesale(211_44L)
            .build(brand2)
        val productOption211 = product21.options.single()

        val cartResponse1 = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption111.token.id,
                    quantity = 1L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption112.token.id,
                    quantity = 2L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption121.token.id,
                    quantity = 3L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption211.token.id,
                    quantity = 4L,
                ),
            ),
        )

        val cartItems1 = cartResponse1.getAllCartItems().toList()
        with(cartItems1) {
            assertThat(this).hasSize(4)
            assertThat(single { it.productOptionToken == productOption111.token.id }.quantity).isEqualTo(1)
            assertThat(single { it.productOptionToken == productOption112.token.id }.quantity).isEqualTo(2)
            assertThat(single { it.productOptionToken == productOption121.token.id }.quantity).isEqualTo(3)
            assertThat(single { it.productOptionToken == productOption211.token.id }.quantity).isEqualTo(4)
        }

        val cartResponse2 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption121.token.id,
                        quantity = 0L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption112.token.id,
                        quantity = 0L,
                    ),
                ),
            ),
        )

        assertThat(cartResponse2.token).isEqualTo(cartResponse1.token)
        assertThat(cartResponse2.token).isNotEmpty()

        val cartAfterItemRemoval = retailerUserTester.getCart()
        val cartItems2 = cartAfterItemRemoval.getAllCartItems().toList()
        assertThat(cartItems2).hasSize(2)

        val returnedItemsWithoutToken = clearUnneededComparisonFields(cartItems2)

        assertThat(returnedItemsWithoutToken).containsExactlyInAnyOrder(
            CartItemV2(
                brandToken = brand1.token.id,
                productToken = product11.token.id,
                productOptionToken = productOption111.token.id,
                name = product11.name,
                price = moneyOf(111_11L, USD),
                retailPrice = productOption111.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                totalPrice = moneyOf(111_11L, USD),
                quantity = 1L,
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 1,
                styleName = "red",
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
            CartItemV2(
                brandToken = brand2.token.id,
                productToken = product21.token.id,
                productOptionToken = productOption211.token.id,
                name = product21.name,
                price = moneyOf(211_44L, USD),
                retailPrice = productOption211.findPrice(ISO3166Alpha3.USA)?.retailPrice!!,
                quantity = 4L,
                totalPrice = moneyOf(845_76L, USD), // 211_44 * 4
                includesTester = false,
                allowSalesWhenOutOfStock = false,
                type = CartItemV2.Type.SINGLE_PRODUCT,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                displayQuantity = 4,
                isHighlightedProductFromPromotionalEvent = false,
                badgeList = BadgeList(),
                savedForLater = false,
                selected = true,
            ),
        )

        with(cartAfterItemRemoval) {
            assertThat(brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
            assertThat(brandCarts.single { it.brandToken == brand1.token.id }.brandName).isEqualTo(brand1.name)
            assertThat(brandCarts.single { it.brandToken == brand2.token.id }.brandName).isEqualTo(brand2.name)
        }
    }

    @Test
    fun `update cart when deleted prepack cart items currencies do not match`() {
        val retailerUserTester = retailerUserTesterFactory.create(country = Country.ITA, currency = EUR)

        val brand1 = brandBuilderProvider.get().build()

        val product1 = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .addProductOptionVariant("size", "L")
            .build(brand1)

        val prepack11 = prePackProductBuilderProvider.get()
            .fromProduct(product1)
            .setPackName("Pack A: S–L")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 1))
            .build(brand1)

        val product2 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .build(brand1)

        val productOption22 = product2.options.first()

        // add prepack1 to cart
        val cartResponse1 = retailerUserTester.addPrePackToCart(prepack11.token, 1)
        val cartItems1 = cartResponse1.getAllCartItems().toList()
        with(cartItems1.single()) {
            assertThat(quantity).isEqualTo(1)
            assertThat(productOptionToken).isEqualTo(prepack11.token.id)
        }

        // remove prepack1 from cart
        val cartResponse2 = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = prepack11.token.id,
                    quantity = 0,
                ),
            ),
        )

        val cartItems2 = cartResponse2.getAllCartItems().toList()
        assertThat(cartItems2).isEmpty()

        // add productOption22 to cart
        val cartResponse3 = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption22.token.id,
                    quantity = 1,
                ),
            ),
        )

        val cartItems3 = cartResponse3.getAllCartItems().toList()
        with(cartItems3.single()) {
            assertThat(quantity).isEqualTo(1)
            assertThat(productOptionToken).isEqualTo(productOption22.token.id)
        }

        // update currency for a deleted prepack cart item, making it inconsistent
        transactor.callPrimary { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItems1.first().token!!.toToken<CART_ITEM>())
            }.uniqueResult()!!
            val newPrice = buildEuropePrice(wholesalePriceMinor = 25_00L, retailPriceMinor = 50_00L)
            dbCartItem.setPrice(price = newPrice.wholesalePrice!!, retailPrice = newPrice.retailPrice!!)
            session.update(dbCartItem)
        }

        // remove productOption22 from cart
        val cartResponse4 = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption22.token.id,
                    quantity = 0,
                ),
            ),
        )

        val cartItems4 = cartResponse4.getAllCartItems().toList()
        assertThat(cartItems4).isEmpty()

        // re-adding prepack1 to cart fixes the currency inconsistency
        val cartResponse5 = retailerUserTester.addPrePackToCart(prepack11.token, 1)
        val cartItems5 = cartResponse5.getAllCartItems().toList()
        with(cartItems5.single()) {
            assertThat(quantity).isEqualTo(1)
            assertThat(productOptionToken).isEqualTo(prepack11.token.id)
        }
    }

    @Test
    fun `testers can be added and removed from cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setTesterPriceCents(2_00L)
            .build(brand)
        val productOption = product.options.first()

        // add item with tester
        var cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                    includesTester = true,
                ),
            ),
        )

        val cartItem = cartResponse.getSingleCartItem()
        with(cartItem) {
            assertThat(includesTester).isTrue()
            assertThat(testerPrice).isEqualToUSD(2_00L)
        }

        // Remove the tester
        cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = cartItem.token,
                        productOptionToken = productOption.token.id,
                        quantity = product.unitMultiplier,
                        includesTester = false,
                    ),
                ),
            ),
        )

        assertThat(cartResponse.brandCarts.first().cartItems.values.first().includesTester).isFalse()

        // Add the tester back
        cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = cartItem.token,
                        productOptionToken = productOption.token.id,
                        quantity = product.unitMultiplier,
                        includesTester = true,
                    ),
                ),
            ),
        )
        assertThat(cartResponse.brandCarts.first().cartItems.values.first().includesTester).isTrue()

        // Deprecated testerPrice is ignored
        cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                    includesTester = true,
                    testerPrice = moneyOf(5_00L, USD),
                ),
            ),
        )

        with(cartResponse.getSingleCartItem()) {
            assertThat(includesTester).isTrue()
            assertThat(testerPrice).isEqualToUSD(2_00L)
        }
    }

    @Test
    fun `testers can be added and removed from cart for EU retailers with currency handled correctly`() {
        conversionRateRetriever.configureRate(USD, GBP, 0.7)

        val retailerUserTester = retailerUserTesterFactory.create(country = Country.GBR, currency = GBP)
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setTesterPriceCents(2_00L)
            .build(brand)
        val productOption = product.options.first()

        // add product with tester
        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                    includesTester = true,
                ),
            ),
        )

        with(cartResponse.getSingleCartItem()) {
            assertThat(includesTester).isTrue()
            assertThat(testerPrice).isEqualToGBP(1_40L)
        }
    }

    @Test
    fun `testers cannot be added for product option without testers`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .build(brand)
        val productOption = product.options.first()

        var cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = product.unitMultiplier,
                    includesTester = true,
                ),
            ),
        )
        with(cartResponse.getSingleCartItem()) {
            assertThat(includesTester).isFalse()
            assertThat(testerPrice).isNull()
            assertThat(price).isEqualTo(productOption.findPrice(ISO3166Alpha3.USA)?.wholesalePrice!!)
            assertThat(quantity).isEqualTo(product.unitMultiplier)
        }

        // Try updating the item
        cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 12,
                    includesTester = true,
                ),
            ),
        )
        with(cartResponse.getSingleCartItem()) {
            assertThat(includesTester).isFalse()
            assertThat(testerPrice).isNull()
            assertThat(price).isEqualTo(productOption.findPrice(ISO3166Alpha3.USA)?.wholesalePrice!!)
            assertThat(quantity).isEqualTo(12)
        }
    }

    @Test
    fun `can't update cart scheduled orders with no ats items`() {
        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val preorderProduct = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusMonths(4), // May 1
                expectedShipWindowDays = 10, // May 11
            )
            .build(brand)

        val retailerUserTester = retailerUserTesterFactory.create()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead

        // empty cart
        assertThatThrownBy {
            retailerUserTester.updateCart(UpdateCartRequestV2(requestedShipDates = scheduledOrderDates))
        }.isNotFound()

        // cart with only preorder items
        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            // this behaviour is only implemented for brandCart updates
                            brandToken = brand.token.id,
                            productOptionToken = preorderProduct.options.first().token.id,
                            quantity = 3L,
                        ),
                    ),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `update cart scheduled orders with items`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead

        val response1 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = red.token.id,
                        quantity = 3L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = green.token.id,
                        quantity = 6L,
                    ),
                ),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        // Check the scheduled ship dates
        assertThat(response1.brandCarts).hasSize(1)
        with(response1.brandCarts.single()) {
            assertThat(requestedShipDate).isEqualTo(thirtyDaysAhead)
            assertThat(total).isEqualToUSD(9 * 15_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(20000 - 9 * 15_00L)
        }

        val cartItems1 = response1.brandCarts.single().cartItems.values
        assertThat(cartItems1).hasSize(2)

        with(cartItems1.single { it.productOptionToken == green.token.id }) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(price).isEqualTo(green.findPrice(ISO3166Alpha3.USA)?.wholesalePrice)
            assertThat(quantity).isEqualTo(6L)
        }

        with(cartItems1.single { it.productOptionToken == red.token.id }) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(price).isEqualTo(red.findPrice(ISO3166Alpha3.USA)?.wholesalePrice)
            assertThat(quantity).isEqualTo(3L)
        }
    }

    @Test
    fun `update cart remove scheduled orders`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead
        var response = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        assertThat(response.brandCarts).hasSize(1)
        assertThat(response.brandCarts.single().requestedShipDate).isEqualTo(thirtyDaysAhead)

        scheduledOrderDates[brand.token.id] = 0L
        response = retailerUserTester.updateCart(UpdateCartRequestV2(requestedShipDates = scheduledOrderDates))

        assertThat(response.brandCarts).hasSize(1)
        assertThat(response.brandCarts.single().requestedShipDate).isNull()
    }

    @Test
    // Ideally should not happen but allows easy recovery from bad state
    fun `update cart can remove scheduled orders when no ATS items in brand`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val preorderProduct = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusMonths(4), // May 1
                expectedShipWindowDays = 10, // May 11
            )
            .build(brand)

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead

        val cartWithPreorder = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(preorderProduct.options.first().toCartItemForUpdate(1)),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        transactor.callPrimary { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartWithPreorder.token!!.toToken<CART>())
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()!!
            dbBrandCart.requestedShipDate = thirtyDaysAhead.toDateTime()
            session.update(dbBrandCart)
        }
        val result = UpdateCartRequestV2(
            brandCarts = listOf(
                UpdateCartRequestV2.BrandCartForUpdate(
                    brandToken = brand.token.id,
                    requestedShipDate = null,
                ),
            ),
        )

        assertThat(result.brandCarts.single().requestedShipDate).isNull()
    }

    @Test
    fun `update cart remove scheduled orders by removing item`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val brand2 = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .build(brand)
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "blue")
            .build(brand2)
        val red = product.options.first()
        val blue = product2.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead
        val response = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(3), blue.toCartItemForUpdate(6)),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        with(response) {
            assertThat(brandCarts).hasSize(2)
            assertThat(brandCarts.single { it.brandToken == brand.token.id }.requestedShipDate).isEqualTo(thirtyDaysAhead)
            assertThat(brandCarts.single { it.brandToken == brand2.token.id }.requestedShipDate == null).isTrue()
        }

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(0)),
            ),
        )

        with(retailerUserTester.getCart()) {
            assertThat(brandCarts.single().brandToken).isEqualTo(brand2.token.id)
            assertThat(brandCarts.single().requestedShipDate).isNull()
        }
    }

    @Test
    fun `update cart multiple brands and scheduled orders`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val brand2 = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .build(brand)
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "blue")
            .build(brand2)
        val red = product.options.first()
        val blue = product2.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        val twentyDaysAhead = clock.currentDateTime().plusDays(20).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead
        scheduledOrderDates[brand2.token.id] = twentyDaysAhead
        val response = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(3), blue.toCartItemForUpdate(6)),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        with(response.brandCarts) {
            assertThat(this).hasSize(2)
            assertThat(single { it.brandToken == brand.token.id }.requestedShipDate).isEqualTo(thirtyDaysAhead)
            assertThat(single { it.brandToken == brand2.token.id }.requestedShipDate).isEqualTo(twentyDaysAhead)
        }

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(0)),
            ),
        )

        with(retailerUserTester.getCart().brandCarts) {
            assertThat(this).hasSize(1)
            assertThat(singleOrNull { it.brandToken == brand.token.id }).isNull()
            assertThat(single().requestedShipDate).isEqualTo(twentyDaysAhead)
        }
    }

    @Test
    fun `update cart with scheduled order not enough lead time`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setUpperBoundsLeadTimeDays(20L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val tenDaysAhead = clock.currentDateTime().plusDays(10).millis
        scheduledOrderDates[brand.token.id] = tenDaysAhead

        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining("Requested ship date of")
            .hasMessageContaining("Needs to be between 20 days and 270 days")
    }

    @Test
    fun `update cart with furthest allowable scheduled order date`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setUpperBoundsLeadTimeDays(20L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val twoHundredSixtyNine = clock.currentDateTime().plusDays(269).millis
        scheduledOrderDates[brand.token.id] = twoHundredSixtyNine

        val updateCartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                requestedShipDates = scheduledOrderDates,
            ),
        )
        assertThat(updateCartResponse.brandCarts.single { it.brandToken == brand.token.id }.requestedShipDate)
            .isEqualTo(twoHundredSixtyNine)
    }

    @Test
    fun `update cart with scheduled order too far out`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setUpperBoundsLeadTimeDays(20L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val twoHundredSeventy = clock.currentDateTime().plusDays(270).millis
        scheduledOrderDates[brand.token.id] = twoHundredSeventy

        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining("Requested ship date of")
            .hasMessageContaining("Needs to be between 20 days and 270 days")
    }

    @Test
    fun `update cart with scheduled order not enabled`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setUpperBoundsLeadTimeDays(20L)
            .setAllowsScheduledOrders(false)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val twentyFiveDaysAhead = clock.currentDateTime().plusDays(25).millis
        scheduledOrderDates[brand.token.id] = twentyFiveDaysAhead

        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining("does not have scheduled orders enabled")
    }

    @Test
    fun `update cart with scheduled order not enough lead time lead time fallback`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setLeadTimeDays(19L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val tenDaysAhead = clock.currentDateTime().plusDays(10).millis
        scheduledOrderDates[brand.token.id] = tenDaysAhead

        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining("Requested ship date of")
            .hasMessageContaining("Needs to be between 19 days and 270 days")
    }

    @Test
    fun `update cart with scheduled order not enough lead time default fallback`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .setAllowsScheduledOrders(true)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).startsWith("c_")

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val tenDaysAhead = clock.currentDateTime().plusDays(10).millis
        scheduledOrderDates[brand.token.id] = tenDaysAhead

        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(red.toCartItemForUpdate(3), green.toCartItemForUpdate(6)),
                    requestedShipDates = scheduledOrderDates,
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining("Requested ship date of")
            .hasMessageContaining("Needs to be between 14 days and 270 days")
    }

    @Test
    fun `update cart scheduled orders with saved for later brands`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().setAllowsScheduledOrders(true).build()
        val product = productBuilderProvider.get().build(brand)

        val initialAddToCartResponse = retailerUser.addToCart(product)

        val requestWithShipDates = UpdateCartRequestV2(
            brandCarts = listOf(
                UpdateCartRequestV2.BrandCartForUpdate(
                    brandToken = brand.token.id,
                    items = initialAddToCartResponse.getAllCartItems().map { it.toCartItemForUpdate() },
                    requestedShipDate = clock.currentDateTime().plusDays(30).millis,
                    savedForLater = true,
                ),
            ),
        )
        val requestWithoutShipDates = requestWithShipDates.copy(
            brandCarts = requestWithShipDates.brandCarts.map { it.copy(requestedShipDate = null) },
        )

        val originalResponse = retailerUser.updateCart(requestWithoutShipDates)
        with(originalResponse.brandCarts.single()) {
            assertThat(savedForLater).isTrue()
            assertThat(requestedShipDate).isNull()
        }

        val updatedResponse = retailerUser.updateCart(requestWithShipDates)
        assertThat(updatedResponse.brandCarts.single().requestedShipDate).isEqualTo(clock.currentDateTime().plusDays(30).millis)
    }

    @Test
    fun `prefer shipsFromCountry over basedInCountry`() {
        val brandWithShipsFrom = brandBuilderProvider.get()
            .setShipsFrom("USA")
            .setBasedIn("GBR")
            .build()

        val brandWithoutShipsFrom = brandBuilderProvider.get()
            .setBasedIn("GBR")
            .build()

        val pWithShipsFrom = productBuilderProvider.get().build(brandWithShipsFrom)
        val pWithoutShipsFrom = productBuilderProvider.get().build(brandWithoutShipsFrom)

        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.setRetailerAddress(ONTARIO_ADDRESS)

        assertThat(retailerUserTester.getCart().brandCarts).isEmpty()

        val updateCartRequest = UpdateCartRequestV2(
            items = listOf(pWithShipsFrom.toCartItemForUpdate(10), pWithoutShipsFrom.toCartItemForUpdate(10)),
        )

        val response = retailerUserTester.updateCart(updateCartRequest)
        with(response.brandCarts) {
            assertThat(single { it.brandToken == brandWithShipsFrom.token.id }.isInternational).isTrue()
            assertThat(single { it.brandToken == brandWithoutShipsFrom.token.id }.isInternational).isTrue()
        }
    }

    @Test
    fun `retailer address changes reflect isInternational status of a brand cart`() {
        val manitobaBrand = brandBuilderProvider.get().setShipsFrom("CAN").build()
        val manitobaProduct = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(10_00L, CAD),
                        retailPrice = moneyOf(20_00L, CAD),
                        geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                    ),
                    ProductOption.Price(
                        wholesalePrice = moneyOf(10_00L, USD),
                        retailPrice = moneyOf(20_00L, USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .setUnitMultiplier(1L)
            .build(manitobaBrand)

        val manitobaProduct2 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(20_00L, CAD),
                        retailPrice = moneyOf(40_00L, CAD),
                        geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                    ),
                    ProductOption.Price(
                        wholesalePrice = moneyOf(20_00L, USD),
                        retailPrice = moneyOf(40_00L, USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .setUnitMultiplier(1L)
            .build(manitobaBrand)

        val updateCartRequest = UpdateCartRequestV2(
            items = listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = manitobaProduct.options.single().token.id,
                    quantity = 10,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = manitobaProduct2.options.single().token.id,
                    quantity = 10,
                ),
            ),
        )

        val retailerUserTester = retailerUserTesterFactory.create(country = Country.CAN)
        val updateCartResponse = retailerUserTester.updateCart(updateCartRequest)
        assertThat(updateCartResponse.brandCarts.single().isInternational).isFalse()

        retailerUserTester.setRetailerAddress(AddressFixtures.USA_ADDRESS)
        assertThat(retailerUserTester.getCart().brandCarts.single().isInternational).isTrue()

        retailerUserTester.setRetailerAddress(AddressFixtures.CANADA_ADDRESS)
        assertThat(retailerUserTester.getCart().brandCarts.single().isInternational).isFalse()
    }

    @Test
    fun `update cart for brand`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brandUserTester = brandUserTesterFactory.create()

        assertThatThrownBy {
            brandUserTester.updateCart(retailerUserTester.cartToken, UpdateCartRequestV2())
        }.isUnauthorized()
    }

    @RunJobs
    @Test
    fun `update cart works even with online only restriction if only trying to remove existing item`() {
        val brand = brandBuilderProvider.get().setForbidsOnlineOnlyRetailers(false).build()
        val retailerUser = retailerUserTesterFactory.create(isOnlineOnly = true)
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        // turn on online only restriction
        testSetupHelper.updateBrand(brandToken = brand.token) { brandEvent ->
            brandEvent.copy(forbidsOnlineOnlyRetailers = true)
        }

        val cartResponse = retailerUser.getCart(brandTokens = listOf(brand.token))
        assertThat(cartResponse.brandCarts.single().state)
            .isEqualTo(BrandCartV2.State.PLATFORM_RESTRICTED)

        // removing from cart should work
        val cartItem = cartResponse.getSingleCartItem()
        val removeResponse = retailerUser.removeFromCart(cartItem.token!!.toToken())
        assertThat(removeResponse.brandCarts).isEmpty()
    }

    @Test
    fun `update cart works with online only items if retailer and brand have confirmed relationship`() {
        val brand = brandBuilderProvider.get().setForbidsOnlineOnlyRetailers(true).build()
        val retailerUser = retailerUserTesterFactory.create(isOnlineOnly = true)
        val product = productBuilderProvider.get().build(brand)

        testSetupHelper.createBrandRelationship(
            brand.token,
            retailerUser.retailerToken,
            confirmedAt = clock.currentDateTime(),
        )

        // update cart works
        val updateCartResponse = retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(product.toCartItemForUpdate(product.unitMultiplier))),
        )
        assertThat(updateCartResponse.getSingleCartItem().productOptionToken).isEqualTo(product.options.single().token.id)
    }

    @Test
    fun `update cart does not work with online only items if retailer and brand have a deleted relationship`() {
        val brand = brandBuilderProvider.get().setForbidsOnlineOnlyRetailers(true).build()
        val retailerUser = retailerUserTesterFactory.create(isOnlineOnly = true)
        val product = productBuilderProvider.get().build(brand)

        val brandRelationshipEvent = testSetupHelper.createBrandRelationship(
            brand.token,
            retailerUser.retailerToken,
            confirmedAt = clock.currentDateTime(),
        )

        testSetupHelper.updateBrandRelationship(brandRelationshipEvent.brandRelationshipToken) {
            it.copy(deleted = true)
        }

        // update cart does not work
        assertThatThrownBy {
            retailerUser.updateCart(UpdateCartRequestV2(items = listOf(product.toCartItemForUpdate(product.unitMultiplier))))
        }.isBadRequest(
            "${brand.name} is not available for online only retailer Retailer 1",
        )
    }

    @Test
    @RunJobs
    fun `updating price of product option in prepack is stale price issue if product option in cart`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .addProductOptionVariant("size", "L")
            .addProductOptionVariant("size", "XL")
            .build(brand)
        assertThat(product.getOption("XL").findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents)
            .isEqualTo(20_00L)

        prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–L")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 1))
            .build(brand)

        retailerUser.addToCart(product.productEvent, product.getOption("XL"), product.unitMultiplier)

        var cartItem = retailerUser.getCart().getSingleCartItem()

        assertThat(cartItem.issues).isEmpty()

        testSetupHelper.updateProductOption(product.getOption("XL").token) {
            it.copy(prices = listOf(buildUsaPrice(wholesalePriceMinor = 25_00L, retailPriceMinor = 50_00L)))
        }

        // Item is auto-resolved with updated price
        taskRunner.runTask<AutoResolutionTask>()
        val cartAfterPriceUpdate = retailerUser.getCart(brandTokens = listOf(brand.token))
        cartItem = cartAfterPriceUpdate.getSingleCartItem()

        assertThat(cartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.STALE_PRICE)
        assertThat(cartItem.itemUpdates.single().resolutionType).isEqualTo(CartItemUpdateResolutionType.PRICE_UPDATED)
    }

    @Test
    @RunJobs
    fun `changing price of prepack for cart item which is not part of prepack, no cart issues, fix cart is noop`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .addProductOptionVariant("size", "L")
            .addProductOptionVariant("size", "XL")
            .build(brand)
        assertThat(product.getOption("XL").findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents!!)
            .isEqualTo(20_00L)

        prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Pack A: S–L")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 1))
            .build(brand)

        retailerUser.addToCart(product.productEvent, product.getOption("XL"), product.unitMultiplier)

        assertThat(retailerUser.getCart().getAllCartItemIssues()).isEmpty()

        for (productOptionEvent in product.options) {
            if (productOptionEvent.name != "XL") {
                testSetupHelper.updateProductOption(productOptionEvent.token) {
                    it.copy(prices = listOf(buildUsaPrice(wholesalePriceMinor = 25_00L, retailPriceMinor = 50_00L)))
                }
            }
        }

        assertThat(retailerUser.getCart().getAllCartItemIssues()).isEmpty()
    }

    @Test
    fun `tester should have price in USD but converted to retailer's currency`() {
        conversionRateRetriever.configureRate(USD, GBP, 0.5)

        val ukRetailerUserTester = retailerUserTesterFactory.create(country = Country.GBR, currency = GBP)
        val fraBrand = brandBuilderProvider.get().setBasedIn("FRA").build()

        val product = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 30_00),
                ),
            )
            .setTesterPrice(moneyOf(6_00L, USD))
            .setUnitMultiplier(1L)
            .build(fraBrand)

        val cartResponse = ukRetailerUserTester.addToCart(product)

        val cartItems = cartResponse.brandCarts.single().cartItems.values

        with(cartItems.single()) {
            assertThat(includesTester).isTrue()
            assertThat(testerPrice).isEqualToGBP(3_00)
        }

        assertThat(cartResponse.brandCarts.single().total).isEqualToGBP(33_00)
    }

    @Test
    fun `customization should have price in USD but converted to retailer's currency`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        conversionRateRetriever.configureRate(USD, GBP, 0.8)
        conversionRateRetriever.configureRate(EUR, GBP, 1.5)

        val ukRetailerUserTester = retailerUserTesterFactory.create(country = Country.GBR)
        val customization = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(1_00L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setCurrency(CurrencyUnit.EUR)
            .build()

        val productWithoutGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val cartResponse = ukRetailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = productWithoutGbpPrice,
            cases = 1,
        )

        // customization price is first converted to brand's currency then to retailer currency
        // item price = 10 * 1.5 + 1 * 0.5 * 1.5 = 15.75
        // TODO(FD-64423): customization price is doing double conversion since its currency doesn't match productOption's
        // currency, need to avoid double conversion when customizations in shop currency is developed.
        assertThat(cartResponse.getSingleCartItem().price).isEqualToGBP(15_75)
        assertThat(cartResponse.brandCarts.single().total).isEqualToGBP(15_75)

        // Remove the item from the cart.
        ukRetailerUserTester.removeFromCart(cartResponse.singleAddedItemToken())

        val productWithGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 15_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val cartResponse2 = ukRetailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = productWithGbpPrice,
            cases = 1,
        )

        // product has country-specific price for retailer's currency
        // customization price = 10 + 1 * 0.8
        assertThat(cartResponse2.getSingleCartItem().price).isEqualToGBP(10_80)
        assertThat(cartResponse2.brandCarts.single().total).isEqualToGBP(10_80)
    }

    @Test
    fun `non-USD customization is returned when it matches retailer's currency`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        conversionRateRetriever.configureRate(USD, GBP, 0.8)
        conversionRateRetriever.configureRate(EUR, GBP, 1.5)

        val gbrCustomizationCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
            additionalCharge = moneyOf(20_00L, GBP),
        )
        val eurCustomizationCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
            additionalCharge = moneyOf(50_00L, EUR),
        )

        val ukRetailerUserTester = retailerUserTesterFactory.create(Country.GBR, currency = GBP)

        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
            additionalCharges = listOf(eurCustomizationCharge),
        )

        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setCurrency(CurrencyUnit.EUR)
            .build()
        val productWithoutGbpCustomization = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val cartResponse = ukRetailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = productWithoutGbpCustomization,
            cases = 1,
        )

        // item price = 10 (GBR product price) + 50 (EUR price) * 1.5 (GBR xe) = 85.00
        // exchange does happen, as customization does not have a value that matches retailer's currency
        assertThat(cartResponse.getSingleCartItem().price).isEqualToGBP(85_00)
        assertThat(cartResponse.brandCarts.single().total).isEqualToGBP(85_00)

        // Remove the item from the cart.
        ukRetailerUserTester.removeFromCart(cartResponse.singleAddedItemToken())

        val productWithGbpCustomization = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .addProductCustomization(customization.copy(additionalCharges = listOf(gbrCustomizationCharge)))
            .setUnitMultiplier(1)
            .build(fraBrand)

        val cartResponse2 = ukRetailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = productWithGbpCustomization,
            cases = 1,
        )

        // product has country-specific price for retailer's currency
        // item price = 10 (GBR product price) + 20 (set GBR customization) = 30
        assertThat(cartResponse2.getSingleCartItem().price).isEqualToGBP(30_00)
        assertThat(cartResponse2.brandCarts.single().total).isEqualToGBP(30_00)
    }

    @Test
    fun `update cart item also updates price`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(2L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val blue = product.options[1]
        val green = product.options[2]

        retailerUserTester.updateCart(
            UpdateCartRequestV2(items = listOf(red.toCartItemForUpdate(2))),
        )
        clock.advance(1, SECONDS)
        val response1 = retailerUserTester.updateCart(
            UpdateCartRequestV2(items = listOf(blue.toCartItemForUpdate(2))),
        )
        with(response1.brandCarts.single().cartItems.values.toList()) {
            assertThat(this).hasSize(2)
            assertThat(this[0].price).isEqualToUSD(15_00L)
            assertThat(this[0].quantity).isEqualTo(2L)
            assertThat(this[1].price).isEqualToUSD(15_00L)
            assertThat(this[1].quantity).isEqualTo(2L)
        }

        // set an item to have zero quantity (still exists in the cart in the DB)
        val response2 = retailerUserTester.updateCart(UpdateCartRequestV2(items = listOf(blue.toCartItemForUpdate(0))))
        with(response2.getSingleCartItem()) {
            assertThat(price).isEqualToUSD(15_00L)
            assertThat(quantity).isEqualTo(2L)
        }

        // update prices for product
        for (productOptionEvent in product.options) {
            testSetupHelper.updateProductOption(productOptionEvent.token) {
                it.copy(prices = listOf(buildUsaPrice(wholesalePriceMinor = 18_00L, retailPriceMinor = 36_00L)))
            }
        }

        // cart is unchanged by default
        with(retailerUserTester.getCart().getSingleCartItem()) {
            assertThat(price!!.amountCents).isEqualTo(15_00L)
            assertThat(quantity).isEqualTo(2L)
        }
        clock.advance(1, SECONDS)
        // update cart causes products with updated quantities to have correct price
        retailerUserTester.updateCart(
            UpdateCartRequestV2(items = listOf(red.toCartItemForUpdate(20))),
        )
        clock.advance(1, SECONDS)
        retailerUserTester.updateCart(
            UpdateCartRequestV2(items = listOf(blue.toCartItemForUpdate(40))),
        )
        clock.advance(1, SECONDS)
        val response3 = retailerUserTester.updateCart(
            UpdateCartRequestV2(items = listOf(green.toCartItemForUpdate(60))),
        )

        // Items are sorted by time added.
        with(response3.brandCarts.single().cartItems.values.toList()) {
            assertThat(this).hasSize(3)
            assertThat(this[0].price).isEqualToUSD(18_00L)
            assertThat(this[0].quantity).isEqualTo(60L)
            assertThat(this[1].price).isEqualToUSD(18_00L)
            assertThat(this[1].quantity).isEqualTo(40L)
            assertThat(this[2].price).isEqualToUSD(18_00L)
            assertThat(this[2].quantity).isEqualTo(20L)
        }
    }

    @Test
    fun `token-only update rejects requests that include customizations`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val customization = ProductCustomization(
            instructions = "Name here",
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(customization)
            .build(brand)
        val storedCustomizationValue = "Jimmy Johnny"
        val cartItem = retailerUserTester.addToCartWithCustomization(
            customizationValue = storedCustomizationValue,
            product = product,
            cases = 12,
        ).getSingleCartItem()

        assertThatThrownBy {
            retailerUserTester.updateCart(
                listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = cartItem.token,
                        quantity = 14,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = product.customizations.single().token.id,
                                type = CustomizationType.TEXT,
                                value_ = "Ignored monogram",
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Token-only cart item updates cannot include customizations")

        with(retailerUserTester.getCart().getSingleCartItem()) {
            assertThat(quantity).isEqualTo(cartItem.quantity)
            assertThat(customizations.single().value_).isEqualTo(storedCustomizationValue)
        }
    }

    @Test
    fun `add customized item to cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 12L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(customization)
            .build(brand)

        val productCustomization = product.customizations.first()
        val cartResponse = retailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = product,
            cases = 12,
        )

        // Assert that defaults are set correctly on customizations
        assertThat(cartResponse.token).isNotEmpty()
        assertThat(cartResponse.brandCarts.single().cartItems).hasSize(1)
        val cartItem = cartResponse.brandCarts.single().cartItems.values.first()
        assertThat(cartItem.customizations).hasSize(1)
        val cartCustomization = cartItem.customizations.first()
        with(cartCustomization) {
            assertThat(productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(value_).isEqualTo("Jimmy Johnny")
        }

        // Assert that updating a cart with no changes doesn't change customizations
        val noUpdateResponse = retailerUserTester.updateCart(cartResponse.brandCarts.single().cartItems.values.toList())

        assertThat(noUpdateResponse.token).isNotEmpty()
        assertThat(noUpdateResponse.brandCarts.single().cartItems).hasSize(1)
        val noUpdateItem = noUpdateResponse.brandCarts.single().cartItems.values.first()
        assertThat(cartItem.customizations).hasSize(1)
        val noUpdateCustomization = noUpdateItem.customizations.first()
        with(noUpdateCustomization) {
            assertThat(productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(value_).isEqualTo("Jimmy Johnny")
        }

        // Update the customization
        val updatedCartItems = listOf(
            noUpdateResponse.brandCarts.single().cartItems.values.first().copy(
                customizations = listOf(
                    noUpdateResponse.brandCarts.single().cartItems.values.first().customizations.first()
                        .copy(value_ = "Alabama"),
                ),
            ),
        )

        val cartUpdateResponse = retailerUserTester.updateCart(updatedCartItems)

        assertThat(cartUpdateResponse.token).isNotEmpty()
        assertThat(cartUpdateResponse.brandCarts.single().cartItems).hasSize(1)
        val updateCartItem = cartUpdateResponse.brandCarts.single().cartItems.values.first()
        assertThat(cartItem.customizations).hasSize(1)
        val updateCartCustomization = updateCartItem.customizations.first()
        with(updateCartCustomization) {
            assertThat(productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(value_).isEqualTo("Alabama")
        }

        // can update quantity
        val updateQuantityResult = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productToken = product.token.id,
                    productOptionToken = product.options.single().token.id,
                    customizations = listOf(updateCartCustomization),
                    quantity = 14,
                ),
            ),
        )

        with(updateQuantityResult.getSingleCartItem()) {
            assertThat(quantity).isEqualTo(14)
            assertThat(customizations.single().productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(customizations.single().value_).isEqualTo("Alabama")
        }
    }

    @Test
    fun `a cart line with multiple customizations keeps its quantity updates in either customization order`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartItem = addCartLineWithTwoCustomizations(retailerUserTester)

        retailerUserTester.updateCart(cartItem.copy(quantity = 14))
        retailerUserTester.updateCart(cartItem.copy(quantity = 15, customizations = cartItem.customizations.reversed()))

        with(retailerUserTester.getCart().getSingleCartItem()) {
            assertThat(token).isEqualTo(cartItem.token)
            assertThat(quantity).isEqualTo(15)
        }
    }

    @Test
    fun `cart line customizations come back in the order the brand added the questions`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val fieldNames = listOf("Name", "Font", "Color")
        val productBuilder = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
        for (fieldName in fieldNames) {
            productBuilder.addProductCustomization(
                ProductCustomization(instructions = fieldName, type = CustomizationType.TEXT),
            )
        }
        val product = productBuilder.build(brand)

        retailerUserTester.addToCart(
            product = product.productEvent,
            productOption = product.options.single(),
            quantity = 7,
            customizations = product.customizations.zip(fieldNames).reversed().map { (customization, fieldName) ->
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = customization.type,
                    value_ = fieldName,
                )
            },
        )

        assertThat(retailerUserTester.getCart().getSingleCartItem().customizations.map { it.value_ })
            .containsExactlyElementsOf(fieldNames)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a cart line with multiple customizations can be removed in either customization order`(
        reverseCustomizations: Boolean,
    ) {
        val retailerUserTester = retailerUserTesterFactory.create()
        val cartItem = addCartLineWithTwoCustomizations(retailerUserTester)
        val customizations = if (reverseCustomizations) {
            cartItem.customizations.reversed()
        } else {
            cartItem.customizations
        }

        retailerUserTester.updateCart(cartItem.copy(quantity = 0, customizations = customizations))

        assertThat(retailerUserTester.getCart().getAllCartItems()).isEmpty()
    }

    @Test
    fun `cart item should be in country-specific price if exists, otherwise convert from brand's currency`() {
        conversionRateRetriever.configureRate(USD, GBP, 1.5)
        conversionRateRetriever.configureRate(EUR, GBP, 2.0)

        val ukRetailerUserTester = retailerUserTesterFactory.create(country = Country.GBR)
        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setCurrency(EUR)
            .build()

        val productWithGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 30_00),
                ),
            )
            .setUnitMultiplier(1L)
            .build(fraBrand)

        val productWithoutGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                ),
            )
            .setUnitMultiplier(1L)
            .build(fraBrand)

        val cartResponse = ukRetailerUserTester.addToCart(
            productWithGbpPrice,
            productWithoutGbpPrice,
        )

        val cartItems = cartResponse.brandCarts.single().cartItems.values
        // Item price should be country-specific price if exist
        assertThat(cartItems.single { it.productToken == productWithGbpPrice.token.id }.price).isEqualToGBP(30_00)
        // Item price should be converted from brand currency price if country-specific price does not exist
        assertThat(cartItems.single { it.productToken == productWithoutGbpPrice.token.id }.price).isEqualToGBP(20_00)
    }

    @Test
    fun `update cart item quantity updates price`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val customization = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(4_50L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 12L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .addProductCustomization(customization)
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1)
            .build(brand)

        val cartResponse = retailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = product,
            cases = 12,
        )

        assertThat(cartResponse.token).isNotEmpty()
        assertThat(cartResponse.brandCarts.single().total).isEqualToUSD((20_00L + 4_50L) * 12L)
        val cartItem = cartResponse.getSingleCartItem()
        assertThat(cartItem.price!!.amountCents).isEqualTo(24_50L)

        val cartResponse2 = retailerUserTester.updateCart(
            cartItems = listOf(cartResponse.getSingleCartItem().copy(quantity = 14L)),
        )

        assertThat(cartResponse2.token).isNotEmpty()
        assertThat(cartResponse2.brandCarts.single().total).isEqualToUSD((20_00L + 4_50L) * 14L)
        val cartItem2 = cartResponse2.getSingleCartItem()
        assertThat(cartItem2.price!!.amountCents).isEqualTo(24_50L)
    }

    @Test
    fun `add product option with and without customization`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val customization = defaultProductCustomization()

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(customization)
            .build(brand)

        val requiredCustomization = product.customizations.first()

        // Add an item to the cart without a customization
        val cartResponse = retailerUserTester.addToCart(product)
        assertThat(cartResponse.getSingleCartItem().quantity).isEqualTo(1)

        // Add an item to the cart with a customization
        val cartResponse2 = retailerUserTester.addToCartWithCustomization(
            customizationValue = "Jimmy Johnny",
            product = product,
            cases = 12,
        )

        with(cartResponse2.brandCarts.single().cartItems.values.sortedBy { it.quantity }) {
            assertThat(count()).isEqualTo(2)
            assertThat(first().customizations).isEmpty()
            assertThat(first().quantity).isEqualTo(1L)
            assertThat(last().customizations.single().productCustomizationToken)
                .isEqualTo(requiredCustomization.token.id)
            assertThat(last().customizations.single().additionalCharge)
                .isEqualTo(moneyOf(4_50L, USD))
            assertThat(last().quantity).isEqualTo(12L)
        }
    }

    @Test
    fun `product customization should be in retailer currency on cart`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        val retailerUserTester = retailerUserTesterFactory.create(country = Country.NLD)
        assertThat(eventBus.takeEvents<RetailerEvent>().last().currency.toCurrencyUnit()).isEqualTo(EUR)

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(defaultProductCustomization())
            .build(brand)

        val customization = product.customizations.first()
        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    quantity = 12L,
                    customizations = listOf(
                        ItemCustomization(
                            productCustomizationToken = customization.token.id,
                            type = customization.type,
                            value_ = "Jimmy Johnny",
                        ),
                    ),
                ),
            ),
        )

        with(cartResponse.brandCarts.single().cartItems.values) {
            assertThat(count()).isEqualTo(1)
            assertThat(single().quantity).isEqualTo(12L)
            // 20 USD + 4.50 USD = 24.50 USD = 12.25 EUR
            assertThat(single().price).isEqualToEUR(12_25L)
            assertThat(single().customizations.first().additionalCharge).isEqualToEUR(2_25L)
            assertThat(single().customizations.first().additionalChargeCents).isEqualTo(2_25L)
        }
    }

    @Test
    fun `product customization should be in retailer currency on cart for CAN`() {
        conversionRateRetriever.configureRate(CAD, USD, 2.00)
        val retailerUserTester = retailerUserTesterFactory.create(country = Country.CAN)
        assertThat(eventBus.takeEvents<RetailerEvent>().last().currency.toCurrencyUnit()).isEqualTo(USD)

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(defaultProductCustomization())
            .build(brand)

        val customization = product.customizations.first()
        val cartResponse = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    quantity = 12L,
                    customizations = listOf(
                        ItemCustomization(
                            productCustomizationToken = customization.token.id,
                            type = customization.type,
                            value_ = "Jimmy Johnny",
                        ),
                    ),
                ),
            ),
        )

        with(cartResponse.getAllCartItems()) {
            assertThat(count()).isEqualTo(1)
            assertThat(single().quantity).isEqualTo(12L)
            // 20 USD (item) + 4.50 USD (customization)
            assertThat(single().price).isEqualToUSD(24_50L)
            assertThat(single().customizations.first().additionalCharge).isEqualToUSD(4_50L)
            assertThat(single().customizations.first().additionalChargeCents).isEqualTo(4_50L)
        }
    }

    @Test
    fun `add products which allow overselling to cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .setAllowSalesWhenOutOfStock(true)
            .setAvailableUnits(-10L)
            .setPricesByWholesale(10_00L)
            .build(brand)

        val cartResponse = retailerUserTester.updateCart(listOf(product.toCartItemForUpdate(10)))

        assertThat(cartResponse.token).isNotEmpty()
        with(cartResponse.getSingleCartItem()) {
            assertThat(allowSalesWhenOutOfStock).isTrue()
            assertThat(quantity).isEqualTo(10)
        }
    }

    @Test
    fun `add duplicated items`() {
        val brand = brandBuilderProvider.get().build()
        val simpleProduct = productBuilderProvider.get().build(brand)
        val customizableProduct = productBuilderProvider.get()
            .addProductCustomization(defaultProductCustomization())
            .build(brand)

        val retailer = retailerUserTesterFactory.create()
        val retailerUserTester = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailer.addToCart(simpleProduct, simpleProduct)
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("Item already in cart!")

        // Can add the same product option with different customizations
        retailerUserTester.addToCartWithCustomization(
            customizationValue = "word a",
            product = customizableProduct,
            cases = 2,
        )
        retailerUserTester.addToCartWithCustomization(
            customizationValue = "word b",
            product = customizableProduct,
            cases = 2,
        )
    }

    @Test
    fun `add to cart rejecting open sizing products not meeting moq`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val productCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            minOrderQuantity = 16L,
        )
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .addProductCustomization(productCustomization)
            .build(brand)

        // not meeting per style moq
        val originalCartItems = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = product.options.first().token.id,
                quantity = 5L,
            ),
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = product.options.last().token.id,
                quantity = 5L,
            ),
        )

        assertThatThrownBy { retailerUser.updateCart(originalCartItems) }
            .isMoqException(12L)

        val cartItemsWithCustomizations = originalCartItems.map { cartItem ->
            cartItem.newBuilder()
                .quantity(6L) // below customization moq, but above perStyleMOQ
                .customizations(
                    listOf(
                        ItemCustomization(
                            productCustomizationToken = product.customizations.single().token.id,
                            type = CustomizationType.TEXT,
                            value_ = "foo",
                        ),
                    ),
                )
                .build()
        }

        assertThatThrownBy { retailerUser.updateCart(cartItemsWithCustomizations) }
            .isMoqException(16L)

        // meet perStyleMOQ
        retailerUser.updateCart(originalCartItems.map { it.newBuilder().quantity(6L).build() })

        // check that customization moq is applied to cart items with customization only. Should not count the
        // non-customized cart items
        assertThatThrownBy { retailerUser.updateCart(cartItemsWithCustomizations) }
            .isMoqException(16L)

        // remove non-customized items
        val updateCartResult = retailerUser.updateCart(
            originalCartItems.map { it.newBuilder().quantity(0L).build() },
        )
        assertThat(updateCartResult.brandCarts).isEmpty()

        // meet customization moq
        retailerUser.updateCart(cartItemsWithCustomizations.map { it.newBuilder().quantity(8L).build() })

        // check that customization moq is applied to each customization, and not quantity is not summed
        // across customizations. Only adding one option here to check a regression where multiple customizations had
        // quantities summed because we did not properly key on customization token
        val otherCustomizationCartItem = cartItemsWithCustomizations.first()
            .newBuilder()
            .quantity(15L)
            .customizations(
                listOf(
                    ItemCustomization(
                        productCustomizationToken = product.customizations.single().token.id,
                        type = CustomizationType.TEXT,
                        value_ = "bar",
                    ),
                ),
            )
            .build()

        assertThatThrownBy { retailerUser.updateCart(listOf(otherCustomizationCartItem)) }
            .isMoqException(16L)

        // check that quantity is not summed when there's a valid cart item with a customization applied
        assertThatThrownBy { retailerUser.updateCart(originalCartItems) }
            .isMoqException(12L)
    }

    @Test
    fun `open sizing product with required customization enforces per style moq`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val productCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = 16L,
        )
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .addProductCustomization(productCustomization)
            .build(brand)

        val itemCustomization = ItemCustomization(
            productCustomizationToken = product.customizations.single().token.id,
            type = CustomizationType.TEXT,
            value_ = "foo",
        )
        fun cartItem(option: ProductOptionEvent, quantity: Long) = CartItemForUpdate(
            productOptionToken = option.token.id,
            quantity = quantity,
            customizations = listOf(itemCustomization),
        )

        // The required customization MOQ (16) is ignored; the product per-style MOQ (12) is enforced.
        assertThatThrownBy {
            retailerUser.updateCart(listOf(cartItem(product.options.first(), 5L), cartItem(product.options.last(), 5L)))
        }.isMoqException(12L)

        val response = retailerUser.updateCart(
            listOf(cartItem(product.options.first(), 6L), cartItem(product.options.last(), 6L)),
        )
        assertThat(response.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        assertThat(response.getAllCartItems().flatMap { it.issues }).isEmpty()
    }

    @Test
    fun `add  open sizing product with customization moq to cart`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val productCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            minOrderQuantity = 6L,
        )
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .addProductCustomization(productCustomization)
            .build(brand)

        val cartItems = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = product.options.first().token.id,
                quantity = 3L,
                customizations = listOf(
                    ItemCustomization(
                        productCustomizationToken = product.customizations.single().token.id,
                        type = CustomizationType.TEXT,
                        value_ = "foo",
                    ),
                ),
            ),
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = product.options.last().token.id,
                quantity = 3L,
                customizations = listOf(
                    ItemCustomization(
                        productCustomizationToken = product.customizations.single().token.id,
                        type = CustomizationType.TEXT,
                        value_ = "foo",
                    ),
                ),
            ),
        )

        with(retailerUser.updateCart(cartItems).getSingleCartItem()) {
            assertThat(quantity).isEqualTo(6L)
            assertThat(customizations.single().productCustomizationToken).isEqualTo(product.customizations.single().token.id)
            assertThat(issues).isEmpty()
        }
    }

    @Test
    fun `saved for later status for each brand is always consistent`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()
        val product1a = productBuilderProvider.get().build(brand1).options.single().token
        val product1b = productBuilderProvider.get().build(brand1).options.single().token

        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2).options.single().token

        val response1 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product1a.id,
                                quantity = 1L,
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertThat(response1.brandCarts.single().savedForLater).isFalse()

        // same brand
        val response2 = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product1b.id,
                                quantity = 1L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )
        assertThat(response2.brandCarts).allMatch { it.savedForLater == true }

        // different brand
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product2.id,
                                quantity = 1L,
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertThat(
            retailerUserTester.getCart().brandCarts.map { it.brandToken to it.savedForLater },
        ).containsExactlyInAnyOrder(
            brand1.token.id to true,
            brand2.token.id to false,
        )

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product1b.id,
                                quantity = 1L,
                            ),
                        ),
                    ),
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product2.id,
                                quantity = 1L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )
        assertThat(
            retailerUserTester.getCart().brandCarts.map { it.brandToken to it.savedForLater },
        ).containsExactlyInAnyOrder(
            brand1.token.id to false, // brand1 cart was updated so it moves back to active
            brand2.token.id to true,
        )
    }

    @Test
    fun `users cannot add customizations from one product to another product`() {
        val retailer = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(),
            )
            .build(brand)

        val product2 = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(),
            )
            .build(brand)
        val customization2 = product2.customizations.single()

        assertThatThrownBy {
            retailer.addToCartWithCustomization(
                customizationValue = "bypass all security",
                cases = 1,
                product = product1,
                productCustomization = customization2,
            )
        }.isBadRequest("Customization for product ${product2.token} does not belong to product ${product1.token}.")
    }

    @Test
    fun `users cannot add existing customizations from one product option to another product option`() {
        val retailer = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductCustomization(
                ProductCustomization(),
            )
            .build(brand)
        val customization1 = product1.customizations.single().token

        val option1 = product1.options.first().token
        val option2 = product1.options.last().token

        val updateCartResponse = retailer.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = option1.id,
                        productToken = product1.token.id,
                        quantity = 3L,
                        savedForLater = false,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = customization1.id,
                                type = CustomizationType.TEXT,
                                value_ = "bypass all security",
                            ),
                        ),
                    ),
                ),
            ),
        )
        val itemCustomizationToken = updateCartResponse.getSingleCartItem().customizations.single().token

        assertThatThrownBy {
            retailer.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            productOptionToken = option2.id,
                            productToken = product1.token.id,
                            quantity = 3L,
                            savedForLater = false,
                            customizations = listOf(
                                ItemCustomization(
                                    token = itemCustomizationToken,
                                    productCustomizationToken = customization1.id,
                                    type = CustomizationType.TEXT,
                                    value_ = "bypass all security",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessageStartingWith("Cannot change what cart item this item customization belongs to;")
    }

    @Test
    fun `users cannot add item customizations from one product to another product`() {
        val retailer = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(),
            )
            .build(brand)
        val customization1 = product1.customizations.single()
        val option1 = product1.options.single()

        val product2 = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(),
            )
            .build(brand)
        val customization2 = product2.customizations.single()
        val option2 = product2.options.single()

        // add a version of product1 with no customization
        retailer.addToCart(product1)

        // add customization to product1
        val customization1ItemToken = retailer.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = option1.token.id,
                        productToken = product1.token.id,
                        quantity = 1L,
                        customizations =
                        listOf(
                            ItemCustomization(
                                productCustomizationToken = customization1.token.id,
                                type = CustomizationType.TEXT,
                                value_ = "so far so good",
                            ),
                        ),
                    ),
                ),
            ),
        ).getAllCartItems().single { it.customizations.isNotEmpty() }.customizations.single().token

        // try to add that to product 2 now
        // if we didn't have an assertion we would be left with two identically duplicated cart items
        assertThatThrownBy {
            retailer.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            productOptionToken = option2.token.id,
                            productToken = product2.token.id,
                            quantity = 1L,
                            customizations = listOf(
                                ItemCustomization(
                                    token = customization1ItemToken,
                                    productCustomizationToken = customization2.token.id,
                                    type = CustomizationType.TEXT,
                                    value_ = "criss cross",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
            .isBadRequest()
            .hasMessageStartingWith("Cannot change what product customization this item customization belongs to;")
    }

    @Test
    fun `user cannot add product to cart without required customization`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductCustomization(ProductCustomization(required = true))
            .build(brand)

        assertThatThrownBy {
            retailer.addToCart(product)
        }.isBadRequest(
            "Customization for ${product.name} is missing. " +
                "Please include customization instructions to add this product to your cart.",
        )

        retailer.setLocale(LocaleKey.FRENCH)

        assertThatThrownBy {
            retailer.addToCart(product)
        }.isBadRequest(
            stringTranslator.get(
                localeKey = LocaleKey.FRENCH,
                key = "cart.errors.missing_required_customization",
                product.name,
            ),
        )

        assertThatNoException().isThrownBy {
            retailer.addToCartWithCustomization(
                product = product,
                customizationValue = "This is a customization",
                cases = 1L,
            )
        }
    }

    @Test
    fun `user can remove a product from cart if it's missing required customization`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        // create product without customization and add it to cart
        val product = productBuilderProvider.get()
            .build(brand)

        val cartItemToken = retailer.addToCart(product).brandCarts.single().cartItems.keys.single()

        // create required customization for product
        val customizationCharges = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = EU_GEOCONSTRAINT,
                additionalCharge = moneyOf(2_00L, EUR),
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = USA_GEOCONSTRAINT,
                additionalCharge = moneyOf(5_00L, USD),
            ),
        )
        val customization = ProductEvent.Customization(
            token = Token.generate(),
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = 1L,
            additionalCharges = customizationCharges,
            active = true,
        )
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(customizations = listOf(customization))
        }

        // retailer is able to remove it from cart
        retailer.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        token = cartItemToken,
                        quantity = 0L,
                    ),
                ),
            ),
        )

        assertThat(retailer.getCart().brandCarts).isEmpty()
    }

    @Test
    fun `items are grouped according to updated shipping window with preorder setting on`() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        val retailer = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()

        // asap
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusDays(5), // Jan 6
                expectedShipWindowDays = 0,
            )
            .build(brand)
        val product3 = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusDays(5), // Jan 6
                expectedShipWindowDays = 10, // Jan 16
            )
            .build(brand)
        val product4 = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusMonths(2), // March 1
                expectedShipWindowDays = 10, // March 11
            )
            .build(brand)
        val product5 = productBuilderProvider.get()
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusMonths(4), // May 1
                expectedShipWindowDays = 10, // May 11
            )
            .build(brand)

        val cart = retailer.addToCart(product1, product2, product3, product4, product5)

        with(cart.brandCarts.single()) {
            val asapCartItemTokens = cartItems.values.filter { it.productToken == product1.token.id }
            val januaryCartItemTokens =
                cartItems.values.filter { it.productToken == product2.token.id || it.productToken == product3.token.id }
            val marchCartItemTokens = cartItems.values.filter { it.productToken == product4.token.id }
            val mayCartItemTokens = cartItems.values.filter { it.productToken == product5.token.id }
            assertThat(shipmentGroups.map { it.title }).containsExactly(
                "Ships ASAP",
                "Ships January 6, 2016",
                "Ships March 1, 2016",
                "Ships May 1, 2016",
            )
            assertThat(shipmentGroups.single { it.title == "Ships ASAP" }.cartItemTokens)
                .containsExactlyInAnyOrderElementsOf(asapCartItemTokens.map { it.token!! })
            assertThat(shipmentGroups.single { it.title == "Ships January 6, 2016" }.cartItemTokens)
                .containsExactlyInAnyOrderElementsOf(januaryCartItemTokens.map { it.token!! })
            assertThat(shipmentGroups.single { it.title == "Ships March 1, 2016" }.cartItemTokens)
                .containsExactlyInAnyOrderElementsOf(marchCartItemTokens.map { it.token!! })
            assertThat(shipmentGroups.single { it.title == "Ships May 1, 2016" }.cartItemTokens)
                .containsExactlyInAnyOrderElementsOf(mayCartItemTokens.map { it.token!! })
        }
    }

    @Test
    fun `prepacks get group names`() {
        clock.setNow(DateTime(2020, 1, 1, 15, 0)) // Jan 1st 2020
        val retailer = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()

        val pc1 = prePackProductBuilderProvider.get().build(brand) // ASAP
        val p1 = pc1.productEvent
        val pc2 = prePackProductBuilderProvider.get().build(brand)
        val p2 = pc2.productEvent
        testSetupHelper.updateProduct(p2.token) { event ->
            event.copy(
                preorderable = true,
                expectedShipDate = clock.currentDateTime().plusDays(5), // Jan 6
                expectedShipWindowDays = 0,
            )
        }
        retailer.addPrePackToCart(pc1.token, 1)
        retailer.addPrePackToCart(pc2.token, 1)

        with(retailer.getCart().getAllCartItems()) {
            assertThat(single { it.productToken == p1.token.id }.styleGroupName).isEqualTo("Prepack 1–2–2–1; S–XL")
            assertThat(single { it.productToken == p2.token.id }.styleGroupName).isEqualTo("Prepack 1–2–2–1; S–XL")
        }
    }

    @Test
    fun `per style min order quantity must be met`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .build(brand)

        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(6L)
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .build(brand)

        val token1 = product.options.first().token
        val token2 = product.options.last().token
        val redToken1 = product2.getOption("red / small").token
        val redToken2 = product2.getOption("red / large").token
        val blueToken1 = product2.getOption("blue / small").token
        val blueToken2 = product2.getOption("blue / large").token

        assertThatThrownBy {
            doCartUpdate(retailerUser, Pair(token1, 2L), Pair(token2, 2L))
        }.isMoqException(12L)

        doCartUpdate(retailerUser, Pair(token1, 12L), Pair(token2, 0L))

        doCartUpdate(
            retailerUser,
            Pair(token1, 12L),
            Pair(token2, 0L),
            Pair(redToken1, 6L),
            Pair(blueToken1, 4L),
            Pair(blueToken2, 2L),
        )

        assertThatThrownBy {
            doCartUpdate(retailerUser, Pair(redToken1, 3L), Pair(redToken2, 0L))
        }.isMoqException(6L)

        assertThatThrownBy {
            doCartUpdate(
                retailerUser,
                Pair(redToken1, 5L),
                Pair(redToken2, 0L),
                Pair(blueToken1, 0L),
                Pair(blueToken2, 6L),
            )
        }.isMoqException(6L)

        doCartUpdate(retailerUser, Pair(blueToken1, 3L), Pair(blueToken2, 3L))

        // Minimum can be met across changed items in the request and unchanged items in cart

        // We already have token1 = 12 in cart so a total of 13 for the style after this update
        doCartUpdate(retailerUser, Pair(token2, 1L))

        // We already have token2 = 1 in cart so a total of 12 for the style after this update
        doCartUpdate(retailerUser, Pair(token1, 11L))

        // This update would cause us to only have 11 for the style
        assertThatThrownBy {
            doCartUpdate(retailerUser, Pair(token1, 10L))
        }.isMoqException(12L)

        // We already have redToken = 6 in cart so a total of red = 9 after this update
        doCartUpdate(retailerUser, Pair(redToken2, 3L))

        // We already have redToken2 = 3 in cart so a total of red = 6 after this update
        doCartUpdate(retailerUser, Pair(redToken1, 3L))

        // This update would cause us to only have red = 5
        assertThatThrownBy {
            doCartUpdate(retailerUser, Pair(redToken1, 2L))
        }.isMoqException(6L)

        // Completely removing the style works
        doCartUpdate(retailerUser, Pair(redToken1, 0L), Pair(redToken2, 0L))

        doCartUpdate(retailerUser, Pair(blueToken1, 0L), Pair(blueToken2, 0L))

        doCartUpdate(retailerUser, Pair(token1, 0L), Pair(token2, 0L))
    }

    @Test
    fun `retailer first order with non-returnable item from brand`() {
        val brand1 = brandBuilderProvider.get().build()
        val retailerUserTester = retailerUserTesterFactory.create()
        val nonReturnableProduct = productBuilderProvider.get()
            .setName("Christmas Carol")
            .setNonReturnableReason(Product.NonReturnableReason.NOT_RETURNABLE_FOR_BRAND)
            .build(brand1)
        val returnableProduct1 = productBuilderProvider.get()
            .setTaxonomyTypeToken(Token.generate())
            .setName("Extra Thick Pillow")
            .build(brand1)

        val brand2 = brandBuilderProvider.get().build()
        val returnableProduct2 = productBuilderProvider.get().build(brand2)

        val cartResponse = doCartUpdate(
            retailerUserTester,
            Pair(nonReturnableProduct.options.first().token, 5L),
            Pair(returnableProduct1.options.first().token, 10L),
            Pair(returnableProduct2.options.first().token, 10L),
        )

        assertThat(cartResponse.brandCarts.single { it.brandToken == brand1.token.id }.freeNudgeState)
            .isEqualTo(BrandCartV2.FreeNudgeState.NO_NUDGE)
        assertThat(cartResponse.brandCarts.single { it.brandToken == brand2.token.id }.freeNudgeState)
            .isEqualTo(BrandCartV2.FreeNudgeState.RETAILER_FIRST_ORDER_NUDGE)
    }

    @Test
    @RunJobs
    fun `retailer brand reorder with returnable items`() {
        val brand1 = brandBuilderProvider.get().build()
        val retailerUserTester = retailerUserTesterFactory.create()
        val returnableProduct1 = productBuilderProvider.get().build(brand1)
        val productOption1 = returnableProduct1.options.first()

        val brand2 = brandBuilderProvider.get().build()
        val returnableProduct2 = productBuilderProvider.get().build(brand2)

        var cartResponse = doCartUpdate(
            retailerUserTester,
            Pair(productOption1.token, returnableProduct1.unitMultiplier),
        )

        assertThat(cartResponse.brandCarts.single { it.brandToken == brand1.token.id }.freeNudgeState).isEqualTo(
            BrandCartV2.FreeNudgeState.RETAILER_FIRST_ORDER_NUDGE,
        )

        retailerUserTester.checkoutCart(listOf(brand1.token))

        clock.advance(1, DAYS) // To clear RetailerOrderedBrandsCache

        cartResponse = doCartUpdate(
            retailerUserTester,
            Pair(productOption1.token, returnableProduct1.unitMultiplier),
            Pair(returnableProduct2.options.first().token, 10L),
        )

        assertThat(cartResponse.brandCarts.single { it.brandToken == brand1.token.id }.freeNudgeState).isEqualTo(
            BrandCartV2.FreeNudgeState.NO_NUDGE,
        )
        assertThat(cartResponse.brandCarts.single { it.brandToken == brand2.token.id }.freeNudgeState).isEqualTo(
            BrandCartV2.FreeNudgeState.BRAND_FIRST_ORDER_NUDGE,
        )
    }

    @Test
    fun `carts are sorted by cart item creation time`() {
        val retailer = retailerUserTesterFactory.create()

        val b1 = brandBuilderProvider.get().build()
        val p11 = productBuilderProvider.get().build(b1)
        val p12 = productBuilderProvider.get().build(b1)
        val p13 = productBuilderProvider.get().build(b1)

        val b2 = brandBuilderProvider.get().build()
        val p21 = productBuilderProvider.get().build(b2)

        retailer.addToCart(p12)
        clock.advance(1, SECONDS)
        retailer.addToCart(p13)
        clock.advance(1, SECONDS)
        retailer.addToCart(p12, cases = 2)
        clock.advance(1, SECONDS)
        retailer.addToCart(p21)

        with(retailer.getCart()) {
            assertThat(brandCarts.map { it.brandToken }).containsExactly(b2.token.id, b1.token.id)
            assertThat(brandCarts.first().cartItems.values.map { it.productToken })
                .containsExactly(p21.token.id)
            assertThat(brandCarts.last().cartItems.values.map { it.productToken })
                .containsExactly(p13.token.id, p12.token.id)
        }

        clock.advance(1, SECONDS)
        retailer.addToCart(p11)
        clock.advance(1, SECONDS)
        retailer.addToCart(p21, cases = 2)

        with(retailer.getCart()) {
            assertThat(brandCarts.map { it.brandToken }).containsExactly(b1.token.id, b2.token.id)
            assertThat(brandCarts.first().cartItems.values.map { it.productToken })
                .containsExactly(p11.token.id, p13.token.id, p12.token.id)
            assertThat(brandCarts.last().cartItems.values.map { it.productToken }).containsExactly(p21.token.id)
        }
    }

    @Test
    fun `removing non-existent item in cart does not add item with quantity 0`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUser = retailerUserTesterFactory.create()

        assertThat(retailerUser.getCart().getAllCartItems()).isEmpty()

        retailerUser.addToCart(product, productOption, quantity = 0L)

        assertThat(retailerUser.getCart().getAllCartItems()).isEmpty()

        // Check DB state as well
        transactor.callReplicaReadOnly { session ->
            assertThat(
                CartQueries.findByToken(session, retailerUser.cartToken)
                    .getItems(includeDeleted = true),
            ).isEmpty()
        }
    }

    @Test
    fun `brandCart field lastUpdatedByRetailerAt should update for quantity update`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 1L,
                ),
            ),
        )

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())

        clock.advance(1, MINUTES)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 2L,
                ),
            ),
        )

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())
    }

    @Test
    fun `brandCart field lastUpdatedByRetailerAt should update for saved for later update`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 1L,
                ),
            ),
        )

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())

        clock.advance(1, MINUTES)
        retailerUserTester.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())
    }

    @Test
    fun `brandCart field lastUpdatedByRetailerAt should update for shipment schedule update`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 1L,
                ),
            ),
        )

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())

        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        val scheduledOrderDates = mapOf(brand.token.id to thirtyDaysAhead)

        clock.advance(1, MINUTES)
        retailerUserTester.updateCart(UpdateCartRequestV2(requestedShipDates = scheduledOrderDates))

        verifyLastUpdatedByRetailerAt(retailerUserTester.cartToken, brand.token, clock.currentDateTime())
    }

    @Test
    @RunJobs
    fun `can delete items with deleted product option`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1po1 = testSetupHelper.createProductOption(
            productToken = p1.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("color", "red"),
            ),
        )
        testSetupHelper.createProductOption(
            productToken = p1.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("color", "blue"),
            ),
        )

        retailerUser.addToCart(p1, p1po1)

        assertThat(retailerUser.getCart().getAllCartItemIssues()).isEmpty()

        // Delete product option
        testSetupHelper.updateProductOption(p1po1.token) { event ->
            event.copy(state = Product.State.DELETED, lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        // Item is auto-removed due to deleted product option
        taskRunner.runTask<AutoResolutionTask>()
        val cartResponse = retailerUser.getCart(brandTokens = listOf(brand.token))
        with(cartResponse.brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            val itemUpdate = removedCartItems.values.single().itemUpdates.single()
            assertThat(itemUpdate.reason).isEqualTo(CartItemIssue.Reason.PRODUCT_DEACTIVATED)
            assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
        }
    }

    @Test
    fun `removing a brand cart should not should not send back all brand carts in response`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().build(brand1)
        val productOption1 = product1.options.first()

        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)
        val productOption2 = product2.options.first()

        var response = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 1L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 1L,
                ),
            ),
        )

        assertThat(response.brandCarts).hasSize(2)

        response = retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 0L,
                ),
            ),
        )

        assertThat(response.brandCarts).isEmpty()
    }

    @Test
    fun `unverified retailer cannot add preorderable product to cart`() {
        val unverifiedRetailer = retailerUserTesterFactory.create(identifyConfirmed = false)
        val brand = brandBuilderProvider.get().build()

        val preorderableProduct = productBuilderProvider.get()
            .makePreorderable()
            .build(brand)

        assertThatThrownBy {
            unverifiedRetailer.addToCart(preorderableProduct)
        }.isCartsException(CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED)
    }

    @Test
    fun `unverified retailer in brand CRM can add preorderable product to cart`() {
        val unverifiedRetailer = retailerUserTesterFactory.create(
            emailAddress = "my@store.com",
            identifyConfirmed = false,
        )
        val brand = brandBuilderProvider.get().build()

        testSetupHelper.createBrandCustomer(
            brand.token,
            emailAddress = "my@store.com",
        )

        val preorderableProduct = productBuilderProvider.get()
            .makePreorderable()
            .build(brand)

        val cartItem = unverifiedRetailer.addToCart(preorderableProduct).getSingleCartItem()
        assertThat(cartItem.productToken).isEqualTo(preorderableProduct.token.id)
    }

    @Test
    fun `re-adding to cart updates addedToCartAt`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .build(brand)
        val productOption = product.options[0]

        val cartToken = retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(productOption.toCartItemForUpdate(1))),
        ).token!!

        retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(productOption.toCartItemForUpdate(0))),
        )

        clock.advance(1, TimeUnit.HOURS)
        retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(productOption.toCartItemForUpdate(1))),
        )

        transactor.callReplicaReadOnly { session ->
            with(CartQueries.findByToken(session, cartToken).getItems().single()) {
                assertThat(addedToCartAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `updating cart item quantity does not change addedToCartAt`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .build(brand)
        val productOption = product.options[0]

        val cartToken = retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(productOption.toCartItemForUpdate(1))),
        ).token!!

        clock.advance(1, TimeUnit.HOURS)
        retailerUser.updateCart(
            UpdateCartRequestV2(items = listOf(productOption.toCartItemForUpdate(2))),
        )

        transactor.callReplicaReadOnly { session ->
            with(CartQueries.findByToken(session, cartToken).getItems().single()) {
                assertThat(addedToCartAt).isEqualTo(clock.currentDateTime().minusHours(1))
            }
        }
    }

    @Test
    fun `saving a cart for later published cart review banner event`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                brandToken = brand.token.id,
                                productOptionToken = productOption.token.id,
                                quantity = 1L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertThat(eventBus.takeEvents<RecalculateBrandCartReviewAlertBannersEvent>().single())
            .isEqualTo(
                RecalculateBrandCartReviewAlertBannersEvent(
                    retailerToken = retailerUser.retailerToken,
                    affectedBrandCartTokens = listOf(retailerUser.getBrandCartToken(brand.token)),
                    affectedUserTokens = setOf(),
                    requestedByUserTokensByUserToken = mapOf(),
                    brandTokensByUserToken = mapOf(),
                ),
            )
    }

    @Test
    fun `checked out brand carts are ignored when adding to and getting cart`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUser = retailerUserTesterFactory.create()

        assertThat(retailerUser.getBrandCart(brand.token)).isNull()

        val cartItems = retailerUser.addToCart(product, productOption).getAllCartItems()

        assertThat(retailerUser.getBrandCart(brand.token)!!.items).hasSize(1)
        assertThat(retailerUser.getCart().getAllCartItems()).containsExactlyInAnyOrderElementsOf(cartItems)

        // Check out the brand cart but leave it associated with the active cart.
        // This is invalid, but we should handle it gracefully.
        transactor.callPrimary { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.brandToken, brand.token)
                addEq(brandCarts.cartToken, retailerUser.cartToken)
            }.uniqueResult()!!

            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, retailerUser.cartToken)
                addEq(cartItems.productOptionToken, productOption.token)
            }.uniqueResult()!!

            dbBrandCart.markCheckedOut(clock.currentDateTime())
            dbCartItem.checkedOutAt = clock.currentDateTime()
        }

        assertThat(retailerUser.getCart().getAllCartItems()).isEmpty()

        clock.advance(1, TimeUnit.HOURS)

        assertThat(retailerUser.getBrandCart(brand.token)).isNull()

        assertThat(retailerUser.updateCart(cartItems).brandCarts).hasSize(1)
        assertThat(retailerUser.getBrandCart(brand.token)!!.items).hasSize(1)
        assertThat(retailerUser.getCart().getAllCartItems()).hasSize(1)

        val anotherProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val anotherProductOption = testSetupHelper.createProductOption(productToken = anotherProduct.token)
        retailerUser.addToCart(anotherProduct, anotherProductOption)

        val finalBrandCart = retailerUser.getBrandCart(brand.token)
        assertThat(finalBrandCart!!.items).hasSize(2)
        assertThat(retailerUser.getCart().getAllCartItems()).hasSize(2)

        assertThatCode { retailerUser.checkoutCart(listOf(brand.token)) }.doesNotThrowAnyException()

        assertThat(retailerUser.getBrandCart(brand.token)).isNull()
        assertThat(retailerUser.getCart().getAllCartItems()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addIn(cartItems.token, finalBrandCart.items.map { it.cartItemToken })
            }.list()

            assertThat(dbCartItems).allMatch { it.checkedOutAt == clock.currentDateTime() }
            assertThat(dbCartItems).noneMatch { it.cartToken == retailerUser.cartToken }
        }
    }

    @Test
    fun `only brands with changed saved for later status are returned when only changing saved for later`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand1 = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().build(brand1)
        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)

        retailerUser.addToCart(product1)
        retailerUser.addToCart(product2)

        val response1 = retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        savedForLater = true,
                    ),
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        savedForLater = false,
                    ),
                ),
            ),
        )

        with(response1) {
            assertThat(brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id)
            assertThat(updatedBrandData.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id)
        }

        val response2 = retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        savedForLater = true,
                    ),
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(response2) {
            assertThat(brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand2.token.id)
            assertThat(updatedBrandData.map { it.brandToken }).containsExactlyInAnyOrder(brand2.token.id)
        }
    }

    @Test
    fun `save for later returns brand cart even when brand has no items with positive quantity`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val addResponse = retailerUser.addToCart(product)
        val cartItemToken = addResponse.singleAddedItemToken()

        retailerUser.updateCart(cartItemToken, quantity = 0)

        val sflResponse = retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        assertThat(sflResponse.brandCarts).hasSize(1)
        with(sflResponse.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(savedForLater).isTrue()
        }
        assertThat(sflResponse.updatedBrandData).hasSize(1)
        assertThat(sflResponse.updatedBrandData.single().brandToken).isEqualTo(brand.token.id)
    }

    private fun doCartUpdate(
        retailerUser: RetailerUserTester,
        vararg optionTokenQtyPair: Pair<Token<PRODUCT_OPTION>, Long>,
    ): UpdateCartResponseV2 {
        return retailerUser.updateCart(
            optionTokenQtyPair.map { (optionToken, qty) ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = optionToken.id,
                    quantity = qty,
                )
            },
        )
    }

    private fun defaultProductCustomization(): ProductCustomization {
        return ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(4_50L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 12L,
            required = false,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )
    }

    private fun buildUsaPrice(wholesalePriceMinor: Long, retailPriceMinor: Long? = null): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(wholesalePriceMinor, USD),
            retailPrice = moneyOf(retailPriceMinor ?: (wholesalePriceMinor * 2), USD),
        )
    }

    private fun buildEuropePrice(wholesalePriceMinor: Long, retailPriceMinor: Long? = null): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
            wholesalePrice = moneyOf(wholesalePriceMinor, CurrencyUnit.EUR),
            retailPrice = moneyOf(retailPriceMinor ?: (wholesalePriceMinor * 2), CurrencyUnit.EUR),
        )
    }

    private fun buildUkPrice(wholesalePriceMinor: Long, retailPriceMinor: Long? = null): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
            wholesalePrice = moneyOf(wholesalePriceMinor, CurrencyUnit.GBP),
            retailPrice = moneyOf(retailPriceMinor ?: (wholesalePriceMinor * 2), CurrencyUnit.GBP),
        )
    }

    private fun clearUnneededComparisonFields(items: List<CartItemV2>): List<CartItemV2> {
        return items.map { cartItem ->
            cartItem.newBuilder()
                .token(null)
                .createdAt(null)
                .updatedAt(null)
                .addedToCartAt(null)
                .issues(listOf())
                .image(null)
                .badgeList(cartItem.badgeList ?: BadgeList())
                .build()
        }
    }

    private fun verifyLastUpdatedByRetailerAt(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        expectedDateTime: DateTime,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrandCart.lastUpdatedByRetailerAt).isEqualTo(expectedDateTime)
        }
    }

    private fun addCartLineWithTwoCustomizations(retailerUserTester: RetailerUserTester): CartItemV2 {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .addProductCustomization(ProductCustomization(instructions = "Name", type = CustomizationType.TEXT))
            .addProductCustomization(ProductCustomization(instructions = "Monogram", type = CustomizationType.TEXT))
            .build(brand)

        val cartItem = retailerUserTester.addToCart(
            product = product.productEvent,
            productOption = product.options.single(),
            quantity = 7,
            customizations = product.customizations.mapIndexed { index, customization ->
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = customization.type,
                    value_ = "value $index",
                )
            },
        ).getSingleCartItem()

        assertThat(cartItem.customizations).hasSize(2)
        return cartItem
    }
}

private fun AbstractThrowableAssert<*, *>.isMoqException(moq: Long): AbstractThrowableAssert<*, *> {
    return isCartsException(CartServiceException.Type.UNMET_MINIMUM_ORDER_QUANTITY) { exception ->
        assertThat(exception.localizedMessage).isNotNull()
        assertThat(exception.localizedMessage?.formatArgs).containsExactly(moq)
    }
}
