package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.carts.CartSetting.UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.UnlistedProduct.State.DELETED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.UNLISTED_PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.brand_orders.InternalBrandOrdersForBrandApiConstants.MAX_ORDER_ITEM_QUANTITY_IN_REQUEST
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import com.faire.unlisted_products.persistence.UnlistedProductQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class CreateOrUpdateUnlistedProductsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    @Inject
    private lateinit var unlistedProductsUserTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: UnlistedProductsUserTester
    private lateinit var cartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        cartToken = testHelper.cartToken
        brandToken = testHelper.brandToken
        retailerUser = unlistedProductsUserTesterFactory.createRetailer()
        testHelper.createCart(retailerUser.getRetailerToken(), cartToken)
    }

    @Test
    fun `creates new, updates existing and deletes missing unlisted products`() {
        // create unlisted products
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 3,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        val createdUnlistedProducts = testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        // verify response
        assertThat(createResponse.unlistedProducts)
            .containsExactlyElementsOf(createdUnlistedProducts)

        // create products for another brand
        val anotherBrandToken = testHelper.createBrandToken()
        val anotherUnlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = anotherUnlistedProducts,
        )

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = anotherUnlistedProducts,
        )

        // remove one and update the price of the rest
        val updatedUnlistedProducts = createdUnlistedProducts
            .dropLast(1)
            .map { unlistedProduct ->
                unlistedProduct.copy(
                    name = "${unlistedProduct.name}_updated",
                    quantity = unlistedProduct.quantity?.times(10),
                    url = "${unlistedProduct.url}_updated",
                    wholesalePrice = moneyOf(
                        amount = unlistedProduct.wholesalePrice!!.amountCents!!.times(10),
                        currency = CurrencyUnit.CAD,
                    ),
                )
            }

        val updateResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = updatedUnlistedProducts,
        )

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = updatedUnlistedProducts,
        )

        verifyDbUnlistedProductsDeleted(
            cartToken = cartToken,
            brandToken = brandToken,
            deletedTokens = createdUnlistedProducts.takeLast(1).map { it.token!!.toToken<UNLISTED_PRODUCT>() },
        )

        // verify response
        assertThat(updateResponse.unlistedProducts)
            .containsExactlyInAnyOrderElementsOf(updatedUnlistedProducts)

        // verify products in the other brand are not affected
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = anotherUnlistedProducts,
        )

        // remove all unlisted products
        val deleteResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = listOf(),
        )

        verifyDbUnlistedProductsDeleted(
            cartToken = cartToken,
            brandToken = brandToken,
        )

        // verify response
        assertThat(deleteResponse.unlistedProducts)
            .isEmpty()

        // verify products in the other brand are not affected
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = anotherBrandToken,
            unlistedProducts = anotherUnlistedProducts,
        )
    }

    @Test
    fun `should not delete unlisted products associated with a different cart_token`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        val otherCartToken = "c_some_other_token".toToken<CART>()
        testHelper.createCart(retailerUser.getRetailerToken(), otherCartToken)
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = otherCartToken,
            brandToken = brandToken,
            unlistedProducts = listOf(),
        )

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )
    }

    @Test
    fun `should not modify deleted unlisted products`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.getRetailerToken(),
        )

        val createResponse = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = listOf(),
        )

        // Try to update the deleted unlisted product
        val updatedUnlistedProducts = createResponse.unlistedProducts.map { unlistedProduct ->
            unlistedProduct.copy(
                name = "${unlistedProduct.name}_updated",
                quantity = unlistedProduct.quantity?.times(10),
                wholesalePrice = moneyOf(
                    amount = unlistedProduct.wholesalePrice!!.amountCents!!.times(10),
                    currency = CurrencyUnit.CAD,
                ),
            )
        }

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = updatedUnlistedProducts,
        )

        // verify that the unlisted products are still deleted and unmodified
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
            state = DELETED,
            stateToQuery = null,
        )

        // try to delete it again
        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = listOf(),
        )

        // verify that the unlisted products are still deleted and unmodified
        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
            state = DELETED,
            stateToQuery = null,
        )
    }

    @Test
    fun `cart_token needs to be provided`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = null,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 2,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ),
            )
        }
            .isBadRequest()
    }

    @Test
    fun `brand_token needs to be provided`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = null,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 2,
                    cartToken = cartToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `can only be used by retailers`() {
        val brandUserTester = unlistedProductsUserTesterFactory.createBrand()

        assertThatThrownBy {
            brandUserTester.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ),
            )
        }.isUnauthorized()
    }

    @Test
    fun `cannot create or update unlisted products for another retailer's cart`() {
        val attacker = unlistedProductsUserTesterFactory.createRetailer()
        testHelper.createCart(attacker.getRetailerToken())

        assertThatThrownBy {
            attacker.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    retailerToken = attacker.getRetailerToken(),
                ),
            )
        }.isUnauthorized()
    }

    @Test
    fun `all unlisted products have the same cart_token as in the request`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 2,
                    cartToken = "c_some_other_token".toToken(),
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `all unlisted products have the same brand_token as in the request`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 2,
                    cartToken = cartToken,
                    brandToken = "b_some_other_brand".toToken(),
                    retailerToken = retailerUser.getRetailerToken(),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `all unlisted products have the same retailer_token as in the session`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 2,
                    cartToken = cartToken,
                    brandToken = brandToken,
                    retailerToken = "r_some_other_retailer".toToken(),
                ),
            )
        }
            .isBadRequest()
            .hasMessageContaining(
                "All retailer_token in request.unlisted_products must be the same as retailer.token in the session",
            )
    }

    @Test
    fun `url needs to be provided on create`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ).map { it.copy(url = null) },
            )
        }
            .isBadRequest()
            .hasMessage("unlisted_product must have a url")
    }

    @Test
    fun `name needs to be provided`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ).map { it.copy(name = null) },
            )
        }
            .isBadRequest()
            .hasMessage("unlisted_product must have a name")
    }

    @Test
    fun `wholesalePrice needs to be provided`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ).map { it.copy(wholesalePrice = null) },
            )
        }
            .isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price")
    }

    @Test
    fun `wholesalePrice can be zero`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            brandToken = brandToken,
            cartToken = cartToken,
            retailerToken = retailerUser.getRetailerToken(),
            wholesalePrice = FaireMoney(0L, "USD"),
        )

        retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )

        testHelper.verifyDbUnlistedProductsExists(
            cartToken = cartToken,
            brandToken = brandToken,
            unlistedProducts = unlistedProducts,
        )
    }

    @Test
    fun `wholesalePrice needs to be equal or under the amount set in settings`() {
        val maxAmountCentsLimit = 100_00L
        settingsMutator.writeSingleValue(UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS, maxAmountCentsLimit)

        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                ).map { it.copy(wholesalePrice = FaireMoney(amountCents = maxAmountCentsLimit + 1, currency = "USD")) },
            )
        }
            .isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price.amount_cents less than or equal to $maxAmountCentsLimit cents")
    }

    @Test
    fun `wholesalePrice must have valid currency`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                    wholesalePrice = FaireMoney(
                        amountCents = 10L,
                        currency = null,
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a wholesale_price.currency")
    }

    @Test
    fun `quantity must be valid`() {
        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                    quantity = null,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity")

        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                    quantity = 0,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity")

        assertThatThrownBy {
            retailerUser.createOrUpdateUnlistedProducts(
                cartToken = cartToken,
                brandToken = brandToken,
                unlistedProducts = testHelper.createUnlistedProducts(
                    count = 1,
                    brandToken = brandToken,
                    retailerToken = retailerUser.getRetailerToken(),
                    quantity = MAX_ORDER_ITEM_QUANTITY_IN_REQUEST + 1,
                ),
            )
        }.isBadRequest()
            .hasMessage("unlisted_product must have a quantity less than or equal to $MAX_ORDER_ITEM_QUANTITY_IN_REQUEST")
    }

    private fun verifyDbUnlistedProductsDeleted(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        deletedTokens: List<Token<UNLISTED_PRODUCT>> = listOf(),
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbUnlistedProducts = UnlistedProductQueries.findByBrandTokenOrCartTokenAndState(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
            )

            if (deletedTokens.isNotEmpty()) {
                val dbDeletedUnlistedProducts = dbUnlistedProducts
                    .filter { it.state == DELETED }
                assertThat(dbDeletedUnlistedProducts.map { it.token })
                    .containsExactlyInAnyOrderElementsOf(deletedTokens)
                assertThat(dbDeletedUnlistedProducts.size).isEqualTo(deletedTokens.size)
            } else {
                assertThat(dbUnlistedProducts).noneMatch { it.state != DELETED }
            }
        }
    }
}
