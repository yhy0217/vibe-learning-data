package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemLastModifiedByRetailerAtTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `retailer edits record the time and expose it on cart item protos`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val itemToken = retailerUser.addToCart(product, productOption).singleAddedItemToken()

        assertThat(lastModifiedByRetailerAt(itemToken)).isEqualTo(clock.currentDateTime())

        clock.advance(5, MINUTES)
        retailerUser.updateCart(itemToken, quantity = 3)
        val editedAt = clock.currentDateTime()

        assertThat(lastModifiedByRetailerAt(itemToken)).isEqualTo(editedAt)
        assertThat(retailerUser.getLeanCart().cart!!.items.single().lastModifiedByRetailerAt).isEqualTo(editedAt.millis)
        assertThat(retailerUser.getBrandCart(brand.token)!!.items.single().cartItem!!.lastModifiedByRetailerAt)
            .isEqualTo(editedAt.millis)
    }

    @Test
    fun `retailer resending unchanged values keeps the time and changing a customization records it`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .setUnitMultiplier(1L)
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(testSetupHelper.createBrand())
        val customization = product.customizations.single()
        val addedItem = retailerUser.updateCart(
            listOf(
                CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    quantity = 1,
                    customizations = listOf(
                        ItemCustomization(
                            productCustomizationToken = customization.token.id,
                            type = customization.type,
                            value_ = "Original",
                        ),
                    ),
                ),
            ),
        ).getSingleCartItem()
        val itemToken = addedItem.token!!.toToken<CART_ITEM>()
        val addedAt = clock.currentDateTime()

        fun resendWithCustomizationValue(value: String) {
            retailerUser.updateCart(
                listOf(
                    CartItemForUpdate(
                        token = addedItem.token,
                        productOptionToken = product.options.first().token.id,
                        quantity = 1,
                        customizations = listOf(addedItem.customizations.single().copy(value_ = value)),
                    ),
                ),
            )
        }

        clock.advance(5, MINUTES)
        resendWithCustomizationValue("Original")

        assertThat(lastModifiedByRetailerAt(itemToken)).isEqualTo(addedAt)

        clock.advance(5, MINUTES)
        resendWithCustomizationValue("Changed")

        assertThat(lastModifiedByRetailerAt(itemToken)).isEqualTo(clock.currentDateTime())
    }

    private fun lastModifiedByRetailerAt(itemToken: Token<CART_ITEM>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, itemToken)
            }.uniqueResult()!!.lastModifiedByRetailerAt
        }
    }
}
