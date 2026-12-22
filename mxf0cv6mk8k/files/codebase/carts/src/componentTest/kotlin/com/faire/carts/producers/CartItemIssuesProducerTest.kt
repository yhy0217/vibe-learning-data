package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.issues.CartItemIssuesRetriever
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.v2.CartAuthChecker
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.CartItemIssue
import com.faire.session.UserSessionData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemIssuesProducerTest {
    private val cartItemIssuesDataLoaderStub = mockk<CartItemIssuesRetriever.DataLoader>()
    private val sessionDataProviderStub = mockk<SessionDataProvider>()
    private val cartAuthCheckerStub = mockk<CartAuthChecker>(relaxed = true)
    private val settingsStub = mockk<Settings>()
    private val getCartRequestValidator = ValidatedGetCartRequest.Validator(
        sessionDataProviderStub,
        cartAuthCheckerStub,
        settingsStub,
    )

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CartItemIssuesRetriever.DataLoader>().toInstance(cartItemIssuesDataLoaderStub)
        }
    }

    @Inject
    private lateinit var cartItemIssuesProducer: CartItemIssuesProducer

    @BeforeEach
    fun setup() {
        val retailerToken = Token.generate<TokenType.RETAILER>()
        every { sessionDataProviderStub.getOrThrow() } returns SessionData.fromUserSessionData(
            UserSessionData(retailer_token = retailerToken.id),
        )
    }

    @Test
    fun `produces returns empty map when no cart items exist`() {
        val cartToken = Token.generate<CART>()
        val getCartRequest = GetCartRequest(
            cartToken = cartToken.id,
            brandTokens = listOf(),
        )
        val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(getCartRequest)

        every { cartItemIssuesDataLoaderStub.loadAsyncCartItemIssues(cartToken, setOf(), any()) } returns mapOf()

        assertThat(cartItemIssuesProducer.produces(validatedGetCartRequest, listOf())).isEmpty()
    }

    @Test
    fun `produces returns issues for single cart item`() {
        val cartToken = Token.generate<CART>()
        val getCartRequest = GetCartRequest(
            cartToken = cartToken.id,
            brandTokens = listOf(),
        )
        val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(getCartRequest)
        val cartItemToken = Token.generate<CART_ITEM>()
        val cartItem = CartItemWithoutProductFieldsFixture.create(cartItemToken = cartItemToken.id)
        val cartItemsWithoutProductFields = listOf(cartItem)

        val expectedIssues = setOf(CartItemIssue(reason = CartItemIssue.Reason.PRODUCT_DEACTIVATED))

        every {
            cartItemIssuesDataLoaderStub.loadAsyncCartItemIssues(cartToken, setOf(cartItemToken), any())
        } returns mapOf(cartItemToken.id to expectedIssues)

        val result = cartItemIssuesProducer.produces(validatedGetCartRequest, cartItemsWithoutProductFields)

        assertThat(result).containsExactly(cartItemToken.id to expectedIssues)
    }

    @Test
    fun `produces returns issues for multiple cart items`() {
        val cartToken = Token.generate<CART>()
        val getCartRequest = GetCartRequest(
            cartToken = cartToken.id,
            brandTokens = listOf(),
        )
        val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(getCartRequest)
        val cartItemToken1 = Token.generate<CART_ITEM>()
        val cartItemToken2 = Token.generate<CART_ITEM>()

        val cartItem1 = CartItemWithoutProductFieldsFixture.create(cartItemToken = cartItemToken1.id)
        val cartItem2 = CartItemWithoutProductFieldsFixture.create(cartItemToken = cartItemToken2.id)
        val cartItemsWithoutProductFields = listOf(cartItem1, cartItem2)

        val issues1 = setOf(CartItemIssue(reason = CartItemIssue.Reason.PRODUCT_DEACTIVATED))
        val issues2 = setOf(CartItemIssue(reason = CartItemIssue.Reason.INVALID_MOQ))
        val expectedResult = mapOf(
            cartItemToken1.id to issues1,
            cartItemToken2.id to issues2,
        )

        every {
            cartItemIssuesDataLoaderStub.loadAsyncCartItemIssues(cartToken, setOf(cartItemToken1, cartItemToken2), any())
        } returns expectedResult

        val result = cartItemIssuesProducer.produces(validatedGetCartRequest, cartItemsWithoutProductFields)

        assertThat(result).containsExactly(
            cartItemToken1.id to issues1,
            cartItemToken2.id to issues2,
        )
    }
}
