package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.GetLeanCartItemRequest
import com.faire.carts.proto.GetLeanCartsRequest
import com.faire.carts.proto.LeanCart
import com.faire.carts.proto.SetCartActiveRequest
import com.faire.carts.proto.SetCartRetailerRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import com.faire.carts.proto.TaxDetail as TaxDetailProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SimpleCartManagementActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var createCartAction: CreateCartAction

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var getLeanCartsAction: GetLeanCartsAction

    @Inject
    private lateinit var getLeanCartItemAction: GetLeanCartItemAction

    @Inject
    private lateinit var setCartActiveAction: SetCartActiveAction

    @Inject
    private lateinit var setCartRetailerAction: SetCartRetailerAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `get lean cart filtered by brand`() {
        val retailer = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p2option1 = testSetupHelper.createProductOption(productToken = product2.token)

        retailer.addToCart(product = product1, productOption = p1option1)
        retailer.addToCart(product = product2, productOption = p2option1)

        val leanCart1 = retailer.getLeanCart(listOf(brand1.token))
        with(leanCart1.cart!!) {
            assertThat(items.single().productToken).isEqualTo(product1.token.id)
            assertThat(brandTokenToBrandCart.entries.single().key).isEqualTo(brand1.token.id)
            assertThat(brandTokenToBrandCart.entries.single().value.brandToken).isEqualTo(brand1.token.id)
            assertThat(brandTokenToBrandCart.entries.single().value.token).isNotNull()
            assertThat(brandTokenToBrandCart.entries.single().value.lastItemAddedAt).isNotNull()
            assertThat(brandTokenToBrandCart.entries.single().value.lastUpdatedByRetailerAt).isNotNull()
        }

        val leanCart2 = retailer.getLeanCart(listOf(brand2.token))
        with(leanCart2.cart!!) {
            assertThat(items.single().productToken).isEqualTo(product2.token.id)
            assertThat(brandTokenToBrandCart.entries.single().key).isEqualTo(brand2.token.id)
            assertThat(brandTokenToBrandCart.entries.single().value.brandToken).isEqualTo(brand2.token.id)
            assertThat(brandTokenToBrandCart.entries.single().value.token).isNotNull()
            assertThat(brandTokenToBrandCart.entries.single().value.lastItemAddedAt).isNotNull()
            assertThat(brandTokenToBrandCart.entries.single().value.lastUpdatedByRetailerAt).isNotNull()
        }

        val leanCart3 = retailer.getLeanCart()
        with(leanCart3.cart!!) {
            assertThat(items).hasSize(2)
            assertThat(items.map { it.productToken }).containsExactlyInAnyOrder(product1.token.id, product2.token.id)
            assertThat(brandTokenToBrandCart.entries).hasSize(2)
            assertThat(brandTokenToBrandCart.entries.map { it.key })
                .containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
        }

        val leanCart4 = retailer.getLeanCart(listOf(Token.generate<BRAND>()))
        with(leanCart4.cart!!) {
            assertThat(items).isEmpty()
            assertThat(brandTokenToBrandCart).isEmpty()
        }
    }

    @Test
    fun `create cart`() {
        val retailer1 = testSetupHelper.createRetailer()
        val cart1 = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailer1.token.id,
            ),
        )

        val retailer2 = testSetupHelper.createRetailer()
        val cart2 = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailer2.token.id,
            ),
        )

        val response = getLeanCartsAction.GetLeanCarts(
            GetLeanCartsRequest(
                tokens = listOf(
                    cart1.token!!,
                    cart2.token!!,
                ),
            ),
        ).carts
        with(response.getValue(cart1.token!!)) {
            assertThat(retailerToken).isEqualTo(retailer1.token.id)
            assertThat(isForPurchaseOrder).isFalse()
        }

        with(response.getValue(cart2.token!!)) {
            assertThat(retailerToken).isEqualTo(retailer2.token.id)
            assertThat(isForPurchaseOrder).isFalse()
        }
    }

    @Test
    fun `create BrandInvoice cart`() {
        val retailer = testSetupHelper.createRetailer()
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.token.id,
            brandToken = testSetupHelper.createBrand().token.id,
            cartToken = Token.generate<CART>().id,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
            }.uniqueResult()!!

            assertThat(dbBrandCart.items).isEmpty()
            assertThat(dbBrandCart.retailerToken).isEqualTo(retailer.token)
            assertThat(dbBrandCart.brandToken.id).isEqualTo(request.brandToken)
            assertThat(dbBrandCart.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCart.fulfilledByFaireBenefitsType).isNull()

            with(dbBrandCart.cart!!) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(active).isTrue()
                assertThat(isForPurchaseOrder).isFalse()

                val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                    addEq(retailers.token, retailer.token)
                }.uniqueResult()!!

                assertThat(dbRetailer.cartToken).isNotEqualTo(cartToken)
            }
        }
    }

    @Test
    fun `create BrandInvoice cart with fbf benefits`() {
        val retailer = testSetupHelper.createRetailer()
        val fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.token.id,
            brandToken = fbfBenefitsBrand.token.id,
            cartToken = Token.generate<CART>().id,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
            }.uniqueResult()!!

            assertThat(dbBrandCart.items).isEmpty()
            assertThat(dbBrandCart.retailerToken).isEqualTo(retailer.token)
            assertThat(dbBrandCart.brandToken.id).isEqualTo(request.brandToken)
            assertThat(dbBrandCart.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCart.fulfilledByFaireBenefitsType)
                .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)

            with(dbBrandCart.cart!!) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(active).isTrue()
                assertThat(isForPurchaseOrder).isFalse()

                val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                    addEq(retailers.token, retailer.token)
                }.uniqueResult()!!

                assertThat(dbRetailer.cartToken).isNotEqualTo(cartToken)
            }
        }
    }

    @Test
    fun `set cart active`() {
        val retailer1 = retailerUserTesterFactory.create()

        assertThat(getLeanCart(retailer1).active).isTrue()

        setCartActiveAction.SetCartActive(SetCartActiveRequest(token = retailer1.cartToken.id, active = false))

        assertThat(getLeanCart(retailer1).active).isFalse()

        setCartActiveAction.SetCartActive(SetCartActiveRequest(token = retailer1.cartToken.id, active = true))

        assertThat(getLeanCart(retailer1).active).isTrue()
    }

    @Test
    fun `set retailer`() {
        val retailer1 = retailerUserTesterFactory.create()
        val retailer2 = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand)

        // Create item in a different cart
        val cartToken1 = retailer1.addToCart(product1).token!!

        // Set retailer token
        assertThat(getLeanCart(retailer1).retailerToken)
            .isEqualTo(retailer1.retailerToken.id)
        transactor.callPrimary { session ->
            val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken1.toToken())
            }.list()
            assertThat(dbBrandCarts).allMatch { it.retailerToken == retailer1.retailerToken }
        }

        // Removes retailer token
        setCartRetailerAction.SetCartRetailer(SetCartRetailerRequest(token = cartToken1, retailerToken = null))
        assertThat(retailer1.getLeanCart().cart!!.retailerToken).isNull()
        transactor.callPrimary { session ->
            val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken1.toToken())
            }.list()
            assertThat(dbBrandCarts).allMatch { it.retailerToken == null }
        }

        // Reset retailer token
        setCartRetailerAction.SetCartRetailer(
            SetCartRetailerRequest(token = cartToken1, retailerToken = retailer2.retailerToken.id),
        )
        assertThat(getLeanCart(retailer1).retailerToken)
            .isEqualTo(retailer2.retailerToken.id)
        transactor.callPrimary { session ->
            val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken1.toToken())
            }.list()
            assertThat(dbBrandCarts).allMatch { it.retailerToken == retailer2.retailerToken }
        }
    }

    @Test
    fun `each CreateCart call generates its own distinct cart token`() {
        val retailer1 = testSetupHelper.createRetailer()
        val cart1 = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailer1.token.id,
            ),
        )

        val cart2 = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailer1.token.id,
            ),
        )

        assertThat(cart1.token).isNotEqualTo(cart2.token)
    }

    @Test
    fun `get lean cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand(leadTimeDays = 1)
        val brand2 = testSetupHelper.createBrand(leadTimeDays = 1)

        val product1 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(8_00L, USD),
                        retailPrice = moneyOf(10_00L, USD),
                        geoConstraint = GeoConstraint(ISO3166Alpha3.USA),
                    ),
                ),
            )
            .setUnitMultiplier(11)
            // .makePreorderable(clock.currentDateTime().plusDays(7))
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(12_00L, USD),
                        retailPrice = moneyOf(25_00L, USD),
                        geoConstraint = GeoConstraint(ISO3166Alpha3.USA),
                    ),
                ),
            )
            .setUnitMultiplier(5)
            .setTesterPriceCents(2_99L)
            // .makePreorderable(clock.currentDateTime().plusDays(9))
            .build(brand2)

        val response = retailer.addToCart(product1, product2)
        val cartItem1 = response.getAllCartItems().single { it.productToken == product1.token.id }
        val cartItem2 = response.getAllCartItems().single { it.productToken == product2.token.id }

        retailer.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        requestedShipDate = clock.currentDateTime().plusDays(7).millis,
                    ),
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand2.token.id,
                        requestedShipDate = clock.currentDateTime().plusDays(9).millis,
                    ),
                ),
            ),
        )

        val taxDetailToken1 = Token.generate<TAX_DETAIL>()
        val taxDetailToken2 = Token.generate<TAX_DETAIL>()
        retailer.setTaxDetails(
            mapOf(
                cartItem1.token!!.toToken<CART_ITEM>() to listOf(
                    TaxDetailProto(
                        token = taxDetailToken1.id,
                        sourceVersion = 0L,
                        taxType = "GENERAL_SALES_TAX",
                        name = "VAT",
                        taxableValue = moneyOf(100_00L, USD),
                        description = null,
                        amount = moneyOf(2L, USD),
                    ),
                    TaxDetailProto(
                        token = taxDetailToken2.id,
                        sourceVersion = 0L,
                        taxType = "GENERAL_SALES_TAX",
                        name = "VAT",
                        taxableValue = moneyOf(100_00L, USD),
                        description = null,
                        amount = moneyOf(2L, USD),
                    ),
                ),
            ),
        )

        val cartToken = retailer.cartToken
        val cart = getLeanCart(retailer)
        with(cart) {
            assertThat(token).isEqualTo(cartToken.id)
            assertThat(active).isTrue()
            assertThat(createdAt).isEqualTo(clock.currentTimeMillis())
            assertThat(requestedShipDates).isEqualTo(
                mapOf(
                    brand1.token.id to clock.currentDateTime().plusDays(7).millis,
                    brand2.token.id to clock.currentDateTime().plusDays(9).millis,
                ),
            )
            assertThat(this.retailerToken).isEqualTo(retailer.retailerToken.id)
            assertThat(isForPurchaseOrder).isFalse()
            assertThat(items).hasSize(2)
        }

        with(cart.items.single { it.token == cartItem1.token }) {
            assertThat(brandToken).isEqualTo(cartItem1.brandToken)
            assertThat(productToken).isEqualTo(cartItem1.productToken)
            assertThat(productOptionToken).isEqualTo(cartItem1.productOptionToken)
            assertThat(productCollectionToken).isNull()
            assertThat(taxDetailTokens).containsExactlyInAnyOrder(taxDetailToken1.id, taxDetailToken2.id)
            assertThat(price).isEqualTo(moneyOf(8_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(10_00L, USD))
            assertThat(testerPrice).isEqualTo(moneyOf(0L, USD))
            assertThat(includesTester).isFalse()
            assertThat(quantity).isEqualTo(11L)
            assertThat(savedForLater).isFalse()
            assertThat(addedToCartAt).isEqualTo(clock.currentTimeMillis())
        }

        with(cart.items.single { it.token == cartItem2.token }) {
            assertThat(brandToken).isEqualTo(cartItem2.brandToken)
            assertThat(productToken).isEqualTo(cartItem2.productToken)
            assertThat(productOptionToken).isEqualTo(cartItem2.productOptionToken)
            assertThat(productCollectionToken).isNull()
            assertThat(taxDetailTokens).isEmpty()
            assertThat(price).isEqualTo(moneyOf(12_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(25_00L, USD))
            assertThat(testerPrice).isEqualTo(moneyOf(2_99L, USD))
            assertThat(includesTester).isTrue()
            assertThat(quantity).isEqualTo(5L)
            assertThat(savedForLater).isFalse()
            assertThat(addedToCartAt).isEqualTo(clock.currentTimeMillis())
        }

        val batchResponse = getLeanCartsAction.GetLeanCarts(GetLeanCartsRequest(tokens = listOf(cartToken.id)))
        with(batchResponse.carts.getValue(cartToken.id)) {
            assertThat(token).isEqualTo(cartToken.id)
            assertThat(active).isTrue()
            assertThat(createdAt).isEqualTo(clock.currentTimeMillis())
            assertThat(requestedShipDates).isEqualTo(
                mapOf(
                    brand1.token.id to clock.currentDateTime().plusDays(7).millis,
                    brand2.token.id to clock.currentDateTime().plusDays(9).millis,
                ),
            )
            assertThat(this.retailerToken).isEqualTo(retailer.retailerToken.id)
            assertThat(isForPurchaseOrder).isFalse()
            assertThat(items.map { it.token }).containsExactlyInAnyOrder(cartItem1.token, cartItem2.token)
        }
    }

    @Test
    fun `lean cart reads flag customized lines by cart item token`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get()
            .addProductCustomization(ProductCustomization(type = CustomizationType.TEXT))
            .build(brand)
        val plainItemToken = retailer.addToCart(product).singleAddedItemToken()
        val customizedItemToken = retailer.addToCartWithCustomization(
            customizationValue = "Monogram",
            cases = 1L,
            product = product,
        ).singleAddedItemToken()

        val singleCart = getLeanCart(retailer)
        val batchCart = getLeanCartsAction.GetLeanCarts(GetLeanCartsRequest(tokens = listOf(retailer.cartToken.id)))
            .carts.getValue(retailer.cartToken.id)
        val expected = mapOf(plainItemToken.id to false, customizedItemToken.id to true)

        assertThat(singleCart.items.associate { it.token to it.hasCustomizations }).isEqualTo(expected)
        assertThat(batchCart.items.associate { it.token to it.hasCustomizations }).isEqualTo(expected)
        assertThat(
            getLeanCartItemAction.GetLeanCartItem(GetLeanCartItemRequest(token = customizedItemToken.id)).item!!.hasCustomizations,
        ).isTrue()
    }

    @Test
    fun `get lean cart excludes item-level saved-for-later items`() {
        val cartData = createCartWithSavedForLaterItem()

        val leanCart = cartData.retailer.getLeanCart().cart!!
        assertThat(leanCart.items).hasSize(1)
        assertThat(leanCart.items.single().token).isEqualTo(cartData.activeCartItemToken)
        assertThat(leanCart.items.single().savedForLater).isFalse()
    }

    @Test
    fun `get lean carts excludes item-level saved-for-later items`() {
        val cartData = createCartWithSavedForLaterItem()

        val batchResponse = getLeanCartsAction.GetLeanCarts(
            GetLeanCartsRequest(tokens = listOf(cartData.retailer.cartToken.id)),
        )
        val leanCart = batchResponse.carts.getValue(cartData.retailer.cartToken.id)
        assertThat(leanCart.items).hasSize(1)
        assertThat(leanCart.items.single().token).isEqualTo(cartData.activeCartItemToken)
    }

    private data class CartWithSavedItem(
        val retailer: RetailerUserTester,
        val savedCartItemToken: String,
        val activeCartItemToken: String,
    )

    private fun createCartWithSavedForLaterItem(): CartWithSavedItem {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(leadTimeDays = 1)
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        val response = retailer.addToCart(product1, product2)
        val cartItem1 = response.getAllCartItems().single { it.productToken == product1.token.id }
        val cartItem2 = response.getAllCartItems().single { it.productToken == product2.token.id }

        transactor.callPrimary { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItem1.token!!.toToken<CART_ITEM>())
            }.uniqueResult()!!
            dbCartItem.savedForLater = true
            session.update(dbCartItem)
        }

        return CartWithSavedItem(
            retailer = retailer,
            savedCartItemToken = cartItem1.token!!,
            activeCartItemToken = cartItem2.token!!,
        )
    }

    private fun getLeanCart(retailerUserTester: RetailerUserTester): LeanCart {
        val cartFromLeanCartAction = retailerUserTester.getLeanCart().cart!!
        val cartFromOrderDataAction = retailerUserTester.getOrderCartData(retailerUserTester.cartToken).cart!!

        assertThat(cartFromLeanCartAction)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .ignoringFields("hashCode", "items")
            .isEqualTo(cartFromOrderDataAction)

        assertThat(cartFromLeanCartAction.items)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .ignoringFields("hashCode")
            .isEqualTo(cartFromOrderDataAction.items)

        return cartFromLeanCartAction
    }
}
