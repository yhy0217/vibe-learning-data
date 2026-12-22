package com.faire.carts.issues

import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.seedMap
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ForceRefreshIssuesForCartItemsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var cartsCartItemIssuesService: CartsCartItemIssuesService

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScoper: ActionScoper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `issues are not recreated if they will be immediately deleted`() {
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val updateCartResponse = retailerUser.addToCart(product, productOption)
        val cartToken = retailerUser.cartToken
        val cartItemToken = updateCartResponse.getSingleCartItem().token!!.toToken<CART_ITEM>()

        testSetupHelper.updateProduct(product.token) { product ->
            product.copy(
                customizations = listOf(
                    ProductEvent.Customization(
                        token = Token.generate(),
                        type = CustomizationType.TEXT,
                        required = true,
                        minOrderQuantity = 1L,
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(0, CurrencyUnit.USD),
                            ),
                        ),
                        active = true,
                    ),
                ),
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            )
        }

        val cartItems = listOf(CartItemForCartItemIssuesService(token = cartItemToken, cartItemVersion = 1L, cartToken = cartToken))

        actionScoper.with(LocaleKey.ENGLISH.seedMap()) {
            transactor.callPrimary { session -> cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems) }
        }

        assertThat(getCartItemIssueCreatedAt(cartToken, cartItemToken)).isEqualTo(clock.currentDateTime())

        clock.advance(1, TimeUnit.MINUTES)

        actionScoper.with(LocaleKey.ENGLISH.seedMap()) {
            transactor.callPrimary { session -> cartsCartItemIssuesService.forceRefreshIssuesForCartItems(session, cartItems) }
        }

        assertThat(getCartItemIssueCreatedAt(cartToken, cartItemToken)).isEqualTo(clock.currentDateTime().minusMinutes(1))
    }

    private fun getCartItemIssueCreatedAt(cartToken: Token<CART>, cartItemToken: Token<CART_ITEM>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssues(session, cartToken, listOf(cartItemToken)).singleOrNull()?.createdAt
        }
    }
}
