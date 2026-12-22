package com.faire.carts.actions

import com.faire.address.Country.CAN
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isNotFound
import com.faire.brand.promos.resolvedDiscountAmounts
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.carts.test.toCartItemForUpdate
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.READY_FOR_CHECKOUT
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.Type.OPEN_SIZING
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartProductFeaturesTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `retailers fetch an item for an open-sizing product`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val testerPrice = moneyOf(1_00, USD)
        val optionPrices = listOf(
            ProductOption.Price(
                geoConstraint = USA_GEOCONSTRAINT,
                wholesalePrice = moneyOf(20_00L, USD),
                retailPrice = moneyOf(40_00L, USD),
            ),
            ProductOption.Price(
                geoConstraint = CAN_GEOCONSTRAINT,
                wholesalePrice = moneyOf(25_00L, CAD),
                retailPrice = moneyOf(50_00L, CAD),
            ),
        )

        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            perStyleMinOrderQuantity = 12L,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0,
                    country = USA,
                    countryGroup = null,
                    testerPrice = testerPrice,
                ),
            ),
        )
        val sOption = testSetupHelper.createProductOption(
            product.token,
            prices = optionPrices,
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "red", styleGroupName = "small")),
            productVariations = redInSize("small"),
            sizeIndex = 0,
        )
        val mOption = testSetupHelper.createProductOption(
            product.token,
            prices = optionPrices,
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "red", styleGroupName = "medium")),
            productVariations = redInSize("medium"),
            sizeIndex = 1,
        )
        val lOption = testSetupHelper.createProductOption(
            product.token,
            prices = optionPrices,
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "red", styleGroupName = "large")),
            productVariations = redInSize("large"),
            sizeIndex = 2,
        )
        val xlOption = testSetupHelper.createProductOption(
            product.token,
            prices = optionPrices,
            variationFieldsByLocale = mapOf(ENGLISH to VariationFields(styleName = "red", styleGroupName = "x-large")),
            productVariations = redInSize("x-large"),
            sizeIndex = 3,
        )

        // Add items in a random order on purpose

        retailerUser.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = lOption.token.id,
                    quantity = 14L,
                    includesTester = true,
                    testerPrice = testerPrice,
                ),
                CartItemV2(
                    productOptionToken = sOption.token.id,
                    quantity = 8L,
                    includesTester = true,
                    testerPrice = testerPrice,
                ),
            ),
        )

        retailerUser.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = mOption.token.id,
                    quantity = 12L,
                    includesTester = true,
                    testerPrice = testerPrice,
                ),
            ),
        )

        val cart = retailerUser.getCart()
        val cartItem = cart.getSingleCartItem()

        with(cart.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(shipmentGroups.single().cartItemTokens.single()).isEqualTo(cartItem.token)
        }

        with(cartItem) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(name).isEqualTo(product.name)
            assertThat(totalPrice).isEqualTo(moneyOf(683_00L, USD))
            assertThat(price).isEqualTo(moneyOf(20_09L, USD))
            assertThat(includesTester).isTrue()
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(type).isEqualTo(OPEN_SIZING)
            assertThat(issues).isEmpty()
            assertThat(styleGroupName).isEqualTo("(8) small, (12) medium, (14) large")
            assertThat(styleName).isEqualTo("red")
            assertThat(quantity).isEqualTo(34)
            assertThat(displayQuantity).isEqualTo(34)
            assertThat(associatedCartItemTokens).hasSize(2)
        }

        // Update retailer's county, so cart items are stored in a different currency
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event -> event.copy(country = CAN) }

        retailerUser.updateCart(
            listOf(
                CartItemV2(
                    productOptionToken = xlOption.token.id,
                    quantity = 20L,
                    includesTester = true,
                    testerPrice = testerPrice,
                ),
            ),
        )

        val updatedCart = retailerUser.getCart()
        val updatedCartItem = updatedCart.getSingleCartItem()

        with(updatedCart.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(state).isEqualTo(READY_FOR_CHECKOUT)
            assertThat(shipmentGroups.single().cartItemTokens.single()).isEqualTo(updatedCartItem.token)
        }

        with(updatedCartItem) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(name).isEqualTo(product.name)
            // Original items are in USD, new item is in CAD
            // Original item total = 683 USD
            // New item total = 20 * 25 + 1 (tester) = 501 CAD / 1.3 = 385.38 USD
            assertThat(totalPrice).isEqualTo(moneyOf(1068_38L, USD))
            assertThat(price).isEqualTo(moneyOf(19_78, USD))
            assertThat(includesTester).isTrue()
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(type).isEqualTo(OPEN_SIZING)
            assertThat(issues).isEmpty()
            assertThat(styleGroupName).isEqualTo("(8) small, (12) medium, (14) large, (20) x-large")
            assertThat(styleName).isEqualTo("red")
            assertThat(quantity).isEqualTo(54)
            assertThat(displayQuantity).isEqualTo(54)
            assertThat(associatedCartItemTokens).hasSize(3)
        }
    }

    @Test
    fun `retailers can update their cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product1 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand1)
        val productOption1 = product1.options.first()

        val brand2 = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand2)
        val productOption2 = product2.options.first()

        val emptyCart = retailerUserTester.getCart()
        val cartToken = emptyCart.token!!.toToken<CART>()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isEqualTo(cartToken.id)

        with(retailerUserTester.updateCart(listOf(productOption1.toCartItemForUpdate(30)))) {
            assertThat(updatedBrandData.single().brandToken).isEqualTo(brand1.token.id)
            assertThat(updatedBrandData.single().updatedCartItemTokens)
                .containsExactlyElementsOf(brandCarts.single().cartItems.keys)
            assertThat(updatedBrandData.single().amountAdded!!.amountCents)
                .isEqualTo(productOption1.wholesalePriceCents!! * 30L)

            assertThat(brandCarts.map { it.brandToken }).containsExactly(brand1.token.id)
        }

        with(retailerUserTester.updateCart(listOf(productOption2.toCartItemForUpdate(20)))) {
            assertThat(updatedBrandData.single().brandToken).isEqualTo(brand2.token.id)
            assertThat(updatedBrandData.single().updatedCartItemTokens)
                .containsExactlyElementsOf(brandCarts.single { it.brandToken == brand2.token.id }.cartItems.keys)
            assertThat(updatedBrandData.single().amountAdded!!.amountCents)
                .isEqualTo(productOption2.wholesalePriceCents!! * 20L)

            assertThat(brandCarts.map { it.brandToken }).containsExactly(brand2.token.id)
        }

        with(
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(productOption1.toCartItemForUpdate(20)),
                ),
            ),
        ) {
            assertThat(updatedBrandData.single().brandToken).isEqualTo(brand1.token.id)
            assertThat(updatedBrandData.single().updatedCartItemTokens)
                .containsExactlyElementsOf(brandCarts.single { it.brandToken == brand1.token.id }.cartItems.keys)
            // We used to have 30 in the cart, then updated it to 20, so the amount added is negative
            assertThat(updatedBrandData.single().amountAdded!!.amountCents)
                .isEqualTo(productOption1.wholesalePriceCents!! * (20L - 30L))
        }

        assertThat(retailerUserTester.getCart().brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
    }

    @Test
    @RunJobs
    fun `get cart computes availableToShip fields and nudge state`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand)
        val preorderProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .makePreorderable()
            .build(brand)
        val productOption = product.options.first()
        val preorderProductOption = preorderProduct.options.first()

        val emptyCart = retailerUserTester.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOption.token.id,
                        quantity = 30L,
                    ),
                ),
            ),
        )

        with(retailerUserTester.getCart(brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(availableToShipTotal!!.amountCents).isEqualTo(300_00L)
            assertThat(freeNudgeState).isEqualTo(BrandCartV2.FreeNudgeState.RETAILER_FIRST_ORDER_NUDGE)
        }

        retailerUserTester.checkoutCart(listOf(brand.token))
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOption.token.id,
                        quantity = 30L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = preorderProductOption.token.id,
                        quantity = 30L,
                    ),
                ),
            ),
        )

        clock.advance(1L, TimeUnit.DAYS) // bust brandOrdered cache

        with(retailerUserTester.getCart(brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(availableToShipTotal!!.amountCents).isEqualTo(300_00L)
            assertThat(freeNudgeState).isEqualTo(BrandCartV2.FreeNudgeState.NO_NUDGE)
        }
    }

    @Test
    fun `product customization minimum order quantity is taken into account`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 6L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        // test customized min order quantity lower than regular product moq
        val product2 = productBuilderProvider.get()
            .setMinOrderQuantity(10L)
            .setUnitMultiplier(1L)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 5L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val product1customization = product1.customizations.first()
        val product2customization = product2.customizations.first()
        val cartItems = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product1.options.first().token.id,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = product1customization.token.id,
                                type = product1customization.type,
                                value_ = "Custom customization",
                            ),
                        ),
                        quantity = 10L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = product2.options.first().token.id,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = product2customization.token.id,
                                type = product2customization.type,
                                value_ = "Custom customization",
                            ),
                        ),
                        quantity = 10L,
                    ),
                ),
            ),
        ).getAllCartItems()

        // in both cases the customizationMOQ is used
        assertThat(cartItems.single { it.productToken == product1.token.id }.minOrderQuantity).isEqualTo(6L)
        assertThat(cartItems.single { it.productToken == product2.token.id }.minOrderQuantity).isEqualTo(5L)
    }

    @Test
    fun `product customization minimum order quantity isn't used for non customized products`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 6L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)

        val cartItem = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product1.options.first().token.id,
                        quantity = 10L,
                    ),
                ),
            ),
        ).getSingleCartItem()

        assertThat(cartItem.minOrderQuantity).isEqualTo(1)
    }

    @Test
    fun `tax information is computed correctly when applicable`() {
        val canadianRetailerUserTester = retailerUserTesterFactory.create(country = CAN)
        val ontarioBrand = brandBuilderProvider.get()
            .setBasedIn(CAN)
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(ontarioBrand)

        canadianRetailerUserTester.addToCart(product, cases = 30)

        with(canadianRetailerUserTester.getCart()) {
            assertThat(brandCarts.single().isInternational).isFalse()
        }
    }

    @Test
    fun `retailers can update cart using only cart item token`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val testerPrice = moneyOf(1_00, USD)
        val product = productBuilderProvider.get()
            .setTesterPrice(testerPrice)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 6L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productOption1 = product.options.first()
        val productOption2 = product.options[1]

        // Add a single product
        var cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOption1.token.id,
                        quantity = product.unitMultiplier,
                    ),
                ),
            ),
        )
        var cartItem = cartResponse.getSingleCartItem()
        with(cartItem) {
            assertThat(quantity).isEqualTo(product.unitMultiplier)
            assertThat(includesTester).isFalse()
        }

        // Update product to have tester
        cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        token = cartItem.token,
                        quantity = product.unitMultiplier,
                        testerPrice = testerPrice,
                        includesTester = true,
                    ),
                ),
            ),
        )
        cartItem = cartResponse.getSingleCartItem()
        with(cartItem) {
            assertThat(quantity).isEqualTo(product.unitMultiplier)
            assertThat(includesTester).isTrue()
            assertThat(this.testerPrice).isEqualTo(testerPrice)
        }

        // Add customized version of the product
        cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOption2.token.id,
                        quantity = product.unitMultiplier,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = product.customizations.single().token.id,
                                additionalCharge = moneyOf(5_00, USD),
                                type = CustomizationType.TEXT,
                                value_ = "Cart Customization",
                            ),
                        ),
                    ),
                ),
            ),
        )
        cartItem = cartResponse.brandCarts.single().cartItems.values.single {
            it.productOptionToken == productOption2.token.id
        }
        with(cartItem) {
            assertThat(quantity).isEqualTo(product.unitMultiplier)
            assertThat(includesTester).isFalse()

            val customization = customizations.single()
            assertThat(customization.productCustomizationToken).isEqualTo(product.customizations.single().token.id)
            assertThat(customization.type).isEqualTo(CustomizationType.TEXT)
            assertThat(customization.value_).isEqualTo("Cart Customization")
        }

        // Update customized version of the product
        cartResponse = retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        token = cartItem.token,
                        quantity = 2 * product.unitMultiplier,
                    ),
                ),
            ),
        )
        cartItem = cartResponse.brandCarts.single().cartItems.values.single {
            it.productOptionToken == productOption2.token.id
        }
        with(cartItem) {
            assertThat(quantity).isEqualTo(2 * product.unitMultiplier)
            assertThat(includesTester).isFalse()

            val customization = customizations.single()
            assertThat(customization.productCustomizationToken).isEqualTo(product.customizations.single().token.id)
            assertThat(customization.type).isEqualTo(CustomizationType.TEXT)
            assertThat(customization.value_).isEqualTo("Cart Customization")
        }

        // Attempting to update a cart item that does not exist throws not found exception
        assertThatThrownBy {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        CartItemForUpdate(
                            token = cartItem.token,
                            quantity = 2 * product.unitMultiplier,
                        ),
                    ),

                ),
                cartToken = "c_blah".toToken(),
            )
        }
            .isNotFound()
    }

    @Test
    fun `brand promotions show up in the cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand)
        val productOption = product.options.first()
        val promoCollection = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 50_00L,
                ),
            ),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30,
                ),
            ),
        )

        val brandCart = retailerUserTester.getCart(brandTokens = listOf(brand.token)).brandCarts.single()
        assertThat(brandCart.brandPromo).isEqualTo(brandCart.brandPromos.single())
        with(brandCart.brandPromo!!) {
            assertThat(freeShipping).isEqualTo(promoCollection.brandPromos.single().freeShipping)
            assertThat(token).isEqualTo(promoCollection.brandPromos.single().token.id)
            assertThat(code).isEqualTo(promoCollection.code)
            assertThat(minimumAmount?.amountCents).isEqualTo(promoCollection.brandPromos.single().minimumCents)
            assertThat(discountBps).isNull()
            assertThat(discountAmount)
                .isEqualTo(promoCollection.brandPromos.single().resolvedDiscountAmounts.single().discountAmount)
            assertThat(promotionValue).isEqualTo(moneyOf(-50_00L, USD))
        }
    }

    @Test
    fun `product promotions are calculated into item promo prices`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(10L)
            .build(brand)
        val productOption = product.options.first()

        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            type = BrandPromoCollection.Type.PRODUCT,
            endAt = clock.currentDateTime().plusDays(1),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    discountBps = 50_00L,
                ),
            ),
        )

        val cartToken = retailerUserTester.cartToken

        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30,
                ),
            ),
        )

        with(retailerUserTester.getCart(cartToken, listOf(brand.token))) {
            val totalPriceWithPromos = getSingleCartItem().totalPriceWithPromos!!

            assertThat(totalPriceWithPromos.originalItemPrice!!.amountCents).isEqualTo(300_00L)
            assertThat(totalPriceWithPromos.discountedItemPrice!!.amountCents).isEqualTo(150_00L)
            assertThat(totalPriceWithPromos.discountAmount!!.amountCents).isEqualTo(150_00L)
            assertThat(totalPriceWithPromos.discountBps).isEqualTo(50_00L)

            assertThat(getSingleCartItem().type).isEqualTo(CartItemV2.Type.SINGLE_PRODUCT)
        }
    }

    @Test
    fun `single product cart items contain correct SKUs`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val singleProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOptionVariant("color", "red")
            .build(brand)

        testSetupHelper.updateProductOption(singleProduct.options.single().token) { event ->
            event.copy(brandCode = "red-s-sku")
        }

        val singleProductWithNoSku = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brand)

        // Add single products
        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = singleProduct.options.single().token.id,
                    quantity = 1L,
                ),
            ),
        )

        retailerUserTester.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = singleProductWithNoSku.options.single().token.id,
                    quantity = 1L,
                ),
            ),
        )

        with(retailerUserTester.getCart().brandCarts.single()) {
            val cartItemsList = cartItems.values.toList()
            assertThat(cartItemsList.single { it.productToken == singleProduct.token.id }.brandCodes.single())
                .isEqualTo("red-s-sku")
            // SKUs are empty if none of the cart item's product options have SKUs
            assertThat(cartItemsList.single { it.productToken == singleProductWithNoSku.token.id }.brandCodes).isEmpty()
        }
    }

    @Test
    fun `prepack and open-sizing cart items contain correct SKUs`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val openSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XXS",
                brandCode = "xxsmall-os-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XS",
                brandCode = "small-os-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                brandCode = "small-os-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "M",
                brandCode = "medium-os-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "L",
                brandCode = " ",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "XL",
                brandCode = null,
            )
            .build(brand)

        val prepackProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                brandCode = "small-prepack-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "L",
                brandCode = "large-prepack-sku",
            )
            .build(brand)

        val duplicateSkuPrepackProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                brandCode = "same-prepack-sku",
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "L",
                brandCode = "same-prepack-sku",
            )
            .build(brand)

        val openSizingCartItems = listOf(
            CartItemV2(
                productOptionToken = openSizingProduct.options.first().token.id,
                quantity = 12L,
            ),
            CartItemV2(
                productOptionToken = openSizingProduct.options[1].token.id,
                quantity = 12L,
            ),
            CartItemV2(
                productOptionToken = openSizingProduct.options[2].token.id,
                quantity = 12L,
            ),
            // Skip medium size and add large
            CartItemV2(
                productOptionToken = openSizingProduct.options[4].token.id,
                quantity = 12L,
            ),
            CartItemV2(
                productOptionToken = openSizingProduct.options.last().token.id,
                quantity = 12L,
            ),
        )

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            prepackProduct.productEvent,
            prepackProduct.options.first(),
            prepackProduct.options.last(),
        )
        val duplicateSkuPrepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            duplicateSkuPrepackProduct.productEvent,
            duplicateSkuPrepackProduct.options.first(),
            duplicateSkuPrepackProduct.options.last(),
        )

        retailerUserTester.updateCart(openSizingCartItems)

        retailerUserTester.addPrePackToCart(prepack.token)

        retailerUserTester.addPrePackToCart(duplicateSkuPrepack.token)

        with(retailerUserTester.getCart().brandCarts.single()) {
            val cartItemsList = cartItems.values.toList()
            // Duplicate SKUs are filtered out
            assertThat(cartItemsList.single { it.productCollectionToken == duplicateSkuPrepack.token.id }.brandCodes)
                .containsExactly("same-prepack-sku")
            // All prepack option SKUs show up in cart
            assertThat(cartItemsList.single { it.productCollectionToken == prepack.token.id }.brandCodes)
                .containsExactlyInAnyOrder("small-prepack-sku", "large-prepack-sku")
            // Unselected options' SKUs in open-sizing don't show up, empty or null SKU doesn't show up,
            // and duplicate SKUs are filtered out
            assertThat(cartItemsList.single { it.productToken == openSizingProduct.token.id }.brandCodes)
                .containsExactlyInAnyOrder("xxsmall-os-sku", "small-os-sku")
        }
    }

    @Test
    fun `adding prepack to cart should not be blocked by per-style MOQ`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val openSizingPrepackProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "green")
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "L")
            .build(brand)

        // makes a 2-2 prepack using the first 2 options (red S + L)
        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            openSizingPrepackProduct.productEvent,
            openSizingPrepackProduct.getOptionByName("red / S"),
            openSizingPrepackProduct.getOptionByName("red / L"),
        )

        val openSizingCartItems = listOf(
            CartItemV2(
                brandToken = brand.token.id,
                productOptionToken = prepack.token.id,
                productToken = openSizingPrepackProduct.token.id,
                quantity = 1L, // total of 4 items - falls under per-style MOQ, but should be orderable because prepack
            ),
            CartItemV2(
                brandToken = brand.token.id,
                productOptionToken = openSizingPrepackProduct.getOptionByName("green / L").token.id,
                productToken = openSizingPrepackProduct.token.id,
                quantity = 6L, // meets per-style MOQ with next Green item
            ),
            CartItemV2(
                brandToken = brand.token.id,
                productOptionToken = openSizingPrepackProduct.getOptionByName("green / S").token.id,
                productToken = openSizingPrepackProduct.token.id,
                quantity = 6L,
            ),
        )

        // assert that per-style MOQ doesn't halt prepacks for cart add or order submission
        assertThatCode {
            retailerUserTester.updateCart(openSizingCartItems.first())
        }.doesNotThrowAnyException()

        retailerUserTester.checkoutCart(listOf(brand.token))

        // checking that it plays well with regular open-sizing items too
        assertThatCode {
            retailerUserTester.updateCart(openSizingCartItems)
        }.doesNotThrowAnyException()
    }
}

private fun TestSetupProduct.getOptionByName(name: String): ProductOptionEvent {
    return options.single { it.name == name }
}

private fun redInSize(size: String): List<ProductOptionEvent.ProductVariation> {
    return listOf(
        ProductOptionEvent.ProductVariation(name = "color", value = "red", type = ProductVariationType.COLOR),
        ProductOptionEvent.ProductVariation(name = "size", value = size, type = ProductVariationType.SIZE),
    )
}
