package com.faire.carts.actions

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.findPrice
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.iso3166.ISO3166Alpha3
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var product2: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var productOption2: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
    }

    @Test
    fun `brandCart is created when adding new product`() {
        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
            assertThat(dbBrandCartCreated!!.items.single().productOptionToken)
                .isEqualTo(productOption.token)
            assertThat(dbBrandCartCreated.state).isEqualTo(BrandCart.State.ACTIVE)
        }

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }
    }

    @Test
    fun `only 1 brandCart is created when adding 2 products of same brand`() {
        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 30L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
            assertThat(dbBrandCartCreated!!.items.map { it.productOptionToken })
                .containsExactlyInAnyOrder(productOption.token, productOption2.token)
            assertThat(dbBrandCartCreated.state).isEqualTo(BrandCart.State.ACTIVE)
        }

        val cartItems = retailerUser.getCart().getAllCartItems()
        val cartItem1 = cartItems.single { it.productToken == product.token.id }
        val cartItem2 = cartItems.single { it.productToken == product2.token.id }
        assertThat(cartItems).hasSize(2)

        with(cartItem1) {
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }
        with(cartItem2) {
            assertThat(productOptionToken).isEqualTo(productOption2.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }
    }

    @Test
    fun `new brandCart created for each new brand`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand2ProductOption = testSetupHelper.createProductOption(productToken = brand2Product.token)

        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2ProductOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()
            val dbBrand2Cart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand2.token)
            }.uniqueResult()

            assertThat(dbBrandCart).isNotNull()
            assertThat(dbBrandCart!!.items.map { it.productOptionToken.toString() })
                .containsExactlyInAnyOrder(productOption.token.id)
            assertThat(dbBrand2Cart).isNotNull()
            assertThat(dbBrand2Cart!!.items.map { it.productOptionToken.toString() })
                .containsExactlyInAnyOrder(brand2ProductOption.token.id)
        }

        val cartItems = retailerUser.getCart().getAllCartItems()
        val cartItem1 = cartItems.single { it.brandToken == brand.token.id }
        val cartItem2 = cartItems.single { it.brandToken == brand2.token.id }
        assertThat(cartItems).hasSize(2)

        with(cartItem1) {
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }
        with(cartItem2) {
            assertThat(productOptionToken).isEqualTo(brand2ProductOption.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand2.token.id)
        }
    }

    @Test
    fun `brandCart is reused when adding new product for existing brand with deleted items cart`() {
        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 0L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
        }

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 30L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCart).isNotNull()
            assertThat(dbBrandCart!!.items.map { it.productOptionToken.toString() })
                .containsExactlyInAnyOrder(productOption.token.id, productOption2.token.id)
        }
    }

    @Test
    fun `brandCart is created when adding new product for new brand in cart`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand2ProductOption = testSetupHelper.createProductOption(productToken = brand2Product.token)

        val cartToken = retailerUser.cartToken
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2ProductOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand2.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
            assertThat(dbBrandCartCreated!!.items.single().productOptionToken.toString())
                .isEqualTo(brand2ProductOption.token.id)
        }
    }

    @Test
    fun `brandCart to update when updating requestedShipDate through cartItem`() {
        val cartToken = retailerUser.cartToken
        val requestedShipDate = clock.currentDateTime().plusDays(24)
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOption.token.id,
                        quantity = 30L,
                    ),
                ),
                requestedShipDates = mapOf(brand.token.id to requestedShipDate.millis),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated!!.requestedShipDate).isNotNull()
        }
    }

    @Test
    fun `brandCart is updated when updating requestedShipDate and savedForLater through cartItem`() {
        val cartToken = retailerUser.cartToken

        retailerUser.addToCart(product, productOption, 30L)
        retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)
        val requestedShipDate = clock.currentDateTime().plusDays(24)
        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        savedForLater = false,
                        requestedShipDate = requestedShipDate.millis,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
            assertThat(dbBrandCartCreated!!.items.single().productOptionToken.toString())
                .isEqualTo(productOption.token.id)
            assertThat(dbBrandCartCreated.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCartCreated.requestedShipDate).isEqualTo(requestedShipDate)
        }
    }

    @Test
    fun `add single item to cart`() {
        val emptyCart = retailerUser.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isNotEmpty()

        val cartResponse = retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        savedForLater = false,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productToken = product.token.id,
                                productOptionToken = productOption.token.id,
                                quantity = product.unitMultiplier,
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(emptyCart.token).isEqualTo(cartResponse.token)
        assertThat(cartResponse.token).isNotEmpty()

        with(cartResponse.brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(brandName).isEqualTo(brand.name)
        }

        with(cartResponse.brandCarts.single().cartItems.values.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(price).isEqualTo(
                productOption.prices.findPrice(ISO3166Alpha3.USA)?.wholesalePrice,
            )
            assertThat(retailPrice).isEqualTo(
                productOption.prices.findPrice(ISO3166Alpha3.USA)?.retailPrice,
            )
            assertThat(prepackUnitRetailPrice).isNull()
            assertThat(prepackUnitWholesalePrice).isNull()
            assertThat(quantity).isEqualTo(product.unitMultiplier)
        }
    }

    @Test
    fun `can update brandCart with brandToken`() {
        retailerUser.addToCart(product, productOption, 30L)
        retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        val newRequestedShipDate = clock.currentDateTime().plusDays(24)
        val updateResult = retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        requestedShipDate = newRequestedShipDate.millis,
                        savedForLater = false,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = productOption2.token.id,
                                quantity = 30L,
                            ),
                        ),
                    ),
                ),
            ),
        )

        val cartToken = updateResult.token!!.toToken<CART>()

        with(updateResult.brandCarts.single()) {
            assertThat(requestedShipDate).isEqualTo(newRequestedShipDate.millis)
            assertThat(savedForLater).isFalse()
            assertThat(cartItems.map { it.value.productOptionToken }).containsExactlyInAnyOrder(
                productOption.token.id,
                productOption2.token.id,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCreated = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbBrandCartCreated).isNotNull()
            assertThat(dbBrandCartCreated!!.items.map { it.productOptionToken.toString() })
                .containsExactlyInAnyOrder(productOption.token.id, productOption2.token.id)
            assertThat(dbBrandCartCreated.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCartCreated.requestedShipDate).isEqualTo(newRequestedShipDate)
        }
    }

    @Test
    fun `error updating non-existent brandCart`() {
        val requestedShipDate = clock.currentDateTime().plusDays(24)
        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    brandCarts = listOf(
                        UpdateCartRequestV2.BrandCartForUpdate(
                            brandToken = brand.token.id,
                            requestedShipDate = requestedShipDate.millis,
                            savedForLater = false,
                        ),
                    ),
                ),
            )
        }.isNotFound()
    }

    @Test
    fun `openSizing works in brandCarts`() {
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1L,
            perStyleMinOrderQuantity = 12L,
        )
        val productOption1 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(
                    styleName = "",
                    styleGroupName = "small",
                ),
            ),
        )
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(
                    styleName = "",
                    styleGroupName = "large",
                ),
            ),
        )

        val regularProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val regularProductOption = testSetupHelper.createProductOption(productToken = regularProduct.token)

        val prepackCartItems = listOf(
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = productOption1.token.id,
                quantity = 16L,
            ),
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = productOption2.token.id,
                quantity = 16L,
            ),
            UpdateCartRequestV2.CartItemForUpdate(
                productOptionToken = regularProductOption.token.id,
                quantity = 16L,
            ),
        )

        retailerUser.updateCart(prepackCartItems)
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 0L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 0L,
                ),
            ),
        )
        val result = retailerUser.getCart()
        assertThat(result.getSingleCartItem().productOptionToken).isEqualTo(regularProductOption.token.id)
    }

    @Test
    fun `deleted brand carts (ie all cart items have quantity 0) are not returned to clients`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product1 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand2Product1Option = testSetupHelper.createProductOption(productToken = brand2Product1.token)
        val brand2Product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand2Product2Option = testSetupHelper.createProductOption(productToken = brand2Product2.token)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product1Option.token.id,
                    quantity = 20L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product2Option.token.id,
                    quantity = 10L,
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }.cartItems.values.single()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }

        with(retailerUser.getCart().brandCarts.single { it.brandToken == brand2.token.id }) {
            val cartItem1 = cartItems.values.single { it.productToken == brand2Product1.token.id }
            assertThat(cartItem1.quantity).isEqualTo(20)

            val cartItem2 = cartItems.values.single { it.productToken == brand2Product2.token.id }
            assertThat(cartItem2.quantity).isEqualTo(10)
        }

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product1Option.token.id,
                    quantity = 0L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product2Option.token.id,
                    quantity = 0L,
                ),
            ),
        )

        assertThat(retailerUser.getCart().brandCarts).hasSize(1)
        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(quantity).isEqualTo(30)
            assertThat(brandToken).isEqualTo(brand.token.id)
        }
    }

    @Test
    fun `brandCart in checked out state cannot be updated`() {
        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        val brandCartToken = transactor.callPrimary { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()

            dbBrandCart!!.markCheckedOut(clock.currentDateTime())
            dbBrandCart.token
        }

        // Try updating the state with LOG_BRAND_CART_STATE_UPDATE_ISSUES as default value.
        val request = UpdateCartRequestV2(
            brandCarts = listOf(
                UpdateCartRequestV2.BrandCartForUpdate(
                    token = brandCartToken.id,
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            productOptionToken = productOption.token.id,
                            quantity = 20L,
                        ),
                    ),
                    savedForLater = true,
                ),
            ),
        )

        assertThatThrownBy { retailerUser.updateCart(request) }.isNotFound()
    }

    @Test
    fun `DbBrandCart hasPositiveQuantityItem is reset when deleting an item`() {
        val cartToken = retailerUser.cartToken

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )

        val brandCartToken = transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()!!

            with(dbBrandCart) {
                assertThat(hasPositiveQuantityItem).isTrue()
                assertThat(lastItemAddedAt).isNotNull()
            }

            dbBrandCart.token
        }

        // Delete the item.
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 0L,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.token, brandCartToken)
            }.uniqueResult()!!

            with(dbBrandCart) {
                assertThat(hasPositiveQuantityItem).isFalse()
                assertThat(lastItemAddedAt).isNotNull()
            }
        }
    }

    @Test
    fun `DbBrandCart itemCount is kept up to date`() {
        val cartToken = retailerUser.cartToken
        val brandToken = brand.token
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
            ),
        )
        assertThat(getBrandCartItemCount(cartToken, brandToken)).isEqualTo(1)

        // Delete the item.
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 0L,
                ),
            ),
        )

        assertThat(getBrandCartItemCount(cartToken, brandToken)).isEqualTo(0)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 50L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 50L,
                ),
            ),
        )
        assertThat(getBrandCartItemCount(cartToken, brandToken)).isEqualTo(2)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 100L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 100L,
                ),
            ),
        )
        assertThat(getBrandCartItemCount(cartToken, brandToken)).isEqualTo(2)
    }

    @Test
    fun `DbBrandCart itemCount is kept up to date when adding 0 quantity item initially`() {
        val cartToken = retailerUser.cartToken
        val brandToken = brand.token
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 0,
                ),
            ),
        )

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30,
                ),
            ),
        )
        assertThat(getBrandCartItemCount(cartToken, brandToken)).isEqualTo(1)
    }

    @Test
    fun `adding a zero quantity item to brand cart`() {
        val emptyCart = retailerUser.getCart()
        assertThat(emptyCart.brandCarts).isEmpty()
        assertThat(emptyCart.token).isNotEmpty()

        val cartResponse = retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productToken = product.token.id,
                                productOptionToken = productOption.token.id,
                                quantity = 0,
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(emptyCart.token).isEqualTo(cartResponse.token)
        assertThat(cartResponse.token).isNotEmpty()

        assertThat(cartResponse.brandCarts).isEmpty()
    }

    private fun getBrandCartItemCount(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): Long {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.brandToken, brandToken)
            }.uniqueResult()!!

            dbBrandCart.itemCount
        }
    }
}
