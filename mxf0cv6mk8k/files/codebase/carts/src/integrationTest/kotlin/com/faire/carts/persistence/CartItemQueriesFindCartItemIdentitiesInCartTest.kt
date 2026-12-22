package com.faire.carts.persistence

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemQueriesFindCartItemIdentitiesInCartTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    /**
     * Update requests declare no item-count bound, so the lookup has to survive a token list larger than the
     * database's `IN`-clause limit and still return the lines from every chunk.
     */
    @Test
    fun `lines are found across a token batch larger than the IN clause chunk size`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val cartItemTokens = (1..3).map {
            val productOption = testSetupHelper.createProductOption(productToken = product.token)
            retailerUser.addToCart(product, productOption, 10L).singleAddedItemToken()
        }

        val otherRetailerUser = retailerUserTesterFactory.create()
        val otherCartProductOption = testSetupHelper.createProductOption(productToken = product.token)
        val otherCartItemToken = otherRetailerUser
            .addToCart(product, otherCartProductOption, 10L)
            .singleAddedItemToken()

        // Spread the real tokens across three chunks, padding with tokens that match no row.
        val chunkSize = CrdbConstants.IN_CLAUSE_CHUNK_SIZE
        val queryTokens = MutableList(2 * chunkSize + 1) { Token.generate<CART_ITEM>() }
        queryTokens[0] = cartItemTokens[0]
        queryTokens[chunkSize + chunkSize / 2] = cartItemTokens[1]
        queryTokens[2 * chunkSize] = cartItemTokens[2]
        queryTokens += otherCartItemToken

        val identities = transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findCartItemIdentitiesInCart(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = queryTokens,
            )
        }

        assertThat(identities.keys).containsExactlyInAnyOrderElementsOf(cartItemTokens)
        assertThat(identities.values.map { it.productToken }.distinct()).containsExactly(product.token)
    }
}
