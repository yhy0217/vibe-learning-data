package com.faire.layout.cart

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselProductTokens
import com.faire.layout.cart.CartDetailsPageCompleteYourCartSduiProducerRecommender.Companion.SHADOW_PARITY_MESSAGE
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.EMPTY_CART_READ
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.SHOWN
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.OrderItem
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto
import com.faire.proto.logging.ProductSurfaceContainer.CHECKOUT_BRAND_RECOMMENDATIONS as CHECKOUT_BRAND_RECOMMENDATIONS_SURFACE_CONTAINER

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartDetailsPageCompleteYourCartSduiProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS, 4)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, false)
    }

    private fun carouselTokens(brandToken: Token<BRAND>): List<String> =
        retailerUser.getCartDetails(brandToken)
            .getComponentByName(CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS)
            ?.carouselProductTokens()
            .orEmpty()

    @Test
    fun `produces the Complete Your Cart carousel`() {
        val brand = testSetupHelper.createBrand()
        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        seedCartItem(cartToken, brand.token, cartedProduct.token)
        val recommended = stubRecommendations(brand.token, count = 4)

        assertThat(carouselTokens(brand.token)).containsExactlyInAnyOrderElementsOf(recommended.map { it.token.id })

        val carousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS)
        assertThat(carousel!!.loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer)
            .isEqualTo(CHECKOUT_BRAND_RECOMMENDATIONS_SURFACE_CONTAINER)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `logs one would-show decision, carrying the shadow-parity join keys`() {
        val brand = testSetupHelper.createBrand()
        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        seedCartItem(cartToken, brand.token, cartedProduct.token)
        stubRecommendations(brand.token, count = 4)

        retailerUser.getCartDetails(brand.token)

        val entry = shadowParityEntries().single()
        assertThat(entry.metadata[CustomLogDetails.key("outcome")]).isEqualTo(SHOWN)
        assertThat(entry.metadata[CustomLogDetails.key("brandToken")]).isEqualTo(brand.token)
        assertThat(entry.metadata[CustomLogDetails.key("cartToken")]).isEqualTo(cartToken)
        assertThat(entry.metadata[CustomLogDetails.key("requestId")]).isNotNull()
        assertThat(entry.metadata[CustomLogDetails.key("isEmployeeImpersonating")] as Boolean).isFalse()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `logs an outcome even when nothing renders, so no exposure is recorded`() {
        val brand = testSetupHelper.createBrand()
        stubRecommendations(brand.token, count = 4)

        retailerUser.getCartDetails(brand.token)

        val entry = shadowParityEntries().single()
        assertThat(entry.metadata[CustomLogDetails.key("outcome")]).isEqualTo(EMPTY_CART_READ)
        assertThat(entry.metadata[CustomLogDetails.key("brandToken")]).isEqualTo(brand.token)
    }

    private fun shadowParityEntries(): List<TestAppender.LogData> =
        TestInfoAppender.takeLastEntriesContaining { it.message == SHADOW_PARITY_MESSAGE }

    /**
     * Would-show parity: the monolith excludes reorder tokens before its min check, so the exclusion applies
     * only when the reorder carousel clears its own minimum — `finalAdjustment` keys off that same threshold.
     */
    @Test
    fun `reorder gate order - overlap is not excluded when reorder itself is below its own minimum`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, true)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 3)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS, 0)
        val brand = testSetupHelper.createBrand()
        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        seedCartItem(cartToken, brand.token, cartedProduct.token)

        // Only 2 previously-ordered products: below CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS (3), so
        // reorder itself renders nothing this request.
        val previouslyOrdered = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        for (product in previouslyOrdered) {
            publishOrderItemEvent(brand.token, product.token)
        }
        val recommended = previouslyOrdered + List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRecommendationsWithProducts(recommended)

        assertThat(retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)).isNull()
        assertThat(carouselTokens(brand.token)).containsExactlyInAnyOrderElementsOf(recommended.map { it.token.id })
    }

    @Test
    fun `reorder gate order - overlap is excluded once reorder clears its own minimum`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, true)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 2)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS, 0)
        val brand = testSetupHelper.createBrand()
        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        val cartedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        seedCartItem(cartToken, brand.token, cartedProduct.token)

        // 2 previously-ordered products meets CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS (2), so
        // reorder renders and CYC must exclude the overlap.
        val previouslyOrdered = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        for (product in previouslyOrdered) {
            publishOrderItemEvent(brand.token, product.token)
        }
        val onlyInCyc = List(4) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val recommended = previouslyOrdered + onlyInCyc
        stubRecommendationsWithProducts(recommended)

        assertThat(retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)).isNotNull()
        assertThat(carouselTokens(brand.token))
            .containsExactlyInAnyOrderElementsOf(onlyInCyc.map { it.token.id })
            .doesNotContainAnyElementsOf(previouslyOrdered.map { it.token.id })
    }

    private fun seedCartItem(cartToken: Token<CART>, brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.token,
            productToken = productToken,
        )
    }

    private fun publishOrderItemEvent(brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = OrderItem.State.DELIVERED,
            now = clock.currentDateTime(),
        )
    }

    private fun stubRecommendations(brandToken: Token<BRAND>, count: Int): List<ProductEvent> =
        stubRecommendationsWithProducts(List(count) { testSetupHelper.createProductForBrand(brandToken = brandToken) })

    private fun stubRecommendationsWithProducts(products: List<ProductEvent>): List<ProductEvent> {
        searchServiceClient.addBrandCompleteYourCartRpcProducts(
            products.map { RpcProductProto(token = it.token.id) },
        )
        return products
    }
}
