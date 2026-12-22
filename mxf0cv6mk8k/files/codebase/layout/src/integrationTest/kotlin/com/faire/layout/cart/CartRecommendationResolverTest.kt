package com.faire.layout.cart

import com.faire.carts.FakeCartClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.CartRecommendationSetting.GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915
import com.faire.layout.CartRecommendationSetting.READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.EmptyCart
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.NoRecommendations
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.RetrievalError
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val REQUEST_ID = "req-cart-rec"
private const val MAX_NUM_RESULTS = 20

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartRecommendationResolverTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var resolver: CartRecommendationResolver
    @Inject private lateinit var cartClient: FakeCartClient
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var cartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var otherBrandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        cartToken = Token.generate()
        brandToken = Token.generate()
        otherBrandToken = Token.generate()
        retailerToken = Token.generate()
        settingsMutator.writeSingleValue(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915, false, retailerToken.id)
    }

    @Test
    fun `resolves brand-scoped anchors and returns ranked recommended products`() {
        val item1 = testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        val item2 = testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = otherBrandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        val recProductToken1 = Token.generate<PRODUCT>().id
        val recProductToken2 = Token.generate<PRODUCT>().id
        val recommendedProducts = listOf(RpcProductProto(token = recProductToken1), RpcProductProto(token = recProductToken2))
        searchServiceClient.addBrandCompleteYourCartRpcProducts(recommendedProducts)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        val request = searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()!!
        with(request) {
            assertThat(retailerToken).isEqualTo(this@CartRecommendationResolverTest.retailerToken.id)
            assertThat(brandToken).isEqualTo(this@CartRecommendationResolverTest.brandToken.id)
            assertThat(anchorProductTokens).containsExactlyInAnyOrder(item1.productToken.id, item2.productToken.id)
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(maxNumResults).isEqualTo(MAX_NUM_RESULTS)
        }
        assertThat(result).isEqualTo(Resolved(recommendedProducts = recommendedProducts))
    }

    @Test
    fun `returns empty and does not call the RPC when the cart has no items for the brand`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = otherBrandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(EmptyCart)
        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()).isNull()
    }

    @Test
    fun `anchors on the cart in carts before the replicated cart catches up`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.seedCartItemInCarts(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = productToken,
        )
        val recommendedProducts = listOf(RpcProductProto(token = Token.generate<PRODUCT>().id))
        searchServiceClient.addBrandCompleteYourCartRpcProducts(recommendedProducts)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()!!.anchorProductTokens)
            .containsExactly(productToken.id)
        assertThat(result).isEqualTo(Resolved(recommendedProducts = recommendedProducts))
    }

    @Test
    fun `reads the replicated cart when reading anchors from carts is off`() {
        testSetupHelper.seedCartItemInCarts(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        settingsMutator.writeSingleValue(READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030, false, retailerToken.id)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(EmptyCart)
        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()).isNull()
    }

    @Test
    fun `falls back to the replicated cart when carts fails`() {
        val item = testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        val recommendedProducts = listOf(RpcProductProto(token = Token.generate<PRODUCT>().id))
        searchServiceClient.addBrandCompleteYourCartRpcProducts(recommendedProducts)
        cartClient.addNextError(RuntimeException("carts unavailable"))

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()!!.anchorProductTokens)
            .containsExactly(item.productToken.id)
        assertThat(result).isEqualTo(Resolved(recommendedProducts = recommendedProducts))
    }

    @Test
    fun `distinguishes an empty RPC response from an empty cart read`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(NoRecommendations())
        assertThat(searchServiceClient.getLastSearchBrandCompleteYourCartProductsRequest()).isNotNull()
    }

    @Test
    fun `forwards settingsToAssignOnView even when the RPC ranks nothing`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        searchServiceClient.addBrandCompleteYourCartSettingToAssignOnView("cyc_grid_setting_260101")

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(NoRecommendations(settingsToAssignOnView = listOf("cyc_grid_setting_260101")))
    }

    @Test
    fun `reports a retrieval error instead of throwing when the RPC fails`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        searchServiceClient.setServiceUnavailableForNextRequest()

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(RetrievalError)
        assertThat(
            TestErrorAppender.removeMessagesContaining("Unable to resolve Complete-Your-Cart recommendations"),
        ).isTrue()
    }

    @Test
    fun `forwards settingsToAssignOnView from the RPC`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        val recommendedProducts = listOf(RpcProductProto(token = Token.generate<PRODUCT>().id))
        searchServiceClient.addBrandCompleteYourCartRpcProducts(recommendedProducts)
        searchServiceClient.addBrandCompleteYourCartSettingToAssignOnView("cyc_grid_setting_260101")

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isEqualTo(
            Resolved(
                recommendedProducts = recommendedProducts,
                settingsToAssignOnView = listOf("cyc_grid_setting_260101"),
            ),
        )
    }

    @Test
    fun `preserves productCandidateId on recommended products`() {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = Token.generate(),
        )
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            listOf(RpcProductProto(token = Token.generate<PRODUCT>().id, productCandidateId = "candidate-1")),
        )

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isInstanceOfSatisfying(Resolved::class.java) {
            assertThat(it.recommendedProducts.single().productCandidateId).isEqualTo("candidate-1")
        }
    }

    @Test
    fun `keeps search order when gap-aware ranking is disabled`() {
        testSetupHelper.createBrand(
            token = brandToken,
            firstOrderMinimumAmountCents = 100_00L,
        )
        testSetupHelper.createRetailer(
            token = retailerToken,
            cartToken = cartToken,
        )

        val anchorProduct = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val weakerGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = weakerGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 20_00L,
        )
        val betterGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = betterGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 50_00L,
        )
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = anchorProduct.token,
            price = moneyOf(10_00L, USD),
        )

        val searchOrderTokens = listOf(weakerGapCloser.token.id, betterGapCloser.token.id)
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            searchOrderTokens.map { RpcProductProto(token = it) },
        )
        settingsMutator.writeSingleValue(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915, false, retailerToken.id)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isInstanceOfSatisfying(Resolved::class.java) {
            assertThat(it.recommendedProducts.map { product -> product.token })
                .containsExactlyElementsOf(searchOrderTokens)
        }
    }

    @Test
    fun `keeps search order when a just-added product is not in the cart yet`() {
        testSetupHelper.createBrand(token = brandToken, firstOrderMinimumAmountCents = 100_00L)
        testSetupHelper.createRetailer(token = retailerToken, cartToken = cartToken)

        val justAdded = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val weakerGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = weakerGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 20_00L,
        )
        val betterGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = betterGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 50_00L,
        )

        val searchOrderTokens = listOf(weakerGapCloser.token.id, betterGapCloser.token.id)
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            searchOrderTokens.map { RpcProductProto(token = it) },
        )
        settingsMutator.writeSingleValue(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915, true, retailerToken.id)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
            justAddedProductTokens = listOf(justAdded.token),
        )

        // The cart holds nothing for the brand, so the gap would read as the full minimum and
        // reorder on it; search order proves gap-aware ranking was skipped.
        assertThat(result).isInstanceOfSatisfying(Resolved::class.java) {
            assertThat(it.recommendedProducts.map { product -> product.token })
                .containsExactlyElementsOf(searchOrderTokens)
        }
    }

    @Test
    fun `keeps search order when the replicated cart has not caught up with carts`() {
        testSetupHelper.createBrand(token = brandToken, firstOrderMinimumAmountCents = 100_00L)
        testSetupHelper.createRetailer(token = retailerToken, cartToken = cartToken)

        val inCarts = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val weakerGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = weakerGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 20_00L,
        )
        val betterGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = betterGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 50_00L,
        )
        testSetupHelper.seedCartItemInCarts(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = inCarts.token,
        )

        val searchOrderTokens = listOf(weakerGapCloser.token.id, betterGapCloser.token.id)
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            searchOrderTokens.map { RpcProductProto(token = it) },
        )
        settingsMutator.writeSingleValue(GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915, true, retailerToken.id)

        val result = resolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = REQUEST_ID,
            maxNumResults = MAX_NUM_RESULTS,
        )

        assertThat(result).isInstanceOfSatisfying(Resolved::class.java) {
            assertThat(it.recommendedProducts.map { product -> product.token })
                .containsExactlyElementsOf(searchOrderTokens)
        }
    }
}
